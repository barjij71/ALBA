package com.alba.gateway

import kotlinx.coroutines.CancellationException

/** A tool implementation the gateway can run. */
fun interface ToolHandler {
    suspend fun run(arguments: Map<String, String>): ToolResult
}

/**
 * [ToolGateway] backed by an explicit registry.
 *
 * Registry mutations and snapshots are synchronized. A handler is always
 * invoked outside the registry lock, so a slow/suspending tool cannot block
 * registration or removal of unrelated tools.
 */
class RegistryToolGateway : ToolGateway {

    private data class Entry(val descriptor: ToolDescriptor, val handler: ToolHandler)

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()

    fun registerTool(descriptor: ToolDescriptor, handler: ToolHandler) {
        require(descriptor.id.isNotBlank()) { "A tool id must not be blank" }
        require(descriptor.displayName.isNotBlank()) { "A tool display name must not be blank" }
        synchronized(lock) {
            entries[descriptor.id] = Entry(descriptor, handler)
        }
    }

    fun unregisterTool(id: String) {
        synchronized(lock) {
            entries.remove(id)
        }
    }

    override fun availableTools(): List<ToolDescriptor> = synchronized(lock) {
        entries.values.map { it.descriptor }
    }

    override suspend fun execute(toolId: String, arguments: Map<String, String>): ToolResult {
        val entry = synchronized(lock) { entries[toolId] }
            ?: return ToolResult.Failure("Unknown tool: $toolId")
        return try {
            entry.handler.run(arguments.toMap())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ToolResult.Failure(
                error.message?.takeIf { it.isNotBlank() }
                    ?: "Tool '$toolId' failed with ${error.javaClass.simpleName}",
            )
        }
    }
}
