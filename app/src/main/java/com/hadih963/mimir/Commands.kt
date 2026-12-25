package com.hadih963.mimir

/** One button the ESP32 has learned, like stereo / volume_up. */
data class RemoteButton(val device: String, val name: String) {
    override fun toString() = "$device $name".replace('_', ' ')
}

data class Press(val button: RemoteButton, val times: Int = 1)

private val fillers = setOf(
    "hey", "mimir", "please", "can", "could", "you", "the", "my", "it", "a", "an", "bit", "little",
    "make", "press", "button", "by", "times", "time", "to", "now",
)

private val numbers = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")

private val deviceNames = mapOf(
    "stereo" to listOf("sound system", "stereo", "speakers", "music", "sound"),
    "tv" to listOf("television", "tv"),
    "light" to listOf("lights", "light", "lamp"),
)

/** What people say -> button names to look for, best match first. */
private val phrases = buildMap {
    fun say(vararg names: String, words: List<String>) = words.forEach { put(it, names.toList()) }
    say("volume_up", words = listOf("volume up", "turn volume up", "turn up volume", "turn up", "up", "louder"))
    say("volume_down", words = listOf(
        "volume down", "turn volume down", "turn down volume", "turn down", "down", "quieter", "softer"))
    say("mute", words = listOf("mute", "unmute"))
    say("power_on", "on", "power", words = listOf("on", "turn on", "switch on", "power on"))
    say("power_off", "off", "power", words = listOf("off", "turn off", "switch off", "power off"))
}

/**
 * Understands simple commands without AI. Returns null when any word is left over,
 * so "don't turn on the tv" goes to Gemini instead of turning the TV on.
 */
fun parseCommand(text: String, buttons: List<RemoteButton>): List<Press>? {
    val parts = text.lowercase().split(Regex("\\b(?:and|then)\\b")).filter { it.isNotBlank() }
    return parts.map { parseOne(it, buttons) ?: return null }.ifEmpty { null }
}

private fun parseOne(text: String, buttons: List<RemoteButton>): Press? {
    var times = 1
    val words = text.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it !in fillers }.filter {
        val number = it.toIntOrNull() ?: (numbers.indexOf(it) + 1)
        if (number > 0) times = number
        number <= 0
    }
    if (times > 10) return null  // the ESP32 allows 10 at most
    var rest = " ${words.joinToString(" ")} "

    val device = buttons.map { it.device }.distinct().firstOrNull { device ->
        val names = deviceNames[device].orEmpty() + device.replace('_', ' ')
        val said = names.firstOrNull { " $it " in rest } ?: return@firstOrNull false
        rest = rest.replaceFirst(" $said ", " ")
        true
    }
    rest = rest.trim()

    val wanted = phrases[rest] ?: listOf(rest.replace(' ', '_'))
    if (device == null) {
        // "louder" without a device means the stereo. "Off" is too vague to guess.
        if (wanted.first() !in listOf("volume_up", "volume_down", "mute")) return null
        val matches = buttons.filter { it.name == wanted.first() }
        return (matches.find { it.device == "stereo" } ?: matches.singleOrNull())?.let { Press(it, times) }
    }
    return wanted.firstNotNullOfOrNull { name -> buttons.find { it.device == device && it.name == name } }
        ?.let { Press(it, times) }
}
