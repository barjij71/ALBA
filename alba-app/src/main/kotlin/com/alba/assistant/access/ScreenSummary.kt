package com.alba.assistant.access

/**
 * Phase 13: what a screen is, reduced to what she can say
 * and act on. Pure logic over extracted elements — the
 * Android node walking lives in the service, so matching
 * and summarizing are unit-testable without a device.
 */
object ScreenSummary {

    /** One visible thing on a screen. */
    data class Element(
        val text: String,
        val clickable: Boolean,
        val centerX: Int,
        val centerY: Int,
    )

    /** A screen she has seen: which app, when, what was on it. */
    data class Snapshot(
        val packageName: String,
        val appLabel: String,
        val timestampMs: Long,
        val elements: List<Element>,
    )

    /**
     * The readable lines of a screen: visible texts in order,
     * duplicates collapsed, capped so a dense screen stays a
     * summary and not a dump.
     */
    fun readableLines(elements: List<Element>, cap: Int = 25): List<String> =
        elements
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(cap)

    /** What he could ask her to tap, by name. */
    fun tappableLabels(elements: List<Element>, cap: Int = 15): List<String> =
        elements
            .filter { it.clickable }
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(cap)

    /**
     * Finds the element a tap request means: exact label
     * first, then containment, clickable preferred at every
     * step. Null when nothing on the screen answers to the
     * name — she says so instead of tapping blind.
     */
    fun findTapTarget(elements: List<Element>, query: String): Element? {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return null
        val named = elements.filter { it.text.trim().isNotEmpty() }
        fun pick(candidates: List<Element>): Element? =
            candidates.firstOrNull { it.clickable } ?: candidates.firstOrNull()
        pick(named.filter { it.text.trim().lowercase() == needle })?.let { return it }
        pick(named.filter { it.text.trim().lowercase().contains(needle) })?.let { return it }
        pick(named.filter { needle.contains(it.text.trim().lowercase()) })?.let { return it }
        return null
    }
}
