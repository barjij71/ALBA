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
import android.content.ContextWrapper
import android.os.BatteryManager
import com.alba.core.approval.ApprovalBroker
import com.alba.core.session.SessionManager
import com.alba.core.task.ResultVerifier
import com.alba.core.task.TaskEngine
import com.alba.gateway.GatewayTaskExecutor
import com.alba.gateway.RegistryToolGateway
import com.alba.gateway.ToolDescriptor
import com.alba.gateway.ToolResult
import com.alba.gateway.tools.CalculatorTool
import com.alba.gateway.tools.TimeTool
import com.alba.memory.ConversationStore
import com.alba.memory.FileConversationStore
import com.alba.memory.MessageAuthor
import java.io.File
import kotlinx.coroutines.flow.first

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

    private val appContext = context.applicationContext

    val vault = KeystoreVault(context)

    private val transport = UrlConnectionTransport()

    /** The user's model choices; engines consult it on every call. */
    val modelStore = com.alba.assistant.settings.ModelStore(context)

    /** ALBA's real voice: Gemini speech synthesis behind the vault key. */
    val geminiSpeech = com.alba.ai.GeminiSpeechSynthesizer(
        apiKeyProvider = { vault.get(KeystoreVault.KEY_GEMINI) },
        transport = transport,
    )

    val registry = EngineRegistry().apply {
        register(
            OpenAiEngine(
                apiKeyProvider = { vault.get(KeystoreVault.KEY_OPENAI) },
                transport = transport,
                modelOverride = { modelStore.modelFor("openai") },
            ),
        )
        register(
            GeminiEngine(
                apiKeyProvider = { vault.get(KeystoreVault.KEY_GEMINI) },
                transport = transport,
                modelOverride = { modelStore.modelFor("gemini") },
            ),
        )
        register(
            com.alba.ai.OpenAiCompatibleEngine(
                id = "groq",
                displayName = "Groq",
                baseUrl = "https://api.groq.com/openai/v1",
                defaultModel = "llama-3.3-70b-versatile",
                apiKeyProvider = { vault.get(KeystoreVault.KEY_GROQ) },
                transport = transport,
                modelOverride = { modelStore.modelFor("groq") },
            ),
        )
        register(
            com.alba.ai.OpenAiCompatibleEngine(
                id = "nvidia",
                displayName = "NVIDIA",
                baseUrl = "https://integrate.api.nvidia.com/v1",
                defaultModel = "meta/llama-3.3-70b-instruct",
                apiKeyProvider = { vault.get(KeystoreVault.KEY_NVIDIA) },
                transport = transport,
                modelOverride = { modelStore.modelFor("nvidia") },
            ),
        )
    }

    val router = EngineRouter(registry)

    val sessionManager = SessionManager()

    /** Conversations persist on disk (Phase 4): they survive restarts. */
    val conversationStore: ConversationStore =
        FileConversationStore(File(context.filesDir, "conversations"))

    /** ALBA's approval boundary — decisions happen in her UI, nowhere else. */
    val approvalBroker = ApprovalBroker()

    /** The tool gateway: every tool ALBA can run, registered explicitly. */
    val toolGateway = RegistryToolGateway().apply {
        registerTool(CalculatorTool.descriptor) { args -> CalculatorTool.evaluate(args) }
        val timeTool = TimeTool()
        registerTool(timeTool.descriptor) { args -> timeTool.run(args) }
        registerTool(ToolDescriptor("device.battery", "Battery level")) {
            val manager = context.getSystemService(ContextWrapper.BATTERY_SERVICE) as? BatteryManager
            val level = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (level < 0) {
                ToolResult.Failure("battery level is not available")
            } else {
                ToolResult.Success("Battery is at $level%")
            }
        }
    }

    /** The management engine: sole execution authority for tool tasks. */
    val taskEngine = TaskEngine(
        executor = GatewayTaskExecutor(toolGateway),
        approvals = approvalBroker,
        verifier = ResultVerifier(),
    )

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

    /**
     * Runs a recognized tool command through the management
     * engine — TaskEngine is the only path, approvals included —
     * and returns its verified output as the reply. Returns null
     * when the words are conversation, not a command. Throws
     * [TOOL_APPROVAL_REQUIRED] when a sensitive tool parks at
     * the approval boundary, so the surface can say so honestly
     * instead of chatting around the gate.
     */
    suspend fun toolReplyFor(sessionId: String, userText: String): String? {
        val call = com.alba.gateway.ToolCommandParser.parse(userText) ?: return null
        val descriptor = toolGateway.availableTools().firstOrNull { it.id == call.toolId }
            ?: return null
        val task = taskEngine.submit(
            sessionId = sessionId,
            title = descriptor.displayName,
            risk = GatewayTaskExecutor.riskFor(descriptor),
            requiredEvidence = GatewayTaskExecutor.requiredEvidence,
            payload = GatewayTaskExecutor.payloadFor(call.toolId, call.arguments),
        )
        taskEngine.processQueue()
        val finished = taskEngine.tasks
            .first { list ->
                list.firstOrNull { it.id == task.id }?.state in TERMINAL_TASK_STATES
            }
            .first { it.id == task.id }
        return when (finished.state) {
            com.alba.core.task.TaskState.COMPLETED ->
                finished.resultText ?: appContext.getString(R.string.chat_tool_failed)
            com.alba.core.task.TaskState.WAITING_APPROVAL ->
                throw EngineException(TOOL_APPROVAL_REQUIRED)
            else ->
                finished.detail ?: appContext.getString(R.string.chat_tool_failed)
        }
    }

    private suspend fun chat(sessionId: String, extraUserText: String?): String {
        // Tool commands execute before any engine is consulted:
        // «احسبي 6×7» is a task, not a conversation topic. This
        // single funnel serves both chat and voice.
        val lastUserText = extraUserText
            ?: conversationStore.messages(sessionId)
                .lastOrNull { it.author == MessageAuthor.USER }?.text
        if (lastUserText != null) {
            toolReplyFor(sessionId, lastUserText)?.let { return it }
        }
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
        const val TOOL_APPROVAL_REQUIRED = "TOOL_APPROVAL_REQUIRED"

        private val TERMINAL_TASK_STATES = setOf(
            com.alba.core.task.TaskState.COMPLETED,
            com.alba.core.task.TaskState.FAILED,
            com.alba.core.task.TaskState.CANCELLED,
            com.alba.core.task.TaskState.WAITING_APPROVAL,
        )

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
