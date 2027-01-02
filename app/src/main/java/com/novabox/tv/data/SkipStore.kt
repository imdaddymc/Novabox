package com.novabox.tv.data

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Learned intros and credits, one small file per show in the app's own storage: up to about
 * 200 KB with the two latest episodes it compares the next one with. At most [MAX_SHOWS]
 * shows are kept (the least recently watched go first), so it never passes about 8 MB.
 */
object SkipStore {
    const val MAX_SHOWS = 40

    /** One background thread at low priority does the comparing, so playback never waits for it. */
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "skip-learn").apply { isDaemon = true }
    }

    /** Which show [r] is an episode of, or null for films and anything else. */
    fun showOf(r: PlayRequest.Vod): String? = when {
        r.direct && r.releaseName.isNotBlank() && DebridNext.isEpisode(r.releaseName) ->
            ReleaseNames.parse(r.releaseName).title.trim().lowercase().takeIf { it.isNotBlank() }?.let { "d:$it" }
        !r.direct && r.episode != null && r.item != null -> "p:${r.item.id}"
        else -> null
    }

    private fun dir() = File(AppGraph.appContext.filesDir, "skip").apply { mkdirs() }
    private fun file(show: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(show.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir(), "$hash.bin")
    }

    fun load(show: String): SkipPrints.Show? = runCatching {
        file(show).takeIf { it.isFile }?.let { f -> f.setLastModified(System.currentTimeMillis()); SkipPrints.decode(f.readBytes()) }
    }.getOrNull()

    /**
     * [load], once everything heard so far has been learned. An episode that follows straight on from
     * another must wait for it: read too early, the intro just learned was missed for a whole episode.
     */
    fun loadLearned(show: String): SkipPrints.Show? = worker.submit(java.util.concurrent.Callable { load(show) }).get()

    private fun taughtPrefs() = AppGraph.appContext.getSharedPreferences("creditsAt", android.content.Context.MODE_PRIVATE)
    /** Where the viewer went on to the next episode of this show before (see [CreditsGuess]). */
    fun taught(show: String): List<Long> = runCatching { taughtPrefs().getString(show, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() } }.getOrDefault(emptyList())
    fun teach(show: String, durationMs: Long, leftMs: Long) {
        val before = taught(show)
        val after = CreditsGuess.teach(durationMs, before, leftMs)
        if (after == before) return
        android.util.Log.i("NovaSkip", "$show: went on with ${leftMs / 1000} s left")
        taughtPrefs().edit().putString(show, after.joinToString(",")).apply()
    }

    /** Adds what was heard of one episode, in the background. */
    fun learnLater(show: String, heard: SkipPrints.Heard) {
        android.util.Log.i("NovaSkip", "$show ${heard.episode}: heard intro=${heard.intro != null} credits=${heard.outro != null}")
        if (heard.intro == null && heard.outro == null) return
        worker.execute {
            runCatching {
                val before = load(show) ?: SkipPrints.Show()
                val after = SkipPrints.learn(before, heard)
                fun part(known: IntArray?, found: Boolean, samples: Int) = when {
                    found -> "recognised"
                    known != null -> "known (${known.size * SkipPrints.FRAME_MS / 1000} s), not recognised in this one"
                    else -> "not known yet ($samples kept to compare)"
                }
                PlaybackLog.add(LogKind.SKIP, "Intro ${part(after.intro, heard.introFound, after.introSamples.size)}; credits ${part(after.outro, heard.outroFound, after.outroSamples.size)}")
                android.util.Log.i("NovaSkip", "$show ${heard.episode}: intro ${after.intro?.size ?: "-"} codes (${after.introSamples.size} kept), credits ${after.outro?.size ?: "-"} codes (${after.outroSamples.size} kept)")
                val f = file(show)
                val tmp = File(f.path + ".tmp")
                tmp.writeBytes(SkipPrints.encode(after))
                tmp.renameTo(f)
                prune()
            }
        }
    }

    private fun prune() {
        val files = dir().listFiles { f -> f.name.endsWith(".bin") }?.sortedByDescending { it.lastModified() } ?: return
        files.drop(MAX_SHOWS).forEach { it.delete() }
    }

    /** Space used, in bytes. */
    fun totalBytes(): Long = runCatching { dir().listFiles()?.sumOf { it.length() } ?: 0L }.getOrDefault(0L)

    fun clear() { runCatching { dir().listFiles()?.forEach { it.delete() }; taughtPrefs().edit().clear().apply() } }
}
