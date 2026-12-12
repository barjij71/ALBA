package com.alba.assistant.ui.settings

import com.alba.assistant.ui.common.surfaceBlock
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Autorenew
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alba.assistant.AppGraph
import com.alba.assistant.R
import com.alba.assistant.settings.AppLanguage
import com.alba.assistant.settings.LanguageStore
import kotlinx.coroutines.launch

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
    var showDiag by remember { mutableStateOf(false) }
    var showMemory by remember { mutableStateOf(false) }
    var showTasks by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf<String?>(null) }
    var settingsQuery by remember { mutableStateOf("") }
    var usageTick by remember { mutableStateOf(0) }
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

    if (showDiag) {
        BackHandler { showDiag = false }
        DiagnosticsScreen(onBack = { showDiag = false })
        return
    }

    if (showMemory) {
        BackHandler { showMemory = false }
        MemoryScreen(onBack = { showMemory = false })
        return
    }

    if (showTasks) {
        BackHandler { showTasks = false }
        TaskHistoryScreen(onBack = { showTasks = false })
        return
    }

    if (category != null) {
        BackHandler { category = null }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        if (category == null) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { category = null }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.settings_title),
                    )
                }
                Text(
                    text = stringResource(
                        when (category) {
                            "general" -> R.string.cat_general
                            "ai" -> R.string.cat_ai
                            "memory" -> R.string.cat_memory
                            "voice" -> R.string.cat_voice
                            "agent" -> R.string.cat_agent
                            "automation" -> R.string.cat_automation
                            "integrations" -> R.string.cat_integrations
                            "security" -> R.string.cat_security
                            "backup" -> R.string.cat_backup
                            "diagnostics" -> R.string.cat_diagnostics
                            else -> R.string.cat_about
                        },
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (category != null) {
            BackHandler { category = null }
        }
        when (category) {
            null -> {
                // Phase 10: settings search — a real filter
                // over the eleven categories by their own
                // localized titles and hints.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .surfaceBlock(radius = 28.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp),
                    )
                    androidx.compose.foundation.text.BasicTextField(
                        value = settingsQuery,
                        onValueChange = { settingsQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(
                            MaterialTheme.colorScheme.primary,
                        ),
                        decorationBox = { inner ->
                            Box {
                                if (settingsQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.settings_search_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                            .copy(alpha = 0.5f),
                                    )
                                }
                                inner()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp),
                    )
                }
                val allCategories = listOf(
                    Triple("general", R.string.cat_general, R.string.cat_general_hint),
                    Triple("ai", R.string.cat_ai, R.string.cat_ai_hint),
                    Triple("memory", R.string.cat_memory, R.string.settings_memory_hint),
                    Triple("voice", R.string.cat_voice, R.string.cat_voice_hint),
                    Triple("agent", R.string.cat_agent, R.string.cat_agent_hint),
                    Triple("automation", R.string.cat_automation, R.string.cat_automation_hint),
                    Triple("integrations", R.string.cat_integrations, R.string.cat_integrations_hint),
                    Triple("security", R.string.cat_security, R.string.cat_security_hint),
                    Triple("backup", R.string.cat_backup, R.string.cat_backup_hint),
                    Triple("diagnostics", R.string.cat_diagnostics, R.string.cat_diagnostics_hint),
                    Triple("about", R.string.cat_about, R.string.cat_about_hint),
                )
                val query = settingsQuery.trim()
                val visibleCategories = if (query.isEmpty()) {
                    allCategories
                } else {
                    allCategories.filter { (_, titleRes, hintRes) ->
                        stringResource(titleRes).contains(query, ignoreCase = true) ||
                            stringResource(hintRes).contains(query, ignoreCase = true)
                    }
                }
                visibleCategories.chunked(2).forEach { categoryRow ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                    ) {
                        categoryRow.forEach { (id, titleRes, hintRes) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = 12.dp)
                                    .surfaceBlock(radius = 18.dp)
                                    .clickable { category = id }
                                    .padding(14.dp),
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(9.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CategoryMedallion(id)
                                    androidx.compose.foundation.layout.Spacer(
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                                    )
                                }
                                Text(
                                    text = stringResource(titleRes),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = stringResource(hintRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                                )
                            }
                        }
                        if (categoryRow.size == 1) {
                            androidx.compose.foundation.layout.Spacer(
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            "general" -> {
        // Language: a segmented pill inside a matte card.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_language),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp),
            ) {
                AppLanguage.entries.forEach { language ->
                    val label = when (language) {
                        AppLanguage.EN -> stringResource(R.string.language_en)
                        AppLanguage.AR -> stringResource(R.string.language_ar)
                        AppLanguage.FR -> stringResource(R.string.language_fr)
                    }
                    val isSelected = language == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                } else {
                                    androidx.compose.ui.graphics.Color.Transparent
                                },
                            )
                            .clickable {
                                if (language != selected) {
                                    selected = language
                                    LanguageStore.save(context, language)
                                    (context as? Activity)?.recreate()
                                }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface.copy(
                                alpha = if (isSelected) 1f else 0.65f,
                            ),
                        )
                    }
                }
            }
        }
        // Reply style: same segmented pill — how full her
        // answers are, his standing choice (Phase 1 polish).
        val styleStore = remember { com.alba.assistant.settings.StyleStore(context) }
        var replyStyle by remember { mutableStateOf(styleStore.style()) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_reply_style),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp),
            ) {
                com.alba.assistant.settings.ReplyStyle.entries.forEach { style ->
                    val label = when (style) {
                        com.alba.assistant.settings.ReplyStyle.CONCISE ->
                            stringResource(R.string.settings_style_concise)
                        com.alba.assistant.settings.ReplyStyle.BALANCED ->
                            stringResource(R.string.settings_style_balanced)
                        com.alba.assistant.settings.ReplyStyle.DETAILED ->
                            stringResource(R.string.settings_style_detailed)
                    }
                    val isSelected = style == replyStyle
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                } else {
                                    androidx.compose.ui.graphics.Color.Transparent
                                },
                            )
                            .clickable {
                                if (style != replyStyle) {
                                    replyStyle = style
                                    styleStore.setStyle(style)
                                }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface.copy(
                                alpha = if (isSelected) 1f else 0.65f,
                            ),
                        )
                    }
                }
            }
        }
            }
            "ai" -> {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .clickable { showProviders = true }
                .padding(16.dp),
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
        // Usage: per-engine API accounting, from the
        // providers' own usage blocks (Phase 2).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_usage_title),
                style = MaterialTheme.typography.titleMedium,
            )
            val usage = remember(usageTick) { graph.usageStore.all() }
            if (usage.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_usage_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                val engineNames = remember {
                    graph.registry.registeredEngines().associate { it.id to it.displayName }
                }
                usage.entries.sortedBy { it.key }.forEach { (engineId, totals) ->
                    Text(
                        text = stringResource(
                            R.string.settings_usage_format,
                            engineNames[engineId] ?: engineId,
                            totals.calls,
                            totals.promptTokens,
                            totals.completionTokens,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                OutlinedButton(
                    onClick = {
                        graph.usageStore.clear()
                        usageTick++
                    },
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    Text(stringResource(R.string.settings_usage_reset))
                }
            }
        }
            }
            "memory" -> {
        // Memory: what she remembers about him — his to
        // review, correct and delete (Phase 2).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .clickable { showMemory = true }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_memory_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.settings_memory_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
            )
        }
        // Standing instructions (Phase 17): prompts written
        // for her, carried into every conversation — his to
        // add to, delete from, or clear.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.instructions_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Text(
                text = stringResource(R.string.instructions_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(bottom = 8.dp),
            )
            val instructionsStore = remember {
                com.alba.assistant.settings.InstructionsStore(context)
            }
            var instructions by remember {
                mutableStateOf(instructionsStore.all())
            }
            instructions.forEach { instruction ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    Text(
                        text = instruction,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            instructionsStore.remove(instruction)
                            instructions = instructionsStore.all()
                        },
                    ) {
                        Text("✕")
                    }
                }
            }
            var draft by remember { mutableStateOf("") }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text(stringResource(R.string.instructions_add_hint)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
            Button(
                onClick = {
                    if (instructionsStore.add(draft)) {
                        instructions = instructionsStore.all()
                        draft = ""
                    }
                },
                modifier = Modifier.padding(top = 10.dp),
            ) {
                Text(stringResource(R.string.instructions_add))
            }
        }
            }
            "voice" -> {
        // Voice language: its own matte card, radios kept for
        // the longer Darija label.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_voice_language),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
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
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = voiceTag == tag, onClick = null)
                    Text(text = label, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
        // Her voice tools (Hassan 2026-12-12): choose which
        // voice speaks first, and hear it before deciding.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_voice_engine),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            val engineStore = remember { com.alba.assistant.settings.VoiceStore(context) }
            var voiceEngine by remember { mutableStateOf(engineStore.voiceEngine()) }
            listOf(
                com.alba.assistant.settings.VoiceStore.ENGINE_AUTO to stringResource(R.string.voice_engine_auto),
                com.alba.assistant.settings.VoiceStore.ENGINE_EDGE to stringResource(R.string.voice_engine_edge),
                com.alba.assistant.settings.VoiceStore.ENGINE_LOCAL to stringResource(R.string.voice_engine_local),
                com.alba.assistant.settings.VoiceStore.ENGINE_DEVICE to stringResource(R.string.voice_engine_device),
            ).forEach { (engine, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            voiceEngine = engine
                            engineStore.saveVoiceEngine(engine)
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = voiceEngine == engine, onClick = null)
                    Text(text = label, modifier = Modifier.padding(start = 12.dp))
                }
            }
            var voiceSid by remember { mutableStateOf(engineStore.voiceSid()) }
            listOf("Sarah", "Lily", "Jessica", "Olivia", "Emily")
                .forEachIndexed { sid, name ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                voiceSid = sid
                                engineStore.saveVoiceSid(sid)
                                engineStore.saveVoiceEngine(
                                    com.alba.assistant.settings.VoiceStore.ENGINE_LOCAL,
                                )
                                voiceEngine =
                                    com.alba.assistant.settings.VoiceStore.ENGINE_LOCAL
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = voiceSid == sid, onClick = null)
                        Text(text = name, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            var voiceStatus by remember {
                mutableStateOf(
                    com.alba.voice.speech.LocalTextToSpeech(context).status(),
                )
            }
            LaunchedEffect(Unit) {
                while (true) {
                    voiceStatus =
                        com.alba.voice.speech.LocalTextToSpeech(context).status()
                    kotlinx.coroutines.delay(2000)
                }
            }
            Text(
                text = voiceStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(top = 8.dp),
            )
            val downloadScope = androidx.compose.runtime.rememberCoroutineScope()
            OutlinedButton(
                onClick = {
                    downloadScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        com.alba.voice.speech.LocalTextToSpeech(context).prepare()
                    }
                },
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(text = "Download voice")
            }
            val sample = when {
                engineStore.recognitionTag().startsWith("ar") -> "مرحبا حسن، أنا ألبا. هذا صوتي."
                engineStore.recognitionTag().startsWith("fr") -> "Bonjour Hassan, je suis Alba. Voici ma voix."
                else -> "Hello Hassan, I am Alba. This is my voice."
            }
            val testScope = androidx.compose.runtime.rememberCoroutineScope()
            OutlinedButton(
                onClick = {
                    testScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        graph.speakChatReply(sample)
                        voiceStatus =
                            com.alba.voice.speech.LocalTextToSpeech(context).status()
                    }
                },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text(stringResource(R.string.voice_engine_test)) }
        }
        // Speaking speed (Phase 4): one rate for every voice —
        // cloud PCM playback and the device engine alike.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_voice_speed),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            val speedStore = remember { com.alba.assistant.settings.VoiceStore(context) }
            var speechRate by remember { mutableStateOf(speedStore.speechRate()) }
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf(0.75f to "0.75×", 1.0f to "1×", 1.25f to "1.25×", 1.5f to "1.5×")
                    .forEach { (rate, label) ->
                        if (speechRate == rate) {
                            Button(
                                onClick = { },
                                modifier = Modifier.weight(1f).padding(end = 6.dp),
                            ) { Text(label) }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    speechRate = rate
                                    speedStore.saveSpeechRate(rate)
                                },
                                modifier = Modifier.weight(1f).padding(end = 6.dp),
                            ) { Text(label) }
                        }
                    }
            }
        }
        // Read replies aloud: her voice inside the chat.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_read_aloud),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.settings_read_aloud_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            val readAloudStore = remember { com.alba.assistant.settings.ReadAloudStore(context) }
            var readAloud by remember { mutableStateOf(readAloudStore.enabled()) }
            Switch(
                checked = readAloud,
                onCheckedChange = { on ->
                    readAloud = on
                    readAloudStore.setEnabled(on)
                },
            )
        }
            }
            "agent" -> {
        // Agent autonomy (Phase 8): how much she may do
        // without an approval card — his choice, always.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_autonomy_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            val autonomyStore = remember { com.alba.assistant.settings.AutonomyStore(context) }
            var autonomyLevel by remember { mutableStateOf(autonomyStore.level()) }
            val autonomyOptions = listOf(
                com.alba.assistant.settings.AutonomyLevel.ASSISTED to
                    stringResource(R.string.autonomy_assisted),
                com.alba.assistant.settings.AutonomyLevel.SUPERVISED to
                    stringResource(R.string.autonomy_supervised),
                com.alba.assistant.settings.AutonomyLevel.ADVANCED to
                    stringResource(R.string.autonomy_advanced),
                com.alba.assistant.settings.AutonomyLevel.TRUSTED to
                    stringResource(R.string.autonomy_trusted),
            )
            autonomyOptions.forEach { (level, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            autonomyLevel = level
                            autonomyStore.setLevel(level)
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = autonomyLevel == level, onClick = null)
                    Text(text = label, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
            }
            "automation" -> {
        // Automation Center: what conversation scheduled,
        // shown and cancellable here — persistent work
        // never hides.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_automation_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            val routineStore = remember { com.alba.assistant.settings.RoutineStore(context) }
            var weatherHour by remember { mutableStateOf(routineStore.dailyWeatherHour()) }
            var agendaHour by remember { mutableStateOf(routineStore.dailyAgendaHour()) }
            var briefingHour by remember { mutableStateOf(routineStore.morningBriefingHour()) }
            if (weatherHour == null && agendaHour == null && briefingHour == null) {
                Text(
                    text = stringResource(R.string.settings_routine_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            weatherHour?.let { hour ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                            R.string.settings_routine_daily_weather,
                            "%02d:00".format(hour),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            com.alba.assistant.RoutineScheduler.cancelDailyWeather(context)
                            weatherHour = null
                        },
                    ) {
                        Text(stringResource(R.string.settings_routine_cancel))
                    }
                }
            }
            agendaHour?.let { hour ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.settings_routine_daily_agenda,
                            "%02d:00".format(hour),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            com.alba.assistant.RoutineScheduler.cancelDailyAgenda(context)
                            agendaHour = null
                        },
                    ) {
                        Text(stringResource(R.string.settings_routine_cancel))
                    }
                }
            }
            briefingHour?.let { hour ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.settings_routine_daily_briefing,
                            "%02d:00".format(hour),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            com.alba.assistant.RoutineScheduler.cancelMorningBriefing(context)
                            briefingHour = null
                        },
                    ) {
                        Text(stringResource(R.string.settings_routine_cancel))
                    }
                }
            }
        }
            }
            "integrations" -> {
        // Calendar access: her agenda and reminder tools read
        // and write the phone's real calendar — the grant lives
        // here, asked for by his tap, never silently.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_calendar_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            val calendarAccess = remember { com.alba.assistant.CalendarAccess(context) }
            var calendarGranted by remember {
                mutableStateOf(calendarAccess.canRead() && calendarAccess.canWrite())
            }
            val calendarLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
            ) {
                calendarGranted = calendarAccess.canRead() && calendarAccess.canWrite()
            }
            if (calendarGranted) {
                Text(
                    text = stringResource(R.string.settings_calendar_granted),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Button(
                    onClick = {
                        calendarLauncher.launch(
                            arrayOf(
                                android.Manifest.permission.READ_CALENDAR,
                                android.Manifest.permission.WRITE_CALENDAR,
                            ),
                        )
                    },
                ) {
                    Text(stringResource(R.string.settings_calendar_grant))
                }
            }
        }
        // Contacts access: her contact lookup reads names and
        // numbers only with this grant (Phase 5).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_contacts_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            var contactsGranted by remember {
                mutableStateOf(
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        context,
                        android.Manifest.permission.READ_CONTACTS,
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                )
            }
            val contactsLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
            ) { granted -> contactsGranted = granted }
            if (contactsGranted) {
                Text(
                    text = stringResource(R.string.settings_contacts_granted),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Button(
                    onClick = {
                        contactsLauncher.launch(android.Manifest.permission.READ_CONTACTS)
                    },
                ) {
                    Text(stringResource(R.string.settings_contacts_grant))
                }
            }
        }
        // Notification access (Phase 12): her ear on the
        // shade — triage, scam flags, spending from bank
        // notifications. The grant lives in Android's own
        // settings; she only opens the door, he decides.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.notifications_access_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Text(
                text = stringResource(R.string.notifications_access_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            )
            var notifyAccess by remember {
                mutableStateOf(
                    com.alba.assistant.notify.AlbaNotificationListener.isEnabled(context),
                )
            }
            val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
            androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        notifyAccess =
                            com.alba.assistant.notify.AlbaNotificationListener
                                .isEnabled(context)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            if (notifyAccess) {
                Text(
                    text = stringResource(R.string.notifications_access_granted),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp),
                )
                // Per-app tracking (Hassan 2026-12-11): mute
                // any app and she stops capturing it entirely.
                val appFilter = remember {
                    com.alba.assistant.notify.NotificationAppFilter(context)
                }
                var mutedApps by remember { mutableStateOf(appFilter.muted()) }
                val trackedApps = remember {
                    val fromSeen = appFilter.seenApps()
                    val fromCaptured = com.alba.assistant.notify
                        .NotificationStore(context).all()
                        .associate { it.packageName to it.appLabel }
                    (fromCaptured + fromSeen).entries
                        .sortedBy { it.value.lowercase() }
                }
                Text(
                    text = stringResource(R.string.notifications_apps_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                Text(
                    text = stringResource(R.string.notifications_apps_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                )
                if (trackedApps.isEmpty()) {
                    Text(
                        text = stringResource(R.string.notifications_apps_none),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                trackedApps.forEach { (pkg, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                pkg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            )
                        }
                        Switch(
                            checked = pkg !in mutedApps,
                            onCheckedChange = { tracked ->
                                appFilter.setMuted(pkg, !tracked)
                                mutedApps = appFilter.muted()
                            },
                        )
                    }
                }
            } else {
                Button(
                    onClick = {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings
                                    .ACTION_NOTIFICATION_LISTENER_SETTINGS,
                            ),
                        )
                    },
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    Text(stringResource(R.string.notifications_access_grant))
                }
            }
        }
        // Screen hands (Phase 13): accessibility access so
        // she can see the screen he is on and, only through
        // his approval card, tap and scroll inside apps.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.access_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Text(
                text = stringResource(R.string.access_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            )
            var accessOn by remember {
                mutableStateOf(
                    com.alba.assistant.access.AlbaAccessibilityService
                        .isEnabled(context),
                )
            }
            val accessLifecycleOwner =
                androidx.compose.ui.platform.LocalLifecycleOwner.current
            androidx.compose.runtime.DisposableEffect(accessLifecycleOwner) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        accessOn = com.alba.assistant.access
                            .AlbaAccessibilityService.isEnabled(context)
                    }
                }
                accessLifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    accessLifecycleOwner.lifecycle.removeObserver(observer)
                }
            }
            if (accessOn) {
                Text(
                    text = stringResource(R.string.access_granted),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp),
                )
            } else {
                Button(
                    onClick = {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings
                                    .ACTION_ACCESSIBILITY_SETTINGS,
                            ),
                        )
                    },
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    Text(stringResource(R.string.access_grant))
                }
            }
        }
        // Wake ears (Phase 16): always-present listening for
        // her name, foreground service with a persistent
        // notification, only while his toggle is on.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            val wakeStore = remember {
                com.alba.assistant.settings.VoiceStore(context)
            }
            var wakeOn by remember {
                mutableStateOf(wakeStore.wakeServiceEnabled())
            }
            val wakeMicPermissionLauncher =
                androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    if (granted) {
                        wakeOn = true
                        wakeStore.setWakeServiceEnabled(true)
                        com.alba.assistant.voice.WakeListenerService.start(context)
                    } else {
                        wakeOn = false
                        wakeStore.setWakeServiceEnabled(false)
                        android.widget.Toast.makeText(
                            context,
                            "Microphone permission is required for wake-by-name.",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.wake_ears_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.wake_ears_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.75f),
                    )
                }
                Switch(
                    checked = wakeOn,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                                context,
                                android.Manifest.permission.RECORD_AUDIO,
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                wakeOn = true
                                wakeStore.setWakeServiceEnabled(true)
                                com.alba.assistant.voice.WakeListenerService.start(context)
                            } else {
                                wakeMicPermissionLauncher.launch(
                                    android.Manifest.permission.RECORD_AUDIO,
                                )
                            }
                        } else {
                            wakeOn = false
                            wakeStore.setWakeServiceEnabled(false)
                            com.alba.assistant.voice.WakeListenerService.stop(context)
                        }
                    },
                )
            }
        }
            }
            "security" -> {
        // App lock: fingerprint / device credential at start.
        // She only enables it when the device can actually
        // authenticate — never a gate with no key.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            val lockStore = remember { com.alba.assistant.settings.LockStore(context) }
            var lockOn by remember { mutableStateOf(lockStore.enabled()) }
            var lockNote by remember { mutableStateOf<String?>(null) }
            val lockUnavailable = stringResource(R.string.settings_lock_unavailable)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_lock_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.settings_lock_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
                Switch(
                    checked = lockOn,
                    onCheckedChange = { on ->
                        if (!on) {
                            lockOn = false
                            lockStore.setEnabled(false)
                            lockNote = null
                        } else {
                            val can = androidx.biometric.BiometricManager.from(context)
                                .canAuthenticate(
                                    androidx.biometric.BiometricManager.Authenticators
                                        .BIOMETRIC_STRONG or
                                        androidx.biometric.BiometricManager.Authenticators
                                            .DEVICE_CREDENTIAL,
                                ) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
                            if (can) {
                                lockOn = true
                                lockStore.setEnabled(true)
                                lockNote = null
                            } else {
                                lockNote = lockUnavailable
                            }
                        }
                    },
                )
            }
            lockNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
            }
            "backup" -> {
        // Backup & restore: one file out, one file in.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_backup_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.settings_backup_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            )
            var backupNote by remember { mutableStateOf<String?>(null) }
            val restoredText = stringResource(R.string.backup_restored)
            val exportedText = stringResource(R.string.settings_backup_exported)
            val failedText = stringResource(R.string.backup_failed)
            val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
            ) { uri ->
                if (uri != null) {
                    val graph = com.alba.assistant.AppGraph.get(context)
                    val ok = runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(graph.buildBackupJson().toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("no stream")
                    }.isSuccess
                    com.alba.assistant.diag.AlbaLog.info("Backup", "export ${if (ok) "saved" else "FAILED"}")
                    backupNote = if (ok) exportedText else failedText
                }
            }
            val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    val graph = com.alba.assistant.AppGraph.get(context)
                    val ok = runCatching {
                        val text = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: throw IllegalStateException("no stream")
                        graph.restoreBackupJson(text)
                    }.getOrDefault(false)
                    com.alba.assistant.diag.AlbaLog.info("Backup", "import ${if (ok) "restored" else "FAILED"}")
                    backupNote = if (ok) restoredText else failedText
                }
            }
            Row {
                Button(onClick = { exportLauncher.launch("alba-backup.json") }) {
                    Text(stringResource(R.string.settings_backup_export))
                }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("application/json")) },
                    modifier = Modifier.padding(start = 10.dp),
                ) {
                    Text(stringResource(R.string.settings_backup_import))
                }
            }
            backupNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
            }
            "diagnostics" -> {
        // Task history: the engine's own execution record.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .clickable { showTasks = true }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_tasks_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.settings_tasks_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
            )
        }
        // Diagnostics: her black box + the doctor — the
        // section whose whole job is to be sent to Muse.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .clickable { showDiag = true }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_diag_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.settings_diag_hint),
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
            "about" -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp)
                        .surfaceBlock()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(R.drawable.alba_face),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape),
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    val versionName = remember {
                        runCatching {
                            context.packageManager
                                .getPackageInfo(context.packageName, 0).versionName
                        }.getOrNull() ?: "?"
                    }
                    Text(
                        text = stringResource(R.string.about_version, versionName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** A settings category's identity: its icon on a tinted disc. */
@Composable
private fun CategoryMedallion(id: String) {
    val icon = when (id) {
        "general" -> Icons.Filled.Tune
        "ai" -> Icons.Filled.Psychology
        "memory" -> Icons.Filled.Memory
        "voice" -> Icons.Filled.Mic
        "agent" -> Icons.Filled.SmartToy
        "automation" -> Icons.Filled.Autorenew
        "integrations" -> Icons.Filled.Extension
        "security" -> Icons.Filled.Shield
        "backup" -> Icons.Filled.CloudUpload
        "diagnostics" -> Icons.Filled.MonitorHeart
        else -> Icons.Filled.Info
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
                CircleShape,
            ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(21.dp),
        )
    }
}
