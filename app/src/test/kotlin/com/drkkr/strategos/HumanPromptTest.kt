package com.drkkr.strategos

import com.drkkr.strategos.domain.agent.ArgonPrompts
import com.drkkr.strategos.domain.agent.SketchHuman
import com.drkkr.strategos.domain.agent.SketchParser
import com.drkkr.strategos.domain.human.HumanVocab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Human Layer, HL1.4: extraction prompt rules 19-22. */
class HumanPromptTest {
    private val p = ArgonPrompts.EXTRACTION_PROMPT

    /** Length of EXTRACTION_PROMPT on integration/kasi-engine-testing before this branch. */
    private val OLD_LENGTH = 9386

    @Test
    fun TC_HL_PROMPT_01_everyVocabularyWordIsSpelledOut() {
        val vocabularies = mapOf(
            "relationship" to HumanVocab.RELATIONSHIP, "power.relative" to HumanVocab.POWER_RELATIVE,
            "dependence" to HumanVocab.DEPENDENCE, "alternative" to HumanVocab.ALTERNATIVE, "setting" to HumanVocab.SETTING,
            "status_quo_for_them" to HumanVocab.STATUS_QUO_FOR_THEM, "deadline" to HumanVocab.DEADLINE,
            "their_vulnerable" to HumanVocab.VULNERABLE, "your_state" to HumanVocab.YOUR_STATE, "their_state" to HumanVocab.THEIR_STATE,
            "option_tags" to HumanVocab.OPTION_TAGS, "their_tactics" to HumanVocab.THEIR_TACTICS
        )
        for ((name, words) in vocabularies) for (w in words) assertTrue("prompt is missing $name word '$w'", p.contains(w))
        assertTrue(p.contains("only if the user says so"))
        for (rule in 19..22) assertTrue("rule $rule", p.contains("\n$rule. "))
    }

    @Test
    fun TC_HL_PROMPT_02_growthStaysWithinTheAgreedBudget() {
        val growth = p.length - OLD_LENGTH
        // BLUEPRINT-QUESTION (resolved by the user): STEPS asks for <= 1,200 chars of growth AND every closed vocabulary spelled
        // out; the vocabularies alone are ~850 chars. The user accepted a larger prompt (1,600), then 1,800 in hl1.5 for short
        // definitions of the ambiguous tags and the "only if the user said it" guards. Restoring the schema keys (below) after the
        // live replay showed the model had stopped filling them took it to ~1,880, so the limit was 1,900; the safety wording added to rule 9 in HL5.2 (controlling money, cutting you off from friends or family, intimidation) took it to 2,000. hl3.6 added `last_attempt_tags` (one rule sentence and one schema key, +133 chars), so the limit is 2,133 (2,000 + exactly that growth; actual 2,093). hl3.7 added the corrects_them wording for last_attempt_tags and "in any language" in rule 9 (+85 chars), so the limit is 2,218 (actual 2,178). Negotiation Numbers ng5 (CP-N, a Call 1 exception the user allowed) added two
        // sentences to rule 18 (if_no_deal is never the walk-away line; their_limit is never their current quote) (+224 chars), so the limit is 2,442 (actual 2,402).
        // Power Mode PM3.1 added probes_you to their_tactics, the user_asks_for rule and its schema key (+249 chars, the one HL limit that step may raise), so the limit is 2,691 (actual 2,651). pm4.5 rewrote rules 18 and 19 so each side is explicit and renamed their_alternative to their_if_no_deal in `negotiation`, folding in the two ng5 sentences: -15 chars, so the limit stays 2,691 (actual 2,636).
        // pm4.6 added a one-line worked example of the sides to rule 19 (+135 chars), so the limit is 2,826 (actual 2,771).
        // pm6.1 added "(them, not who they care for)" to their_vulnerable in rule 20 (+30 chars), so the limit is 2,856 (actual 2,801).
        // Intent Dispatch id1.2 replaced rule 4's 0–10 sentence with the label wording and wrote the example's 36 scores as quoted
        // labels (+370 chars), so the limit is 3,226 (actual 3,171).
        // Intent Dispatch id2.1 added rule 23 (the intent list with an example phrase each, "a hypothetical ONLY under what_if")
        // and the schema keys intent, intent_detail, what_if (+479 chars), so the limit is 3,705 (actual 3,650). CP-I2 asked rule 23 to
        // copy the matching option's wording into move_a/move_b/move (+26 chars), so the limit is 3,731 (actual 3,676).
        // The stage guard (7 Nov, asked for by the user) added rules 24 STEP UP and 25 RULED OUT and listed steps_up/not_yet in rule 22
        // (+547 chars), so the limit is 4,278. Companion mode (7 Nov, asked for by the user) added "thinking_aloud" to rule 16 and
        // rule 2's "word each from what the user said" (+446 chars), so the limit is 4,724.
        // Merging main's day-to-day pack into engine-integration (8 Nov, asked for by the user): rule 2's negotiation and workplace
        // examples (+456), rule 6's NEGOTIATION / PRINCIPAL_AGENT / COORDINATION / COMMITMENT_PROBLEM archetypes (+551), rule 26
        // DOMAIN (+449) and the schema's "domain" key (+27), +1,483 chars, so the limit is 6,207. Main's ORDINAL PAYOFFS rule was
        // not taken (rule 4 asks for labels).
        // FinCorp polish (8 Nov, asked for by the user): rule 2 copies the user's figures, durations and terms word for word
        // (+152 chars), so the limit is 6,359.
        // Looping thread (13 Nov, from the user's own test): rule 23 says rehearsing a coming step is standard, not
        // plan_ahead (+152 chars), so the limit is 6,511.
        // Opt-in words (21 Nov, asked for by the user): rule 23's `script` intent for "what should I say?" (+143 chars), so the
        // limit is 6,654.
        // Engine gaps (30 Nov, asked for by the user after comparing answers with Claude): rule 2 asks for 2 to 4 real options with
        // no strawman "reactive" one and 2 or 3 replies for the other player, rules 3, 4 and 11 follow it, and rule 27 FACTS AND
        // LEVERS with the facts/levers/horizon/hazards schema keys (+1,222 chars), so the limit is 7,876.
        assertTrue("prompt grew by $growth chars", growth in 1..7876)
    }

