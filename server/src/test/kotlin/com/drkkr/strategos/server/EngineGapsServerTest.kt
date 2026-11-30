package com.drkkr.strategos.server

import com.drkkr.strategos.domain.agent.SketchParser
import com.drkkr.strategos.domain.agent.XRayGrid
import com.drkkr.strategos.domain.agent.XRayRow
import com.drkkr.strategos.server.pipeline.BriefAssembler
import com.drkkr.strategos.server.pipeline.BriefBranch
import com.drkkr.strategos.server.pipeline.BriefOptionWords
import com.drkkr.strategos.server.pipeline.BriefReply
import com.drkkr.strategos.server.pipeline.BriefTable
import com.drkkr.strategos.server.pipeline.Credibility
import com.drkkr.strategos.server.pipeline.QuestionGate
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

/** The server half of the engine-gaps pack (30 Nov): the question gate and fallback plans that never reward a refusal. */
class EngineGapsServerTest {

    // ── A fallback that keeps the condition ──
    @Test fun aBranchThatDropsTheConditionWhenTheyRefuseIsNotCredible() {
        assertTrue(Credibility.rewardsRefusal("he refuses the clinic", "help him anyway without the condition"))
        assertTrue(Credibility.rewardsRefusal("If she says no", "pay the rent anyway"))
        assertFalse("keeping the condition is fine", Credibility.rewardsRefusal("he refuses the clinic", "keep the offer open, on the same condition"))
        assertFalse("a concession after a yes is fine", Credibility.rewardsRefusal("he agrees", "help him anyway"))
    }

    @Test fun theAssembledBriefDropsBranchesThatRewardRefusal() {
        val rows = listOf(XRayRow("Offer help on a condition", 80, 60, 70), XRayRow("Pay with no condition", 70, 20, 45))
        val table = BriefTable(XRayGrid(rows, bestIndex = 0, robust = true, wellLabel = "Agree", badLabel = "Refuse", odds = 0.5), "x", emptyList())
        val words = BriefReply(recommendation = "Offer help on a condition", why = "It keeps the pressure on.",
            options = rows.map { BriefOptionWords(it.label, listOf("p"), listOf("c")) },
            ifThen = listOf(BriefBranch("he refuses", "help him anyway without the condition"), BriefBranch("he agrees", "book the clinic this week")))
        assertEquals(1, words.branchesRewardingRefusal().size)
        val b = BriefAssembler.assemble(table, words, sure = false)!!
        assertEquals(listOf("book the clinic this week"), b.ifThen.map { it.thenYou })
    }

    // ── Ask before scoring ──
    private fun sketch(enough: Boolean?, questions: List<String>) = SketchParser.parse(buildJsonObject {
        put("goal", "g"); enough?.let { put("enough_to_recommend", it) }
        putJsonArray("clarifying_questions") { questions.forEach { add(it) } }
    }.toString())!!

    @Test fun theGateAsksOnlyWhenCallOneSaysThereIsNotEnoughAndOnlyOnce() {
        val q = listOf("How long has he been drinking?", "Has he tried to stop before?", "Does his family know?")
        val ask = QuestionGate.ask(sketch(false, q), emptyList(), hypothetical = false, holdCourse = false)!!
        assertTrue(ask.startsWith(QuestionGate.LEAD))
        assertTrue(ask.contains(q[0]) && ask.contains(q[1]) && !ask.contains(q[2]))
        assertNull("asked before", QuestionGate.ask(sketch(false, q), listOf("hi", ask), false, false))
        assertNull("enough to go on", QuestionGate.ask(sketch(true, q), emptyList(), false, false))
        assertNull("not said", QuestionGate.ask(sketch(null, q), emptyList(), false, false))
        assertNull("no real question", QuestionGate.ask(sketch(false, listOf("...")), emptyList(), false, false))
        assertNull("a what-if is answered", QuestionGate.ask(sketch(false, q), emptyList(), hypothetical = true, holdCourse = false))
        assertNull("thinking aloud is not interrupted", QuestionGate.ask(sketch(false, q), emptyList(), hypothetical = false, holdCourse = true))
    }

    @Test fun aThinFirstMessageGetsQuestionsAndTheNextTurnGetsAdvice() {
        val thin = Fixtures.personal().replaceFirst("{", """{"enough_to_recommend":false,"clarifying_questions":["What did the fight start over?"],""")
        val app = Fixtures.container(ScriptedLlm(listOf(thin)))
        testApplication {
            application { strategos(app) }
            val first = Json.parseToJsonElement(client.post("/api/chats") {
                contentType(ContentType.Application.Json); setBody("""{"message":"Maya and I fought."}""")
            }.bodyAsText()).jsonObject
            val reply = first["reply"]!!.jsonPrimitive.content
            assertTrue(reply.startsWith(QuestionGate.LEAD) && reply.contains("What did the fight start over?"))
            assertTrue("no move yet", first["directive"] == null || first["directive"] is JsonNull)
            val second = Json.parseToJsonElement(client.post("/api/threads/${first["threadId"]!!.jsonPrimitive.content}/messages") {
                contentType(ContentType.Application.Json); setBody("""{"message":"About the holidays."}""")
            }.bodyAsText()).jsonObject
            assertFalse("asked once only", second["reply"]!!.jsonPrimitive.content.startsWith(QuestionGate.LEAD))
            assertNotNull(second["directive"]!!.jsonObject["moveToImplement"])
        }
        app.close()
    }
}
