package com.alba.assistant.settings

import android.content.Context
import com.alba.ai.json.MiniJson

/** Accumulated API usage for one engine. */
data class EngineUsage(
    val calls: Int,
    val promptTokens: Int,
    val completionTokens: Int,
)

/**
 * Per-engine token accounting (JARVIS program Phase 2):
 * every engine reports the usage its provider returned, and
 * the totals persist here — calls, prompt tokens, completion
 * tokens. Counts only; no prompts, no replies, no keys ever
 * touch this store.
 */
class UsageStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun record(engineId: String, promptTokens: Int, completionTokens: Int) {
        val current = all().toMutableMap()
        val previous = current[engineId] ?: EngineUsage(0, 0, 0)
        current[engineId] = EngineUsage(
            calls = previous.calls + 1,
            promptTokens = previous.promptTokens + promptTokens,
            completionTokens = previous.completionTokens + completionTokens,
        )
        persist(current)
    }

    fun all(): Map<String, EngineUsage> {
        val raw = prefs.getString(KEY_USAGE, null) ?: return emptyMap()
        val parsed = try {
            MiniJson.parse(raw) as? Map<*, *>
        } catch (e: Exception) {
            null
        } ?: return emptyMap()
        return parsed.entries.mapNotNull { (id, value) ->
            val map = value as? Map<*, *> ?: return@mapNotNull null
            (id as? String)?.to(
                EngineUsage(
                    calls = intOf(map, "calls"),
                    promptTokens = intOf(map, "in"),
                    completionTokens = intOf(map, "out"),
                ),
            )
        }.toMap()
    }

    fun clear() {
        prefs.edit().remove(KEY_USAGE).apply()
    }

    private fun persist(usage: Map<String, EngineUsage>) {
        val json = MiniJson.stringify(
            usage.mapValues { (_, value) ->
                mapOf(
                    "calls" to value.calls,
                    "in" to value.promptTokens,
                    "out" to value.completionTokens,
                )
            },
        )
        prefs.edit().putString(KEY_USAGE, json).apply()
    }

    private fun intOf(map: Map<*, *>, key: String): Int =
        ((map[key] as? Number)?.toInt()) ?: 0

    private companion object {
        const val PREFS = "alba_usage"
        const val KEY_USAGE = "usage"
    }
}
