package com.hadih963.mimir

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture

class MimirTest {
    private val buttons = PracticeHub.buttons()
    private fun parse(text: String) = parseCommand(text, buttons)?.joinToString { "${it.button} x${it.times}" }

    @Test fun simpleCommands() {
        assertEquals("tv power x1", parse("Hey Mimir, turn on the TV"))
        assertEquals("stereo volume up x3", parse("stereo volume up three times"))
        assertEquals("stereo volume up x1", parse("make it a bit louder"))
        assertEquals("tv volume down x5", parse("Turn the TV down by 5"))
        assertEquals("light off x1", parse("lights off please"))
        assertEquals("tv power x1, stereo volume up x2", parse("TV on and sound system up 2"))
    }

    @Test fun unclearCommandsAreLeftToGemini() {
        listOf("don't turn on the tv", "how loud is the tv", "off", "tv and stereo", "volume up 50", "", "الضوء")
            .forEach { assertNull(it, parse(it)) }
    }

    @Test fun espHubPressesAButton() {
        val seen = serve(200, """{"ok":true,"message":"Sent"}""") { url ->
            EspHub(url).press(Press(RemoteButton("stereo", "mute"), 2))
        }
        assertTrue(seen.startsWith("POST /api/send "))
        assertTrue("X-Mimir: 1" in seen)
        val body = JSONObject(seen.substringAfter("\r\n\r\n"))
        assertEquals("mute", body.getString("button"))
        assertEquals(2, body.getInt("times"))
    }

    @Test fun espHubPassesOnTheError() {
        serve(404, """{"ok":false,"message":"I don't know tv / netflix"}""") { url ->
            val error = assertThrows(IOException::class.java) { EspHub(url).press(Press(buttons[0])) }
            assertEquals("I don't know tv / netflix", error.message)
        }
    }

    @Test fun geminiMayOnlyPressRealButtons() {
        val seen = serve(200, """{"candidates":[{"content":{"parts":[{"text":"Sure."},
            {"functionCall":{"name":"press_button","args":{"device":"light","button":"off","times":99}}},
            {"functionCall":{"name":"press_button","args":{"device":"oven","button":"on"}}}]}}]}""") { url ->
            assertEquals(Answer("Sure.", listOf(Press(RemoteButton("light", "off"), 10))),
                askGemini("secret", "it's too bright", buttons, url))
        }
        assertTrue("x-goog-api-key: secret" in seen)
        assertTrue("secret" !in seen.substringBefore("\r\n"))
    }

    /** A tiny web server that answers one request and returns what it received. */
    private fun serve(status: Int, answer: String, call: (String) -> Unit): String {
        ServerSocket(0).use { server ->
            val seen = CompletableFuture.supplyAsync {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val head = generateSequence { reader.readLine().ifEmpty { null } }.joinToString("\r\n")
                    val size = Regex("Content-Length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                    val body = CharArray(size).also { var n = 0; while (n < size) n += reader.read(it, n, size - n) }
                    socket.getOutputStream().write(
                        "HTTP/1.1 $status X\r\nContent-Length: ${answer.length}\r\nConnection: close\r\n\r\n$answer".toByteArray())
                    "$head\r\n\r\n${String(body)}"
                }
            }
            call("http://127.0.0.1:${server.localPort}")
            return seen.get()
        }
    }
}
