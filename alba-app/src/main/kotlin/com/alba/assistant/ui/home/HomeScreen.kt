package com.alba.assistant.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import com.alba.assistant.AppGraph
import com.alba.assistant.R
import com.alba.assistant.data.KeystoreVault
import com.alba.assistant.theme.holoSweepBrush
import com.alba.assistant.ui.common.AlbaRow
import com.alba.assistant.ui.common.ProviderMedallion
import com.alba.assistant.ui.common.SectionTitle
import com.alba.assistant.ui.common.StatusDot
import com.alba.assistant.ui.common.surfaceBlock

/**
 * Her home (Phase 10): the assistant IS the screen — her
 * face inside the dawn ring, her availability told honestly,
 * one ask-bar into the conversation, real suggestions that
 * land in the chat input ready to send, and below, quiet
 * list sections (today, tasks, routines, her engine) instead
 * of a wall of statistic cards. Every value is read from the
 * same stores the features themselves use.
 */
@Composable
fun HomeScreen(
    onOpenChat: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenAutomations: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val graph = remember { AppGraph.get(context) }

    var briefing by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        briefing = graph.briefingLines()
    }
    val activeTasks = remember {
        graph.taskEngine.tasks.value.filter { !it.isTerminal }
    }
    val routineStore = remember {
        com.alba.assistant.settings.RoutineStore(context)
    }
    val weatherHour = remember { routineStore.dailyWeatherHour() }
    val agendaHour = remember { routineStore.dailyAgendaHour() }
    val briefingHour = remember { routineStore.morningBriefingHour() }
    val preferredId = graph.router.preferredEngineId()
    val engines = remember { graph.registry.registeredEngines() }
    val preferredEngine = preferredId?.let { id ->
        engines.firstOrNull { it.id == id }
    }
    val anyKey = remember {
        engines.any { engine ->
            val keyName = when (engine.id) {
                "openai" -> KeystoreVault.KEY_OPENAI
                "gemini" -> KeystoreVault.KEY_GEMINI
                "groq" -> KeystoreVault.KEY_GROQ
                "nvidia" -> KeystoreVault.KEY_NVIDIA
                "anthropic" -> KeystoreVault.KEY_ANTHROPIC
                else -> graph.customKey(engine.id)
            }
            graph.vault.has(keyName)
        }
    }

    val chipWeather = stringResource(R.string.hero_chip_weather)
    val chipSearch = stringResource(R.string.hero_chip_search)
    val chipMemory = stringResource(R.string.hero_chip_memory)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Her presence: the face inside the dawn ring.
        Box(
            modifier = Modifier
                .padding(top = 28.dp)
                .size(126.dp)
                .clip(CircleShape)
                .background(holoSweepBrush())
                .padding(3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.alba_face),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape),
            )
        }
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(top = 14.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 6.dp),
        ) {
            StatusDot(active = anyKey)
            Text(
                text = when {
                    preferredEngine != null ->
                        stringResource(R.string.home_answering_format, preferredEngine.displayName)
                    anyKey -> stringResource(R.string.home_ready)
                    else -> stringResource(R.string.home_no_engine)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(
            text = stringResource(R.string.home_greeting),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(top = 18.dp),
        )

        // The ask-bar: one tap into the conversation, its
        // own mic door into her voice.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp)
                .surfaceBlock(radius = 999.dp)
                .clickable { onOpenChat() }
                .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.home_ask_hint),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { onOpenVoice() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Mic,
                    contentDescription = stringResource(R.string.nav_voice),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(21.dp),
                )
            }
        }

        // Real suggestions: each lands in the chat input.
        Row(
            modifier = Modifier
                .padding(top = 14.dp)
                .horizontalScroll(rememberScrollState()),
        ) {
            listOf(chipWeather, chipSearch, chipMemory).forEach { chip ->
                Text(
                    text = chip,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable {
                            graph.offerChatDraft(chip)
                            onOpenChat()
                        }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            if (briefing.isNotEmpty()) {
                SectionTitle(
                    text = stringResource(R.string.home_today),
                    modifier = Modifier.padding(top = 22.dp),
                )
                briefing.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }

            SectionTitle(
                text = stringResource(R.string.home_active_tasks),
                modifier = Modifier.padding(top = 26.dp),
                actionLabel = stringResource(R.string.nav_tasks),
                onAction = onOpenTasks,
            )
            if (activeTasks.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_none_active),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                activeTasks.take(3).forEach { task ->
                    AlbaRow(title = task.title, onClick = onOpenTasks)
                }
            }

            SectionTitle(
                text = stringResource(R.string.nav_automations),
                modifier = Modifier.padding(top = 26.dp),
                actionLabel = stringResource(R.string.nav_automations),
                onAction = onOpenAutomations,
            )
            if (weatherHour == null && agendaHour == null && briefingHour == null) {
                Text(
                    text = stringResource(R.string.settings_routine_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                weatherHour?.let { hour ->
                    AlbaRow(
                        title = stringResource(
                            R.string.settings_routine_daily_weather,
                            "%02d:00".format(hour),
                        ),
                        onClick = onOpenAutomations,
                    )
                }
                agendaHour?.let { hour ->
                    AlbaRow(
                        title = stringResource(
                            R.string.settings_routine_daily_agenda,
                            "%02d:00".format(hour),
                        ),
                        onClick = onOpenAutomations,
                    )
                }
                briefingHour?.let { hour ->
                    AlbaRow(
                        title = stringResource(
                            R.string.settings_routine_daily_briefing,
                            "%02d:00".format(hour),
                        ),
                        onClick = onOpenAutomations,
                    )
                }
            }

            SectionTitle(
                text = stringResource(R.string.home_provider),
                modifier = Modifier.padding(top = 26.dp),
                actionLabel = stringResource(R.string.nav_settings),
                onAction = onOpenSettings,
            )
            if (preferredEngine != null) {
                val model = (preferredEngine as? com.alba.ai.ConversationalEngine)?.model
                AlbaRow(
                    title = preferredEngine.displayName,
                    subtitle = model,
                    leading = {
                        ProviderMedallion(preferredEngine.id, preferredEngine.displayName)
                    },
                    onClick = onOpenSettings,
                )
            } else {
                AlbaRow(
                    title = stringResource(R.string.home_automatic),
                    leading = { StatusDot(active = anyKey) },
                    onClick = onOpenSettings,
                )
            }
            Spacer(Modifier.size(28.dp))
        }
    }
}
