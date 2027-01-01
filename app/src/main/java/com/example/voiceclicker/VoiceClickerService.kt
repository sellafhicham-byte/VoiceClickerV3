package com.example.voiceclicker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.util.Locale

class VoiceClickerService : AccessibilityService() {

    private var speechRecognizer: SpeechRecognizer? = null
    private var isVoiceEnabled = false
    private var isListening = false
    private var isReceiverRegistered = false
    private val handler = Handler(Looper.getMainLooper())
    private var lastActionTime = 0L

    private var windowManager: WindowManager? = null
    private var badgeView: TextView? = null
    private var touchDotView: View? = null

    private val toggleReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_TOGGLE_VOICE) {
                isVoiceEnabled = intent.getBooleanExtra(EXTRA_ENABLED, false)
                showOverlayBadge(if (isVoiceEnabled) "VOICE: ON" else "VOICE: OFF")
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
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        registerToggleReceiver()
        showOverlayBadge("SERVICE ON")
        showToast("SERVICE CONNECTED")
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
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showOverlayBadge("NO SPEECH")
            showToast("NO SPEECH RECOGNIZER")
            return
        }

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
            } catch (e: Exception) {
                isListening = false
                val msg = "START ERR: ${e.javaClass.simpleName}"
                showOverlayBadge(msg)
                showToast(msg)
                scheduleRestart(1500L)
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
                    val msg = "ERR: $error"
                    showOverlayBadge(msg)
                    showToast(msg)
                    val delay = when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_CLIENT -> 1600L
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 600L
                        else -> 1300L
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

                    if (matches.isNotBlank()) {
                        showOverlayBadge("HEARD: $matches")
                        showToast("HEARD: $matches")
                    }
                    handleVoiceCommand(matches)
                    scheduleRestart(500L)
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
        if (now - lastActionTime < 1400L) return

        when {
            containsAny(text, listOf("scroll", "next", "down", "تحت", "اهبط", "هبط", "زيد")) -> {
                lastActionTime = now
                showOverlayBadge("CMD: SCROLL")
                performScrollOneVideo()
            }
            containsAny(text, listOf("like", "heart", "لايك", "قلب", "اعجاب", "عجبني")) -> {
                lastActionTime = now
                showOverlayBadge("CMD: LIKE")
                performDoubleTapLike()
            }
            containsAny(text, listOf("back", "exit", "ارجع", "ولي", "رجع")) -> {
                lastActionTime = now
                showOverlayBadge("CMD: BACK")
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
    }

    private fun containsAny(text: String, keywords: List<String>): Boolean {
        return keywords.any { text.contains(it) }
    }

    private fun performScrollOneVideo() {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val startY = metrics.heightPixels * 0.68f
        val endY = metrics.heightPixels * 0.38f

        showTouchDot(x, startY)

        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 420))
            .build()

        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                handler.postDelayed({ removeTouchDot() }, 250L)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                removeTouchDot()
            }
        }, null)
    }

    private fun performDoubleTapLike() {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val y = metrics.heightPixels * 0.5f

        showTouchDot(x, y)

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
            .addStroke(GestureDescription.StrokeDescription(tap2, 160, 60))
            .build()

        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                handler.postDelayed({ removeTouchDot() }, 250L)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                removeTouchDot()
            }
        }, null)
    }

    private fun overlayLayoutType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun showOverlayBadge(text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            return
        }
        val wm = windowManager ?: return

        handler.post {
            try {
                if (badgeView == null) {
                    badgeView = TextView(this).apply {
                        setTextColor(Color.WHITE)
                        textSize = 13f
                        setPadding(28, 12, 28, 12)
                        background = GradientDrawable().apply {
                            setColor(Color.parseColor("#CC111111"))
                            cornerRadius = 32f
                        }
                    }
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        overlayLayoutType(),
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        y = 140
                    }
                    wm.addView(badgeView, params)
                }
                badgeView?.text = text
                badgeView?.visibility = View.VISIBLE
                handler.removeCallbacks(hideBadgeRunnable)
                handler.postDelayed(hideBadgeRunnable, 1600L)
            } catch (_: Exception) {
            }
        }
    }

    private val hideBadgeRunnable = Runnable {
        badgeView?.visibility = View.GONE
    }

    private fun showTouchDot(x: Float, y: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            return
        }
        val wm = windowManager ?: return
        val size = 84

        handler.post {
            try {
                removeTouchDot()
                val dot = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#99FFFFFF"))
                        setStroke(5, Color.WHITE)
                    }
                }
                val params = WindowManager.LayoutParams(
                    size,
                    size,
                    overlayLayoutType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    this.x = (x - size / 2f).toInt()
                    this.y = (y - size / 2f).toInt()
                }
                wm.addView(dot, params)
                touchDotView = dot
            } catch (_: Exception) {
            }
        }
    }

    private fun removeTouchDot() {
        val wm = windowManager ?: return
        touchDotView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        touchDotView = null
    }

    private fun showToast(msg: String) {
        handler.post {
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        stopListening()
        removeTouchDot()
        badgeView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
            }
        }
        badgeView = null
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
