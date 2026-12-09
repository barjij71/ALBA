package com.alba.ai

/**
 * Receives the token usage each provider reports for a call
 * (JARVIS program Phase 2: usage & cost tracking). Engines
 * parse the usage block out of the very response they
 * already received — no extra calls — and report it here;
 * the app layer accumulates it per engine. The default
 * [NONE] keeps engines usable (and testable) with no sink.
 */
fun interface UsageSink {
    fun record(engineId: String, model: String, promptTokens: Int, completionTokens: Int)

    companion object {
        val NONE: UsageSink = UsageSink { _, _, _, _ -> }
    }
}

/** MiniJson numbers arrive as doubles; read an int field safely. */
internal fun jsonInt(map: Map<*, *>?, key: String): Int =
    ((map?.get(key) as? Number)?.toInt()) ?: 0
