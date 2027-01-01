package com.example.voiceclicker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import java.util.Locale

class VoiceClickerService : AccessibilityService() {

    private var speechRecognizer: SpeechRecognizer? = null
    private var isVoiceEnabled = false
    private var isListening = false
    private var isReceiverRegistered = false
    private val handler = Handler(Looper.getMainLooper())
    private var lastActionTime = 0L

    private val toggleReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_TOGGLE_VOICE) {
                isVoiceEnabled = intent.getBooleanExtra(EXTRA_ENABLED, false)
                if (isVoiceEnabled) {
                    startListening()
                } else {
                    stopListening()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        registerToggleReceiver()
    }

    private fun registerToggleReceiver() {
        if (isReceiverRegistered) return
        val filter = IntentFilter(ACTION_TOGGLE_VOICE)
        ContextCompat.registerReceiver(
            this,
            toggleReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    private fun startListening() {
        if (!isVoiceEnabled || isListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return

        handler.post {
            if (!isVoiceEnabled || isListening) return@post
            recreateRecognizer()

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            }

            try {
                isListening = true
                speechRecognizer?.startListening(intent)
            } catch (_: Exception) {
                isListening = false
                scheduleRestart(1200L)
            }
        }
    }

    private fun recreateRecognizer() {
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    isListening = false
                }

                override fun onError(error: Int) {
                    isListening = false
                    val delay = when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_CLIENT -> 1200L
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 400L
                        else -> 1000L
                    }
                    scheduleRestart(delay)
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    val matches = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.joinToString(" ")
                        ?.lowercase(Locale.ROOT)
                        .orEmpty()

                    handleVoiceCommand(matches)
                    scheduleRestart(350L)
                }

                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!isVoiceEnabled) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ startListening() }, delayMs)
    }

    private fun stopListening() {
        isVoiceEnabled = false
        isListening = false
        handler.removeCallbacksAndMessages(null)
        handler.post {
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {
            }
            speechRecognizer?.destroy()
            speechRecognizer = null
        }
    }

    private fun handleVoiceCommand(text: String) {
        val now = System.currentTimeMillis()
        if (now - lastActionTime < 700) return

        when {
            containsAny(text, listOf("scroll", "next", "down", "تحت", "اهبط", "هبط", "زيد")) -> {
                lastActionTime = now
                performScrollDown()
            }
            containsAny(text, listOf("like", "heart", "لايك", "قلب", "اعجاب", "عجبني")) -> {
                lastActionTime = now
                performDoubleTapLike()
            }
            containsAny(text, listOf("back", "exit", "ارجع", "ولي", "رجع")) -> {
                lastActionTime = now
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
    }

    private fun containsAny(text: String, keywords: List<String>): Boolean {
        return keywords.any { text.contains(it) }
    }

    private fun performScrollDown() {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val startY = metrics.heightPixels * 0.78f
        val endY = metrics.heightPixels * 0.22f

        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 260))
            .build()

        dispatchGesture(gesture, null, null)
    }

    private fun performDoubleTapLike() {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val y = metrics.heightPixels * 0.5f

        val tap1 = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y + 1f)
        }
        val tap2 = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y + 1f)
        }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(tap1, 0, 60))
            .addStroke(GestureDescription.StrokeDescription(tap2, 140, 60))
            .build()

        dispatchGesture(gesture, null, null)
    }

    override fun onDestroy() {
        stopListening()
        if (isReceiverRegistered) {
            try {
                unregisterReceiver(toggleReceiver)
            } catch (_: Exception) {
            }
            isReceiverRegistered = false
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_TOGGLE_VOICE = "com.example.voiceclicker.TOGGLE_VOICE"
        const val EXTRA_ENABLED = "enabled"
    }
}
