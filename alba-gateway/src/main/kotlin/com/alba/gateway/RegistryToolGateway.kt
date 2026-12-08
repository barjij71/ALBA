package com.alba.gateway

/** A tool implementation the gateway can run. */
fun interface ToolHandler {
    suspend fun run(arguments: Map<String, String>): ToolResult
}

/**
 * [ToolGateway] backed by an explicit registry.
 *
 * Phase 0: the registry starts empty, so [availableTools] truthfully lists
 * zero tools. Real tools are registered in Phase 5, each behind approvals.
 */
class RegistryToolGateway : ToolGateway {

    private data class Entry(val descriptor: ToolDescriptor, val handler: ToolHandler)

    private val entries = LinkedHashMap<String, Entry>()

    fun registerTool(descriptor: ToolDescriptor, handler: ToolHandler) {
        entries[descriptor.id] = Entry(descriptor, handler)
    }

    fun unregisterTool(id: String) {
        entries.remove(id)
    }

    override fun availableTools(): List<ToolDescriptor> = entries.values.map { it.descriptor }

    override suspend fun execute(toolId: String, arguments: Map<String, String>): ToolResult {
        val entry = entries[toolId] ?: return ToolResult.Failure("Unknown tool: $toolId")
        return entry.handler.run(arguments)
    }
}
