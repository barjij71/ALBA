package com.alba.ai

/** One council member's answer, attributed to its engine. */
data class CouncilAnswer(
    val engineId: String,
    val displayName: String,
    val text: String,
)

/** How the council's answers stand to each other. */
enum class CouncilVerdict {
    /** Every answering member substantially agrees. */
    AGREEMENT,

    /** Members materially disagree — flagged, never hidden. */
    DISAGREEMENT,

    /** Fewer than two members answered; no verdict exists. */
    NO_COUNCIL,
}

data class CouncilResult(
    val answers: List<CouncilAnswer>,
    val verdict: CouncilVerdict,
    /** Engines that were asked but failed, by display name. */
    val failedEngines: List<String>,
)

/**
 * The model council (Phase 15, approved feature 24): the same
 * question goes to several probe-verified engines, every
 * answer is attributed, and disagreement is flagged — never
 * silently resolved by picking a winner. The verdict is
 * deterministic: normalized content-word overlap between
 * answers, no model judging the models.
 */
object ModelCouncil {

    /** Overlap at or above this reads as substantial agreement. */
    const val AGREEMENT_THRESHOLD = 0.35

    suspend fun ask(
        engines: List<ConversationalEngine>,
        turns: List<ChatTurn>,
    ): CouncilResult {
        val answers = mutableListOf<CouncilAnswer>()
        val failed = mutableListOf<String>()
        for (engine in engines) {
            try {
                val text = engine.chat(turns)
                if (text.isBlank()) {
                    failed += engine.displayName
                } else {
                    answers += CouncilAnswer(engine.id, engine.displayName, text)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += engine.displayName
            }
        }
        val verdict = when {
            answers.size < 2 -> CouncilVerdict.NO_COUNCIL
            answers.zipWithNext().all { (a, b) -> overlap(a.text, b.text) >= AGREEMENT_THRESHOLD } &&
                overlap(answers.first().text, answers.last().text) >= AGREEMENT_THRESHOLD ->
                CouncilVerdict.AGREEMENT
            else -> CouncilVerdict.DISAGREEMENT
        }
        return CouncilResult(answers, verdict, failed)
    }

    /** Jaccard overlap of normalized content words, 0.0–1.0. */
    fun overlap(a: String, b: String): Double {
        val wordsA = contentWords(a)
        val wordsB = contentWords(b)
        if (wordsA.isEmpty() || wordsB.isEmpty()) return 0.0
        val intersection = wordsA.intersect(wordsB).size
        val union = wordsA.union(wordsB).size
        return intersection.toDouble() / union.toDouble()
    }

    private fun contentWords(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .toSet()
}
