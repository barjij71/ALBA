package com.alba.gateway

import com.alba.core.task.AlbaTask
import com.alba.core.task.ExecutionOutcome
import com.alba.core.task.TaskExecutor
import com.alba.core.task.TaskRisk

/**
 * The bridge between ALBA's management engine and her tools.
 *
 * A task's payload map names the tool under [PAYLOAD_TOOL_KEY];
 * every other entry is one tool argument. The executor runs
 * the tool through the gateway and maps the result into the
 * engine's outcome, with the tool's output as the "tool_output"
 * evidence the verifier demands — a task can only complete
 * when the tool truly produced output.
 */
class GatewayTaskExecutor(
    private val gateway: ToolGateway,
) : TaskExecutor {

    override suspend fun execute(task: AlbaTask): ExecutionOutcome {
        val toolId = task.payload[PAYLOAD_TOOL_KEY]?.takeIf { it.isNotBlank() }
            ?: return ExecutionOutcome(
                success = false,
                failureReason = "the task payload does not name a tool",
            )
        val arguments = task.payload - PAYLOAD_TOOL_KEY
        return when (val result = gateway.execute(toolId, arguments)) {
            is ToolResult.Success -> ExecutionOutcome(
                success = true,
                output = result.output,
                evidence = mapOf(EVIDENCE_TOOL_OUTPUT to result.output),
            )
            is ToolResult.Failure -> ExecutionOutcome(
                success = false,
                failureReason = result.reason,
            )
        }
    }

    companion object {
        const val EVIDENCE_TOOL_OUTPUT = "tool_output"
        const val PAYLOAD_TOOL_KEY = "tool"

        /** Builds the task payload for one tool call. */
        fun payloadFor(toolId: String, arguments: Map<String, String>): Map<String, String> =
            mapOf(PAYLOAD_TOOL_KEY to toolId) + arguments

        /** The risk a task for [descriptor] must carry. */
        fun riskFor(descriptor: ToolDescriptor): TaskRisk = descriptor.risk

        /** Evidence a tool task must produce to be verified complete. */
        val requiredEvidence: Set<String> = setOf(EVIDENCE_TOOL_OUTPUT)
    }
}
