package com.alba.assistant.ui.automation

import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material.icons.filled.Event
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.alba.assistant.ui.common.surfaceBlock

/**
 * The Automations destination (Phase 9 §7): her standing
 * routines, separate from task history — what runs every
 * day, when, and the power to stop it. Routines are created
 * by asking her in chat; this screen is where they are
 * governed.
 */
@Composable
fun AutomationsScreen(onOpenTasks: () -> Unit, onOpenNotifications: () -> Unit) {
    val context = LocalContext.current
    val routineStore = remember {
        com.alba.assistant.settings.RoutineStore(context)
    }
    var weatherHour by remember { mutableStateOf(routineStore.dailyWeatherHour()) }
    var agendaHour by remember { mutableStateOf(routineStore.dailyAgendaHour()) }
    var briefingHour by remember { mutableStateOf(routineStore.morningBriefingHour()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Text(
            text = stringResource(R.string.nav_automations),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.automations_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp, bottom = 2.dp)
                .surfaceBlock(radius = 22.dp)
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = (listOf(weatherHour, agendaHour, briefingHour).count { it != null }).toString(),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.nav_automations),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(com.alba.assistant.theme.NebulaSurfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.WbTwilight,
                    contentDescription = null,
                    tint = com.alba.assistant.theme.NebulaPrimary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        com.alba.assistant.ui.common.DawnTabs(
            labels = listOf(
                stringResource(R.string.nav_tasks),
                stringResource(R.string.nav_automations),
                stringResource(R.string.nav_notifications),
            ),
            selected = 1,
            onSelect = {
                when (it) {
                    0 -> onOpenTasks()
                    2 -> onOpenNotifications()
                }
            },
            modifier = Modifier.padding(top = 14.dp),
        )
        if (weatherHour == null && agendaHour == null && briefingHour == null) {
            Text(
                text = stringResource(R.string.settings_routine_none),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 24.dp),
            )
        }
        weatherHour?.let { hour ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .surfaceBlock(radius = 18.dp)
                    .padding(16.dp),
            ) {
                RoutineMedallion(
                    icon = androidx.compose.material.icons.Icons.Filled.WbSunny,
                )
                Text(
                    text = stringResource(
                        R.string.settings_routine_daily_weather,
                        "%02d:00".format(hour),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .surfaceBlock(radius = 18.dp)
                    .padding(16.dp),
            ) {
                RoutineMedallion(
                    icon = androidx.compose.material.icons.Icons.Filled.Event,
                )
                Text(
                    text = stringResource(
                        R.string.settings_routine_daily_agenda,
                        "%02d:00".format(hour),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .surfaceBlock(radius = 18.dp)
                    .padding(16.dp),
            ) {
                RoutineMedallion(
                    icon = androidx.compose.material.icons.Icons.Filled.WbTwilight,
                )
                Text(
                    text = stringResource(
                        R.string.settings_routine_daily_briefing,
                        "%02d:00".format(hour),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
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

/** A routine's identity medallion: its icon on a quiet tinted disc. */
@Composable
private fun RoutineMedallion(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(com.alba.assistant.theme.NebulaSurfaceVariant)
            .border(
                1.dp,
                com.alba.assistant.theme.NebulaPrimary.copy(alpha = 0.34f),
                CircleShape,
            ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = com.alba.assistant.theme.NebulaPrimary,
            modifier = Modifier.size(21.dp),
        )
    }
}
