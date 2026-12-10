package com.alba.assistant.settings

import android.content.Context
import com.alba.ai.json.MiniJson
import com.alba.core.task.AlbaTask
import com.alba.core.task.TaskRisk
import com.alba.core.task.TaskState

/**
 * The parked-task memory (Phase 14): a sensitive task waiting
 * at his approval card is written here the moment it parks, so
 * if the process dies — reboot, system kill, app update — the
 * next launch restores it and the card returns for his
 * decision. The entry is removed the moment the task reaches
 * a terminal state. Nothing here ever executes by itself:
 * restoring re-presents, approval still decides.
 */
class ParkedTaskStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun save(task: AlbaTask) {
        val updated = (listOf(task) + load().filterNot { it.id == task.id })
            .take(MAX_ENTRIES)
        persist(updated)
    }

    @Synchronized
    fun remove(taskId: String) {
        val current = load()
        if (current.none { it.id == taskId }) return
        persist(current.filterNot { it.id == taskId })
    }

    fun load(): List<AlbaTask> {
        val raw = prefs.getString(KEY_PARKED, null) ?: return emptyList()
        val parsed = try {
            MiniJson.parse(raw) as? List<*>
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return parsed.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            val payload = (map["payload"] as? Map<*, *>)
                ?.entries
                ?.mapNotNull { (key, value) ->
                    val k = key as? String ?: return@mapNotNull null
                    val v = value as? String ?: return@mapNotNull null
                    k to v
                }
                ?.toMap()
                ?: emptyMap()
            AlbaTask(
                id = map["id"] as? String ?: return@mapNotNull null,
                sessionId = map["session"] as? String ?: "",
                title = map["title"] as? String ?: "",
                risk = runCatching {
                    TaskRisk.valueOf(map["risk"] as? String ?: "")
                }.getOrDefault(TaskRisk.SENSITIVE),
                state = TaskState.WAITING_APPROVAL,
                attempt = ((map["attempt"] as? Number)?.toInt()) ?: 1,
                attemptId = map["attemptId"] as? String ?: "",
                requiredEvidence = ((map["evidence"] as? List<*>)
                    ?.filterIsInstance<String>()
                    ?.toSet())
                    ?: emptySet(),
                payload = payload,
                createdAtEpochMs = ((map["created"] as? Number)?.toLong()) ?: 0L,
                updatedAtEpochMs = ((map["updated"] as? Number)?.toLong()) ?: 0L,
            )
        }
    }

    private fun persist(tasks: List<AlbaTask>) {
        val json = MiniJson.stringify(
            tasks.map { task ->
                mapOf(
                    "id" to task.id,
                    "session" to task.sessionId,
                    "title" to task.title,
                    "risk" to task.risk.name,
                    "attempt" to task.attempt,
                    "attemptId" to task.attemptId,
                    "evidence" to task.requiredEvidence.toList(),
                    "payload" to task.payload,
                    "created" to task.createdAtEpochMs,
                    "updated" to task.updatedAtEpochMs,
                )
            },
        )
        prefs.edit().putString(KEY_PARKED, json).apply()
    }

    private companion object {
        const val PREFS = "alba_parked_tasks"
        const val KEY_PARKED = "parked"
        const val MAX_ENTRIES = 20
    }
}
