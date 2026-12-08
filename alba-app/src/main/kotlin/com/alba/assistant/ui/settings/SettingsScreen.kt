package com.alba.assistant.ui.settings

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alba.assistant.AppGraph
import com.alba.assistant.R
import com.alba.assistant.settings.AppLanguage
import com.alba.assistant.settings.LanguageStore

/**
 * Settings hub: the language switcher (EN / AR / FR, applied by
 * recreating the activity so strings and Arabic RTL follow at
 * once) and the doorway to the providers' own page — keys,
 * probes, models and the engine choice live there, not in one
 * endless scroll (Hassan's layout order, 2026-12-08).
 */
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(LanguageStore.current(context)) }
    var showProviders by remember { mutableStateOf(false) }
    val graph = remember { AppGraph.get(context) }
    val settingsViewModel: SettingsViewModel = viewModel { SettingsViewModel(graph) }

    if (showProviders) {
        BackHandler { showProviders = false }
        ProvidersScreen(
            settingsViewModel = settingsViewModel,
            onBack = { showProviders = false },
        )
        return
    }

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
            text = stringResource(R.string.settings_voice_language),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 28.dp, bottom = 8.dp),
        )
        val voiceStore = remember { com.alba.assistant.settings.VoiceStore(context) }
        var voiceTag by remember { mutableStateOf(voiceStore.recognitionTag()) }
        listOf(
            com.alba.assistant.settings.VoiceStore.TAG_DARIJA to stringResource(R.string.voice_lang_darija),
            com.alba.assistant.settings.VoiceStore.TAG_ENGLISH to stringResource(R.string.language_en),
            com.alba.assistant.settings.VoiceStore.TAG_FRENCH to stringResource(R.string.language_fr),
        ).forEach { (tag, label) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        voiceTag = tag
                        voiceStore.saveRecognitionTag(tag)
                    }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = voiceTag == tag, onClick = null)
                Text(text = label, modifier = Modifier.padding(start = 12.dp))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showProviders = true }
                .padding(top = 28.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_providers),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.settings_providers_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
            )
        }
    }
}
