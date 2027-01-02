package com.novabox.tv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

enum class LogKind(val label: String) {
    PLAY("Opening"), READY("Started playing"), STALL("Stopped to buffer"), RESUME("Playing again"), CAUSE("Likely cause"), ERROR("Problem"),
    WIFI("Network"), PAUSE("Paused"), SAMPLE("Reading"), END("Finished"), CHECK("Network check"),
    SKIP("Skip buttons"),
}

data class LogEntry(val at: Long, val kind: LogKind, val text: String)

/**
 * What happened while things played (2.14): stalls, the connection at that moment and the likely cause.
 * Kept only on this TV. It can be read on the Playback log screen, from a phone or computer while that
 * screen is open (see [LogServer]), or with adb at Android/data/com.novabox.tv/files/playback-log.txt.
 *
 * Every line goes through [clean]: no stream links, MAC addresses or passwords.
 */
object PlaybackLog {
    private const val MAX = 3000
    private val stamp get() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)
    private val disk = Executors.newSingleThreadExecutor { r -> Thread(r, "playback-log").apply { isDaemon = true } }
    private val lines = ArrayDeque<LogEntry>()
    private var file: File? = null
    private var onDisk = 0

    private val _changes = MutableStateFlow(0)
    /** Goes up with every change, so a screen knows to read [entries] again. */
    val changes: StateFlow<Int> = _changes

    fun init(context: Context) {
        val f = File(context.getExternalFilesDir(null) ?: context.filesDir, "playback-log.txt")
        synchronized(lines) { lines.clear(); file = f }
        disk.execute {
            val old = runCatching { if (f.exists()) f.readLines().mapNotNull(::parse) else emptyList() }.getOrDefault(emptyList()).takeLast(MAX)
            synchronized(lines) { if (file == f) { lines.addAll(0, old); while (lines.size > MAX) lines.removeFirst() } }
            onDisk = old.size
            _changes.value++
        }
    }

    fun add(kind: LogKind, text: String) {
        val e = LogEntry(System.currentTimeMillis(), kind, clean(text))
        val f = synchronized(lines) {
            lines.addLast(e)
            while (lines.size > MAX) lines.removeFirst()
            file
        }
        _changes.value++
        android.util.Log.i("LodestarLog", "${kind.label}: ${e.text}")
        if (f != null) disk.execute {
            runCatching {
                // Trimmed now and then, not on every line.
                if (onDisk > MAX + 500) {
                    val keep = entries()
                    f.writeText(keep.joinToString("") { line(it) + "\n" })
                    onDisk = keep.size
                } else { f.appendText(line(e) + "\n"); onDisk++ }
            }
        }
    }

    /** Oldest first. */
    fun entries(): List<LogEntry> = synchronized(lines) { lines.toList() }

    fun clear() {
        val f = synchronized(lines) { lines.clear(); file }
        _changes.value++
        disk.execute { runCatching { f?.delete() }; onDisk = 0 }
    }

    private fun line(e: LogEntry) = "${stamp.format(Date(e.at))}\t${e.kind.name}\t${e.text}"

    internal fun parse(l: String): LogEntry? = runCatching {
        val (at, kind, text) = l.split('\t', limit = 3)
        LogEntry(stamp.parse(at)!!.time, LogKind.valueOf(kind), text)
    }.getOrNull()

    private val url = Regex("[a-zA-Z][a-zA-Z0-9+.-]*://[^\\s\"'<>]+")
    private val mac = Regex("(?i)(?<![0-9a-f])[0-9a-f]{2}(?:(?::|-|%3a)[0-9a-f]{2}){5}(?![0-9a-f])")
    private val secret = Regex("(?i)\\b(token|play_token|password|passwd|pass|pwd|username|user|login|mac|sn|serial|device_id2?|signature|sig|key|auth|authorization)([=:]\\s*)(?:bearer\\s+)?[^\\s&,;]+")
    /** Long codes with digits in them: tokens and device ids. */
    private val code = Regex("(?<![\\w.-])(?=[A-Za-z_-]*[0-9])[A-Za-z0-9_-]{24,}(?![\\w.-])")

    /** Takes out what must never leave the TV. Links keep only their server and file type. */
    fun clean(s: String): String = s
        .replace(url) { source(it.value) }
        .replace(mac, "(MAC hidden)")
        .replace(secret) { "${it.groupValues[1]}${it.groupValues[2]}(hidden)" }
        .replace(code, "(hidden)")
        .replace(Regex("[\\r\\n\\t]+"), " ")
        .take(600)

    /** A stream's server and file type, without its path: "z1.example.net (.mkv)". */
    fun source(link: String): String {
        val rest = link.substringAfter("://").substringBefore('?').substringBefore('#')
        val host = rest.substringBefore('/').substringAfterLast('@').ifBlank { "a server" }
        val ext = rest.substringAfter('/', "").substringAfterLast('/').substringAfterLast('.', "").lowercase()
        return host + if (ext in setOf("m3u8", "ts", "mkv", "mp4", "mpd", "avi", "mpg", "m4s", "aac", "mov", "php")) " (.$ext)" else ""
    }

    /** The whole log as text, for sharing. [now]: the connection at this moment. */
    fun export(now: NetHealth?, list: List<LogEntry> = entries()): String = buildString {
        val day = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        appendLine("Lodestar ${com.novabox.tv.BuildConfig.VERSION_NAME} playback log")
        appendLine("TV: ${NetHealth.device()}")
        appendLine("Made: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
        now?.let { appendLine("Now: $it") }
        appendLine(summary(list).ifBlank { "No stalls recorded" })
        appendLine("Stream links, MAC address and passwords are left out.")
        appendLine()
        list.forEach { appendLine("${day.format(Date(it.at))}  ${it.kind.label.padEnd(17)}  ${it.text}") }
    }

    /** "5 stalls in the last 24 hours. Likely causes: provider 3, Wi-Fi 2", or blank when nothing was played. */
    fun summary(list: List<LogEntry> = entries(), now: Long = System.currentTimeMillis()): String {
        val day = list.filter { it.at > now - 24 * 3600_000L }
        if (day.none { it.kind == LogKind.PLAY || it.kind == LogKind.STALL }) return ""
        val n = day.count { it.kind == LogKind.STALL }
        if (n == 0) return "No stalls in the last 24 hours"
        val causes = day.filter { it.kind == LogKind.CAUSE }
            .groupingBy { e -> StallCause.entries.firstOrNull { e.text.startsWith(it.label, ignoreCase = true) } ?: StallCause.UNKNOWN }.eachCount()
            .entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key.label} ${it.value}" }
        return "$n stall${if (n > 1) "s" else ""} in the last 24 hours" + if (causes.isNotEmpty()) ". Likely causes: $causes" else ""
    }

    /** Tests only: waits until everything added so far is on disk. */
    internal fun flush() { disk.submit {}.get() }
}
