package com.alba.assistant.ui.settings

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import com.alba.assistant.R
import com.alba.assistant.settings.AppLanguage
import com.alba.assistant.settings.LanguageStore

/**
 * Settings screen. Phase 0 carries the one setting that must be
 * real from day one: the language switcher (EN / AR / FR). The
 * choice persists through [LanguageStore] and applies by
 * recreating the activity, so every string and the Arabic RTL
 * layout follow immediately. Later phases add their sections
 * here — nothing decorative is added ahead of its function.
 */
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(LanguageStore.current(context)) }

    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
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
    }
}
