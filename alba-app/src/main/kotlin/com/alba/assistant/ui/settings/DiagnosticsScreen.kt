package com.alba.assistant.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.alba.assistant.AppGraph
import com.alba.assistant.R
import com.alba.assistant.data.KeystoreVault
import com.alba.assistant.diag.AlbaLog
import com.alba.assistant.diag.Doctor
import com.alba.assistant.ui.common.surfaceBlock
import kotlinx.coroutines.launch

/** One parsed log line: [date time] LEVEL tag: message. */
private data class LogEntry(
    val raw: String,
    val stamp: String,
    val level: String,
    val tag: String,
    val message: String,
)

private val LOG_LINE = Regex("""^\[(.*?)\] (\w+) ([^:]*): (.*)$""")

private fun parseEntry(line: String): LogEntry {
    val match = LOG_LINE.matchEntire(line)
    return if (match != null) {
        LogEntry(
            raw = line,
            stamp = match.groupValues[1],
            level = match.groupValues[2],
            tag = match.groupValues[3].trim(),
            message = match.groupValues[4],
        )
    } else {
        LogEntry(line, "", "INFO", "", line)
    }
}

/** The §6 category a tag belongs to — from the tags the app truly writes. */
private fun categoryOf(entry: LogEntry): String = when {
    entry.level == "CRASH" -> "system"
    entry.tag == "App" -> "app"
    entry.tag == "Provider" -> "providers"
    entry.tag == "Agent" || entry.tag == "Tool" -> "agent"
    entry.tag == "Voice" -> "voice"
    entry.tag == "Chat" -> "chat"
    else -> "system"
}

