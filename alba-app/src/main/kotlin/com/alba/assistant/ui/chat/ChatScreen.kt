package com.alba.assistant.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import com.alba.assistant.ui.common.matteCard
import com.alba.assistant.ui.common.surfaceBlock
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AssistChip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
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
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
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
            // Decisions run on the view model's own scope
            // (see ChatViewModel.approvalBroker): a composition
            // scope captured here died on first navigation and
            // silently swallowed every later decision.
            approvalBroker = graph.approvalBroker,
            taskStates = graph.taskEngine.tasks,
            approvalDeniedReply = approvalDeniedText,
        )
    }
    val messages by chatViewModel.messages.collectAsState()
    val pendingApprovals by chatViewModel.pendingApprovals.collectAsState()
    val engineStatus by chatViewModel.engineStatus.collectAsState()
    val isGenerating by chatViewModel.isGenerating.collectAsState()
    var input by remember { mutableStateOf("") }
    // A home-screen suggestion lands here, ready to send.
    LaunchedEffect(Unit) {
        graph.consumeChatDraft()?.let { draft -> input = draft }
    }
    var showHistory by remember { mutableStateOf(false) }
    // Summaries re-derive whenever the conversation grows.
    val historyTick = messages.size
    val chatStrings = ChatStrings(
        notConnected = stringResource(R.string.chat_engine_not_connected_reply),
        approval = stringResource(R.string.chat_tool_needs_approval),
        rateLimited = stringResource(R.string.chat_rate_limited),
        searchNeedsGemini = stringResource(R.string.chat_search_needs_gemini),
        visionNeedsEngine = stringResource(R.string.chat_vision_needs_engine),
        emptyReply = stringResource(R.string.chat_empty_reply),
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

    val imeVisible = com.alba.assistant.LocalImeVisible.current

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        // Header (his design, 2026-12-09): her face in the
        // CENTER and actually visible — the old corner avatar
        // center-cropped the tall portrait and her face fell
        // out of the little circle; the dedicated face crop
        // (alba_face) cannot lose it. Name and honest status
        // sit under her; the tools stay at the edges.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painter = painterResource(R.drawable.alba_face),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .border(2.dp, com.alba.assistant.theme.holoSweepBrush(), CircleShape)
                        .padding(2.dp)
                        .clip(CircleShape),
                )
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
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
        // While he types, the briefing steps aside — on a
        // short screen it is tall enough to push the input
        // (or an approval card) under the keyboard entirely
        // (proven on the rig, 2026-12-10).
        briefing?.takeIf { !imeVisible }?.let { lines ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .surfaceBlock(radius = 20.dp)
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
        // Keep the newest conversation content visible. The first
        // non-empty load opens at the latest message; later updates
        // follow new messages only while the reader is already at
        // the bottom, so browsing older history is never interrupted.
        val messageListState = rememberLazyListState()
        val isAtBottom by remember {
            derivedStateOf {
                val layout = messageListState.layoutInfo
                layout.totalItemsCount == 0 ||
                    layout.visibleItemsInfo.lastOrNull()?.index == layout.totalItemsCount - 1
            }
        }
        var hasInitialMessagePosition by remember { mutableStateOf(false) }
        var wasAtBottomBeforeIme by remember { mutableStateOf(true) }

        // Remember whether the reader was following the newest message
        // before the IME resizes the viewport. The reduced viewport can
        // temporarily make isAtBottom false; do not mistake that for the
        // user intentionally reading older messages.
        LaunchedEffect(messageListState) {
            snapshotFlow { imeVisible to isAtBottom }
                .collect { (keyboardVisible, atBottom) ->
                    if (!keyboardVisible) wasAtBottomBeforeIme = atBottom
                }
        }
        LaunchedEffect(imeVisible, rows.size) {
            if (imeVisible && wasAtBottomBeforeIme && rows.isNotEmpty()) {
                androidx.compose.runtime.withFrameNanos { }
                messageListState.animateScrollToItem(rows.lastIndex)
            }
        }

        LaunchedEffect(rows.size, rows.lastOrNull()) {
            if (rows.isNotEmpty()) {
                if (!hasInitialMessagePosition) {
                    messageListState.scrollToItem(rows.lastIndex)
                    hasInitialMessagePosition = true
                } else if (isAtBottom) {
                    messageListState.animateScrollToItem(rows.lastIndex)
                }
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            // She stays in the conversation too (his word,
            // 2026-12-09 20:48: «صورة البا تختفي» — the full
            // portrait lit the empty home, then vanished the
            // moment he sent a message, leaving only the small
            // header circle). Behind the bubbles her portrait
            // remains as the chat's backdrop, veiled by the
            // background color so every bubble stays perfectly
            // readable — present, never gone.
            if (rows.isNotEmpty()) {
                Image(
                    painter = painterResource(R.drawable.alba_portrait),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = androidx.compose.ui.BiasAlignment(0f, -0.85f),
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.87f)),
                )
            }
            if (rows.isEmpty()) {
            // Her home (his design, 2026-12-09 — «خلي صورة البا
            // في الشات كاملة»): an empty conversation opens on
            // her FULL portrait filling the whole area — the
            // very picture he sent (in its no-headphones form,
            // as he ordered for this photo) — with the greeting
            // and the starting chips laid over its dark lower
            // half, exactly like his reference. Not a small
            // circle: HER, full-frame.
            Box(
                modifier = Modifier.fillMaxSize(),
            ) {
                // Full-bleed, like his reference: the portrait
                // fills the whole area edge-to-edge. The crop
                // window is biased toward the top (bias -0.8)
                // so the visible slice always holds the sky,
                // the whole ring and her complete face in the
                // upper-middle, fading into her dark shirt
                // where the chips sit — on the rig's short
                // screen and on his tall one alike. (Fit showed
                // the whole file but as a narrow small column;
                // a plain top crop put the chips on her face.)
                Image(
                    painter = painterResource(R.drawable.alba_portrait),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = androidx.compose.ui.BiasAlignment(0f, -0.85f),
                    modifier = Modifier.fillMaxSize(),
                )
                // A soft scrim rising from the bottom so the
                // greeting and chips stay readable over her
                // dark shirt — a gradient wash, not a card.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                colors = listOf(
                                    androidx.compose.ui.graphics.Color.Transparent,
                                    androidx.compose.ui.graphics.Color.Transparent,
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.88f),
                                ),
                            ),
                        ),
                )
                // Greeting over the dark sky at the portrait's
                // top, chips over her black shirt at the bottom
                // — her face stays completely clear between
                // them (the first proof shot had the text
                // crossing her face; his reference keeps it
                // above her).
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.hero_greeting),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 26.dp),
                    )
                    val chipWeather = stringResource(R.string.hero_chip_weather)
                    val chipSearch = stringResource(R.string.hero_chip_search)
                    val chipMemory = stringResource(R.string.hero_chip_memory)
                    // One row, like his reference — the stacked
                    // column ate a third of the hero and crossed
                    // her face on shorter screens; a single row
                    // (wrapping only when truly narrow) stays in
                    // the portrait's dark fade at the bottom.
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 20.dp),
                    ) {
                        AssistChip(onClick = { input = chipWeather }, label = { Text(chipWeather) })
                        AssistChip(onClick = { input = chipSearch }, label = { Text(chipSearch) })
                        AssistChip(onClick = { input = chipMemory }, label = { Text(chipMemory) })
                    }
                }
            }
            } else {
            LazyColumn(
                state = messageListState,
                modifier = Modifier
                    .fillMaxSize()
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
                            onRegenerate = if (
                                row.message.author == MessageAuthor.ALBA &&
                                row.message.id == rows.filterIsInstance<ChatRow.MessageRow>()
                                    .lastOrNull { it.message.author == MessageAuthor.ALBA }
                                    ?.message?.id
                            ) {
                                { chatViewModel.regenerateLast(chatStrings) }
                            } else {
                                null
                            },
                        )
                    }
                }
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
                    .surfaceBlock(radius = 20.dp)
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

        // Input bar (his reference design, 2026-12-09): one
        // matte card — the text field on top, and beneath it
        // the attach button, the MODEL PILL (the current engine
        // and model, one tap to change either — the same
        // choice Settings → Providers offers, without the
        // trip), and Send.
        var showModelPicker by remember { mutableStateOf(false) }
        var modelTick by remember { mutableStateOf(0) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .surfaceBlock(radius = 28.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            TextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(stringResource(R.string.chat_input_hint)) },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 4,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    disabledIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                // The pill's label is read through modelTick so
                // a picker choice repaints it at once (the model
                // store is preferences, not observable state).
                @Suppress("UNUSED_EXPRESSION") modelTick
                val connectedEngine = (engineStatus as? EngineStatus.Connected)?.let { status ->
                    graph.registry.registeredEngines()
                        .filterIsInstance<com.alba.ai.ConversationalEngine>()
                        .firstOrNull { it.id == status.engineId }
                }
                val pillLabel = if (connectedEngine != null) {
                    "${connectedEngine.displayName} · " +
                        (graph.modelStore.modelFor(connectedEngine.id) ?: connectedEngine.model)
                } else {
                    stringResource(R.string.model_picker_title)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .border(
                            1.dp,
                            com.alba.assistant.theme.HoloBorder,
                            RoundedCornerShape(50),
                        )
                        .clickable { showModelPicker = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = pillLabel,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 168.dp),
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = stringResource(R.string.model_picker_title),
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (isGenerating) {
                    // Stop generation for real (Master Prompt P1):
                    // cancels the reply coroutine, not just the UI.
                    OutlinedButton(onClick = { chatViewModel.stopGeneration() }) {
                        Text(stringResource(R.string.chat_stop))
                    }
                    Spacer(Modifier.width(8.dp))
                }
                val canSend = input.isNotBlank() || pendingAttachment != null
                IconButton(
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
                    enabled = canSend,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            brush = if (canSend) {
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.92f),
                                    ),
                                )
                            } else {
                                androidx.compose.ui.graphics.SolidColor(
                                    MaterialTheme.colorScheme.surfaceVariant,
                                )
                            },
                        ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Send,
                        contentDescription = stringResource(R.string.chat_send),
                        tint = if (canSend) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
        if (showModelPicker) {
            ModelPickerDialog(
                graph = graph,
                activeEngineId = (engineStatus as? EngineStatus.Connected)?.engineId,
                onDismiss = { showModelPicker = false },
                onChanged = {
                    modelTick++
                    chatViewModel.refreshEngineStatus { graph.router.status() }
                },
            )
        }
    }
}

