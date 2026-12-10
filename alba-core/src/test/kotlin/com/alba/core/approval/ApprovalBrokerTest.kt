package com.alba.core.approval

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalBrokerTest {

    @Test
    fun `a request suspends until decided and the pending list shows it`() = runBlocking {
        val broker = ApprovalBroker()
        val decision = async { broker.request("task-1", "send file", "to a@b.c") }

        repeat(100) { if (broker.pending.value.isNotEmpty()) return@repeat; yield(); delay(5) }
        assertEquals(1, broker.pending.value.size)
        val pending = broker.pending.value.single()
        assertEquals("task-1", pending.taskId)
        assertEquals(pending, broker.pendingFor("task-1"))

        assertTrue(broker.decide(pending.id, ApprovalDecision.APPROVED))
        assertEquals(ApprovalDecision.APPROVED, decision.await())
        assertTrue(broker.pending.value.isEmpty())
    }

    @Test
    fun `deciding an unknown or settled id changes nothing`() = runBlocking {
        val broker = ApprovalBroker()
        assertFalse(broker.decide("no-such-id", ApprovalDecision.APPROVED))

        val decision = async { broker.request("task-9", "wipe", "") }
        repeat(100) { if (broker.pending.value.isNotEmpty()) return@repeat; yield(); delay(5) }
        val id = broker.pending.value.single().id
        assertTrue(broker.decide(id, ApprovalDecision.DENIED))
        assertFalse(broker.decide(id, ApprovalDecision.APPROVED))
        assertEquals(ApprovalDecision.DENIED, decision.await())
    }

    @Test
    fun `cancelling a request resolves its waiter as denied`() = runBlocking {
        val broker = ApprovalBroker()
        val decision = async { broker.request("task-2", "install", "") }
        repeat(100) { if (broker.pending.value.isNotEmpty()) return@repeat; yield(); delay(5) }
        val id = broker.pending.value.single().id

        assertTrue(broker.cancel(id))
        assertEquals(ApprovalDecision.DENIED, decision.await())
        assertTrue(broker.pending.value.isEmpty())
    }

    @Test
    fun `a waiter cancelled while parked leaves no zombie behind`() = runBlocking {
        val broker = ApprovalBroker()
        val waiting = async { broker.request("task-zombie", "routine", "") }
        repeat(100) { if (broker.pending.value.isNotEmpty()) return@repeat; yield(); delay(5) }
        assertEquals(1, broker.pending.value.size)

        waiting.cancel()
        repeat(100) { if (broker.pending.value.isEmpty()) return@repeat; yield(); delay(5) }
        assertTrue(
            "a cancelled waiter's card must be swept, not left tappable-but-dead",
            broker.pending.value.isEmpty(),
        )
        assertTrue(waiting.isCancelled)
    }

    @Test
    fun `request ids are unique across requests`() = runBlocking {
        val broker = ApprovalBroker()
        val first = async { broker.request("t1", "a", "") }
        val second = async { broker.request("t2", "b", "") }
        repeat(100) { if (broker.pending.value.size == 2) return@repeat; yield(); delay(5) }

        val ids = broker.pending.value.map { it.id }
        assertEquals(2, ids.toSet().size)
        ids.forEach { broker.decide(it, ApprovalDecision.APPROVED) }
        assertEquals(ApprovalDecision.APPROVED, first.await())
        assertEquals(ApprovalDecision.APPROVED, second.await())
    }
}
