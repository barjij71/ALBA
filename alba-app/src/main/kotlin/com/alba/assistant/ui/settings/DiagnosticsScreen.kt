package com.alba.assistant.ui.settings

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
import com.alba.assistant.diag.AlbaLog
import com.alba.assistant.diag.Doctor
import kotlinx.coroutines.launch

/**
 * The diagnostics room (Hassan's order, 2026-12-09): two
 * instruments whose whole purpose is to be sent to Muse.
 * The LOG — everything the app recorded, errors and crashes
 * included. The DOCTOR — one live examination of the app and
 * its services as a single report. Both leave the phone only
 * through his tap: copy, or the share sheet.
 */
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = remember { AppGraph.get(context) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) } // 0 = log, 1 = doctor
    var copied by remember { mutableStateOf(false) }
    var logTick by remember { mutableStateOf(0) }
    var report by remember { mutableStateOf<String?>(null) }
    var examining by remember { mutableStateOf(false) }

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
            if (tab == 0) {
                Button(onClick = { tab = 0 }) { Text(stringResource(R.string.diag_tab_logs)) }
            } else {
                OutlinedButton(onClick = { tab = 0 }) { Text(stringResource(R.string.diag_tab_logs)) }
            }
            if (tab == 1) {
                Button(
                    onClick = { tab = 1 },
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text(stringResource(R.string.diag_tab_doctor)) }
            } else {
                OutlinedButton(
                    onClick = { tab = 1 },
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text(stringResource(R.string.diag_tab_doctor)) }
            }
        }

        if (copied) {
            Text(
                text = copiedText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        if (tab == 0) {
            val entries = remember(logTick) { AlbaLog.entries() }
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 12.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (entries.isEmpty()) {
                    Text(
                        text = stringResource(R.string.diag_logs_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
                entries.forEach { line ->
                    val isBad = line.contains(" ERROR ") || line.contains(" CRASH ")
                    Text(
                        text = line,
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
        } else {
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