/**
 * The Diagnostics Center (Phase 9 §6): a health dashboard
 * built from local facts only (no probes, no quota), the log
 * categorized and filterable with a plain User mode and a
 * raw Developer mode, and the Doctor — the deep on-demand
 * examination. Everything leaves the phone only through his
 * tap: copy, or the share sheet.
 */
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = remember { AppGraph.get(context) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) } // 0 = dashboard, 1 = log, 2 = doctor
    var copied by remember { mutableStateOf(false) }
    var logTick by remember { mutableStateOf(0) }
    var report by remember { mutableStateOf<String?>(null) }
    var examining by remember { mutableStateOf(false) }
    var devMode by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf<String?>(null) }
    var errorsOnly by remember { mutableStateOf(false) }

    val copiedText = stringResource(R.string.diag_copied)

    fun copy(text: String) {
        clipboard.setText(AnnotatedString(text))
        copied = true
    }

    fun share(text: String) {
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, text)
        }
        context.startActivity(
            android.content.Intent.createChooser(intent, null),
        )
    }

    @Composable
    fun tabButton(index: Int, labelRes: Int) {
        if (tab == index) {
            Button(
                onClick = { tab = index },
                modifier = Modifier.padding(end = 8.dp),
            ) { Text(stringResource(labelRes)) }
        } else {
            OutlinedButton(
                onClick = { tab = index },
                modifier = Modifier.padding(end = 8.dp),
            ) { Text(stringResource(labelRes)) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                )
            }
            Text(
                text = stringResource(R.string.diag_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 4.dp),
            )
        }

        Row(modifier = Modifier.padding(top = 10.dp)) {
            tabButton(0, R.string.diag_tab_dashboard)
            tabButton(1, R.string.diag_tab_logs)
            tabButton(2, R.string.diag_tab_doctor)
        }

        if (copied) {
            Text(
                text = copiedText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        when (tab) {
            0 -> DashboardTab(
                graph = graph,
                onRunDoctor = { tab = 2 },
                modifier = Modifier.weight(1f),
            )
            1 -> {
                val entries = remember(logTick) { AlbaLog.entries().map(::parseEntry) }
                Row(modifier = Modifier.padding(top = 12.dp)) {
                    Button(onClick = { copy(AlbaLog.snapshot()) }) {
                        Text(stringResource(R.string.diag_copy))
                    }
                    OutlinedButton(
                        onClick = { share(AlbaLog.snapshot()) },
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(stringResource(R.string.diag_share))
                    }
                    OutlinedButton(
                        onClick = {
                            AlbaLog.clear()
                            logTick++
                        },
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(stringResource(R.string.diag_clear))
                    }
                }
                // Mode: plain words for him, raw lines for Muse.
                Row(modifier = Modifier.padding(top = 10.dp)) {
                    if (!devMode) {
                        Button(onClick = { devMode = false }) {
                            Text(stringResource(R.string.diag_mode_user))
                        }
                        OutlinedButton(
                            onClick = { devMode = true },
                            modifier = Modifier.padding(start = 8.dp),
                        ) {
                            Text(stringResource(R.string.diag_mode_dev))
                        }
                    } else {
                        OutlinedButton(onClick = { devMode = false }) {
                            Text(stringResource(R.string.diag_mode_user))
                        }
                        Button(
                            onClick = { devMode = true },
                            modifier = Modifier.padding(start = 8.dp),
                        ) {
                            Text(stringResource(R.string.diag_mode_dev))
                        }
                    }
                }
                // Category + severity filters.
                Row(
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    val cats: List<Pair<String?, Int>> = listOf(
                        null to R.string.diag_filter_all,
                        "app" to R.string.logcat_app,
                        "providers" to R.string.logcat_providers,
                        "agent" to R.string.logcat_agent,
                        "voice" to R.string.logcat_voice,
                        "chat" to R.string.logcat_chat,
                        "system" to R.string.logcat_system,
                    )
                    cats.forEach { (id, labelRes) ->
                        if (category == id) {
                            Button(
                                onClick = { category = id },
                                modifier = Modifier.padding(end = 6.dp),
                            ) { Text(stringResource(labelRes)) }
                        } else {
                            OutlinedButton(
                                onClick = { category = id },
                                modifier = Modifier.padding(end = 6.dp),
                            ) { Text(stringResource(labelRes)) }
                        }
                    }
                    if (errorsOnly) {
                        Button(onClick = { errorsOnly = false }) {
                            Text(stringResource(R.string.diag_filter_errors))
                        }
                    } else {
                        OutlinedButton(onClick = { errorsOnly = true }) {
                            Text(stringResource(R.string.diag_filter_errors))
                        }
                    }
                }
                val visible = entries.filter { entry ->
                    (category == null || categoryOf(entry) == category) &&
                        (!errorsOnly || entry.level == "ERROR" || entry.level == "CRASH")
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 12.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (visible.isEmpty()) {
                        Text(
                            text = stringResource(R.string.diag_logs_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        )
                    }
                    visible.forEach { entry ->
                        val isBad = entry.level == "ERROR" || entry.level == "CRASH"
                        Text(
                            text = if (devMode) {
                                entry.raw
                            } else {
                                val time = entry.stamp.substringAfter(' ')
                                if (time.isBlank()) {
                                    entry.message
                                } else {
                                    "$time — ${entry.message}"
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isBad) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }
            else -> {
                Text(
                    text = stringResource(R.string.diag_doctor_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    modifier = Modifier.padding(top = 12.dp),
                )
                Row(modifier = Modifier.padding(top = 10.dp)) {
                    Button(
                        onClick = {
                            examining = true
                            copied = false
                            scope.launch {
                                report = Doctor.format(Doctor.examine(context, graph))
                                examining = false
                            }
                        },
                        enabled = !examining,
                    ) {
                        Text(
                            stringResource(
                                if (examining) R.string.diag_running else R.string.diag_run,
                            ),
                        )
                    }
                    OutlinedButton(
                        onClick = { report?.let { copy(it) } },
                        enabled = report != null,
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(stringResource(R.string.diag_copy))
                    }
                    OutlinedButton(
                        onClick = { report?.let { share(it) } },
                        enabled = report != null,
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(stringResource(R.string.diag_share))
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 12.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    report?.let { text ->
                        SelectionContainer {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The health dashboard: log-derived health, engine key
 * presence, memory counts — every value a local fact, read
 * in the moment, costing no probe and no quota.
 */
@Composable
private fun DashboardTab(
    graph: AppGraph,
    onRunDoctor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = remember { AlbaLog.entries().map(::parseEntry) }
    val errors = entries.filter { it.level == "ERROR" || it.level == "CRASH" }
    val engines = remember { graph.registry.registeredEngines() }
    val conversations = remember { graph.conversationSummaries().size }
    val facts = remember { graph.factsStore.all().size }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.diag_health_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(
                    R.string.diag_health_log_format,
                    entries.size,
                    errors.size,
                ),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (errors.isEmpty()) {
                Text(
                    text = stringResource(R.string.diag_health_no_errors),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            } else {
                Text(
                    text = stringResource(R.string.diag_health_last_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = errors.last().message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.diag_engines_title),
                style = MaterialTheme.typography.titleMedium,
            )
            engines.forEach { engine ->
                val keyName = when (engine.id) {
                    "openai" -> KeystoreVault.KEY_OPENAI
                    "gemini" -> KeystoreVault.KEY_GEMINI
                    "groq" -> KeystoreVault.KEY_GROQ
                    "nvidia" -> KeystoreVault.KEY_NVIDIA
                    "anthropic" -> KeystoreVault.KEY_ANTHROPIC
                    else -> graph.customKey(engine.id)
                }
                val hasKey = remember(engine.id) { graph.vault.has(keyName) }
                Text(
                    text = "${engine.displayName} — " + stringResource(
                        if (hasKey) R.string.diag_key_present else R.string.diag_key_missing,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .surfaceBlock()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.diag_memory_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.diag_memory_format, conversations, facts),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        Button(
            onClick = onRunDoctor,
            modifier = Modifier.padding(top = 16.dp),
        ) {
            Text(stringResource(R.string.diag_run))
        }
    }
}
