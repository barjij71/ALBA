package com.alba.gateway

import com.alba.core.approval.ApprovalBroker
import com.alba.core.approval.ApprovalDecision
import com.alba.core.task.ResultVerifier
import com.alba.core.task.TaskEngine
import com.alba.core.task.TaskRisk
import com.alba.core.task.TaskState
import com.alba.gateway.tools.CalculatorTool
import com.alba.gateway.tools.TimeTool
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayToolsTest {

    @Test
    fun `the calculator evaluates real arithmetic`() {
        fun calc(expr: String) = CalculatorTool.evaluate(mapOf("expression" to expr))
        assertEquals(ToolResult.Success("14"), calc("2 + 3 * 4"))
        assertEquals(ToolResult.Success("20"), calc("(2 + 3) * 4"))
        assertEquals(ToolResult.Success("2.5"), calc("10 / 4"))
        assertEquals(ToolResult.Success("-3"), calc("-7 + 4"))
        assertEquals(ToolResult.Success("1"), calc("10 % 3"))
    }

    @Test
    fun `the calculator refuses what is not arithmetic`() {
        val byZero = CalculatorTool.evaluate(mapOf("expression" to "1 / 0"))
        assertTrue(byZero is ToolResult.Failure)
        val junk = CalculatorTool.evaluate(mapOf("expression" to "delete all files"))
        assertTrue(junk is ToolResult.Failure)
        val empty = CalculatorTool.evaluate(emptyMap())
        assertTrue(empty is ToolResult.Failure)
    }

    @Test
    fun `the time tool formats the injected clock and zone`() {
        val tool = TimeTool(
            clock = { 1_700_000_000_000L }, // 2023-11-14T22:13:20Z
            defaultZone = { ZoneId.of("UTC") },
        )
        val result = tool.run(emptyMap())
        assertTrue(result is ToolResult.Success)
        assertTrue((result as ToolResult.Success).output.contains("2023-11-14 22:13"))
        val bad = tool.run(mapOf("zone" to "Nowhere/Special"))
        assertTrue(bad is ToolResult.Failure)
    }

    private fun gatewayWithTools(): RegistryToolGateway {
        val gateway = RegistryToolGateway()
        gateway.registerTool(CalculatorTool.descriptor) { args -> CalculatorTool.evaluate(args) }
        val time = TimeTool()
        gateway.registerTool(time.descriptor) { args -> time.run(args) }
        return gateway
    }

    @Test
    fun `a tool task completes through the engine with verified evidence`() = runBlocking {
        val engine = TaskEngine(
            executor = GatewayTaskExecutor(gatewayWithTools()),
            approvalBroker = ApprovalBroker(),
            verifier = ResultVerifier(),
        )
        val task = engine.submit(
            sessionId = "s1",
            title = "calc",
            risk = TaskRisk.READ_ONLY,
            requiredEvidence = GatewayTaskExecutor.requiredEvidence,
            payload = GatewayTaskExecutor.encodePayload(
                "calc.evaluate",
                mapOf("expression" to "6 * 7"),
            ),
        )
        engine.processQueue()
        val done = engine.tasks.value.first { it.id == task.id }
        assertEquals(TaskState.COMPLETED, done.state)
        assertEquals("42", done.resultText)
    }

    @Test
    fun `an unknown tool fails the task honestly`() = runBlocking {
        val engine = TaskEngine(
            executor = GatewayTaskExecutor(gatewayWithTools()),
            approvalBroker = ApprovalBroker(),
            verifier = ResultVerifier(),
        )
        val task = engine.submit(
            sessionId = "s1",
            title = "nope",
            risk = TaskRisk.READ_ONLY,
            requiredEvidence = GatewayTaskExecutor.requiredEvidence,
            payload = GatewayTaskExecutor.encodePayload("no.such.tool", emptyMap()),
        )
        engine.processQueue()
        val done = engine.tasks.value.first { it.id == task.id }
        assertEquals(TaskState.FAILED, done.state)
        assertTrue(done.detail!!.contains("Unknown tool"))
    }

    @Test
    fun `a sensitive tool task parks at approval and runs only after it`() = runBlocking {
        val gateway = RegistryToolGateway()
        var ran = false
        gateway.registerTool(
            ToolDescriptor("test.sensitive", "Sensitive", TaskRisk.SENSITIVE),
        ) {
            ran = true
            ToolResult.Success("did the sensitive thing")
        }
        val broker = ApprovalBroker()
        val engine = TaskEngine(
            executor = GatewayTaskExecutor(gateway),
            approvalBroker = broker,
            verifier = ResultVerifier(),
        )
        val task = engine.submit(
            sessionId = "s1",
            title = "sensitive",
            risk = GatewayTaskExecutor.riskFor(
                gateway.availableTools().first { it.id == "test.sensitive" },
            ),
            requiredEvidence = GatewayTaskExecutor.requiredEvidence,
            payload = GatewayTaskExecutor.encodePayload("test.sensitive", emptyMap()),
        )
        val processing = async { engine.processQueue() }
        // Wait until the task is parked at the approval boundary.
        repeat(100) {
            if (engine.tasks.value.first { it.id == task.id }.state == TaskState.WAITING_APPROVAL) {
                return@repeat
            }
            delay(10)
        }
        assertEquals(
            TaskState.WAITING_APPROVAL,
            engine.tasks.value.first { it.id == task.id }.state,
        )
        assertTrue(!ran)
        val pending = broker.pendingFor(task.id)!!
        broker.decide(pending.id, ApprovalDecision.APPROVED)
        processing.await()
        assertTrue(ran)
        assertEquals(
            TaskState.COMPLETED,
            engine.tasks.value.first { it.id == task.id }.state,
        )
        Unit
    }
}
