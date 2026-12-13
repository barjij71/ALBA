package com.alba.assistant.termux

import java.net.InetSocketAddress
import java.net.Socket

/**
 * The Termux bridge (Hassan 2026-12-13): Alba's tools run
 * through Termux on his phone, and Muse develops/manages
 * her through Termux SSH (like OpenCode), not AntiGem.
 * This probe tells the truth about the bridge: is Termux's
 * sshd listening on the phone itself (127.0.0.1:8022)?
 */
object TermuxBridge {

    const val SSH_PORT = 8022

    /** SSH banner when the bridge is up, null when it is not. */
    fun probe(timeoutMs: Int = 600): String? = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", SSH_PORT), timeoutMs)
            socket.soTimeout = timeoutMs
            val buffer = ByteArray(64)
            val read = socket.getInputStream().read(buffer)
            if (read > 0) {
                String(buffer, 0, read).trim().takeIf { it.startsWith("SSH") }
            } else {
                null
            }
        }
    } catch (e: Exception) {
        null
    }

    fun statusLine(): String =
        probe()?.let { "up ($it)" } ?: "down (sshd not listening)"
}
