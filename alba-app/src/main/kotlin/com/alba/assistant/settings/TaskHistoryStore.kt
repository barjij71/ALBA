package com.alba.assistant.settings

import android.content.Context
import com.alba.ai.json.MiniJson
import com.alba.core.task.AlbaTask

/** One finished task, kept across restarts. */
data class StoredTask(
    val id: String,
    val title: String,
    val state: String,
    val resultText: String?,
    val atEpochMs: Long,
)

/**
 * The durable task history (JARVIS program Phase 3): every
 * task that reaches a terminal state is recorded here, so
 * the history survives the app closing — the TaskEngine's
 * own live list covers the current session, this store is
 * its memory. Capped at the most recent [MAX_ENTRIES].
 */
class TaskHistoryStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun record(task: AlbaTask) {
        val entry = StoredTask(
            id = task.id,
            title = task.title,
            state = task.state.name,
            resultText = task.resultText ?: task.detail,
            atEpochMs = task.updatedAtEpochMs,
        )
        val updated = (listOf(entry) + all().filterNot { it.id == task.id })
            .take(MAX_ENTRIES)
        persist(updated)
    }

    fun all(): List<StoredTask> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        val parsed = try {
            MiniJson.parse(raw) as? List<*>
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return parsed.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            StoredTask(
                id = map["id"] as? String ?: return@mapNotNull null,
                title = map["title"] as? String ?: "",
                state = map["state"] as? String ?: "",
                resultText = map["result"] as? String,
                atEpochMs = ((map["at"] as? Number)?.toLong()) ?: 0L,
            )
        }
    }

    private fun persist(entries: List<StoredTask>) {
        val json = MiniJson.stringify(
            entries.map { entry ->
                mapOf(
                    "id" to entry.id,
                    "title" to entry.title,
                    "state" to entry.state,
                    "result" to (entry.resultText ?: ""),
                    "at" to entry.atEpochMs,
                )
            },
        )
        prefs.edit().putString(KEY_HISTORY, json).apply()
    }

    private companion object {
        const val PREFS = "alba_task_history"
        const val KEY_HISTORY = "history"
        const val MAX_ENTRIES = 100
    }
}
