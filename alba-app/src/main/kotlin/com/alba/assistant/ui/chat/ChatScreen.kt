package com.alba.assistant.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.alba.assistant.ui.common.matteCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.ui.text.withLink
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alba.ai.EngineStatus
import com.alba.assistant.AppGraph
import com.alba.assistant.ConversationSummary
import com.alba.assistant.R
import com.alba.memory.ChatMessage
import com.alba.memory.MessageAuthor
import com.alba.voice.speech.ReplyProvider

/**
 * Chat screen: ALBA's portrait header with her (truthful) status, the real
 * conversation list, and an input bar whose send button truly appends to
 * the conversation. The only header action is the voice-call button, which
 * really navigates to the voice screen.
 */
@Composable
fun ChatScreen(
    onVoiceCall: () -> Unit,
) {
    val context = LocalContext.current
    val graph = remember { AppGraph.get(context) }
    val screenScope = rememberCoroutineScope()
    val approvalDeniedText = stringResource(R.string.chat_approval_denied)
    val chatViewModel: ChatViewModel = viewModel {
        ChatViewModel(
            sessionManager = graph.sessionManager,
            conversationStore = graph.conversationStore,
            // ChatViewModel appends the user message before asking,
            // so the graph answers the stored last user message.
            replyProvider = ReplyProvider {
                graph.answerLastUserMessage(graph.sessionManager.requireCurrentSession().id)
            },
            attachmentProvider = { attachment ->
                graph.attachmentReply(
                    graph.sessionManager.requireCurrentSession().id,
                    attachment,
                )
            },
            streamingProvider = { onText ->
                graph.streamAnswerLastUserMessage(
                    graph.sessionManager.requireCurrentSession().id,
                    onText,
                )
            },
            replySpeaker = { text ->
                if (com.alba.assistant.settings.ReadAloudStore(context).enabled()) {
                    graph.speakChatReply(text)
                }
            },
            pendingApprovals = graph.approvalBroker.pending,
            onApprovalDecision = { approvalId, approved ->
                // decide() suspends on the broker's mutex — it
                // runs on the screen's scope, never blocking UI.
                screenScope.launch {
                    graph.approvalBroker.decide(
                        approvalId,
                        if (approved) {
                            com.alba.core.approval.ApprovalDecision.APPROVED
                        } else {
                            com.alba.core.approval.ApprovalDecision.DENIED
                        },
                    )
                }
            },
            taskStates = graph.taskEngine.tasks,
            approvalDeniedReply = approvalDeniedText,
        )
    }
    val messages by chatViewModel.messages.collectAsState()
    val pendingApprovals by chatViewModel.pendingApprovals.collectAsState()
    val engineStatus by chatViewModel.engineStatus.collectAsState()
    var input by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
    // Summaries re-derive whenever the conversation grows.
    val historyTick = messages.size
    val chatStrings = ChatStrings(
        notConnected = stringResource(R.string.chat_engine_not_connected_reply),
        approval = stringResource(R.string.chat_tool_needs_approval),
        rateLimited = stringResource(R.string.chat_rate_limited),
        searchNeedsGemini = stringResource(R.string.chat_search_needs_gemini),
        visionNeedsGemini = stringResource(R.string.chat_vision_needs_gemini),
    )

    // Attachments: picked from his files or arrived through
    // the share sheet — one pending file rides the next send.
    var pendingAttachment by remember { mutableStateOf<PendingAttachment?>(null) }
    val attachLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            screenScope.launch {
                pendingAttachment = loadAttachment(context, uri)
            }
        }
    }

    // The header status is probed live when the screen appears —
    // it says "connected" only when an engine truly answers.
    LaunchedEffect(Unit) {
        chatViewModel.refreshEngineStatus { graph.router.status() }
        // Content shared INTO Alba (share sheet): his shared
        // text becomes the draft, his shared image the pending
        // attachment — consumed once, never replayed.
        graph.consumeSharedText()?.let { shared -> input = shared }
        graph.consumeSharedImage()?.let { uriString ->
            pendingAttachment = loadAttachment(context, android.net.Uri.parse(uriString))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header: her face, her name, her honest status, voice-call button.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.alba_portrait),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Her presence dot: teal while an engine truly
                    // answers, dim when none does — the same truth
                    // as the words beside it.
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (engineStatus is EngineStatus.Connected) {
                                    com.alba.assistant.theme.NebulaPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                                },
                            ),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when (val status = engineStatus) {
                            is EngineStatus.Connected -> stringResource(
                                R.string.chat_status_connected,
                                graph.registry.registeredEngines()
                                    .firstOrNull { it.id == status.engineId }?.displayName
                                    ?: status.engineId,
                            )
                            EngineStatus.NoEngineConnected ->
                                stringResource(R.string.chat_status_no_engine)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
            }
            IconButton(onClick = { showHistory = !showHistory }) {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = stringResource(R.string.chat_history),
                )
            }
            IconButton(
                onClick = {
                    graph.sessionManager.startNewSession()
                    showHistory = false
                },
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.chat_new_conversation),
                )
            }
            IconButton(onClick = onVoiceCall) {
                Icon(
                    imageVector = Icons.Filled.Call,
                    contentDescription = stringResource(R.string.chat_voice_call),
                )
            }
        }

        // History panel: earlier conversations, resumable with
        // one tap — his founding acceptance case («ارجع لكلامنا»).
        // Phase 5: searchable, renamable, deletable.
        var historyQuery by remember { mutableStateOf("") }
        var historyRefresh by remember { mutableStateOf(0) }
        var renaming by remember { mutableStateOf<ConversationSummary?>(null) }
        var renameText by remember { mutableStateOf("") }
        if (showHistory) {
            val summaries = remember(historyTick, historyRefresh) { graph.conversationSummaries() }
            val query = historyQuery.trim().lowercase()
            val visible = if (query.isEmpty()) {
                summaries
            } else {
                summaries.filter { summary ->
                    summary.searchText.contains(query) ||
                        (summary.title?.lowercase()?.contains(query) == true)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.chat_history),
                    style = MaterialTheme.typography.titleSmall,
                )
                OutlinedTextField(
                    value = historyQuery,
                    onValueChange = { historyQuery = it },
                    label = { Text(stringResource(R.string.history_search_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                )
                if (visible.isEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_history_empty),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                visible.forEach { summary ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    graph.sessionManager.resumeSession(summary.sessionId)
                                    showHistory = false
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            Text(
                                text = summary.title ?: summary.preview,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(
                                    R.string.chat_history_messages,
                                    summary.messageCount,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            )
                        }
                        if (summary.isCurrent) {
                            Text(
                                text = stringResource(R.string.chat_history_current),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(
                            onClick = {
                                renaming = summary
                                renameText = summary.title ?: ""
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = stringResource(R.string.history_rename),
                            )
                        }
                        IconButton(
                            onClick = {
                                graph.conversationStore.clear(summary.sessionId)
                                graph.titleStore.remove(summary.sessionId)
                                if (summary.isCurrent) {
                                    graph.sessionManager.startNewSession()
                                }
                                historyRefresh++
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.history_delete),
                            )
                        }
                    }
                }
            }
        }
        renaming?.let { summary ->
            AlertDialog(
                onDismissRequest = { renaming = null },
                title = { Text(stringResource(R.string.history_rename)) },
                text = {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        label = { Text(stringResource(R.string.history_conversation_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            graph.titleStore.set(summary.sessionId, renameText)
                            historyRefresh++
                            renaming = null
                        },
                    ) {
                        Text(stringResource(R.string.common_save))
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { renaming = null }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }

        // Morning briefing: once a day, her card with the
        // weather, his calendar and a remembered fact — only
        // lines that truly exist, dismissed for the day on tap.
        val briefingStore = remember { com.alba.assistant.settings.BriefingStore(context) }
        var briefing by remember { mutableStateOf<List<String>?>(null) }
        LaunchedEffect(Unit) {
            if (!briefingStore.shownToday()) {
                briefing = graph.briefingLines().takeIf { it.isNotEmpty() }
            }
        }
        briefing?.let { lines ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .matteCard(radius = 18.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.briefing_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                lines.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                OutlinedButton(
                    onClick = {
                        briefingStore.markShownToday()
                        briefing = null
                    },
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Text(stringResource(R.string.briefing_dismiss))
                }
            }
        }

        // Conversation: day dividers (his ask — a line with
        // the date where a new day begins), then bubbles that
        // carry their send time and a small copy button.
        val failedIds by chatViewModel.failedMessageIds.collectAsState()
        val todayLabel = stringResource(R.string.chat_date_today)
        val yesterdayLabel = stringResource(R.string.chat_date_yesterday)
        val rows = remember(messages, todayLabel, yesterdayLabel) {
            buildChatRows(messages, todayLabel, yesterdayLabel)
        }
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(rows, key = { it.key }) { row ->
                when (row) {
                    is ChatRow.DateHeader -> DateDivider(label = row.label)
                    is ChatRow.MessageRow -> MessageBubble(
                        message = row.message,
                        failed = row.message.id in failedIds,
                        modifier = Modifier.animateItem(),
                        onRetry = {
                            chatViewModel.retryFailed(row.message.id, chatStrings)
                        },
                    )
                }
            }
        }

        // Approval cards: a sensitive task is parked at ALBA's
        // own gate and runs only on his tap here — nowhere else.
        pendingApprovals.forEach { approval ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .matteCard(radius = 18.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.approval_needed),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = approval.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(modifier = Modifier.padding(top = 8.dp)) {
                    Button(onClick = { chatViewModel.decideApproval(approval.id, true) }) {
                        Text(text = stringResource(R.string.approval_approve))
                    }
                    OutlinedButton(
                        onClick = { chatViewModel.decideApproval(approval.id, false) },
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(text = stringResource(R.string.approval_deny))
                    }
                }
            }
        }

        // The pending attachment chip: what will ride his next
        // message, removable before it ever leaves the phone.
        pendingAttachment?.let { attachment ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "📎 ${attachment.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                IconButton(onClick = { pendingAttachment = null }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.chat_remove_attachment),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Input bar: attach + text field + real send.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    attachLauncher.launch(arrayOf("image/*", "application/pdf", "text/plain"))
                },
            ) {
                Icon(
                    imageVector = Icons.Filled.AttachFile,
                    contentDescription = stringResource(R.string.chat_attach_file),
                )
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(stringResource(R.string.chat_input_hint)) },
                modifier = Modifier.weight(1f),
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                    unfocusedBorderColor = com.alba.assistant.theme.HoloBorder,
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                ),
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    val attachment = pendingAttachment
                    if (attachment != null) {
                        chatViewModel.sendWithAttachment(input, attachment, chatStrings)
                        pendingAttachment = null
                    } else {
                        chatViewModel.send(input, chatStrings)
                    }
                    input = ""
                },
                enabled = input.isNotBlank() || pendingAttachment != null,
            ) {
                Text(stringResource(R.string.chat_send))
            }
        }
    }
}

/** One row of the conversation list: a day divider or a message. */
private sealed interface ChatRow {
    val key: String

    data class DateHeader(val label: String, val day: java.time.LocalDate) : ChatRow {
        override val key: String get() = "date-$day"
    }

    data class MessageRow(val message: ChatMessage) : ChatRow {
        override val key: String get() = message.id
    }
}

/**
 * Groups messages under a divider per local day — «اليوم»,
 * «الأمس», or the full date — exactly the separation Hassan
 * asked for when a conversation spans days.
 */
private fun buildChatRows(
    messages: List<ChatMessage>,
    todayLabel: String,
    yesterdayLabel: String,
): List<ChatRow> {
    val zone = java.time.ZoneId.systemDefault()
    val today = java.time.LocalDate.now(zone)
    val rows = mutableListOf<ChatRow>()
    var lastDay: java.time.LocalDate? = null
    for (message in messages) {
        val day = java.time.Instant.ofEpochMilli(message.timestampEpochMs)
            .atZone(zone).toLocalDate()
        if (day != lastDay) {
            val label = when (day) {
                today -> todayLabel
                today.minusDays(1) -> yesterdayLabel
                else -> java.time.format.DateTimeFormatter.ofPattern(
                    if (day.year == today.year) "EEEE d MMMM" else "EEEE d MMMM yyyy",
                    java.util.Locale.getDefault(),
                ).format(day)
            }
            rows += ChatRow.DateHeader(label, day)
            lastDay = day
        }
        rows += ChatRow.MessageRow(message)
    }
    return rows
}

/** A hairline — date — hairline separator between days. */
@Composable
private fun DateDivider(label: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = com.alba.assistant.theme.HoloBorder,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = com.alba.assistant.theme.HoloBorder,
        )
    }
}

/**
 * One chat bubble: selectable, link-tappable text over a
 * footer carrying the send time, a small copy button (his
 * explicit ask — an icon, on his messages and hers alike),
 * and a retry button when this reply landed as a failure.
 */
@Composable
private fun MessageBubble(
    message: ChatMessage,
    failed: Boolean,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
) {
    val isUser = message.author == MessageAuthor.USER
    val clipboard = LocalClipboardManager.current
    var copied by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_200)
            copied = false
        }
    }
    val timeText = remember(message.timestampEpochMs) {
        java.time.format.DateTimeFormatter.ofPattern("HH:mm")
            .format(
                java.time.Instant.ofEpochMilli(message.timestampEpochMs)
                    .atZone(java.time.ZoneId.systemDefault()),
            )
    }
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Column(
            modifier = Modifier
                .background(
                    color = if (isUser) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    shape = RoundedCornerShape(18.dp),
                )
                .border(
                    width = 1.dp,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    } else {
                        com.alba.assistant.theme.HoloBorder
                    },
                    shape = RoundedCornerShape(18.dp),
                )
                .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
        ) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(
                    text = linkifiedText(message.text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
            Row(
                modifier = Modifier.align(Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                )
                IconButton(
                    onClick = {
                        clipboard.setText(
                            androidx.compose.ui.text.AnnotatedString(message.text),
                        )
                        copied = true
                    },
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.chat_copy_message),
                        modifier = Modifier.size(14.dp),
                        tint = if (copied) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                        },
                    )
                }
                if (failed) {
                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier.size(26.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.chat_retry),
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

private val URL_PATTERN = Regex("""https?://[^\s]+""")

/**
 * Renders a message with its URLs as real tappable links
 * (teal, underlined, opened by the platform's link handling)
 * and everything else as plain text. Trailing sentence
 * punctuation is not part of the link, so «…watch?v=x.» still
 * opens the clean address.
 */
private fun linkifiedText(raw: String): androidx.compose.ui.text.AnnotatedString {
    val matches = URL_PATTERN.findAll(raw).toList()
    if (matches.isEmpty()) return androidx.compose.ui.text.AnnotatedString(raw)
    return androidx.compose.ui.text.buildAnnotatedString {
        var cursor = 0
        for (match in matches) {
            val url = match.value.trimEnd(
                '.', ',', '،', '؛', ':', ')', '(', '"', '\'', '؟', '?', '!', '»',
            )
            if (url.length < 8) continue
            append(raw.substring(cursor, match.range.first))
            val link = androidx.compose.ui.text.LinkAnnotation.Url(
                url = url,
                styles = androidx.compose.ui.text.TextLinkStyles(
                    style = androidx.compose.ui.text.SpanStyle(
                        color = com.alba.assistant.theme.NebulaPrimary,
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                    ),
                ),
            )
            withLink(link) { append(url) }
            cursor = match.range.first + url.length
        }
        append(raw.substring(cursor))
    }
}

/**
 * Loads a picked or shared file into a [PendingAttachment].
 * Text files are read as text (capped); everything else is
 * base64 for Gemini's eyes (8 MB cap — an honest null beyond
 * it rather than a truncated file she would misread).
 */
private suspend fun loadAttachment(
    context: android.content.Context,
    uri: android.net.Uri,
): PendingAttachment? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    try {
        val resolver = context.contentResolver
        val name = queryDisplayName(resolver, uri) ?: "file"
        val mime = resolver.getType(uri) ?: ""
        val isText = mime.startsWith("text/") ||
            name.endsWith(".txt") || name.endsWith(".md") ||
            name.endsWith(".csv") || name.endsWith(".json") ||
            name.endsWith(".log")
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(chunk)
                if (read < 0) break
                total += read
                if (total > 8 * 1024 * 1024) return@withContext null
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray()
        } ?: return@withContext null
        if (isText) {
            PendingAttachment.TextFile(
                name = name,
                content = bytes.decodeToString().take(20_000),
            )
        } else {
            PendingAttachment.BinaryFile(
                name = name,
                mimeType = mime.ifBlank { "application/octet-stream" },
                base64 = android.util.Base64.encodeToString(
                    bytes,
                    android.util.Base64.NO_WRAP,
                ),
            )
        }
    } catch (e: Exception) {
        null
    }
}

private fun queryDisplayName(
    resolver: android.content.ContentResolver,
    uri: android.net.Uri,
): String? = try {
    resolver.query(
        uri,
        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
} catch (e: Exception) {
    null
}
