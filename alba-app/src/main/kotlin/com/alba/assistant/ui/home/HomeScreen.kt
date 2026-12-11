package com.alba.assistant.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
 * ALBA home dashboard. The assistant identity, connection state,
 * primary actions and live work are presented as one hierarchy.
 * Task state is collected rather than snapshotted so the dashboard
 * cannot display stale active-task information.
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
    val liveTasks by graph.taskEngine.tasks.collectAsState()

    var briefing by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        briefing = graph.briefingLines()
    }

    val activeTasks = liveTasks.filter { !it.isTerminal }
    val routineStore = remember { com.alba.assistant.settings.RoutineStore(context) }
    val weatherHour = routineStore.dailyWeatherHour()
    val agendaHour = routineStore.dailyAgendaHour()
    val briefingHour = routineStore.morningBriefingHour()
    val preferredId = graph.router.preferredEngineId()
    val engines = graph.registry.registeredEngines()
    val preferredEngine = preferredId?.let { id -> engines.firstOrNull { it.id == id } }
    fun keyForEngine(engineId: String): String = when (engineId) {
        "openai" -> KeystoreVault.KEY_OPENAI
        "gemini" -> KeystoreVault.KEY_GEMINI
        "groq" -> KeystoreVault.KEY_GROQ
        "nvidia" -> KeystoreVault.KEY_NVIDIA
        "anthropic" -> KeystoreVault.KEY_ANTHROPIC
        else -> graph.customKey(engineId)
    }
    val anyKey = engines.any { engine -> graph.vault.has(keyForEngine(engine.id)) }
    val preferredEngineConfigured = preferredEngine?.let {
        graph.vault.has(keyForEngine(it.id))
    } == true

    val chipWeather = stringResource(R.string.hero_chip_weather)
    val chipSearch = stringResource(R.string.hero_chip_search)
    val chipMemory = stringResource(R.string.hero_chip_memory)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // Compact brand header; the main assistant card owns the visual focus.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(holoSweepBrush())
                    .padding(2.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.alba_face),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.home_greeting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusDot(active = anyKey)
                Text(
                    text = when {
                        preferredEngineConfigured -> stringResource(
                            R.string.home_answering_format,
                            preferredEngine?.displayName.orEmpty(),
                        )
                        anyKey -> stringResource(R.string.home_provider_configured)
                        else -> stringResource(R.string.home_no_engine)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                    modifier = Modifier.padding(start = 7.dp),
                )
            }
        }

        // Primary assistant surface: status, identity and the two main entry points.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .surfaceBlock(radius = 28.dp)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Neon Matte halo: soft violet glow behind her face.
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .clip(CircleShape)
                    .background(
                        androidx.compose.ui.graphics.Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                androidx.compose.ui.graphics.Color.Transparent,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .clip(CircleShape)
                    .background(holoSweepBrush())
                    .padding(3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.alba_face),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            }
            }
            Text(
                text = when {
                    preferredEngineConfigured && preferredEngine != null ->
                        stringResource(R.string.home_answering_format, preferredEngine.displayName)
                    anyKey -> stringResource(R.string.home_provider_configured)
                    else -> stringResource(R.string.home_no_engine)
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                modifier = Modifier.padding(top = 14.dp),
            )
            Text(
                text = stringResource(R.string.home_ask_hint),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onOpenChat)
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Chat,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(19.dp),
                    )
                    Text(
                        text = stringResource(R.string.nav_chat),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClick = onOpenVoice)
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                    Text(
                        text = stringResource(R.string.nav_voice),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }

        // Real prompts become drafts in chat; they are not decorative chips.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(text = stringResource(R.string.home_today))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(chipWeather, chipSearch, chipMemory).forEach { chip ->
                    Text(
                        text = chip,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                graph.offerChatDraft(chip)
                                onOpenChat()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
            if (briefing.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .surfaceBlock(radius = 18.dp)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    briefing.forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                        )
                    }
                }
            }
        }

        // Frequent destinations are grouped by task rather than scattered across the page.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(text = stringResource(R.string.nav_tasks))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeActionTile(
                    modifier = Modifier.weight(1f),
                    icon = { Icon(Icons.Filled.Assignment, contentDescription = null) },
                    title = stringResource(R.string.nav_tasks),
                    detail = activeTasks.size.toString(),
                    onClick = onOpenTasks,
                )
                HomeActionTile(
                    modifier = Modifier.weight(1f),
                    icon = { Icon(Icons.Filled.Schedule, contentDescription = null) },
                    title = stringResource(R.string.nav_automations),
                    detail = listOfNotNull(weatherHour, agendaHour, briefingHour).size.toString(),
                    onClick = onOpenAutomations,
                )
                HomeActionTile(
                    modifier = Modifier.weight(1f),
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    title = stringResource(R.string.nav_settings),
                    detail = null,
                    onClick = onOpenSettings,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(
                text = stringResource(R.string.home_active_tasks),
                actionLabel = stringResource(R.string.nav_tasks),
                onAction = onOpenTasks,
            )
            if (activeTasks.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_none_active),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                )
            } else {
                activeTasks.take(3).forEach { task ->
                    AlbaRow(title = task.title, onClick = onOpenTasks)
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(
                text = stringResource(R.string.nav_automations),
                actionLabel = stringResource(R.string.nav_automations),
                onAction = onOpenAutomations,
            )
            if (weatherHour == null && agendaHour == null && briefingHour == null) {
                Text(
                    text = stringResource(R.string.settings_routine_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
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
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(
                text = stringResource(R.string.home_provider),
                actionLabel = stringResource(R.string.nav_settings),
                onAction = onOpenSettings,
            )
            if (preferredEngine != null && preferredEngineConfigured) {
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
        }
        Spacer(Modifier.size(12.dp))
    }
}

@Composable
private fun HomeActionTile(
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    title: String,
    detail: String?,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(
                width = 0.8.dp,
                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f),
                shape = RoundedCornerShape(18.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                .border(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.34f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.primary,
                content = icon,
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
        if (detail != null) {
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
    }
}
