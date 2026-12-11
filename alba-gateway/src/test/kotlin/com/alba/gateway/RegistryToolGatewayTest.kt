package com.alba.gateway

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistryToolGatewayTest {

    @Test
    fun `a new gateway lists zero tools`() {
        val gateway = RegistryToolGateway()
        assertTrue(gateway.availableTools().isEmpty())
    }

    @Test
    fun `executing an unknown tool fails honestly`() = runTest {
        val gateway = RegistryToolGateway()
        val result = gateway.execute("does.not.exist", emptyMap())
        assertTrue(result is ToolResult.Failure)
    }

    @Test
    fun `a registered tool is listed and executable`() = runTest {
        val gateway = RegistryToolGateway()
        gateway.registerTool(ToolDescriptor("echo", "Echo")) { args ->
            ToolResult.Success(args["text"] ?: "")
        }
        assertEquals(listOf("echo"), gateway.availableTools().map { it.id })
        val result = gateway.execute("echo", mapOf("text" to "hello"))
        assertEquals(ToolResult.Success("hello"), result)
    }


    @Test
    fun `handler exceptions become tool failures instead of escaping the gateway`() = runTest {
        val gateway = RegistryToolGateway()
        gateway.registerTool(ToolDescriptor("broken", "Broken")) {
            error("provider unavailable")
        }

        val result = gateway.execute("broken", emptyMap())
        assertEquals(ToolResult.Failure("provider unavailable"), result)
    }

    @Test
    fun `handler cancellation is propagated to the caller`() = runTest {
        val gateway = RegistryToolGateway()
        gateway.registerTool(ToolDescriptor("slow", "Slow")) {
            throw CancellationException("cancelled")
        }

        var propagated = false
        try {
            gateway.execute("slow", emptyMap())
        } catch (_: CancellationException) {
            propagated = true
        }
        assertTrue(propagated)
    }

    @Test
    fun `blank tool ids and names are rejected`() {
        val gateway = RegistryToolGateway()
        var idRejected = false
        var nameRejected = false
        try {
            gateway.registerTool(ToolDescriptor(" ", "Valid")) { ToolResult.Success("") }
        } catch (_: IllegalArgumentException) {
            idRejected = true
        }
        try {
            gateway.registerTool(ToolDescriptor("valid", " ")) { ToolResult.Success("") }
        } catch (_: IllegalArgumentException) {
            nameRejected = true
        }
        assertTrue(idRejected)
        assertTrue(nameRejected)
    }

    @Test
    fun `unregistered tools disappear from the list`() = runTest {
        val gateway = RegistryToolGateway()
        gateway.registerTool(ToolDescriptor("echo", "Echo")) { ToolResult.Success("") }
        gateway.unregisterTool("echo")
        assertTrue(gateway.availableTools().isEmpty())
    }
}
