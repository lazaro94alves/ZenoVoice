package com.lazaro.zenovoice

import android.app.Notification
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.content.Intent
import android.provider.Settings
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue

class WhatsAppNotificationService : NotificationListenerService(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private val speechQueue = ConcurrentLinkedQueue<String>()
    private var isSpeaking = false
    private var lastSender = ""
    private var lastMessageTime = 0L
    private var lastNotificationKey = ""
    private var lastNotificationTimestamp = 0L
    private val mainHandler = Handler(Looper.getMainLooper())
    private var floatingView: View? = null
    private var windowManager: WindowManager? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        tts = TextToSpeech(this, this, "com.google.android.tts")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isTtsReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post { showFloatingBar() }
                }
                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        isSpeaking = false
                        if (speechQueue.isEmpty()) {
                            hideFloatingBar()
                        } else {
                            mainHandler.postDelayed({ processNextInQueue() }, 1500L)
                        }
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        isSpeaking = false
                        hideFloatingBar()
                    }
                }
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "ACTION_TEST_VOICE" -> {
                val text = intent.getStringExtra("text") ?: "ZenoVoice active"
                speechQueue.add(text)
                if (!isSpeaking) processNextInQueue()
            }
            "ACTION_STOP_ALL" -> stopAndClearAll()
        }
        return START_STICKY
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") return

        val prefs = getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        val expiryMillis = prefs.getLong("flutter.expiry_millis", 0L)
        if (System.currentTimeMillis() > expiryMillis) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: return

        if (title.isEmpty() || text.isEmpty()) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val dedupKey = "$pkg|$title|$text"
        val now = System.currentTimeMillis()
        if (dedupKey == lastNotificationKey && (now - lastNotificationTimestamp) < 2500L) return
        lastNotificationKey = dedupKey
        lastNotificationTimestamp = now

        val lowerText = text.lowercase()
        val isStatusReaction = lowerText.contains("reagiu") || lowerText.contains("reacted") ||
            lowerText.contains("reaccionó") || lowerText.contains("curtiu seu status") ||
            lowerText.contains("liked your status") || lowerText.contains("le gustó tu estado")
        if (isStatusReaction) return

        val isGroup = title.contains(":") || extras.getBoolean("android.isGroupConversation", false)
        if (isGroup) return

        val lang = prefs.getString("flutter.app_lang", "en") ?: "en"
        val isUnknown = isUnknownPhoneNumber(title)
        val isVideoCall = lowerText.contains("vídeo") || lowerText.contains("video")
        val isVoiceCall = !isVideoCall && (lowerText.contains("chamada de voz") ||
            lowerText.contains("voice call") || lowerText.contains("llamada") ||
            lowerText.contains("ligação"))

        val spokenText = buildSpokenPhrase(lang, title, text, isUnknown, isVoiceCall, isVideoCall, now)
        if (spokenText.isEmpty()) return

        val delay = if (isVoiceCall || isVideoCall) 2200L else 1600L
        mainHandler.postDelayed({
            waitForRingtoneAndSpeak(spokenText)
        }, delay)
    }

    private fun isUnknownPhoneNumber(title: String): Boolean {
        val cleaned = title.replace(Regex("[+\\s\\-()\\u200E\\u200F]"), "")
        return cleaned.length >= 7 && cleaned.all { it.isDigit() }
    }

    private fun buildSpokenPhrase(
        lang: String, title: String, text: String,
        isUnknown: Boolean, isVoiceCall: Boolean, isVideoCall: Boolean, now: Long
    ): String {
        val sameSenderRecently = (title == lastSender) && ((now - lastMessageTime) < 15000L)
        lastSender = title
        lastMessageTime = now

        if (isUnknown) {
            return when (lang) {
                "pt" -> when {
                    isVideoCall -> "Um número desconhecido fez uma ligação de vídeo no WhatsApp."
                    isVoiceCall -> "Um número desconhecido te ligou no WhatsApp."
                    else -> "Um número desconhecido te enviou uma mensagem no WhatsApp."
                }
                "es" -> when {
                    isVideoCall -> "Un número desconocido hizo una videollamada en WhatsApp."
                    isVoiceCall -> "Un número desconocido te llamó en WhatsApp."
                    else -> "Un número desconocido te envió un mensaje en WhatsApp."
                }
                else -> when {
                    isVideoCall -> "An unknown number made a video call on WhatsApp."
                    isVoiceCall -> "An unknown number called you on WhatsApp."
                    else -> "An unknown number sent you a message on WhatsApp."
                }
            }
        }
        return when (lang) {
            "pt" -> when {
                isVideoCall -> "Ligação de vídeo de $title no WhatsApp."
                isVoiceCall -> "Ligação de voz de $title no WhatsApp."
                sameSenderRecently -> text
                else -> "Mensagem de $title: $text"
            }
            "es" -> when {
                isVideoCall -> "Videollamada de $title en WhatsApp."
                isVoiceCall -> "Llamada de $title en WhatsApp."
                sameSenderRecently -> text
                else -> "Mensaje de $title: $text"
            }
            else -> when {
                isVideoCall -> "Video call from $title on WhatsApp."
                isVoiceCall -> "Voice call from $title on WhatsApp."
                sameSenderRecently -> text
                else -> "Message from $title: $text"
            }
        }
    }

    private fun waitForRingtoneAndSpeak(phrase: String) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (am.mode == AudioManager.MODE_RINGTONE || am.mode == AudioManager.MODE_IN_COMMUNICATION) {
            mainHandler.postDelayed({ waitForRingtoneAndSpeak(phrase) }, 1000L)
            return
        }
        speechQueue.add(phrase)
        if (!isSpeaking) processNextInQueue()
    }

    private fun processNextInQueue() {
        val nextPhrase = speechQueue.poll() ?: run {
            hideFloatingBar()
            return
        }
        if (!isTtsReady || tts == null) return

        val prefs = getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        val lang = prefs.getString("flutter.app_lang", "en") ?: "en"
        val locale = when (lang) {
            "pt" -> Locale("pt", "BR")
            "es" -> Locale("es", "ES")
            else -> Locale.US
        }
        tts?.language = locale
        tts?.setPitch(1.05f)
        tts?.setSpeechRate(1.0f)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        tts?.setAudioAttributes(attrs)

        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        }
        isSpeaking = true
        tts?.speak(nextPhrase, TextToSpeech.QUEUE_FLUSH, params, "zeno_${System.currentTimeMillis()}")
    }

    private fun stopAndClearAll() {
        speechQueue.clear()
        tts?.stop()
        isSpeaking = false
        hideFloatingBar()
    }

    private fun showFloatingBar() {
        if (floatingView != null || !Settings.canDrawOverlays(this)) return
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(36, 20, 28, 20)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#075E54"))
                cornerRadius = 60f
                setStroke(3, Color.parseColor("#25D366"))
            }
        }
        val label = TextView(this).apply {
            text = "🔊  ZenoVoice  •  •••"
            setTextColor(Color.WHITE)
            textSize = 14f
        }
        val closeBtn = TextView(this).apply {
            text = "   ✕"
            setTextColor(Color.parseColor("#FFCDD2"))
            textSize = 18f
            setOnClickListener { stopAndClearAll() }
        }
        layout.addView(label)
        layout.addView(closeBtn)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 90
        }
        floatingView = layout
        try { windowManager?.addView(layout, params) } catch (_: Exception) {}
    }

    private fun hideFloatingBar() {
        floatingView?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
        floatingView = null
    }

    override fun onDestroy() {
        stopAndClearAll()
        tts?.shutdown()
        super.onDestroy()
    }
}
