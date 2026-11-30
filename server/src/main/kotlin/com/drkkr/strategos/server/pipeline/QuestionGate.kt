package com.drkkr.strategos.server.pipeline

import com.drkkr.strategos.domain.agent.ModelSketch

/**
 * Asks before scoring when Call 1 says there is not enough to recommend honestly (`enough_to_recommend: false`).
 * The comparison with Claude (30 Nov) showed the cost of skipping this: confident scores built on nothing the person said.
 * Asked at most once per thread, so a person who would rather not answer still gets advice on the next turn.
 */
object QuestionGate {
    /** The lead every gate reply starts with; also how an earlier gate turn is recognised. */
    const val LEAD = "Before I suggest a move, I need to know a little more."
    const val MAX_QUESTIONS = 2

    /** The reply to send instead of a recommendation, or null to go ahead with the engine. */
    fun ask(sketch: ModelSketch, earlierReplies: List<String>, hypothetical: Boolean, holdCourse: Boolean): String? {
        if (sketch.enoughToRecommend != false || hypothetical || holdCourse) return null
        if (earlierReplies.any { it.startsWith(LEAD) }) return null
        val questions = sketch.clarifyingQuestions.map { it.trim() }.filter { it.length > 3 && it.endsWith("?") }
            .distinctBy { it.lowercase() }.take(MAX_QUESTIONS)
        if (questions.isEmpty()) return null
        return buildString {
            append(LEAD)
            if (questions.size == 1) append("\n\n").append(questions.single())
            else questions.forEach { append("\n\n- ").append(it) }
            append("\n\nIf you'd rather not say, tell me and I'll work with what I have.")
        }
    }
}
