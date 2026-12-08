package com.alba.gateway

import com.alba.core.task.TaskRisk

/** Describes one tool the gateway can execute. */
data class ToolDescriptor(
    val id: String,
    val displayName: String,
    /** SENSITIVE tools park at ALBA's approval boundary before running. */
    val risk: TaskRisk = TaskRisk.READ_ONLY,
)

/** Outcome of a tool execution attempt. */
sealed interface ToolResult {
    data class Success(val output: String) : ToolResult
    data class Failure(val reason: String) : ToolResult
}

/**
 * The gateway through which ALBA reaches phone capabilities and tools.
 *
 * All execution passes alba-core's approval boundary before reaching this
 * gateway; the gateway itself only runs what has been approved.
 */
interface ToolGateway {
    /** Tools currently registered and executable. Possibly empty. */
    fun availableTools(): List<ToolDescriptor>

    /** Executes the tool [toolId] with [arguments]. Unknown ids fail honestly. */
    suspend fun execute(toolId: String, arguments: Map<String, String>): ToolResult
}
