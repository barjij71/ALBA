package com.alba.assistant.settings

import android.content.Context

/**
 * The user's per-engine model choices, kept apart from the
 * encrypted vault (a model name is not a secret). Engines read
 * their override through this store at call time, so a choice
 * applies immediately — no restart, no rebuild.
 */
class ModelStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun modelFor(engineId: String): String? =
        prefs.getString(key(engineId), null)?.takeIf { it.isNotBlank() }

    fun setModel(engineId: String, model: String?) {
        prefs.edit().apply {
            if (model.isNullOrBlank()) remove(key(engineId)) else putString(key(engineId), model)
        }.apply()
    }

    private fun key(engineId: String) = "model_$engineId"

    private companion object {
        const val PREFS_NAME = "alba_models"
    }
}
