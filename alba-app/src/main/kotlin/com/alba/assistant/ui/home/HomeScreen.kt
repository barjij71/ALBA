package com.alba.assistant.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alba.assistant.AppGraph
import com.alba.assistant.R
import com.alba.assistant.ui.common.matteCard

/**
 * The Home dashboard (Phase 9 §9): her status, the day's
 * real lines, what is running, what is scheduled, and the
 * way into Chat and Voice. Every value on this screen is
 * read from the same stores the features themselves use —
 * nothing here is decorative.
 */
@Composable
fun HomeScreen(
    onOpenDrawer: () -> Unit,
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
    val preferredId = graph.router.preferredEngineId()
    val preferredEngine = preferredId?.let { id ->
        graph.registry.registeredEngines().firstOrNull { it.id == id }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onOpenDrawer) {
                Icon(
                    imageVector = Icons.Filled.Menu,
                    contentDescription = stringResource(R.string.nav_home),
                )
            }
            Image(
                painter = painterResource(R.drawable.alba_face),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape),
            )
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.home_greeting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }

        Row(modifier = Modifier.padding(top = 20.dp)) {
            Button(
                onClick = onOpenChat,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            ) {
                Text(stringResource(R.string.nav_chat))
            }
            OutlinedButton(
                onClick = onOpenVoice,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.nav_voice))
            }
        }

        if (briefing.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .matteCard()
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_today),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                briefing.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .matteCard()
                .clickable { onOpenTasks() }
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.home_active_tasks),
                style = MaterialTheme.typography.titleMedium,
            )
            if (activeTasks.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_none_active),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            } else {
                activeTasks.take(3).forEach { task ->
                    Text(
                        text = "• ${task.title}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .matteCard()
                .clickable { onOpenAutomations() }
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.nav_automations),
                style = MaterialTheme.typography.titleMedium,
            )
            if (weatherHour == null && agendaHour == null) {
                Text(
                    text = stringResource(R.string.settings_routine_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            } else {
                weatherHour?.let { hour ->
                    Text(
                        text = "• " + stringResource(
                            R.string.settings_routine_daily_weather,
                            "%02d:00".format(hour),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                agendaHour?.let { hour ->
                    Text(
                        text = "• " + stringResource(
                            R.string.settings_routine_daily_agenda,
                            "%02d:00".format(hour),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .matteCard()
                .clickable { onOpenSettings() }
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.home_provider),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = if (preferredEngine != null) {
                    val model = (preferredEngine as? com.alba.ai.ConversationalEngine)?.model
                    if (model != null) {
                        "${preferredEngine.displayName} · $model"
                    } else {
                        preferredEngine.displayName
                    }
                } else {
                    stringResource(R.string.home_automatic)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
