package com.lazaro.zenovoice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

class WhatsAppNotificationService : NotificationListenerService(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private val speechQueue = ConcurrentLinkedQueue<String>()
    private var isSpeaking = false
    private var lastCallDedupKey = ""
    private var lastCallDedupTime = 0L
    private val senderLastMsgSpokenTime = ConcurrentHashMap<String, Long>()
    private val pendingMsgRunnables = ConcurrentHashMap<String, Runnable>()
    private val spokenOrIgnoredSignatures = ConcurrentHashMap.newKeySet<String>()
    private val recentlyCanceledKeys = ConcurrentHashMap<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var audioFocusRequest: AudioFocusRequest? = null

    private val speechWatchdog = Runnable {
        if (isSpeaking) {
            isSpeaking = false
            if (speechQueue.isEmpty()) releaseAudioDucking() else processNextInQueue()
        }
    }

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
        if (System.currentTimeMillis() < prefs.getLong("expiry_millis", 0L)) {
            promoteToForeground()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        snapshotCurrentNotifications()
        val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("waiting_notif_return", false)) {
            prefs.edit().putBoolean("waiting_notif_return", false).apply()
            try {
                val backIntent = Intent(this, MainActivity::class.java).apply {
                    putExtra("notif_granted_now", true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(backIntent)
            } catch (_: Exception) {}
        }
        if (System.currentTimeMillis() < prefs.getLong("expiry_millis", 0L)) {
            promoteToForeground()
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
        if (System.currentTimeMillis() < prefs.getLong("expiry_millis", 0L) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                requestRebind(ComponentName(this, WhatsAppNotificationService::class.java))
            } catch (_: Exception) {}
        }
    }

    private fun promoteToForeground() {
        try {
            val channelId = "alertvoice_fgs_channel"
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(channelId, "AlertVoice Active", NotificationManager.IMPORTANCE_MIN).apply {
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(ch)
            }
            val openIntent = PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(this, channelId)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("AlertVoice")
                .setContentText("AlertVoice Active")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(openIntent)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(9001, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(9001, notif)
            }
        } catch (_: Exception) {}
    }

    private fun demoteForeground() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {}
    }

    private fun snapshotCurrentNotifications() {
        try {
            activeNotifications?.forEach { sbn ->
                val extras = sbn.notification?.extras ?: return@forEach
                val t = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
                val m = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""
                if (t.isNotEmpty() || m.isNotEmpty()) {
                    spokenOrIgnoredSignatures.add("${sbn.key}|$t|$m")
                }
                extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { line ->
                    val ls = line?.toString()?.trim() ?: ""
                    if (ls.isNotEmpty()) spokenOrIgnoredSignatures.add("LINE|$ls")
                }
            }
        } catch (_: Exception) {}
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isTtsReady = true
            configureAndWarmUpServiceVoice()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        mainHandler.removeCallbacks(speechWatchdog)
                        isSpeaking = false
                        if (speechQueue.isEmpty()) {
                            releaseAudioDucking()
                        } else {
                            mainHandler.postDelayed({ processNextInQueue() }, 800L)
                        }
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        mainHandler.removeCallbacks(speechWatchdog)
                        isSpeaking = false
                        if (speechQueue.isEmpty()) releaseAudioDucking() else processNextInQueue()
                    }
                }
            })
        }
    }

    private fun configureAndWarmUpServiceVoice() {
        if (!isTtsReady || tts == null) return
        try {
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
            val zeroParams = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0.0f)
            }
            tts?.speak(" ", TextToSpeech.QUEUE_FLUSH, zeroParams, "warmup_svc")
        } catch (_: Exception) {}
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "ACTION_START_FOREGROUND" -> {
                snapshotCurrentNotifications()
                configureAndWarmUpServiceVoice()
                promoteToForeground()
            }
            "ACTION_STOP_ALL" -> {
                stopAndClearAll()
                demoteForeground()
            }
            "ACTION_SNAPSHOT_EXISTING" -> snapshotCurrentNotifications()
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

        val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
        val expiryMillis = prefs.getLong("expiry_millis", 0L)
        val activatedAt = prefs.getLong("activated_at", 0L)
        val isPaused = prefs.getBoolean("is_paused", false)
        val now = System.currentTimeMillis()

        recentlyCanceledKeys.entries.removeIf { (now - it.value) > 10000L }
        if (now > expiryMillis || isPaused) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim() ?: ""
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        val lastLineRaw = lines?.lastOrNull()?.toString()?.trim() ?: ""
        val lastLineText = lastLineRaw.lowercase()
        val lowerTitle = title.lowercase()
        val lowerText = text.lowercase()

        val isGroupedCallHeader = lowerTitle.startsWith("ligações perdidas") ||
            lowerTitle.startsWith("missed calls") || lowerTitle.startsWith("llamadas perdidas") ||
            lowerTitle.startsWith("chamadas perdidas")

        if (isGroupedCallHeader) {
            val latestCaller = text.split(",").firstOrNull()?.trim() ?: ""
            if (latestCaller.isNotEmpty()) {
                val isVid = lastLineText.contains("vídeo") || lastLineText.contains("video") || lastLineText.contains("videollamada")
                handlePrivateAlert(sbn, latestCaller, title, !isVid, isVid, prefs, now)
            }
            return
        }

        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            lowerTitle == "whatsapp" || lowerTitle == "whatsapp business") {
            if (lastLineRaw.isNotEmpty() && lastLineRaw.contains(":")) {
                val colonIdx = lastLineRaw.indexOf(":")
                val lineSender = lastLineRaw.substring(0, colonIdx).trim()
                val lineMsg = lastLineRaw.substring(colonIdx + 1).trim()
                val lowerLineMsg = lineMsg.lowercase()
                val lineIsVideo = lowerLineMsg.contains("vídeo") || lowerLineMsg.contains("video") || lowerLineMsg.contains("videollamada")
                val lineIsVoice = !lineIsVideo && (lowerLineMsg.contains("chamada") || lowerLineMsg.contains("ligação") ||
                    lowerLineMsg.contains("voice call") || lowerLineMsg.contains("missed call") || lowerLineMsg.contains("llamada"))
                val lineIsCall = lineIsVoice || lineIsVideo
                val lineSig = "LINE|$lastLineRaw"
                if (!lineSender.contains("@") && lineSender.isNotEmpty() && lineMsg.isNotEmpty()) {
                    if (lineIsCall || !spokenOrIgnoredSignatures.contains(lineSig)) {
                        if (!lineIsCall) spokenOrIgnoredSignatures.add(lineSig)
                        handlePrivateAlert(sbn, lineSender, lineMsg, lineIsVoice, lineIsVideo, prefs, now)
                    }
                }
            }
            return
        }

        if (title.isEmpty() || text.isEmpty()) return

        val actionsText = sbn.notification.actions?.mapNotNull { it.title?.toString()?.lowercase() }?.joinToString(" ") ?: ""
        val keyAndTag = "${sbn.key} ${sbn.tag ?: ""}".lowercase()
        val latestFocus = if (lastLineText.isNotEmpty()) "$lowerTitle $lastLineText $actionsText $keyAndTag"
        else "$lowerTitle $lowerText ${subText.lowercase()} ${bigText.lowercase()} $actionsText $keyAndTag"

        val hasCallAction = actionsText.contains("recusar") || actionsText.contains("atender") ||
            actionsText.contains("retornar") || actionsText.contains("decline") ||
            actionsText.contains("answer") || actionsText.contains("call back") ||
            actionsText.contains("rechazar") || actionsText.contains("contestar") ||
            actionsText.contains("devolver")
        val isCallCategory = sbn.notification.category == Notification.CATEGORY_CALL || keyAndTag.contains("call")
        val isVideoCall = latestFocus.contains("vídeo") || latestFocus.contains("video") || latestFocus.contains("videollamada")
        val isVoiceCall = !isVideoCall && (isCallCategory || hasCallAction || latestFocus.contains("chamada") ||
            latestFocus.contains("voice call") || latestFocus.contains("missed call") ||
            latestFocus.contains("llamada") || latestFocus.contains("ligação") ||
            lowerText == "perdida" || lowerText == "missed")
        val isAnyCall = isVoiceCall || isVideoCall

        if (!isAnyCall) {
            val notifWhen = sbn.notification.`when`
            if (notifWhen > 0L && activatedAt > 0L && notifWhen < (activatedAt - 2500L)) return
            val sig = "${sbn.key}|$title|$text"
            if (spokenOrIgnoredSignatures.contains(sig)) return
        }

        if (lowerTitle == "você" || lowerTitle == "you" || lowerTitle == "tú") return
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

        if (!isAnyCall) spokenOrIgnoredSignatures.add("${sbn.key}|$title|$text")
        handlePrivateAlert(sbn, title, text, isVoiceCall, isVideoCall, prefs, now)
    }
    private fun handlePrivateAlert(
        sbn: StatusBarNotification, title: String, text: String,
        isVoiceCall: Boolean, isVideoCall: Boolean,
        prefs: android.content.SharedPreferences, now: Long
    ) {
        val lowerTitle = title.lowercase()
        val titleIsCallLabel = lowerTitle.contains("chamada") || lowerTitle.contains("ligação") ||
            lowerTitle.contains("call") || lowerTitle.contains("llamada") || lowerTitle.contains("videollamada")
        val realSender = if (titleIsCallLabel) text else title

        val isUnknown = isUnknownPhoneNumber(realSender)
        val cleanName = sanitizeContactName(realSender)
        if (!isUnknown && cleanName.isEmpty()) return

        val senderKey = if (isUnknown) "UNKNOWN" else cleanName.lowercase()
        val lang = prefs.getString("app_lang", "en") ?: "en"
        val spokenText = buildSpokenPhrase(lang, cleanName, isUnknown, isVoiceCall, isVideoCall)
        if (spokenText.isEmpty()) return

        if (isVoiceCall || isVideoCall) {
            pendingMsgRunnables.remove(senderKey)?.let { mainHandler.removeCallbacks(it) }
            val callDedup = "$senderKey|${if (isVideoCall) "VID" else "CALL"}"
            if (callDedup == lastCallDedupKey && (now - lastCallDedupTime) < 2500L) return
            lastCallDedupKey = callDedup
            lastCallDedupTime = now
            mainHandler.postDelayed({ waitForRingtoneAndSpeak(spokenText) }, 1400L)
        } else {
            val lastMsgTime = senderLastMsgSpokenTime[senderKey] ?: 0L
            if ((now - lastMsgTime) < 15000L) return
            val notifKey = sbn.key
            val r = Runnable {
                pendingMsgRunnables.remove(senderKey)
                val canceledAt = recentlyCanceledKeys[notifKey]
                if (canceledAt != null && (System.currentTimeMillis() - canceledAt) < 1200L) return@Runnable
                senderLastMsgSpokenTime[senderKey] = System.currentTimeMillis()
                waitForRingtoneAndSpeak(spokenText)
            }
            pendingMsgRunnables.put(senderKey, r)?.let { mainHandler.removeCallbacks(it) }
            mainHandler.postDelayed(r, 900L)
        }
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

    private fun requestAudioDucking() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .build()
            audioFocusRequest?.let { am.requestAudioFocus(it) }
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
    }

    private fun releaseAudioDucking() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(null)
        }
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
                !it.isNetworkConnectionRequired &&
                (n.contains("afs") || n.contains("ptd") || n.contains("sfg") || n.contains("tpf") || n.contains("ana") || n.contains("female"))
            } ?: langVoices.firstOrNull {
                val n = it.name.lowercase()
                !it.isNetworkConnectionRequired && !n.contains("male") && !n.contains("jab") && !n.contains("wrd")
            } ?: langVoices.firstOrNull()
            if (best != null) tts?.voice = best
        } catch (_: Exception) {}
    }

    private fun processNextInQueue() {
        val nextPhrase = speechQueue.poll() ?: run {
            releaseAudioDucking()
            return
        }
        if (!isTtsReady || tts == null) return
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        requestAudioDucking()
        isSpeaking = true
        mainHandler.removeCallbacks(speechWatchdog)
        mainHandler.postDelayed(speechWatchdog, 6000L)
        tts?.speak(nextPhrase, TextToSpeech.QUEUE_FLUSH, params, "alert_${System.currentTimeMillis()}")
    }

    private fun stopAndClearAll() {
        mainHandler.removeCallbacks(speechWatchdog)
        speechQueue.clear()
        tts?.stop()
        isSpeaking = false
        releaseAudioDucking()
    }

    override fun onDestroy() {
        stopAndClearAll()
        demoteForeground()
        tts?.shutdown()
        super.onDestroy()
    }
}