    @Test
    fun TC_HL_PROMPT_03_theSchemaExampleStillParsesAndSaysNothingAboutAnyStory() {
        val example = p.substring(p.indexOf("JSON SCHEMA:") + "JSON SCHEMA:".length)
        val sk = SketchParser.parse(example)
        assertNotNull(sk)
        // Every new key must stay in the example: when relationship, status_quo and the states were trimmed out of it (hl1.5), the
        // live model stopped returning them altogether.
        for (k in listOf("relationship", "power", "status_quo", "your_state", "their_state", "option_tags", "their_tactics"))
            assertTrue("schema example is missing \"$k\"", example.contains("\"$k\""))
        assertNull(SketchHuman.context(sk!!))                    // nothing for the model to copy into a real story
        assertTrue(SketchHuman.optionTags(sk).isEmpty())
        assertEquals(3, sk.options.count { it.owner == "You" })  // the existing example is untouched
    }

    @Test
    fun TC_HL_PROMPT_04_existingRulesAreUntouched() {
        for (needle in listOf("18. NEGOTIATION FACTS", "17. ENOUGH TO RECOMMEND", "STAGE PROGRESSION", "THIRD-PARTY REQUESTS", "Do NOT give advice"))
            assertTrue(needle, p.contains(needle))
    }

    @Test
    fun TC_HL_PROMPT_05_ambiguousTagsAreDefinedAndSoftFieldsAreGuarded() {
        for (needle in listOf(
            "never an apology",                                   // corrects_them
            "says what will happen unless they object",           // sets_default
            "done today",                                         // immediate
            "cannot be undone",                                   // irreversible
            "they lose something they have",                      // asks_them_to_give_up
            "others see or hear it",                         // public
            "deliberate or repeated",                             // their_tactics
            "not one delay or quiet moment",
            "only when the user doubts the deadline",             // artificial_deadline
            "a real constraint goes here",
            "ONLY if the user said them"                          // alternatives, setting, dependence
        )) assertTrue("prompt should contain: $needle", p.contains(needle))
    }
}
