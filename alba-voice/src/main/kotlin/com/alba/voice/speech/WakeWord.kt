package com.alba.voice.speech

/**
 * Her name, heard (Phase 16): the wake matcher. Whole-word
 * only — "albatross" and "الباب" (the door) must never wake
 * her — punctuation-tolerant, in both scripts he calls her
 * by. Deterministic and testable; the recognizer proposes,
 * this decides.
 */
object WakeWord {

    private val NAMES = setOf("alba", "ألبا", "البا")

    /** True when [heard] contains her name as a whole word. */
    fun matches(heard: String): Boolean {
        if (heard.isBlank()) return false
        val words = heard.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }
        return words.any { it in NAMES }
    }
}
