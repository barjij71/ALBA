package com.alba.assistant.ui.settings

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.alba.assistant.R
import com.alba.assistant.ui.common.surfaceBlock
import com.alba.assistant.ui.common.ProviderMedallion

/**
 * The providers' home (Phase 9 §4): an overview of provider
 * cards — name, connection state, model count, current
 * model — each opening its own dedicated page where the key,
 * the test and that provider's models live. Routing (which
 * engine answers, and what happens when it cannot) is a
 * separate page with its own responsibility. The catalogs
 * still load themselves as soon as a key exists.
 */
@Composable
fun ProvidersScreen(
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val providers by settingsViewModel.providers.collectAsState()
    val preferredEngineId by settingsViewModel.preferredEngineId.collectAsState()
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showRouting by remember { mutableStateOf(false) }

    val selected = providers.firstOrNull { it.engineId == selectedId }
    if (selected != null) {
        BackHandler { selectedId = null }
        ProviderDetailScreen(
            settingsViewModel = settingsViewModel,
            provider = selected,
            onBack = { selectedId = null },
        )
        return
    }
    if (showRouting) {
        BackHandler { showRouting = false }
        RoutingScreen(
            settingsViewModel = settingsViewModel,
            providers = providers,
            preferredEngineId = preferredEngineId,
            onBack = { showRouting = false },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.settings_back),
                )
            }
            Text(
                text = stringResource(R.string.settings_providers),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = stringResource(R.string.settings_providers_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = providers.size.toString() + " · " + stringResource(R.string.settings_providers),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )

        providers.forEach { provider ->
            LaunchedEffect(provider.engineId, provider.hasKey) {
                if (provider.hasKey && provider.modelsState == ModelsState.NOT_LOADED) {
                    settingsViewModel.loadModels(provider.engineId)
                }
            }
            Spacer(Modifier.height(16.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .surfaceBlock()
                    .clickable { selectedId = provider.engineId }
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProviderMedallion(
                        providerId = provider.engineId,
                        displayName = provider.displayName,
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 14.dp),
                    ) {
                        Text(
                            text = provider.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = providerStatusText(provider),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (provider.probe == ProbeState.FAILED) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                            },
                        )
                        Text(
                            text = stringResource(
                                R.string.settings_model_current,
                                provider.model,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        if (provider.modelsState == ModelsState.LOADED) {
                            Text(
                                text = stringResource(
                                    R.string.providers_models_count,
                                    provider.availableModels.size,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            )
                        }
                        if (preferredEngineId == provider.engineId) {
                            Text(
                                text = stringResource(R.string.providers_answering),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                    )
                }
            }
        }

        // Routing: its own page, its own responsibility.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .clickable { showRouting = true }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.routing_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.routing_hint_short),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
            )
        }

        CustomProviderCard(settingsViewModel)
    }
}

/** The status line every provider surface shares. */
@Composable
private fun providerStatusText(provider: ProviderUiState): String =
    when (provider.probe) {
        ProbeState.TESTING -> stringResource(R.string.settings_probe_testing)
        ProbeState.CONNECTED -> stringResource(R.string.settings_probe_connected)
        ProbeState.FAILED -> stringResource(R.string.settings_probe_failed)
        ProbeState.UNKNOWN -> if (provider.hasKey) {
            stringResource(R.string.settings_key_saved)
        } else {
            stringResource(R.string.settings_no_key)
        }
    }

/**
 * One provider's dedicated page: its key, its live test with
 * the provider's own error text, and ITS models — searchable,
 * never mixed with another provider's list.
 */
@Composable
private fun ProviderDetailScreen(
    settingsViewModel: SettingsViewModel,
    provider: ProviderUiState,
    onBack: () -> Unit,
) {
    var keyInput by remember(provider.engineId) { mutableStateOf("") }
    var modelQuery by remember(provider.engineId) { mutableStateOf("") }

    LaunchedEffect(provider.engineId, provider.hasKey) {
        if (provider.hasKey && provider.modelsState == ModelsState.NOT_LOADED) {
            settingsViewModel.loadModels(provider.engineId)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.settings_back),
                )
            }
            Text(
                text = provider.displayName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = providerStatusText(provider),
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
                value = keyInput,
                onValueChange = { keyInput = it },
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
                        settingsViewModel.saveKey(provider.engineId, keyInput)
                        keyInput = ""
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
                ModelsState.LOADED -> {
                    if (provider.availableModels.size > 8) {
                        OutlinedTextField(
                            value = modelQuery,
                            onValueChange = { modelQuery = it },
                            label = { Text(stringResource(R.string.providers_search_models)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        )
                    }
                    provider.availableModels
                        .filter {
                            modelQuery.isBlank() ||
                                it.contains(modelQuery, ignoreCase = true)
                        }
                        .forEach { modelName ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        settingsViewModel.chooseModel(provider.engineId, modelName)
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = provider.model == modelName, onClick = null)
                                Text(text = modelName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                }
                ModelsState.NOT_LOADED -> Unit
            }
        }
    }
}

/**
 * The AI Routing page: which engine answers — and the honest
 * fallback rule, which is the router's real behavior: a
 * chosen engine that fails its live probe yields to the
 * first engine that passes.
 */
@Composable
private fun RoutingScreen(
    settingsViewModel: SettingsViewModel,
    providers: List<ProviderUiState>,
    preferredEngineId: String?,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.settings_back),
                )
            }
            Text(
                text = stringResource(R.string.routing_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = stringResource(R.string.routing_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.padding(top = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_engine_choice),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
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
}

/**
 * The add-a-provider card: name, endpoint, default model and
 * key for any OpenAI-compatible service. On Add, the provider
 * registers live and appears in the list above with the same
 * key/test/model controls as the built-ins.
 */
@Composable
private fun CustomProviderCard(settingsViewModel: SettingsViewModel) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .surfaceBlock()
            .padding(16.dp),
    ) {
        Text(
            text = stringResource(R.string.providers_custom_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Text(
            text = stringResource(R.string.providers_custom_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.providers_custom_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(stringResource(R.string.providers_custom_url)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text(stringResource(R.string.providers_custom_model)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text(stringResource(R.string.settings_api_key)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Button(
            onClick = {
                if (settingsViewModel.addCustomProvider(name, url, model, key)) {
                    name = ""
                    url = ""
                    model = ""
                    key = ""
                }
            },
            modifier = Modifier.padding(top = 12.dp),
        ) {
            Text(stringResource(R.string.providers_custom_add))
        }
    }
}
