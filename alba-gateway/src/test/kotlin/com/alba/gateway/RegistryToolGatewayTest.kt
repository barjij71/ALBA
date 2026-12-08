package com.alba.gateway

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
    fun `unregistered tools disappear from the list`() = runTest {
        val gateway = RegistryToolGateway()
        gateway.registerTool(ToolDescriptor("echo", "Echo")) { ToolResult.Success("") }
        gateway.unregisterTool("echo")
        assertTrue(gateway.availableTools().isEmpty())
    }
}
