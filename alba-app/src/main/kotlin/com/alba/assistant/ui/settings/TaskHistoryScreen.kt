package com.alba.assistant.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alba.assistant.AppGraph
import com.alba.assistant.R
import com.alba.assistant.ui.common.surfaceBlock
import com.alba.core.task.TaskState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Task history (JARVIS program Phase 3): every task the
 * TaskEngine ran this session — commands, plan steps,
 * approvals and their outcomes — listed with its real final
 * state. The engine's own records, shown as they are.
 */
@Composable
fun TaskHistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = remember { AppGraph.get(context) }
    // This session's live tasks first, then the durable
    // store — the record survives the app closing (Phase 3).
    val tasks = remember {
        val live = graph.taskEngine.tasks.value
        val liveIds = live.map { it.id }.toSet()
        val stored = graph.taskHistoryStore.all()
            .filterNot { it.id in liveIds }
            .map { stored ->
                com.alba.core.task.AlbaTask(
                    id = stored.id,
                    sessionId = "",
                    title = stored.title,
                    risk = com.alba.core.task.TaskRisk.READ_ONLY,
                    state = runCatching {
                        TaskState.valueOf(stored.state)
                    }.getOrDefault(TaskState.COMPLETED),
                    attempt = 1,
                    attemptId = stored.id,
                    resultText = stored.resultText,
                    createdAtEpochMs = stored.atEpochMs,
                    updatedAtEpochMs = stored.atEpochMs,
                )
            }
        (live + stored).sortedByDescending { it.createdAtEpochMs }
    }
    val timeFormat = remember {
        DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH)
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
                text = stringResource(R.string.settings_tasks_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = stringResource(R.string.settings_tasks_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.padding(top = 4.dp),
        )
        if (tasks.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_tasks_empty),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 24.dp),
            )
        } else {
            tasks.forEach { task ->
                val stateLabel = when (task.state) {
                    TaskState.CREATED -> stringResource(R.string.task_state_created)
                    TaskState.QUEUED -> stringResource(R.string.task_state_queued)
                    TaskState.RUNNING -> stringResource(R.string.task_state_running)
                    TaskState.WAITING_APPROVAL -> stringResource(R.string.task_state_waiting)
                    TaskState.COMPLETED -> stringResource(R.string.task_state_completed)
                    TaskState.FAILED -> stringResource(R.string.task_state_failed)
                    TaskState.CANCELLED -> stringResource(R.string.task_state_cancelled)
                }
                val whenLabel = Instant.ofEpochMilli(task.createdAtEpochMs)
                    .atZone(ZoneId.systemDefault())
                    .format(timeFormat)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .surfaceBlock()
                        .padding(14.dp),
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "$stateLabel · $whenLabel",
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
                }
            }
        }
    }
}
