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

data class ProviderUiState(
    val engineId: String,
    val displayName: String,
    val hasKey: Boolean,
    val probe: ProbeState = ProbeState.UNKNOWN,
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

    /** Probes one engine for real and records the outcome. */
    fun testConnection(engineId: String) {
        val engine = graph.registry.registeredEngines().firstOrNull { it.id == engineId } ?: return
        updateProbe(engineId, ProbeState.TESTING)
        viewModelScope.launch {
            val ok = try {
                engine.probe()
            } catch (e: Exception) {
                false
            }
            updateProbe(engineId, if (ok) ProbeState.CONNECTED else ProbeState.FAILED)
        }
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
            )
        }

    private fun updateProbe(engineId: String, probe: ProbeState) {
        _providers.value = _providers.value.map {
            if (it.engineId == engineId) it.copy(probe = probe) else it
        }
    }

    private fun vaultKeyFor(engineId: String): String = when (engineId) {
        "gemini" -> KeystoreVault.KEY_GEMINI
        "openai" -> KeystoreVault.KEY_OPENAI
        else -> "provider_key_$engineId"
    }
}
