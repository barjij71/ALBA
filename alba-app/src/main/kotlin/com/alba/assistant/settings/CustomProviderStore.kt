package com.alba.assistant.settings

import android.content.Context
import com.alba.ai.json.MiniJson

/** A user-added OpenAI-compatible provider (JARVIS program Phase 2). */
data class CustomProvider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
)

/**
 * The providers Hassan adds himself by name + endpoint —
 * AntiGem's method, adopted long ago: any OpenAI-compatible
 * address becomes a first-class engine once its key is in the
 * vault and it passes the same probe as the built-ins. The
 * store keeps only the public shape (name, URL, default
 * model); keys live in the vault under [AppGraph.customKey],
 * never here.
 */
class CustomProviderStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(): List<CustomProvider> {
        val raw = prefs.getString(KEY_PROVIDERS, null) ?: return emptyList()
        val parsed = try {
            MiniJson.parse(raw) as? List<*>
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return parsed.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            val id = map["id"] as? String ?: return@mapNotNull null
            val name = map["name"] as? String ?: return@mapNotNull null
            val baseUrl = map["baseUrl"] as? String ?: return@mapNotNull null
            val model = map["model"] as? String ?: ""
            CustomProvider(id, name, baseUrl, model)
        }
    }

    /** Adds a provider; returns it, or null when the input is unusable. */
    fun add(name: String, baseUrl: String, model: String): CustomProvider? {
        val cleanName = name.trim().takeIf { it.isNotEmpty() } ?: return null
        val cleanUrl = baseUrl.trim().trimEnd('/')
            .takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return null
        val provider = CustomProvider(
            id = "custom-" + slugify(cleanName),
            name = cleanName,
            baseUrl = cleanUrl,
            model = model.trim(),
        )
        val updated = all().filterNot { it.id == provider.id } + provider
        persist(updated)
        return provider
    }

    fun remove(id: String) {
        persist(all().filterNot { it.id == id })
    }

    private fun persist(providers: List<CustomProvider>) {
        val json = MiniJson.stringify(
            providers.map { provider ->
                mapOf(
                    "id" to provider.id,
                    "name" to provider.name,
                    "baseUrl" to provider.baseUrl,
                    "model" to provider.model,
                )
            },
        )
        prefs.edit().putString(KEY_PROVIDERS, json).apply()
    }

    companion object {
        private const val PREFS = "alba_custom_providers"
        private const val KEY_PROVIDERS = "providers"

        /** "My Local AI!" → "my-local-ai" — stable, id-safe. */
        fun slugify(name: String): String =
            name.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .ifEmpty { "provider" }
    }
}
