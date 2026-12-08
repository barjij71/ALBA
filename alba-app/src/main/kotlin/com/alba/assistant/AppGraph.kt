package com.alba.assistant

import android.content.Context
import com.alba.ai.ChatRole
import com.alba.ai.ChatTurn
import com.alba.ai.EngineException
import com.alba.ai.EngineRegistry
import com.alba.ai.EngineRouter
import com.alba.ai.GeminiEngine
import com.alba.ai.OpenAiEngine
import com.alba.ai.transport.UrlConnectionTransport
import com.alba.assistant.data.KeystoreVault
import com.alba.core.session.SessionManager
import com.alba.memory.ConversationStore
import com.alba.memory.FileConversationStore
import com.alba.memory.MessageAuthor
import java.io.File

/**
 * The app's wiring in one place: vault → engines → router, and
 * the shared session + conversation store that chat and voice
 * both speak through, so a conversation is one conversation
 * whichever surface it happens on.
 *
 * Engines are registered from the start but stay silent until
 * their key exists in the vault AND their probe passes — the
 * router's rule, not a UI claim.
 */
class AppGraph private constructor(context: Context) {

    val vault = KeystoreVault(context)

    private val transport = UrlConnectionTransport()

    val registry = EngineRegistry().apply {
        register(OpenAiEngine(apiKeyProvider = { vault.get(KeystoreVault.KEY_OPENAI) }, transport = transport))
        register(GeminiEngine(apiKeyProvider = { vault.get(KeystoreVault.KEY_GEMINI) }, transport = transport))
    }

    val router = EngineRouter(registry)

    val sessionManager = SessionManager()

    /** Conversations persist on disk (Phase 4): they survive restarts. */
    val conversationStore: ConversationStore =
        FileConversationStore(File(context.filesDir, "conversations"))

    init {
        sessionManager.startNewSession()
    }

    /**
     * Answers [userText] in [sessionId]'s conversation: recent
     * history becomes context, the engine is whichever the
     * router verifies live. Throws [EngineException] with
     * [NO_ENGINE_CONNECTED] when no engine truly answers.
     * [userText] must NOT be in the store yet — it is appended
     * to the turns here, not read back.
     */
    suspend fun replyTo(sessionId: String, userText: String): String =
        chat(sessionId, extraUserText = userText)

    /**
     * Answers the session's last stored user message. Callers
     * that already appended the user's message (chat, voice)
     * use this, so the utterance reaches the engine exactly once.
     */
    suspend fun answerLastUserMessage(sessionId: String): String =
        chat(sessionId, extraUserText = null)

    private suspend fun chat(sessionId: String, extraUserText: String?): String {
        val engine = router.activeEngine()
            ?: throw EngineException(NO_ENGINE_CONNECTED)
        val history = conversationStore.messages(sessionId)
            .takeLast(MAX_HISTORY_TURNS)
            .map { message ->
                ChatTurn(
                    role = if (message.author == MessageAuthor.USER) {
                        ChatRole.USER
                    } else {
                        ChatRole.ASSISTANT
                    },
                    text = message.text,
                )
            }
        val turns = listOf(ChatTurn(ChatRole.SYSTEM, SYSTEM_PROMPT)) + history +
            listOfNotNull(extraUserText?.let { ChatTurn(ChatRole.USER, it) })
        return engine.chat(turns)
    }

    companion object {
        const val NO_ENGINE_CONNECTED = "NO_ENGINE_CONNECTED"
        private const val MAX_HISTORY_TURNS = 20

        private const val SYSTEM_PROMPT =
            "You are ALBA, a personal voice and chat assistant. " +
                "Answer in the language the user writes or speaks, including " +
                "Moroccan Darija when they use it. Be warm, direct and concise."

        @Volatile
        private var instance: AppGraph? = null

        fun get(context: Context): AppGraph =
            instance ?: synchronized(this) {
                instance ?: AppGraph(context.applicationContext).also { instance = it }
            }
    }
}
