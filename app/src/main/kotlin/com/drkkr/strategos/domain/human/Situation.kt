package com.drkkr.strategos.domain.human

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One fact about a person in the situation that fits no other field ("has hemophilia A", "rent is two months behind"). */
@Serializable
data class SituationFact(val who: String, val fact: String, val kind: String = "other")

/**
 * Extraction rule 27: the facts, levers, time horizon and hazards of a situation. The 3x2 game cannot hold them, so before
 * this they were dropped on the way to the engine (the comparison with Claude on 30 Nov: hemophilia, a seized two-wheeler and
 * a retired couple's budget never reached the coach). Everything here is read from Call 1 and cleaned in Kotlin; nothing is
 * invented, and the coach sees it only through the directive's `situation` block.
 */
object Situation {
    val KINDS = setOf("health", "history", "money", "family", "constraint", "other")
    val HORIZONS = listOf("one_off", "months", "years", "lifelong")
    val HAZARDS = setOf("medical", "addiction_withdrawal", "legal", "financial", "violence")
    const val FACTS_MAX = 12
    const val LEVERS_MAX = 8
    private const val TEXT_MAX = 160

    /** Facts from Call 1's raw `facts`: objects {who, fact, kind} or bare strings; blanks and placeholders dropped. */
    fun facts(raw: JsonElement?): List<SituationFact> {
        val items = when (raw) { is JsonArray -> raw; null -> return emptyList(); else -> JsonArray(listOf(raw)) }
        return items.mapNotNull { e ->
            when (e) {
                is JsonPrimitive -> text(e.contentOrNull)?.let { SituationFact("", it) }
                is JsonObject -> text((e["fact"] as? JsonPrimitive)?.contentOrNull ?: (e["text"] as? JsonPrimitive)?.contentOrNull)?.let { f ->
                    val who = (e["who"] as? JsonPrimitive)?.contentOrNull?.trim()?.take(40).orEmpty()
                    val kind = (e["kind"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()?.takeIf { it in KINDS } ?: "other"
                    SituationFact(who, f, kind)
                }
                else -> null
            }
        }.distinctBy { key(it.fact) }.take(FACTS_MAX)
    }

    fun levers(raw: List<String>): List<String> = raw.mapNotNull(::text).distinctBy(::key).take(LEVERS_MAX)
    fun horizon(raw: String?): String? = raw?.trim()?.lowercase()?.replace('-', '_')?.replace(' ', '_')?.takeIf { it in HORIZONS }
    fun hazards(raw: List<String>): List<String> = raw.mapNotNull { it.trim().lowercase().replace(' ', '_').takeIf { h -> h in HAZARDS } }.distinct()

    /**
     * The engine's discount factor for a horizon: how much the future counts against today. A lifelong tie makes a short-term
     * cost (gossip, an awkward talk) small next to what is at stake over the years; a one-off deal does not.
     */
    fun discountFactor(horizon: String?): Double? = when (horizon) {
        "one_off" -> 0.2
        "months" -> 0.6
        "years" -> 0.85
        "lifelong" -> 0.95
        else -> null
    }

    fun unionFacts(newer: List<SituationFact>, older: List<SituationFact>): List<SituationFact> =
        (newer + older).distinctBy { key(it.fact) }.take(FACTS_MAX)

    fun union(newer: List<String>, older: List<String>, max: Int): List<String> = (newer + older).distinctBy(::key).take(max)

    private val placeholders = setOf("", "none", "n/a", "null", "unknown", "...", "string", "text")
    private fun text(s: String?): String? = s?.trim()?.take(TEXT_MAX)?.takeIf { key(it) !in placeholders }
    private fun key(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")
}
