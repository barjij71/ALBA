package com.alba.assistant.notify

import android.content.Context

/**
 * Which apps' notifications ALBA tracks (Hassan's request
 * 2026-12-11): every app she has seen is listed, and he can
 * mute any of them — a muted app's notifications are neither
 * captured, triaged, nor counted, while the app stays listed
 * so he can unmute it. Default: everything tracked.
 */
class NotificationAppFilter(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Packages Hassan muted. */
    fun muted(): Set<String> =
        prefs.getStringSet(KEY_MUTED, emptySet())?.toSet() ?: emptySet()

    fun isMuted(packageName: String): Boolean = packageName in muted()

    fun setMuted(packageName: String, muted: Boolean) {
        val next = muted().toMutableSet()
        if (muted) next += packageName else next -= packageName
        prefs.edit().putStringSet(KEY_MUTED, next).apply()
    }

    /** Apps she has seen post a notification: package → label. */
    fun seenApps(): Map<String, String> {
        val raw = prefs.getString(KEY_SEEN, null) ?: return emptyMap()
        return raw.split("\n").mapNotNull { line ->
            val at = line.indexOf('\t')
            if (at <= 0) null else line.take(at) to line.drop(at + 1)
        }.toMap()
    }

    /** Records an app as seen (even when muted, so it stays listed). */
    fun recordSeen(packageName: String, label: String) {
        val seen = seenApps()
        if (seen[packageName] == label) return
        val next = seen + (packageName to label.replace("\n", " ").replace("\t", " "))
        prefs.edit()
            .putString(KEY_SEEN, next.entries.joinToString("\n") { "${it.key}\t${it.value}" })
            .apply()
    }

    private companion object {
        const val PREFS = "alba_notification_apps"
        const val KEY_MUTED = "muted_packages"
        const val KEY_SEEN = "seen_apps"
    }
}
