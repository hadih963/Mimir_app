package com.hadih963.mimir

import android.Manifest.permission.RECORD_AUDIO
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), RecognitionListener {
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private val practice get() = prefs.getBoolean("practice", true)
    private val address get() = prefs.getString("address", "").orEmpty()
    private val key get() = prefs.getString("key", "").orEmpty()

    private val background = Executors.newSingleThreadExecutor()  // network calls may not block the screen
    private lateinit var voice: TextToSpeech
    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    private val status by lazy { findViewById<TextView>(R.id.status) }
    private val input by lazy { findViewById<EditText>(R.id.input) }
    private val talk by lazy { findViewById<Button>(R.id.talk) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.main)
        // shortcut: English only, add a language setting when Arabic or Dutch is needed
        voice = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) voice.language = Locale.US }
        talk.setOnClickListener { if (listening) recognizer?.stopListening() else listen() }
        findViewById<Button>(R.id.send).setOnClickListener { sendTyped() }
        input.setOnEditorActionListener { _, _, _ -> sendTyped(); true }
        findViewById<Button>(R.id.settings).setOnClickListener { showSettings() }
        showReady()
        addLine("Hi, I'm Mimir. Try \"stereo volume up three times\".", mine = false)
    }

    override fun onDestroy() {
        background.shutdownNow()
        recognizer?.destroy()
        voice.shutdown()
        super.onDestroy()
    }

    // ---- Understanding and doing ----

    private fun sendTyped() {
        val text = input.text.toString().trim()
        input.text.clear()
        if (text.isNotEmpty()) handle(text)
    }

    private fun handle(text: String) {
        addLine(text, mine = true)
        status.text = "Thinking"
        background.execute {
            val reply = try {
                answer(text)
            } catch (e: IOException) {
                "That didn't work. ${e.message}"
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                addLine(reply, mine = false)
                voice.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "reply")
                showReady()
            }
        }
    }

    /** Runs in the background. First the free local commands, then Gemini. */
    private fun answer(text: String): String {
        if (!practice && address.isBlank()) return "Add the ESP32 address in Settings first."
        val hub = if (practice) PracticeHub else EspHub(address)
        // Gemini can still chat while the ESP32 is off.
        val found = runCatching { hub.buttons() }
        val buttons = found.getOrDefault(emptyList())

        parseCommand(text, buttons)?.let { return pressAll(hub, it) }
        if (key.isBlank()) {
            if (found.isFailure) return "I can't reach the ESP32."
            return "I don't know that command. Add a Gemini key in Settings for harder questions."
        }
        val answer = askGemini(key, text, buttons)
        val done = if (answer.presses.isEmpty()) "" else pressAll(hub, answer.presses)
        return answer.text.ifEmpty { done }.ifEmpty { "I have no answer to that." }
    }

    private fun pressAll(hub: Hub, presses: List<Press>): String {
        presses.forEach(hub::press)
        return presses.joinToString(", ", postfix = ".") {
            if (it.times == 1) "${it.button}" else "${it.button}, ${it.times} times"
        }.replaceFirstChar(Char::uppercase)
    }

    // ---- Listening ----

    private fun listen() {
        if (checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED) {
            requestPermissions(arrayOf(RECORD_AUDIO), 1)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "No speech service on this phone. Install or enable the Google app."
            return
        }
        voice.stop()  // otherwise Mimir hears itself
        val recognizer = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            it.setRecognitionListener(this)
            recognizer = it
        }
        recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        listening = true
        talk.text = "Listening"
    }

    private fun stopListening() {
        listening = false
        talk.text = "Talk"
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (results.firstOrNull() == PERMISSION_GRANTED) listen()
        else status.text = "Allow the microphone for Mimir in Android settings, or type instead."
    }

    override fun onPartialResults(results: Bundle?) {
        status.text = heard(results)
    }

    override fun onResults(results: Bundle?) {
        stopListening()
        val text = heard(results)
        if (text.isEmpty()) status.text = "I didn't hear anything." else handle(text)
    }

    override fun onError(error: Int) {
        stopListening()
        status.text = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't hear anything."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech needs internet."
            else -> "Speech failed (error $error). Try again."
        }
    }

    private fun heard(results: Bundle?) =
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    override fun onReadyForSpeech(params: Bundle?) { status.text = "Speak now" }
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(volume: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onEvent(type: Int, params: Bundle?) = Unit

    // ---- Screen ----

    private fun showReady() {
        status.text = if (practice) "Practice mode: nothing is really pressed" else "Ready"
    }

    private fun addLine(text: String, mine: Boolean) {
        val gap = (8 * resources.displayMetrics.density).toInt()
        val line = TextView(this)
        line.text = text
        line.textSize = 17f
        line.setTextColor(getColor(android.R.color.white))
        line.setPadding(gap * 2, gap, gap * 2, gap)
        if (!mine) line.setBackgroundResource(R.drawable.bubble)
        val params = LinearLayout.LayoutParams(-2, -2)
        params.gravity = if (mine) Gravity.END else Gravity.START
        params.bottomMargin = gap
        findViewById<LinearLayout>(R.id.log).addView(line, params)
        val scroll = findViewById<ScrollView>(R.id.scroll)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN); input.requestFocus() }
    }

    private fun showSettings() {
        val view = layoutInflater.inflate(R.layout.settings, null)
        val practiceBox = view.findViewById<Switch>(R.id.practice).apply { isChecked = practice }
        val addressBox = view.findViewById<EditText>(R.id.address).apply { setText(address) }
        val keyBox = view.findViewById<EditText>(R.id.key).apply { setText(key) }
        AlertDialog.Builder(this).setTitle("Settings").setView(view)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putBoolean("practice", practiceBox.isChecked)
                    .putString("address", addressBox.text.toString().trim())
                    .putString("key", keyBox.text.toString().trim())
                    .apply()
                showReady()
            }.show()
    }
}
