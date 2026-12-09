package com.alba.assistant.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alba.assistant.AppGraph
import com.alba.assistant.data.KeystoreVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The live truth about one provider, as Settings shows it. */
enum class ProbeState {
    UNKNOWN,
    TESTING,
    CONNECTED,
    FAILED,
}

/** Loading state of one provider's live model catalog. */
enum class ModelsState {
    NOT_LOADED,
    LOADING,
    LOADED,
    FAILED,
}

data class ProviderUiState(
    val engineId: String,
    val displayName: String,
    val hasKey: Boolean,
    val probe: ProbeState = ProbeState.UNKNOWN,
    /** The provider's own words when a test fails (HTTP status + its message). */
    val probeDetail: String? = null,
    /** The model this engine will call right now (choice or default). */
    val model: String = "",
    val modelsState: ModelsState = ModelsState.NOT_LOADED,
    val availableModels: List<String> = emptyList(),
    val modelsDetail: String? = null,
)

/**
 * Settings' provider section: keys enter ALBA here and only
 * here — typed into her own UI, sealed into the Keystore vault,
 * and verified by a real probe before anything calls them
 * connected. The engine choice writes straight to the router.
 */
class SettingsViewModel(
    private val graph: AppGraph,
) : ViewModel() {

    private val _providers = MutableStateFlow(snapshot(emptyList()))
    val providers: StateFlow<List<ProviderUiState>> = _providers.asStateFlow()

    private val _preferredEngineId = MutableStateFlow(graph.router.preferredEngineId())
    val preferredEngineId: StateFlow<String?> = _preferredEngineId.asStateFlow()

    fun saveKey(engineId: String, key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return
        graph.vault.put(vaultKeyFor(engineId), trimmed)
        _providers.value = snapshot(_providers.value)
    }

    fun removeKey(engineId: String) {
        graph.vault.remove(vaultKeyFor(engineId))
        _providers.value = snapshot(_providers.value)
    }

    /**
     * Tests one engine for real — a minimal live round trip —
     * and records the outcome WITH the provider's own error
     * text on failure, so a bad key, a wrong model and a dead
     * network are distinguishable instead of one red sentence.
     */
    fun testConnection(engineId: String) {
        val engine = graph.registry.registeredEngines()
            .filterIsInstance<com.alba.ai.ConversationalEngine>()
            .firstOrNull { it.id == engineId } ?: return
        updateProbe(engineId, ProbeState.TESTING, detail = null)
        viewModelScope.launch {
            try {
                engine.chat(listOf(com.alba.ai.ChatTurn(com.alba.ai.ChatRole.USER, "ping")))
                com.alba.assistant.diag.AlbaLog.info("Provider", "$engineId test: connected")
                updateProbe(engineId, ProbeState.CONNECTED, detail = null)
            } catch (e: Exception) {
                com.alba.assistant.diag.AlbaLog.error("Provider", "$engineId test failed", e)
                updateProbe(
                    engineId,
                    ProbeState.FAILED,
                    detail = e.message ?: "unknown error",
                )
            }
        }
    }

    /** Fetches the provider's live model catalog with the saved key. */
    fun loadModels(engineId: String) {
        val engine = conversational(engineId) ?: return
        updateModels(engineId, ModelsState.LOADING, emptyList(), null)
        viewModelScope.launch {
            try {
                val models = engine.listModels()
                updateModels(
                    engineId,
                    if (models.isEmpty()) ModelsState.FAILED else ModelsState.LOADED,
                    models,
                    detail = null,
                )
            } catch (e: Exception) {
                updateModels(engineId, ModelsState.FAILED, emptyList(), e.message)
            }
        }
    }

    /** Persists the user's model choice; engines read it on their next call. */
    fun chooseModel(engineId: String, model: String) {
        graph.modelStore.setModel(engineId, model)
        _providers.value = snapshot(_providers.value)
    }

    /** null = automatic (first engine that truly answers). */
    fun chooseEngine(engineId: String?) {
        if (engineId == null) {
            graph.router.clearPreference()
        } else {
            graph.router.switchTo(engineId)
        }
        _preferredEngineId.value = graph.router.preferredEngineId()
    }

    private fun snapshot(previous: List<ProviderUiState>): List<ProviderUiState> =
        graph.registry.registeredEngines().map { engine ->
            val previousState = previous.firstOrNull { it.engineId == engine.id }
            ProviderUiState(
                engineId = engine.id,
                displayName = engine.displayName,
                hasKey = graph.vault.has(vaultKeyFor(engine.id)),
                probe = previousState?.probe ?: ProbeState.UNKNOWN,
                probeDetail = previousState?.probeDetail,
                model = (engine as? com.alba.ai.ConversationalEngine)?.model ?: "",
                modelsState = previousState?.modelsState ?: ModelsState.NOT_LOADED,
                availableModels = previousState?.availableModels ?: emptyList(),
                modelsDetail = previousState?.modelsDetail,
            )
        }

    private fun updateProbe(engineId: String, probe: ProbeState, detail: String?) {
        _providers.value = _providers.value.map {
            if (it.engineId == engineId) it.copy(probe = probe, probeDetail = detail) else it
        }
    }

    private fun updateModels(
        engineId: String,
        state: ModelsState,
        models: List<String>,
        detail: String?,
    ) {
        _providers.value = _providers.value.map {
            if (it.engineId == engineId) {
                it.copy(modelsState = state, availableModels = models, modelsDetail = detail)
            } else {
                it
            }
        }
    }

    private fun conversational(engineId: String) =
        graph.registry.registeredEngines()
            .filterIsInstance<com.alba.ai.ConversationalEngine>()
            .firstOrNull { it.id == engineId }

    private fun vaultKeyFor(engineId: String): String = when (engineId) {
        "gemini" -> KeystoreVault.KEY_GEMINI
        "openai" -> KeystoreVault.KEY_OPENAI
        "groq" -> KeystoreVault.KEY_GROQ
        "nvidia" -> KeystoreVault.KEY_NVIDIA
        "anthropic" -> KeystoreVault.KEY_ANTHROPIC
        else -> if (engineId.startsWith("custom-")) {
            graph.customKey(engineId)
        } else {
            "provider_key_$engineId"
        }
    }

    /**
     * Adds a user-defined OpenAI-compatible provider: its
     * public shape lands in the store, its key in the vault,
     * and its engine in the registry — live at once, probed
     * like every built-in before anything calls it connected.
     */
    fun addCustomProvider(name: String, baseUrl: String, model: String, key: String): Boolean {
        val provider = graph.customProviderStore.add(name, baseUrl, model) ?: return false
        val trimmed = key.trim()
        if (trimmed.isNotEmpty()) {
            graph.vault.put(graph.customKey(provider.id), trimmed)
        }
        graph.registerCustomProvider(provider)
        _providers.value = snapshot(_providers.value)
        return true
    }
}
