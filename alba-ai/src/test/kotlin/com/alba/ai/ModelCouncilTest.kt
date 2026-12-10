package com.alba.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCouncilTest {

    private class StubEngine(
        override val id: String,
        private val answer: String?,
    ) : ConversationalEngine {
        override val displayName: String = id
        override val model: String = "stub-model"
        override suspend fun probe(): Boolean = true
        override suspend fun chat(turns: List<ChatTurn>): String =
            answer ?: throw EngineException("down")
    }

    private val question = listOf(ChatTurn(ChatRole.USER, "Is the sky blue?"))

    @Test
    fun `substantially agreeing answers read as agreement`() = runBlocking {
        val result = ModelCouncil.ask(
            listOf(
                StubEngine("a", "Yes, the sky appears blue because air scatters blue sunlight"),
                StubEngine("b", "The sky appears blue because the air scatters sunlight, mostly blue"),
            ),
            question,
        )
        assertEquals(CouncilVerdict.AGREEMENT, result.verdict)
        assertEquals(2, result.answers.size)
        assertTrue(result.failedEngines.isEmpty())
    }

    @Test
    fun `materially different answers are flagged as disagreement`() = runBlocking {
        val result = ModelCouncil.ask(
            listOf(
                StubEngine("a", "Yes, the sky appears blue because air scatters blue sunlight"),
                StubEngine("b", "No. Photosynthesis in ocean algae paints the atmosphere green"),
            ),
            question,
        )
        assertEquals(CouncilVerdict.DISAGREEMENT, result.verdict)
        // Both answers survive, attributed — never silently resolved.
        assertEquals(listOf("a", "b"), result.answers.map { it.engineId })
    }

    @Test
    fun `a failing member is named and the rest still answer`() = runBlocking {
        val result = ModelCouncil.ask(
            listOf(
                StubEngine("a", "The sky appears blue because air scatters blue sunlight"),
                StubEngine("broken", null),
                StubEngine("c", "Air scatters sunlight so the sky appears blue"),
            ),
            question,
        )
        assertEquals(listOf("broken"), result.failedEngines)
        assertEquals(2, result.answers.size)
        assertEquals(CouncilVerdict.AGREEMENT, result.verdict)
    }

    @Test
    fun `fewer than two answers is honestly no council`() = runBlocking {
        val result = ModelCouncil.ask(
            listOf(StubEngine("a", "only voice"), StubEngine("broken", null)),
            question,
        )
        assertEquals(CouncilVerdict.NO_COUNCIL, result.verdict)
        assertEquals(1, result.answers.size)
    }
}
