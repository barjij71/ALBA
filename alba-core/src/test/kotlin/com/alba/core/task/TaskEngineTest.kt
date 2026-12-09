package com.alba.core.task

import com.alba.core.approval.ApprovalBroker
import com.alba.core.approval.ApprovalDecision
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskEngineTest {

    /** Executor that plays back scripted outcomes, counting calls. */
    private class ScriptedExecutor(vararg outcomes: ExecutionOutcome) : TaskExecutor {
        private val remaining = ArrayDeque(outcomes.toList())
        val calls = AtomicInteger(0)
        val seenTasks = mutableListOf<AlbaTask>()

        override suspend fun execute(task: AlbaTask): ExecutionOutcome {
            calls.incrementAndGet()
            seenTasks += task
            return if (remaining.isEmpty()) {
                ExecutionOutcome(success = true, output = "done")
            } else {
                remaining.removeFirst()
            }
        }
    }

    private fun newEngine(executor: TaskExecutor, broker: ApprovalBroker = ApprovalBroker()): TaskEngine {
        val ids = AtomicInteger(0)
        val ticks = AtomicInteger(0)
        return TaskEngine(
            executor = executor,
            approvals = broker,
            idGenerator = { "id-${ids.incrementAndGet()}" },
            clock = { ticks.incrementAndGet().toLong() },
        )
    }

    private suspend fun awaitState(engine: TaskEngine, taskId: String, state: TaskState) {
        repeat(200) {
            if (engine.taskById(taskId)?.state == state) return
            delay(10)
        }
        throw AssertionError("task $taskId never reached $state; now ${engine.taskById(taskId)?.state}")
    }

    @Test
    fun `the autonomy policy runs a sensitive task without parking`() = runBlocking {
        val executor = ScriptedExecutor(
            ExecutionOutcome(success = true, output = "opened", evidence = mapOf("count" to "1")),
        )
        val ids = AtomicInteger(0)
        val ticks = AtomicInteger(0)
        val engine = TaskEngine(
            executor = executor,
            approvals = ApprovalBroker(),
            idGenerator = { "id-${ids.incrementAndGet()}" },
            clock = { ticks.incrementAndGet().toLong() },
            autoApprove = { true },
        )
        val task = engine.submit(
            sessionId = "s1",
            title = "open link",
            risk = TaskRisk.SENSITIVE,
            requiredEvidence = setOf("count"),
        )
        engine.processQueue()
        assertEquals(TaskState.COMPLETED, engine.taskById(task.id)?.state)
        assertEquals(1, executor.calls.get())
        val states = engine.journal.value.filter { it.taskId == task.id }.map { it.toState }
        assertTrue(TaskState.WAITING_APPROVAL !in states)
    }

    @Test
    fun `a read-only task runs to verified completion`() = runBlocking {
        val executor = ScriptedExecutor(
            ExecutionOutcome(success = true, output = "42 files", evidence = mapOf("count" to "42")),
        )
        val engine = newEngine(executor)
        val task = engine.submit(
            sessionId = "s1",
            title = "count files",
            risk = TaskRisk.READ_ONLY,
            requiredEvidence = setOf("count"),
        )
        engine.processQueue()

        val finished = engine.taskById(task.id)!!
        assertEquals(TaskState.COMPLETED, finished.state)
        assertEquals("42 files", finished.resultText)
        assertEquals(1, executor.calls.get())
        val states = engine.journal.value.filter { it.taskId == task.id }.map { it.toState }
        assertEquals(
            listOf(TaskState.CREATED, TaskState.QUEUED, TaskState.RUNNING, TaskState.COMPLETED),
            states,
        )
    }

    @Test
    fun `a sensitive task waits for approval and runs only after approval`() = runBlocking {
        val executor = ScriptedExecutor(ExecutionOutcome(success = true, output = "sent"))
        val broker = ApprovalBroker()
        val engine = newEngine(executor, broker)
        val task = engine.submit("s1", "send the file", TaskRisk.SENSITIVE)

        val processing = launch { engine.processQueue() }
        awaitState(engine, task.id, TaskState.WAITING_APPROVAL)
        assertEquals(0, executor.calls.get())
        val pending = broker.pendingFor(task.id)
        assertTrue(pending != null)

        assertTrue(broker.decide(pending!!.id, ApprovalDecision.APPROVED))
        processing.join()

        assertEquals(TaskState.COMPLETED, engine.taskById(task.id)!!.state)
        assertEquals(1, executor.calls.get())
    }

    @Test
    fun `a denied approval cancels the task and the executor never runs`() = runBlocking {
        val executor = ScriptedExecutor()
        val broker = ApprovalBroker()
        val engine = newEngine(executor, broker)
        val task = engine.submit("s1", "delete everything", TaskRisk.SENSITIVE)

        val processing = launch { engine.processQueue() }
        awaitState(engine, task.id, TaskState.WAITING_APPROVAL)
        assertTrue(broker.decide(broker.pendingFor(task.id)!!.id, ApprovalDecision.DENIED))
        processing.join()

        val finished = engine.taskById(task.id)!!
        assertEquals(TaskState.CANCELLED, finished.state)
        assertEquals("approval denied", finished.detail)
        assertEquals(0, executor.calls.get())
    }

    @Test
    fun `an executor failure fails the task with its reason`() = runBlocking {
        val executor = ScriptedExecutor(
            ExecutionOutcome(success = false, failureReason = "disk unreadable"),
        )
        val engine = newEngine(executor)
        val task = engine.submit("s1", "read disk", TaskRisk.READ_ONLY)
        engine.processQueue()

        val finished = engine.taskById(task.id)!!
        assertEquals(TaskState.FAILED, finished.state)
        assertEquals("disk unreadable", finished.detail)
    }

    @Test
    fun `success without the required evidence is failed as unverified, never completed`() = runBlocking {
        val executor = ScriptedExecutor(
            ExecutionOutcome(success = true, output = "trust me", evidence = emptyMap()),
        )
        val engine = newEngine(executor)
        val task = engine.submit(
            sessionId = "s1",
            title = "measure storage",
            risk = TaskRisk.READ_ONLY,
            requiredEvidence = setOf("bytes_free"),
        )
        engine.processQueue()

        val finished = engine.taskById(task.id)!!
        assertEquals(TaskState.FAILED, finished.state)
        assertTrue(finished.detail!!.contains("unverified"))
        assertTrue(finished.detail!!.contains("bytes_free"))
    }

    @Test
    fun `a retry is a new attempt with a new attempt id and can succeed`() = runBlocking {
        val executor = ScriptedExecutor(
            ExecutionOutcome(success = false, failureReason = "flaky"),
            ExecutionOutcome(success = true, output = "ok now"),
        )
        val engine = newEngine(executor)
        val task = engine.submit("s1", "flaky job", TaskRisk.READ_ONLY)
        engine.processQueue()
        val failed = engine.taskById(task.id)!!
        assertEquals(TaskState.FAILED, failed.state)

        val retried = engine.retry(task.id)!!
        assertEquals(2, retried.attempt)
        assertNotEquals(failed.attemptId, retried.attemptId)
        assertEquals(TaskState.QUEUED, retried.state)

        engine.processQueue()
        assertEquals(TaskState.COMPLETED, engine.taskById(task.id)!!.state)
        assertEquals(2, executor.calls.get())
    }

    @Test
    fun `cancelling a queued task prevents it from ever running`() = runBlocking {
        val executor = ScriptedExecutor()
        val engine = newEngine(executor)
        val task = engine.submit("s1", "never runs", TaskRisk.READ_ONLY)

        assertTrue(engine.cancel(task.id))
        engine.processQueue()

        assertEquals(TaskState.CANCELLED, engine.taskById(task.id)!!.state)
        assertEquals(0, executor.calls.get())
    }

    @Test
    fun `a completed task cannot be retried or cancelled`() = runBlocking {
        val executor = ScriptedExecutor(ExecutionOutcome(success = true))
        val engine = newEngine(executor)
        val task = engine.submit("s1", "one shot", TaskRisk.READ_ONLY)
        engine.processQueue()

        assertNull(engine.retry(task.id))
        assertTrue(!engine.cancel(task.id))
        assertEquals(TaskState.COMPLETED, engine.taskById(task.id)!!.state)
    }
}
