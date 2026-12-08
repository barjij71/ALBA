package com.alba.assistant.ui.settings

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alba.assistant.AppGraph
import com.alba.assistant.R
import com.alba.assistant.settings.AppLanguage
import com.alba.assistant.settings.LanguageStore

/**
 * Settings screen: the language switcher (EN / AR / FR, applied
 * by recreating the activity so strings and Arabic RTL follow
 * at once) and the providers section — where API keys enter
 * ALBA through her vault, get probe-tested for real, and where
 * the answering engine is chosen. Nothing here is decorative:
 * every control writes to the store, the vault, or the router.
 */
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(LanguageStore.current(context)) }
    val graph = remember { AppGraph.get(context) }
    val settingsViewModel: SettingsViewModel = viewModel { SettingsViewModel(graph) }
    val providers by settingsViewModel.providers.collectAsState()
    val preferredEngineId by settingsViewModel.preferredEngineId.collectAsState()
    var keyInputs by remember { mutableStateOf(mapOf<String, String>()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = stringResource(R.string.settings_language),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
        )
        AppLanguage.entries.forEach { language ->
            val label = when (language) {
                AppLanguage.EN -> stringResource(R.string.language_en)
                AppLanguage.AR -> stringResource(R.string.language_ar)
                AppLanguage.FR -> stringResource(R.string.language_fr)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (language != selected) {
                            selected = language
                            LanguageStore.save(context, language)
                            (context as? Activity)?.recreate()
                        }
                    }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = language == selected, onClick = null)
                Text(text = label, modifier = Modifier.padding(start = 12.dp))
            }
        }

        Text(
            text = stringResource(R.string.settings_providers),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 28.dp, bottom = 4.dp),
        )
        Text(
            text = stringResource(R.string.settings_providers_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )

        providers.forEach { provider ->
            Spacer(Modifier.height(16.dp))
            Text(
                text = provider.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = when (provider.probe) {
                    ProbeState.TESTING -> stringResource(R.string.settings_probe_testing)
                    ProbeState.CONNECTED -> stringResource(R.string.settings_probe_connected)
                    ProbeState.FAILED -> stringResource(R.string.settings_probe_failed)
                    ProbeState.UNKNOWN -> if (provider.hasKey) {
                        stringResource(R.string.settings_key_saved)
                    } else {
                        stringResource(R.string.settings_no_key)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (provider.probe == ProbeState.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                },
            )
            if (provider.probe == ProbeState.FAILED && !provider.probeDetail.isNullOrBlank()) {
                Text(
                    text = provider.probeDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                )
            }
            OutlinedTextField(
                value = keyInputs[provider.engineId] ?: "",
                onValueChange = { keyInputs = keyInputs + (provider.engineId to it) },
                label = { Text(stringResource(R.string.settings_api_key)) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        settingsViewModel.saveKey(
                            provider.engineId,
                            keyInputs[provider.engineId] ?: "",
                        )
                        keyInputs = keyInputs + (provider.engineId to "")
                    },
                ) {
                    Text(stringResource(R.string.settings_save_key))
                }
                TextButton(onClick = { settingsViewModel.testConnection(provider.engineId) }) {
                    Text(stringResource(R.string.settings_test))
                }
                if (provider.hasKey) {
                    TextButton(onClick = { settingsViewModel.removeKey(provider.engineId) }) {
                        Text(stringResource(R.string.settings_remove_key))
                    }
                }
            }
            Text(
                text = stringResource(R.string.settings_model_current, provider.model),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 10.dp),
            )
            TextButton(onClick = { settingsViewModel.loadModels(provider.engineId) }) {
                Text(stringResource(R.string.settings_choose_model))
            }
            when (provider.modelsState) {
                ModelsState.LOADING -> Text(
                    text = stringResource(R.string.settings_models_loading),
                    style = MaterialTheme.typography.bodySmall,
                )
                ModelsState.FAILED -> Text(
                    text = provider.modelsDetail ?: stringResource(R.string.settings_models_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                ModelsState.LOADED -> provider.availableModels.forEach { modelName ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { settingsViewModel.chooseModel(provider.engineId, modelName) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = provider.model == modelName, onClick = null)
                        Text(text = modelName, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                ModelsState.NOT_LOADED -> Unit
            }
        }

        Text(
            text = stringResource(R.string.settings_engine_choice),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 28.dp, bottom = 8.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { settingsViewModel.chooseEngine(null) }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = preferredEngineId == null, onClick = null)
            Text(
                text = stringResource(R.string.settings_engine_auto),
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        providers.forEach { provider ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { settingsViewModel.chooseEngine(provider.engineId) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = preferredEngineId == provider.engineId, onClick = null)
                Text(
                    text = provider.displayName,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
    }
}