/**
 * The model picker behind the input-bar pill: the answering
 * ENGINE (Automatic, or one he names) and, for the targeted
 * engine, its live model catalog — the same stores the
 * Providers page writes, so the two never disagree. Choosing
 * a model also chooses its engine: "use this model" is never
 * half-applied.
 */
@Composable
private fun ModelPickerDialog(
    graph: AppGraph,
    activeEngineId: String?,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val engines = remember {
        graph.registry.registeredEngines()
            .filterIsInstance<com.alba.ai.ConversationalEngine>()
    }
    // null = Automatic (the router's probe order decides).
    var chosenEngineId by remember { mutableStateOf(graph.router.preferredEngineId()) }
    val targetEngineId = chosenEngineId ?: activeEngineId ?: engines.firstOrNull()?.id
    val targetEngine = engines.firstOrNull { it.id == targetEngineId }
    var models by remember(targetEngineId) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(targetEngineId) {
        models = null
        val engine = engines.firstOrNull { it.id == targetEngineId }
        models = if (engine == null) {
            emptyList()
        } else {
            try {
                engine.listModels()
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
    val noKeyLabel = stringResource(R.string.model_no_key)
    fun keyPresent(engineId: String): Boolean = graph.vault.has(
        when (engineId) {
            "openai" -> com.alba.assistant.data.KeystoreVault.KEY_OPENAI
            "gemini" -> com.alba.assistant.data.KeystoreVault.KEY_GEMINI
            "groq" -> com.alba.assistant.data.KeystoreVault.KEY_GROQ
            "nvidia" -> com.alba.assistant.data.KeystoreVault.KEY_NVIDIA
            else -> ""
        },
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.model_picker_title)) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                item {
                    Text(
                        text = stringResource(R.string.model_engine_section),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                chosenEngineId = null
                                graph.router.clearPreference()
                                com.alba.assistant.diag.AlbaLog.info(
                                    "Engine",
                                    "picker: automatic",
                                )
                                onChanged()
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = chosenEngineId == null,
                            onClick = null,
                        )
                        Text(stringResource(R.string.model_automatic))
                    }
                }
                items(engines, key = { it.id }) { engine ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                chosenEngineId = engine.id
                                graph.router.switchTo(engine.id)
                                com.alba.assistant.diag.AlbaLog.info(
                                    "Engine",
                                    "picker: engine ${engine.id}",
                                )
                                onChanged()
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = chosenEngineId == engine.id,
                            onClick = null,
                        )
                        Text(
                            text = if (keyPresent(engine.id)) {
                                engine.displayName
                            } else {
                                "${engine.displayName} · $noKeyLabel"
                            },
                        )
                    }
                }
                item {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.model_model_section),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                val engine = targetEngine
                if (engine == null) {
                    item { Text(stringResource(R.string.chat_status_no_engine)) }
                } else {
                    val currentModel = graph.modelStore.modelFor(engine.id) ?: engine.model
                    val modelList = models
                    if (modelList == null) {
                        item { Text(stringResource(R.string.model_loading)) }
                    } else if (modelList.isEmpty()) {
                        // No catalog to list (no key yet, or the
                        // fetch failed): the section still shows
                        // the one truth that exists — the model
                        // this engine would answer with.
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = true, onClick = null)
                                Text(
                                    text = engine.model,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    } else {
                        items(modelList, key = { it }) { model ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        graph.modelStore.setModel(engine.id, model)
                                        if (chosenEngineId != engine.id) {
                                            chosenEngineId = engine.id
                                            graph.router.switchTo(engine.id)
                                        }
                                        com.alba.assistant.diag.AlbaLog.info(
                                            "Engine",
                                            "picker: model $model on ${engine.id}",
                                        )
                                        onChanged()
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = model == currentModel,
                                    onClick = null,
                                )
                                Text(text = model, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        },
    )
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
    onRegenerate: (() -> Unit)? = null,
) {
    val isUser = message.author == MessageAuthor.USER
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val sandboxIds = remember(message.id, message.text) {
        com.alba.assistant.termux.TermuxSandboxStore.markersIn(message.text)
    }
    val sandboxOutputs = remember(sandboxIds) {
        sandboxIds.mapNotNull { id ->
            com.alba.assistant.termux.TermuxSandboxStore.read(context, id)?.let { id to it }
        }
    }
    val toolSteps = remember(message.id, message.text) {
        ToolStep.stepsIn(message.text)
    }
    val visibleMessageText = remember(message.text) {
        ToolStep.visibleText(
            com.alba.assistant.termux.TermuxSandboxStore.visibleText(message.text),
        )
    }
    var selectedSandboxId by remember(message.id) { mutableStateOf<String?>(null) }
    val selectedSandbox = sandboxOutputs.firstOrNull { it.first == selectedSandboxId }
    val replyWithSandbox = remember(visibleMessageText, sandboxOutputs) {
        buildString {
            append(visibleMessageText)
            sandboxOutputs.forEachIndexed { index, (_, output) ->
                append("\n\n--- Termux sandbox output ")
                append(index + 1)
                append(" ---\n")
                append(output)
            }
        }.trim()
    }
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
    // The footer both presentations share: time, copy, and
    // retry/regenerate where they belong.
    @Composable
    fun BubbleFooter(endAligned: Boolean) {
        Row(
            modifier = if (endAligned) {
                Modifier.fillMaxWidth()
            } else {
                Modifier
            },
            horizontalArrangement = if (endAligned) {
                androidx.compose.foundation.layout.Arrangement.End
            } else {
                androidx.compose.foundation.layout.Arrangement.Start
            },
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
                        androidx.compose.ui.text.AnnotatedString(visibleMessageText),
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
            if (!failed && onRegenerate != null) {
                IconButton(
                    onClick = onRegenerate,
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Autorenew,
                        contentDescription = stringResource(R.string.chat_regenerate),
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    )
                }
            }
        }
    }

    if (isUser) {
        // His words keep a bubble: a soft dawn-tinted shape,
        // unmistakably his side of the conversation.
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Column(
                modifier = Modifier
                    .background(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(22.dp),
                    )
                    .border(
                        width = 0.8.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                        shape = RoundedCornerShape(22.dp),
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
                BubbleFooter(endAligned = true)
            }
        }
    } else {
        // Her words wear NO box (Phase 10): open text on the
        // background with her small face as the only marker —
        // the modern assistant presentation, nothing like a
        // messaging app.
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(R.drawable.alba_face),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier
                    .padding(top = 3.dp)
                    .size(26.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape),
            )
            Column(
                modifier = Modifier
                    .padding(start = 10.dp)
                    .weight(1f),
            ) {
                toolSteps.forEach { step ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .surfaceBlock(radius = 12.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (step.succeeded) "✓" else "✗",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (step.succeeded) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                        Text(
                            text = ToolStep.label(step.toolId),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                }
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(
                        text = linkifiedText(visibleMessageText),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                sandboxOutputs.forEachIndexed { index, (sandboxId, rawOutput) ->
                    // Rich sandbox card (Hassan 2026-12-11): status,
                    // exit code, preview, expandable monospace
                    // stdout/stderr, copy — a real tool console.
                    val parsed = remember(sandboxId) {
                        com.alba.assistant.termux.SandboxOutput.parse(rawOutput)
                    }
                    var expanded by remember(sandboxId) { mutableStateOf(false) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .surfaceBlock(radius = 14.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (parsed.succeeded) "✓" else "✗",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (parsed.succeeded) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 10.dp),
                            ) {
                                Text(
                                    text = "Termux · Sandbox ${index + 1}" +
                                        (parsed.exitCode?.let { " · exit $it" } ?: ""),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                if (!expanded && parsed.preview.isNotEmpty()) {
                                    Text(
                                        text = parsed.preview,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                        maxLines = 1,
                                    )
                                }
                            }
                            TextButton(onClick = { expanded = !expanded }) {
                                Text(
                                    stringResource(
                                        if (expanded) {
                                            R.string.chat_sandbox_collapse
                                        } else {
                                            R.string.chat_sandbox_expand
                                        },
                                    ),
                                )
                            }
                        }
                        if (expanded) {
                            if (parsed.stdout.isNotEmpty()) {
                                Text(
                                    text = "STDOUT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(
                                        text = parsed.stdout,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 320.dp)
                                            .verticalScroll(androidx.compose.foundation.rememberScrollState())
                                            .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                                    )
                                }
                            }
                            if (parsed.stderr.isNotEmpty()) {
                                Text(
                                    text = "STDERR",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(
                                        text = parsed.stderr,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 200.dp)
                                            .verticalScroll(androidx.compose.foundation.rememberScrollState())
                                            .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                                    )
                                }
                            }
                            Row(modifier = Modifier.padding(top = 6.dp)) {
                                TextButton(
                                    onClick = {
                                        clipboard.setText(
                                            androidx.compose.ui.text.AnnotatedString(rawOutput),
                                        )
                                    },
                                ) {
                                    Text(stringResource(R.string.chat_sandbox_copy_output))
                                }
                                TextButton(
                                    onClick = {
                                        clipboard.setText(
                                            androidx.compose.ui.text.AnnotatedString(replyWithSandbox),
                                        )
                                    },
                                ) {
                                    Text(stringResource(R.string.chat_sandbox_copy_reply_output))
                                }
                            }
                        }
                    }
                }
                BubbleFooter(endAligned = false)
            }
        }
    }

    if (selectedSandbox != null) {
        AlertDialog(
            onDismissRequest = { selectedSandboxId = null },
            title = {
                Text(stringResource(R.string.chat_sandbox_title))
            },
            text = {
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(
                        text = selectedSandbox.second,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .then(
                                Modifier.verticalScroll(
                                    androidx.compose.foundation.rememberScrollState(),
                                ),
                            ),
                    )
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(
                        onClick = {
                            clipboard.setText(
                                androidx.compose.ui.text.AnnotatedString(selectedSandbox.second),
                            )
                            selectedSandboxId = null
                        },
                    ) {
                        Text(stringResource(R.string.chat_sandbox_copy_output))
                    }
                    TextButton(
                        onClick = {
                            clipboard.setText(
                                androidx.compose.ui.text.AnnotatedString(replyWithSandbox),
                            )
                            selectedSandboxId = null
                        },
                    ) {
                        Text(stringResource(R.string.chat_sandbox_copy_reply_output))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedSandboxId = null }) {
                    Text(stringResource(R.string.chat_sandbox_close))
                }
            },
        )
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
@Composable
private fun linkifiedText(raw: String): androidx.compose.ui.text.AnnotatedString {
    // Markdown (Master Prompt P2) + tappable URLs in one pass:
    // bold, inline code, code blocks, headings, bullets.
    val primary = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    return androidx.compose.ui.text.buildAnnotatedString {
        for (segment in MarkdownText.parse(raw)) {
            val style = when (segment.kind) {
                MarkdownText.Kind.BOLD -> androidx.compose.ui.text.SpanStyle(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                )
                MarkdownText.Kind.CODE, MarkdownText.Kind.CODE_BLOCK ->
                    androidx.compose.ui.text.SpanStyle(
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        background = codeBg,
                    )
                MarkdownText.Kind.HEADING -> androidx.compose.ui.text.SpanStyle(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    fontSize = MaterialTheme.typography.titleMedium.fontSize,
                )
                else -> null
            }
            val appendStyled: () -> Unit = {
                appendLinkified(segment.text, primary)
            }
            if (style != null) {
                withStyle(style) { appendStyled() }
            } else {
                appendStyled()
            }
        }
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendLinkified(
    raw: String,
    linkColor: androidx.compose.ui.graphics.Color,
) {
    val matches = URL_PATTERN.findAll(raw).toList()
    if (matches.isEmpty()) {
        append(raw)
        return
    }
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
                    color = linkColor,
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                ),
            ),
        )
        withLink(link) { append(url) }
        cursor = match.range.first + url.length
    }
    append(raw.substring(cursor))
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
