package com.example.smartdryingrack.feature.voice

import com.example.smartdryingrack.domain.model.LightingZone
import com.example.smartdryingrack.domain.model.RackMode

/** What a spoken phrase asks for. */
sealed interface VoiceCommand {
    data object Stop : VoiceCommand
    data object Extend : VoiceCommand
    data object Retract : VoiceCommand
    data class Mode(val mode: RackMode) : VoiceCommand
    /** [power] null keeps the current on/off; [brightness] null keeps the current level. */
    data class Lights(val zones: Set<LightingZone>, val power: Boolean?, val brightness: Int?) : VoiceCommand
}

private val ZONE_WORDS: List<Pair<LightingZone, List<String>>> = listOf(
    LightingZone.FRONT to listOf("front", "harap", "harapan"),
    LightingZone.LEFT to listOf("left", "kaliwa"),
    LightingZone.RIGHT to listOf("right", "kanan"),
    LightingZone.BACK to listOf("back", "rear", "likod", "likuran"),
    LightingZone.CR to listOf("cr", "c r", "c.r.", "comfort room", "bathroom", "toilet", "banyo"),
    LightingZone.BALCONY to listOf("balcony", "balkonahe", "terrace")
)
private val LIGHT_WORDS = listOf("light", "lights", "lamp", "lamps", "led", "leds", "ilaw")
private val ALL_WORDS = listOf("all", "every", "everything", "lahat")
private val ON_WORDS = listOf("on", "open", "switch on", "turn on", "buksan", "bukas", "sindihan", "i-on")
private val OFF_WORDS = listOf("off", "close", "switch off", "turn off", "shut", "patayin", "patay", "isara", "i-off")
private val STOP_WORDS = listOf("stop", "halt", "emergency", "freeze", "tigil", "itigil", "hinto")
private val RETRACT_WORDS = listOf("retract", "retrack", "bring in", "pull in", "take in", "rack in", "close the rack",
    "close rack", "ipasok", "pasok", "isilong")
private val EXTEND_WORDS = listOf("extend", "push out", "take out", "rack out", "put out", "open the rack", "open rack",
    "ilabas", "labas")

private fun String.hasWord(word: String) = Regex("(^|[^a-z0-9])" + Regex.escape(word) + "($|[^a-z0-9])").containsMatchIn(this)
private fun String.hasAny(words: List<String>) = words.any { hasWord(it) }

/**
 * Turns one recognised phrase into a command, or null if it is not understood. Matching is
 * deliberately strict: a phrase that could mean two things is rejected rather than guessed.
 */
fun parseVoiceCommand(phrase: String): VoiceCommand? {
    val text = phrase.lowercase().replace(Regex("[,!?]"), " ").replace(Regex("\\s+"), " ").trim()
    if (text.isEmpty()) return null
    // STOP wins over everything else, including a stop said in the middle of another command.
    if (text.hasAny(STOP_WORDS)) return VoiceCommand.Stop

    val zones = ZONE_WORDS.filter { (_, words) -> text.hasAny(words) }.map { it.first }.toSet()
    val aboutLights = text.hasAny(LIGHT_WORDS)
    if (aboutLights) {
        val percent = Regex("(\\d{1,3})\\s*(%|percent|porsyento)?").findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }.firstOrNull { it in 0..100 }
        val on = text.hasAny(ON_WORDS); val off = text.hasAny(OFF_WORDS)
        if (on && off) return null
        val power = when { off -> false; on -> true; percent != null -> percent > 0; else -> return null }
        val target = if (zones.isEmpty() || text.hasAny(ALL_WORDS)) LightingZone.entries.toSet() else zones
        return VoiceCommand.Lights(target, power, if (off) null else percent)
    }

    if (text.hasWord("auto") || text.hasWord("automatic")) return VoiceCommand.Mode(RackMode.AUTO)
    if (text.hasWord("manual")) return VoiceCommand.Mode(RackMode.MANUAL)
    val retract = text.hasAny(RETRACT_WORDS); val extend = text.hasAny(EXTEND_WORDS)
    return when {
        retract && !extend -> VoiceCommand.Retract
        extend && !retract -> VoiceCommand.Extend
        else -> null
    }
}

/** Tries every alternative the recogniser heard, best first. */
fun parseVoiceAlternatives(alternatives: List<String>): VoiceCommand? = alternatives.firstNotNullOfOrNull(::parseVoiceCommand)
