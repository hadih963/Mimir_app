package com.hadih963.mimir

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Something that can press remote buttons: the real ESP32, or the practice one. */
interface Hub {
    fun buttons(): List<RemoteButton>
    fun press(press: Press)
}

class EspHub(address: String) : Hub {
    private val base = "http://" + address.trim().removePrefix("http://").trimEnd('/')

    override fun buttons(): List<RemoteButton> {
        val codes = request("$base/api/codes").getJSONArray("codes")
        return List(codes.length()) {
            val code = codes.getJSONObject(it)
            RemoteButton(code.getString("device"), code.getString("button"))
        }
    }

    override fun press(press: Press) {
        val body = JSONObject()
            .put("device", press.button.device).put("button", press.button.name).put("times", press.times)
        request("$base/api/send", body, "X-Mimir" to "1")
    }
}

/** Pretends to be the ESP32, so the app can be tried before the parts arrive. */
object PracticeHub : Hub {
    override fun buttons() = listOf(
        "stereo" to "power", "stereo" to "volume_up", "stereo" to "volume_down", "stereo" to "mute",
        "tv" to "power", "tv" to "volume_up", "tv" to "volume_down", "light" to "on", "light" to "off",
    ).map { (device, name) -> RemoteButton(device, name) }

    override fun press(press: Press) = Unit
}

/** GET without a body, POST with one. Throws IOException with a readable message. */
fun request(url: String, body: JSONObject? = null, header: Pair<String, String>? = null): JSONObject {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 5_000
        connection.readTimeout = 20_000
        header?.let { (name, value) -> connection.setRequestProperty(name, value) }
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val ok = connection.responseCode in 200..299
        val text = (if (ok) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (ok && json != null) return json
        // The ESP32 puts its message at the top, Gemini inside "error".
        val message = (json?.optJSONObject("error") ?: json)?.optString("message").orEmpty()
        throw IOException(message.ifEmpty { "Unexpected answer (${connection.responseCode})" })
    } finally {
        connection.disconnect()
    }
}
