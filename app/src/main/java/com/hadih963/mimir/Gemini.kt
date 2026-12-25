package com.hadih963.mimir

import org.json.JSONArray
import org.json.JSONObject

private const val GEMINI_URL =
    "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"

/** What Gemini wants: something to say, buttons to press, or both. */
data class Answer(val text: String, val presses: List<Press>)

/** Asks Gemini about anything parseCommand did not understand. */
fun askGemini(key: String, question: String, buttons: List<RemoteButton>, url: String = GEMINI_URL): Answer {
    val instructions = """
        You are Mimir, a voice assistant in Hadi's home. Your answer is read out loud: use one or two
        short sentences, no markdown, in the language of the question. Call press_button only when he
        asks to control something. These are the only buttons:
        ${buttons.joinToString { "${it.device}/${it.name}" }.ifEmpty { "none, the ESP32 is off or has learned nothing yet" }}.
        If the button he needs is not there, say so.
    """.trimIndent()

    fun text(value: String) = JSONArray().put(JSONObject().put("text", value))
    fun field(type: String, options: List<String>? = null) = JSONObject().put("type", type)
        .apply { if (!options.isNullOrEmpty()) put("enum", JSONArray(options)) }

    val pressButton = JSONObject()
        .put("name", "press_button")
        .put("description", "Presses a remote control button at home.")
        .put("parameters", JSONObject()
            .put("type", "object")
            .put("properties", JSONObject()
                .put("device", field("string", buttons.map { it.device }.distinct()))
                .put("button", field("string", buttons.map { it.name }.distinct()))
                .put("times", field("integer")))
            .put("required", JSONArray(listOf("device", "button"))))

    // shortcut: every question stands alone, send earlier turns too once follow-up questions matter
    val body = JSONObject()
        .put("systemInstruction", JSONObject().put("parts", text(instructions)))
        .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", text(question))))
        .put("tools", JSONArray().put(
            JSONObject().put("functionDeclarations", JSONArray().put(pressButton))))

    return readAnswer(request(url, body, "x-goog-api-key" to key), buttons)
}

private fun readAnswer(response: JSONObject, buttons: List<RemoteButton>): Answer {
    val parts = response.optJSONArray("candidates")?.optJSONObject(0)
        ?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
    val text = StringBuilder()
    val presses = mutableListOf<Press>()
    for (i in 0 until parts.length()) {
        val part = parts.getJSONObject(i)
        if (!part.optBoolean("thought")) text.append(part.optString("text"))
        val args = part.optJSONObject("functionCall")?.optJSONObject("args") ?: continue
        // Never trust the model's words: only press buttons that really exist.
        val button = buttons.find { it.device == args.optString("device") && it.name == args.optString("button") }
        if (button != null) presses += Press(button, args.optInt("times", 1).coerceIn(1, 10))
    }
    return Answer(text.toString().trim(), presses)
}
