package com.novabox.tv.data

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Shows the playback log to a phone or computer on the same network, only while the Playback log
 * screen is open. Read-only: whatever is asked for, the answer is the log, as a page or as a text file.
 */
class LogServer(private val text: () -> String) {
    private var socket: ServerSocket? = null
    private var stopped = false

    /** Starts on [address] (the TV's own, on the home network) and returns the port, or null if it can't. */
    fun start(address: String, preferred: Int = 8765): Int? {
        val at = runCatching { InetAddress.getByName(address) }.getOrNull() ?: return null
        val s = runCatching { ServerSocket(preferred, 4, at) }.recoverCatching { ServerSocket(0, 4, at) }.getOrNull() ?: return null
        // The screen can close while this was still getting ready: then there is nothing to serve any more.
        val late = synchronized(this) { if (!stopped) socket = s; stopped }
        if (late) { runCatching { s.close() }; return null }
        thread(isDaemon = true, name = "log-server") {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: Exception) { break }
                if (s.isClosed) { runCatching { c.close() }; break }
                runCatching { c.use(::answer) }
            }
        }
        return s.localPort
    }

    /** For good: a screen opened again makes a new one. */
    fun stop() { synchronized(this) { stopped = true; runCatching { socket?.close() }; socket = null } }

    private fun answer(c: Socket) {
        c.soTimeout = 3000
        // Only the first line matters, and only so much of it.
        val first = StringBuilder()
        val input = c.getInputStream()
        while (first.length < 2000) { val b = input.read(); if (b < 0 || b == '\n'.code) break; first.append(b.toChar()) }
        val (method, path) = first.trim().split(' ').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "/") }
        // The rest of the request is read before answering: closing with it unread would cut the answer off.
        runCatching { var line = 1; var n = 0; while (n++ < 32_000) { val b = input.read(); if (b < 0) break; if (b == '\n'.code) { if (line == 0) break; line = 0 } else if (b != '\r'.code) line++ } }
        if (method != "GET") return send(c, "405 Method Not Allowed", "text/plain", "", "")
        if (path == "/lodestar-log.txt") return send(c, "200 OK", "text/plain", text(), "Content-Disposition: attachment; filename=\"lodestar-log.txt\"\r\n")
        if (path != "/") return send(c, "404 Not Found", "text/plain", "", "")
        send(c, "200 OK", "text/html", page(text()), "")
    }

    private fun send(c: Socket, status: String, type: String, body: String, extra: String) {
        val b = body.toByteArray()
        c.getOutputStream().apply {
            write("HTTP/1.1 $status\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n${extra}Connection: close\r\n\r\n".toByteArray())
            write(b); flush()
        }
    }

    private fun page(t: String) = """<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Lodestar playback log</title>
<style>body{margin:0;padding:20px;background:#070A1E;color:#EDEFFF;font:15px system-ui,sans-serif}a{display:inline-block;background:#6B7CFF;color:#fff;padding:12px 20px;border-radius:24px;text-decoration:none;font-weight:600}pre{white-space:pre-wrap;word-break:break-word;font:13px/1.55 ui-monospace,monospace}</style></head>
<body><h1>Lodestar playback log</h1><a href="/lodestar-log.txt" download>Save as a file</a><pre>${t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")}</pre></body></html>"""
}
