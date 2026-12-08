package com.alba.assistant.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alba.ai.EngineStatus
import com.alba.assistant.AppGraph
import com.alba.assistant.R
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
    val chatViewModel: ChatViewModel = viewModel {
        ChatViewModel(
            sessionManager = graph.sessionManager,
            conversationStore = graph.conversationStore,
            // ChatViewModel appends the user message before asking,
            // so the graph answers the stored last user message.
            replyProvider = ReplyProvider {
                graph.answerLastUserMessage(graph.sessionManager.requireCurrentSession().id)
            },
        )
    }
    val messages by chatViewModel.messages.collectAsState()
    val engineStatus by chatViewModel.engineStatus.collectAsState()
    var input by remember { mutableStateOf("") }
    val notConnectedReply = stringResource(R.string.chat_engine_not_connected_reply)
    val toolApprovalReply = stringResource(R.string.chat_tool_needs_approval)

    // The header status is probed live when the screen appears —
    // it says "connected" only when an engine truly answers.
    LaunchedEffect(Unit) {
        chatViewModel.refreshEngineStatus { graph.router.status() }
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
            IconButton(onClick = onVoiceCall) {
                Icon(
                    imageVector = Icons.Filled.Call,
                    contentDescription = stringResource(R.string.chat_voice_call),
                )
            }
        }

        // Conversation.
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(messages, key = { it.id }) { message ->
                val isUser = message.author == MessageAuthor.USER
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .background(
                                color = if (isUser) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                shape = RoundedCornerShape(16.dp),
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        // Input bar: text field + real send.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(stringResource(R.string.chat_input_hint)) },
                modifier = Modifier.weight(1f),
                maxLines = 4,
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    chatViewModel.send(input, notConnectedReply, toolApprovalReply)
                    input = ""
                },
                enabled = input.isNotBlank(),
            ) {
                Text(stringResource(R.string.chat_send))
            }
        }
    }
}
