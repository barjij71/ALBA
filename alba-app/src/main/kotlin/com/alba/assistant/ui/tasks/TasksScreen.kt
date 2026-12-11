package com.alba.assistant.ui.tasks

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alba.assistant.AppGraph
import com.alba.assistant.R
import com.alba.assistant.ui.common.surfaceBlock
import com.alba.core.task.AlbaTask
import com.alba.core.task.TaskRisk
import com.alba.core.task.TaskState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/** The localized label of a task state. */
@Composable
private fun taskStateLabel(state: TaskState): String = when (state) {
    TaskState.CREATED -> stringResource(R.string.task_state_created)
    TaskState.QUEUED -> stringResource(R.string.task_state_queued)
    TaskState.RUNNING -> stringResource(R.string.task_state_running)
    TaskState.WAITING_APPROVAL -> stringResource(R.string.task_state_waiting)
    TaskState.COMPLETED -> stringResource(R.string.task_state_completed)
    TaskState.FAILED -> stringResource(R.string.task_state_failed)
    TaskState.CANCELLED -> stringResource(R.string.task_state_cancelled)
}

/**
 * The Tasks destination (Phase 9 §7): the TaskEngine's work,
 * grouped by state — active, completed, failed, cancelled —
 * with the actions the engine truly supports: cancel what is
 * still running, retry what failed. This session's live
 * tasks come first; the durable store keeps the record of
 * earlier sessions underneath.
 */
@Composable
fun TasksScreen(onOpenAutomations: () -> Unit, onOpenNotifications: () -> Unit) {
    val context = LocalContext.current
    val graph = remember { AppGraph.get(context) }
    val scope = rememberCoroutineScope()
    val liveTasks by graph.taskEngine.tasks.collectAsState()
    var tick by remember { mutableStateOf(0) }

    val stored = remember(tick, liveTasks) {
        val liveIds = liveTasks.map { it.id }.toSet()
        graph.taskHistoryStore.all()
            .filterNot { it.id in liveIds }
            .map { entry ->
                AlbaTask(
                    id = entry.id,
                    sessionId = "",
                    title = entry.title,
                    risk = TaskRisk.READ_ONLY,
                    state = runCatching { TaskState.valueOf(entry.state) }
                        .getOrDefault(TaskState.COMPLETED),
                    attempt = 1,
                    attemptId = entry.id,
                    resultText = entry.resultText,
                    createdAtEpochMs = entry.atEpochMs,
                    updatedAtEpochMs = entry.atEpochMs,
                )
            }
    }
    val all = (liveTasks + stored).sortedByDescending { it.createdAtEpochMs }
    val liveIds = liveTasks.map { it.id }.toSet()
    val timeFormat = remember {
        DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH)
    }

    val groups: List<Pair<String, List<AlbaTask>>> = listOf(
        stringResource(R.string.tasks_group_active) to all.filter { !it.isTerminal },
        stringResource(R.string.tasks_group_completed) to
            all.filter { it.state == TaskState.COMPLETED },
        stringResource(R.string.tasks_group_failed) to
            all.filter { it.state == TaskState.FAILED },
        stringResource(R.string.tasks_group_cancelled) to
            all.filter { it.state == TaskState.CANCELLED },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        // A real dashboard header: concise overview before the task feed.
        Text(
            text = stringResource(R.string.nav_tasks),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.tasks_group_active) +
                " · " + all.count { !it.isTerminal },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp)
                .surfaceBlock(radius = 22.dp)
                .padding(vertical = 16.dp, horizontal = 10.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TaskSummaryMetric(
                value = all.count { !it.isTerminal }.toString(),
                label = stringResource(R.string.tasks_group_active),
                tint = com.alba.assistant.theme.NebulaAccent,
            )
            TaskSummaryMetric(
                value = all.count { it.state == TaskState.COMPLETED }.toString(),
                label = stringResource(R.string.tasks_group_completed),
                tint = com.alba.assistant.theme.DawnSuccess,
            )
            TaskSummaryMetric(
                value = all.count { it.state == TaskState.FAILED }.toString(),
                label = stringResource(R.string.tasks_group_failed),
                tint = MaterialTheme.colorScheme.error,
            )
        }
        com.alba.assistant.ui.common.DawnTabs(
            labels = listOf(
                stringResource(R.string.nav_tasks),
                stringResource(R.string.nav_automations),
                stringResource(R.string.nav_notifications),
            ),
            selected = 0,
            onSelect = {
                when (it) {
                    1 -> onOpenAutomations()
                    2 -> onOpenNotifications()
                }
            },
            modifier = Modifier.padding(top = 16.dp),
        )
        if (all.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 22.dp)
                    .surfaceBlock(radius = 22.dp)
                    .padding(horizontal = 22.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Menu,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
                Text(
                    text = stringResource(R.string.settings_tasks_empty),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        groups.forEach { (label, tasks) ->
            if (tasks.isEmpty()) return@forEach
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 22.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = tasks.size.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(com.alba.assistant.theme.NebulaSurfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            tasks.forEach { task ->
                val whenLabel = Instant.ofEpochMilli(task.createdAtEpochMs)
                    .atZone(ZoneId.systemDefault())
                    .format(timeFormat)
                // Phase 10: a borderless block with a state
                // rail — the color at the start edge IS the
                // status (amber waiting, violet working, green
                // done, red failed), readable at a glance
                // without reading a word.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .height(IntrinsicSize.Max)
                        .surfaceBlock(radius = 18.dp)
                        .padding(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(taskStateColor(task.state)),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp),
                    ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "${taskStateLabel(task.state)} · $whenLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    val detail = task.resultText ?: task.detail
                    if (!detail.isNullOrBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    if (task.id in liveIds && !task.isTerminal) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    graph.taskEngine.cancel(task.id)
                                    tick++
                                }
                            },
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Text(stringResource(R.string.tasks_cancel))
                        }
                    }
                    if (task.id in liveIds &&
                        (task.state == TaskState.FAILED || task.state == TaskState.CANCELLED)
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    graph.taskEngine.retry(task.id)
                                    // The queue is driven on
                                    // the graph's engine scope —
                                    // a retried sensitive task
                                    // parks at the approval gate
                                    // without holding this
                                    // screen's scope hostage.
                                    graph.driveTasks()
                                    tick++
                                }
                            },
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Text(stringResource(R.string.tasks_retry))
                        }
                    }
                    }
                }
            }
        }
    }
}


@Composable
private fun TaskSummaryMetric(
    value: String,
    label: String,
    tint: androidx.compose.ui.graphics.Color,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = tint,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
            maxLines = 1,
        )
    }
}

/** The state rail's color: the status, readable at a glance. */
private fun taskStateColor(state: TaskState): androidx.compose.ui.graphics.Color =
    when (state) {
        TaskState.WAITING_APPROVAL -> com.alba.assistant.theme.NebulaPrimary
        TaskState.RUNNING, TaskState.QUEUED, TaskState.CREATED ->
            com.alba.assistant.theme.NebulaAccent
        TaskState.COMPLETED -> com.alba.assistant.theme.DawnSuccess
        TaskState.FAILED -> com.alba.assistant.theme.DawnError
        TaskState.CANCELLED ->
            com.alba.assistant.theme.NebulaOnSurface.copy(alpha = 0.35f)
    }
