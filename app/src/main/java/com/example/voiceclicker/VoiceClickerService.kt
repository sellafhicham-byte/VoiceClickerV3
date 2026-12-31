package com.example.voiceclicker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.DisplayMetrics
import android.view.accessibility.AccessibilityEvent
import java.util.Locale

class VoiceClickerService : AccessibilityService() {

    private var speechRecognizer: SpeechRecognizer? = null
    private var isVoiceEnabled = false
    private val handler = Handler(Looper.getMainLooper())
    private var lastActionTime = 0L

    private val toggleReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == "com.example.voiceclicker.TOGGLE_VOICE") {
                isVoiceEnabled = intent.getBooleanExtra("enabled", false)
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
        val filter = IntentFilter("com.example.voiceclicker.TOGGLE_VOICE")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(toggleReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(toggleReceiver, filter)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return

        handler.post {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) = Unit
                        override fun onBeginningOfSpeech() = Unit
                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() = Unit

                        override fun onError(error: Int) {
                            if (isVoiceEnabled) {
                                handler.postDelayed({ startListening() }, 500)
                            }
                        }

                        override fun onResults(results: Bundle?) {
                            val matches = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.joinToString(" ")
                                ?.lowercase(Locale.ROOT)
                                .orEmpty()

                            handleVoiceCommand(matches)

                            if (isVoiceEnabled) {
                                handler.postDelayed({ startListening() }, 250)
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) = Unit
                        override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    })
                }
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-DZ")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }

            try {
                speechRecognizer?.startListening(intent)
            } catch (_: Exception) {
            }
        }
    }

    private fun stopListening() {
        handler.removeCallbacksAndMessages(null)
        handler.post {
            speechRecognizer?.stopListening()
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
        val metrics = getDisplayMetrics()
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
        val metrics = getDisplayMetrics()
        val x = metrics.widthPixels * 0.5f
        val y = metrics.heightPixels * 0.5f

        val tap1 = Path().apply { moveTo(x, y) }
        val tap2 = Path().apply { moveTo(x, y) }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(tap1, 0, 60))
            .addStroke(GestureDescription.StrokeDescription(tap2, 140, 60))
            .build()

        dispatchGesture(gesture, null, null)
    }

    private fun getDisplayMetrics(): DisplayMetrics {
        return resources.displayMetrics
    }

    override fun onDestroy() {
        stopListening()
        try {
            unregisterReceiver(toggleReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
