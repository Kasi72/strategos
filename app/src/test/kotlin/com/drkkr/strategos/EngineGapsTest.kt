package com.drkkr.strategos

import com.drkkr.strategos.domain.agent.ArgonPrompts
import com.drkkr.strategos.domain.agent.ChangeSetValidator
import com.drkkr.strategos.domain.agent.EngineDirective
import com.drkkr.strategos.domain.agent.EngineDirectiveBuilder
import com.drkkr.strategos.domain.agent.SketchConverter
import com.drkkr.strategos.domain.agent.SketchHuman
import com.drkkr.strategos.domain.agent.SketchParser
import com.drkkr.strategos.domain.human.HumanContext
import com.drkkr.strategos.domain.human.Situation
import com.drkkr.strategos.domain.human.SituationFact
import com.drkkr.strategos.fixtures.Fx
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The engine gaps found by comparing Strategos with Claude on two personal dilemmas (30 Nov, asked for by the user):
 * labels cut mid-sentence, a forced strawman option, and the facts, levers, horizon and hazards that never reached the coach.
 */
class EngineGapsTest {

    // ── Labels ──
    @Test fun aLongLabelIsCutAtAWordAndNeverEndsOnADanglingWord() {
        val long = "Sit down with my friend this weekend and tell him I will help with the deposit only if he joins the program and"
        val padded = long + " keeps going to the weekly meetings with his family for the next six months"
        val cut = SketchConverter.fit(padded)
        assertTrue(cut.length <= ChangeSetValidator.MAX_LABEL)
        val last = cut.substringAfterLast(' ').lowercase()
        assertFalse("ends on \"$last\"", last in setOf("and", "or", "the", "to", "with", "if", "of"))
        assertTrue("cut at a word boundary", padded.startsWith(cut))
        assertEquals("a short label is left alone", "Wait a week", SketchConverter.fit("Wait a week"))
    }

    // ── The extraction prompt ──
    @Test fun thePromptAsksForRealOptionsNotAFixedThreeWithAStrawman() {
        val p = ArgonPrompts.EXTRACTION_PROMPT
        assertTrue(p.contains("2 to 4 real options"))
        assertTrue(p.contains("never add one as a strawman"))
        assertTrue(p.contains("2 or 3 CONTRASTING options"))
        assertFalse(p.contains("exactly 3 options"))
        for (k in listOf("\"facts\"", "\"levers\"", "\"horizon\"", "\"hazards\"")) assertTrue(k, p.contains(k))
        assertTrue(ArgonPrompts.ENGINE_COACH_PROMPT.contains("SITUATION"))
    }

    // ── Facts, levers, horizon, hazards ──
    private val sketch = """{
      "goal":"Help my friend stop drinking","relationship":"friend",
      "people":[{"name":"You","role":"player"},{"name":"Arun","role":"player"}],
      "options":[{"who":"You","do":"Offer help on the condition he sees a doctor","posture":"boundary"},
                 {"who":"Arun","do":"Agree to see a doctor","posture":"receptive"},
                 {"who":"Arun","do":"Refuse and keep drinking","posture":"defensive"}],
      "facts":[{"who":"Arun","fact":"Drinks every night for ten years","kind":"history"},{"who":"Arun","fact":"none","kind":"health"},
               "His wife has stopped talking to him",{"who":"Arun","fact":"drinks every night for ten years","kind":"history"}],
      "levers":["Pay for the clinic","Ask his brother to join","n/a"],
      "horizon":"Lifelong","hazards":["addiction withdrawal","made_up"]}"""

    @Test fun callOneSituationIsReadCleanedAndKept() {
        val ctx = SketchHuman.context(SketchParser.parse(sketch)!!)!!
        assertEquals(listOf(SituationFact("Arun", "Drinks every night for ten years", "history"), SituationFact("", "His wife has stopped talking to him")), ctx.facts)
        assertEquals(listOf("Pay for the clinic", "Ask his brother to join"), ctx.levers)
        assertEquals("lifelong", ctx.horizon)
        assertEquals(listOf("addiction_withdrawal"), ctx.hazards)

        // A later turn adds, it never wipes
        val later = HumanContext(facts = listOf(SituationFact("Arun", "Lost his job in March", "money")), horizon = null)
        val merged = ctx.merge(later)
        assertEquals(3, merged.facts.size)
        assertEquals("Lost his job in March", merged.facts.first().fact)
        assertEquals("lifelong", merged.horizon)
        assertEquals(ctx.levers, merged.levers)
    }

    @Test fun theHorizonSetsTheEnginesDiscountFactorUnlessOneIsAlreadySet() {
        val base = Fx.pd()
        assertNull(EngineDirectiveBuilder.analysisView(base, null, null).discountFactor)
        val lifelong = base.copy(humanContext = HumanContext(horizon = "lifelong"))
        assertEquals(0.95, EngineDirectiveBuilder.analysisView(lifelong, null, null).discountFactor!!, 1e-9)
        assertEquals(0.2, Situation.discountFactor("one_off")!!, 1e-9)
        assertNull(Situation.discountFactor("soon"))
        val set = lifelong.copy(discountFactor = 0.5)
        assertEquals(0.5, EngineDirectiveBuilder.analysisView(set, null, null).discountFactor!!, 1e-9)
    }

    @Test fun theDirectiveCarriesTheSituationOnlyWhenThereIsOne() {
        val d = EngineDirective(
            ready = true, recommendedMove = "Offer help on a condition", recommendedWhy = "", supportingFrameworks = emptyList(), safeFallbackMove = null,
            complementaryMove = null, blockedOrDominatedMoves = emptyList(), dominantDynamic = emptyList(), dynamicLabel = null,
            influencersInPlay = emptyList(), stressVerdict = "ROBUST", stressFlip = null, moveToImplement = "Offer help on a condition")
        assertFalse(d.toJson().containsKey("situation"))
        assertFalse(d.copy(situation = HumanContext(relationship = "friend")).toJson().containsKey("situation"))
        val s = d.copy(situation = HumanContext(facts = listOf(SituationFact("Arun", "Drinks every night", "history")),
            levers = listOf("Pay for the clinic"), horizon = "lifelong", hazards = listOf("addiction_withdrawal"))).toJson()["situation"]!!.jsonObject
        assertEquals("lifelong", s["horizon"]!!.jsonPrimitive.content)
        assertEquals("addiction_withdrawal", s["hazards"]!!.jsonArray.single().jsonPrimitive.content)
        assertTrue(s["levers"]!!.jsonArray.single().jsonPrimitive.content == "Pay for the clinic")
        assertTrue(s["facts"]!!.jsonArray.toString().contains("Drinks every night"))
    }
}
