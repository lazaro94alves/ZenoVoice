package com.lazaro.zenovoice

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

class WhatsAppNotificationService : NotificationListenerService(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private val speechQueue = ConcurrentLinkedQueue<String>()
    private var isSpeaking = false
    private var lastSender = ""
    private var lastMessageTime = 0L
    private var lastCallLockKey = ""
    private var lastCallLockTime = 0L
    private val recentlyCanceledKeys = ConcurrentHashMap<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var floatingView: View? = null
    private var windowManager: WindowManager? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private val audioSessionId = 48291

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        initTtsEngine(true)
        try {
            loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                setTargetGain(950)
                enabled = true
            }
        } catch (_: Exception) {}
    }

    private fun initTtsEngine(useGoogleEngine: Boolean) {
        try {
            tts?.shutdown()
            tts = if (useGoogleEngine) {
                TextToSpeech(this, this, "com.google.android.tts")
            } else {
                TextToSpeech(this, this)
            }
        } catch (_: Exception) {
            if (useGoogleEngine) initTtsEngine(false)
        }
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
        } else {
            mainHandler.postDelayed({ initTtsEngine(false) }, 1200L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "ACTION_TEST_VOICE" -> {
                val text = intent.getStringExtra("text") ?: "AlertVoice"
                speechQueue.add(text)
                if (!isSpeaking) processNextInQueue()
            }
            "ACTION_STOP_ALL" -> stopAndClearAll()
        }
        return START_STICKY
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        if (reason == REASON_APP_CANCEL && sbn != null) {
            recentlyCanceledKeys[sbn.key] = System.currentTimeMillis()
        }
    }
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
        val expiryMillis = prefs.getLong("expiry_millis", 0L)
        val activatedAt = prefs.getLong("activated_at", 0L)
        val now = System.currentTimeMillis()

        recentlyCanceledKeys.entries.removeIf { (now - it.value) > 10000L }

        if (now > expiryMillis) return
        if (sbn.postTime < activatedAt) return

        val extras = sbn.notification?.extras ?: return
        var title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
        var text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: return

        if (title.isEmpty() || text.isEmpty()) return
        val lowerTitle = title.lowercase()
        val lowerText = text.lowercase()

        if (lowerTitle == "whatsapp" || lowerTitle == "whatsapp business" ||
            lowerTitle == "você" || lowerTitle == "you" || lowerTitle == "tú") return

        if (lowerText.contains("procurando novas mensagens") || lowerText.contains("checking for new messages") ||
            lowerText.contains("buscando mensajes") || lowerText.contains("whatsapp web") ||
            lowerText.contains("criptografia") || lowerText.contains("encrypted") ||
            lowerText.contains("backup")) return

        val isStatusReaction = lowerText.contains("reagiu") || lowerText.contains("reacted") ||
            lowerText.contains("reaccionó") || lowerText.contains("curtiu seu status") ||
            lowerText.contains("liked your status") || lowerText.contains("le gustó tu estado")
        if (isStatusReaction) return

        val isGroup = title.contains(":") || extras.getBoolean("android.isGroupConversation", false)
        if (isGroup) return

        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!messages.isNullOrEmpty()) {
            val lastBundle = messages.last() as? Bundle
            val msgTime = lastBundle?.getLong("time", sbn.postTime) ?: sbn.postTime
            if (msgTime < activatedAt) return
            val senderName = lastBundle?.getCharSequence("sender")?.toString()?.trim()
            if (senderName != null && (senderName.isEmpty() ||
                senderName.equals("você", true) || senderName.equals("you", true) || senderName.equals("tú", true))) {
                return
            }
            val msgText = lastBundle?.getCharSequence("text")?.toString()?.trim()
            if (!msgText.isNullOrEmpty()) text = msgText
        }

        val combined = "${title.lowercase()} ${text.lowercase()}"
        val isVideoCall = combined.contains("vídeo") || combined.contains("video")
        val isVoiceCall = !isVideoCall && (combined.contains("chamada de voz") ||
            combined.contains("voice call") || combined.contains("llamada") ||
            combined.contains("ligação"))

        val titleIsCallLabel = lowerTitle.contains("chamada") || lowerTitle.contains("ligação") ||
            lowerTitle.contains("call") || lowerTitle.contains("llamada") || lowerTitle.contains("videollamada")
        val realSender = if (titleIsCallLabel) text else title

        val callType = when {
            isVideoCall -> "VIDEO"
            isVoiceCall -> "VOICE"
            else -> "MSG"
        }

        if (callType != "MSG") {
            val lockKey = "$realSender|$callType"
            if (lockKey == lastCallLockKey && (now - lastCallLockTime) < 15000L) return
            lastCallLockKey = lockKey
            lastCallLockTime = now
        }

        val lang = prefs.getString("app_lang", "en") ?: "en"
        val isUnknown = isUnknownPhoneNumber(realSender)
        val cleanName = sanitizeContactName(realSender)
        if (!isUnknown && cleanName.isEmpty()) return

        val spokenText = buildSpokenPhrase(lang, cleanName, isUnknown, isVoiceCall, isVideoCall)
        if (spokenText.isEmpty()) return

        val notifKey = sbn.key
        val delay = if (isVoiceCall || isVideoCall) 2200L else 1200L
        mainHandler.postDelayed({
            val canceledAt = recentlyCanceledKeys[notifKey]
            if (canceledAt != null && (System.currentTimeMillis() - canceledAt) < 1500L) return@postDelayed
            waitForRingtoneAndSpeak(spokenText)
        }, delay)
    }

    private fun isUnknownPhoneNumber(raw: String): Boolean {
        val cleaned = raw.replace(Regex("[+\\s\\-()\\u200E\\u200F]"), "")
        return cleaned.length >= 7 && cleaned.all { it.isDigit() }
    }

    private fun sanitizeContactName(raw: String): String {
        return raw.replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun buildSpokenPhrase(
        lang: String, cleanName: String,
        isUnknown: Boolean, isVoiceCall: Boolean, isVideoCall: Boolean
    ): String {
        if (isUnknown) {
            return when (lang) {
                "pt" -> when {
                    isVideoCall -> "Uma nova vídeo chamada desconhecida"
                    isVoiceCall -> "Uma nova ligação desconhecida"
                    else -> "Uma nova mensagem desconhecida"
                }
                "es" -> when {
                    isVideoCall -> "Una nueva videollamada desconocida"
                    isVoiceCall -> "Una nueva llamada desconocida"
                    else -> "Un nuevo mensaje desconocido"
                }
                else -> when {
                    isVideoCall -> "A new unknown video call"
                    isVoiceCall -> "A new unknown call"
                    else -> "A new unknown message"
                }
            }
        }
        return when (lang) {
            "pt" -> when {
                isVideoCall -> "Uma nova vídeo chamada de $cleanName"
                isVoiceCall -> "Uma nova ligação de $cleanName"
                else -> "Uma nova mensagem de $cleanName"
            }
            "es" -> when {
                isVideoCall -> "Una nueva videollamada de $cleanName"
                isVoiceCall -> "Una nueva llamada de $cleanName"
                else -> "Un nuevo mensaje de $cleanName"
            }
            else -> when {
                isVideoCall -> "A new video call from $cleanName"
                isVoiceCall -> "A new call from $cleanName"
                else -> "A new message from $cleanName"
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

    private fun selectBestFemaleVoice(locale: Locale) {
        try {
            val voices = tts?.voices ?: return
            val langVoices = voices.filter {
                it.locale.language.equals(locale.language, true) &&
                (!it.locale.country.equals("PT", true) || !locale.language.equals("pt", true))
            }
            val best = langVoices.firstOrNull {
                val n = it.name.lowercase()
                (n.contains("afs") || n.contains("ptd") || n.contains("sfg") || n.contains("tpf") || n.contains("female")) &&
                n.contains("network")
            } ?: langVoices.firstOrNull {
                val n = it.name.lowercase()
                n.contains("network") && !n.contains("male") && !n.contains("jab") && !n.contains("wrd")
            } ?: langVoices.firstOrNull()
            if (best != null) tts?.voice = best
        } catch (_: Exception) {}
    }

    private fun processNextInQueue() {
        val nextPhrase = speechQueue.poll() ?: run {
            hideFloatingBar()
            return
        }
        if (!isTtsReady || tts == null) return

        val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
        val lang = prefs.getString("app_lang", "en") ?: "en"
        val locale = when (lang) {
            "pt" -> Locale("pt", "BR")
            "es" -> Locale("es", "ES")
            else -> Locale.US
        }
        tts?.language = locale
        selectBestFemaleVoice(locale)
        tts?.setPitch(1.03f)
        tts?.setSpeechRate(0.98f)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        tts?.setAudioAttributes(attrs)

        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, audioSessionId)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        isSpeaking = true
        tts?.speak(nextPhrase, TextToSpeech.QUEUE_FLUSH, params, "alert_${System.currentTimeMillis()}")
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
            setPadding(24, 14, 20, 14)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#075E54"))
                cornerRadius = 50f
                setStroke(2, Color.parseColor("#25D366"))
            }
        }
        val label = TextView(this).apply {
            text = "🔊 AlertVoice"
            setTextColor(Color.WHITE)
            textSize = 12f
        }
        val closeBtn = TextView(this).apply {
            text = "  ✕"
            setTextColor(Color.parseColor("#FFCDD2"))
            textSize = 16f
            setPadding(12, 4, 8, 4)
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
            gravity = Gravity.TOP or Gravity.END
            x = 18
            y = 135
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
        try { loudnessEnhancer?.release() } catch (_: Exception) {}
        tts?.shutdown()
        super.onDestroy()
    }
}
