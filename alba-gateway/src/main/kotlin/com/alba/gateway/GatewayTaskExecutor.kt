package com.alba.gateway

import com.alba.core.task.AlbaTask
import com.alba.core.task.ExecutionOutcome
import com.alba.core.task.TaskExecutor
import com.alba.core.task.TaskRisk

/**
 * The bridge between ALBA's management engine and her tools.
 *
 * A task's payload names the tool and its arguments:
 * line 1 is the tool id, following lines are key=value pairs.
 * The executor runs the tool through the gateway and maps the
 * result into the engine's outcome, with the tool's output as
 * the "tool_output" evidence the verifier demands — a task can
 * only complete when the tool truly produced output.
 */
class GatewayTaskExecutor(
    private val gateway: ToolGateway,
) : TaskExecutor {

    override suspend fun execute(task: AlbaTask): ExecutionOutcome {
        val (toolId, arguments) = decodePayload(task.payload)
            ?: return ExecutionOutcome(
                success = false,
                failureReason = "the task payload does not name a tool",
            )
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

        /** Encodes a tool call into a task payload. */
        fun encodePayload(toolId: String, arguments: Map<String, String>): String =
            buildString {
                append(toolId)
                for ((k, v) in arguments) {
                    append('\n')
                    append(k)
                    append('=')
                    append(v)
                }
            }

        /** Decodes a payload; null when it names no tool. */
        fun decodePayload(payload: String): Pair<String, Map<String, String>>? {
            val lines = payload.lines()
            val toolId = lines.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val arguments = LinkedHashMap<String, String>()
            for (line in lines.drop(1)) {
                val eq = line.indexOf('=')
                if (eq > 0) {
                    arguments[line.substring(0, eq).trim()] = line.substring(eq + 1)
                }
            }
            return toolId to arguments
        }

        /** The risk a task for [descriptor] must carry. */
        fun riskFor(descriptor: ToolDescriptor): TaskRisk = descriptor.risk

        /** Evidence a tool task must produce to be verified complete. */
        val requiredEvidence: Set<String> = setOf(EVIDENCE_TOOL_OUTPUT)
    }
}
