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
    private var savedUserVolume = -1
    private var lastCallDedupKey = ""
    private var lastCallDedupTime = 0L
    private val senderLastMsgSpokenTime = ConcurrentHashMap<String, Long>()
    private val senderLastState = ConcurrentHashMap<String, String>()
    private val pendingMsgRunnables = ConcurrentHashMap<String, Runnable>()
    private val recentlyCanceledKeys = ConcurrentHashMap<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var audioFocusRequest: AudioFocusRequest? = null

    private val speechWatchdog = Runnable {
        if (isSpeaking) {
            isSpeaking = false
            if (speechQueue.isEmpty()) {
                restoreUserVolume()
                releaseAudioDucking()
            } else {
                processNextInQueue()
            }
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
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
                val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""
                val lastLine = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    ?.lastOrNull()?.toString()?.trim() ?: ""
                val w = sbn.notification.`when`
                if (title.isNotEmpty()) {
                    val key = if (isUnknownPhoneNumber(title)) "UNKNOWN" else sanitizeContactName(title).lowercase()
                    if (key.isNotEmpty()) senderLastState[key] = "$w|$text|$lastLine"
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
                            restoreUserVolume()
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
                        if (speechQueue.isEmpty()) {
                            restoreUserVolume()
                            releaseAudioDucking()
                        } else {
                            processNextInQueue()
                        }
                    }
                }
            })
        }
    }

    private fun resolveServiceVoiceLocale(prefs: android.content.SharedPreferences): Locale {
        val voiceTag = prefs.getString("voice_lang", "") ?: ""
        if (voiceTag.isNotEmpty()) {
            val loc = Locale.forLanguageTag(voiceTag)
            if (loc.language.isNotEmpty()) return loc
        }
        val lang = prefs.getString("app_lang", "en") ?: "en"
        return when (lang) {
            "pt" -> Locale("pt", "BR")
            "es" -> Locale("es", "ES")
            else -> Locale.US
        }
    }

    private fun configureAndWarmUpServiceVoice() {
        if (!isTtsReady || tts == null) return
        try {
            val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
            val locale = resolveServiceVoiceLocale(prefs)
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

        val postTime = sbn.postTime
        val notifWhen = sbn.notification.`when`
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""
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
                handlePrivateAlert(sbn, latestCaller, title, !isVid, isVid, "$notifWhen|$text|$lastLineRaw", prefs, now)
            }
            return
        }

        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            lowerTitle == "whatsapp" || lowerTitle == "whatsapp business") {
            return
        }

        if (title.isEmpty() || text.isEmpty()) return

        val actionsText = sbn.notification.actions?.mapNotNull { it.title?.toString()?.lowercase() }?.joinToString(" ") ?: ""
        val keyAndTag = "${sbn.key} ${sbn.tag ?: ""}".lowercase()
        val eventFocus = if (lastLineText.isNotEmpty()) "$lowerTitle $lastLineText $actionsText $keyAndTag"
        else "$lowerTitle $lowerText $actionsText $keyAndTag"

        val hasCallAction = actionsText.contains("recusar") || actionsText.contains("atender") ||
            actionsText.contains("retornar") || actionsText.contains("decline") ||
            actionsText.contains("answer") || actionsText.contains("call back") ||
            actionsText.contains("rechazar") || actionsText.contains("contestar") ||
            actionsText.contains("devolver")
        val isCallCategory = sbn.notification.category == Notification.CATEGORY_CALL || keyAndTag.contains("call")
        val isVideoCall = eventFocus.contains("vídeo") || eventFocus.contains("video") || eventFocus.contains("videollamada")
        val isVoiceCall = !isVideoCall && (isCallCategory || hasCallAction || eventFocus.contains("chamada") ||
            eventFocus.contains("voice call") || eventFocus.contains("missed call") ||
            eventFocus.contains("llamada") || eventFocus.contains("ligação") ||
            lowerText == "perdida" || lowerText == "missed")
        val isAnyCall = isVoiceCall || isVideoCall

        if (!isAnyCall && postTime > 0L && activatedAt > 0L && postTime < (activatedAt - 2000L)) return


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

        handlePrivateAlert(sbn, title, text, isVoiceCall, isVideoCall, "$notifWhen|$text|$lastLineRaw", prefs, now)
    }

    private fun handlePrivateAlert(
        sbn: StatusBarNotification, title: String, text: String,
        isVoiceCall: Boolean, isVideoCall: Boolean, stateFingerprint: String,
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
        val voiceTag = prefs.getString("voice_lang", "")?.takeIf { it.isNotEmpty() }
            ?: (prefs.getString("app_lang", "en") ?: "en")
        val spokenText = buildSpokenPhrase(voiceTag, cleanName, isUnknown, isVoiceCall, isVideoCall)
        if (spokenText.isEmpty()) return

        if (isVoiceCall || isVideoCall) {
            pendingMsgRunnables.remove(senderKey)?.let { mainHandler.removeCallbacks(it) }
            senderLastState[senderKey] = stateFingerprint
            val callDedup = "$senderKey|${if (isVideoCall) "VID" else "CALL"}"
            if (callDedup == lastCallDedupKey && (now - lastCallDedupTime) < 2200L) return
            lastCallDedupKey = callDedup
            lastCallDedupTime = now
            mainHandler.postDelayed({ waitForRingtoneAndSpeak(spokenText) }, 1400L)
        } else {
            val prevState = senderLastState[senderKey]
            if (prevState != null && prevState == stateFingerprint) return
            senderLastState[senderKey] = stateFingerprint

            val lastMsgTime = senderLastMsgSpokenTime[senderKey] ?: 0L
            if ((now - lastMsgTime) < 10000L) return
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
        voiceTag: String, cleanName: String,
        isUnknown: Boolean, isVoiceCall: Boolean, isVideoCall: Boolean
    ): String {
        val base = voiceTag.lowercase().substringBefore("-")
        if (isUnknown) {
            return when (base) {
                "pt" -> when { isVideoCall -> "Uma nova vídeo chamada desconhecida"; isVoiceCall -> "Uma nova ligação desconhecida"; else -> "Uma nova mensagem desconhecida" }
                "es" -> when { isVideoCall -> "Una nueva videollamada desconocida"; isVoiceCall -> "Una nueva llamada desconocida"; else -> "Un nuevo mensaje desconocido" }
                "fr" -> when { isVideoCall -> "Nouvel appel vidéo inconnu"; isVoiceCall -> "Nouvel appel inconnu"; else -> "Nouveau message inconnu" }
                "de" -> when { isVideoCall -> "Neuer unbekannter Videoanruf"; isVoiceCall -> "Neuer unbekannter Anruf"; else -> "Neue unbekannte Nachricht" }
                "it" -> when { isVideoCall -> "Nuova videochiamata sconosciuta"; isVoiceCall -> "Nuova chiamata sconosciuta"; else -> "Nuovo messaggio sconosciuto" }
                "ru" -> when { isVideoCall -> "Новый неизвестный видеозвонок"; isVoiceCall -> "Новый неизвестный звонок"; else -> "Новое неизвестное сообщение" }
                "ar" -> when { isVideoCall -> "مكالمة فيديو جديدة من رقم مجهول"; isVoiceCall -> "مكالمة جديدة من رقم مجهول"; else -> "رسالة جديدة من رقم مجهول" }
                "hi" -> when { isVideoCall -> "अज्ञात नंबर से नया वीडियो कॉल"; isVoiceCall -> "अज्ञात नंबर से नया कॉल"; else -> "अज्ञात नंबर से नया संदेश" }
                "ja" -> when { isVideoCall -> "非通知の新しいビデオ通話です"; isVoiceCall -> "非通知の新しい着信です"; else -> "非通知の新しいメッセージです" }
                "ko" -> when { isVideoCall -> "알 수 없는 번호의 새 영상 통화"; isVoiceCall -> "알 수 없는 번호의 새 전화"; else -> "알 수 없는 번호의 새 메시지" }
                "zh" -> when { isVideoCall -> "新的未知视频通话"; isVoiceCall -> "新的未知来电"; else -> "新的未知消息" }
                "tr" -> when { isVideoCall -> "Bilinmeyen yeni görüntülü arama"; isVoiceCall -> "Bilinmeyen yeni arama"; else -> "Bilinmeyen yeni mesaj" }
                "pl" -> when { isVideoCall -> "Nowe nieznane połączenie wideo"; isVoiceCall -> "Nowe nieznane połączenie"; else -> "Nowa nieznana wiadomość" }
                "nl" -> when { isVideoCall -> "Nieuw onbekend videogesprek"; isVoiceCall -> "Nieuwe onbekende oproep"; else -> "Nieuw onbekend bericht" }
                "id" -> when { isVideoCall -> "Panggilan video baru tidak dikenal"; isVoiceCall -> "Panggilan baru tidak dikenal"; else -> "Pesan baru tidak dikenal" }
                "vi" -> when { isVideoCall -> "Cuộc gọi video mới từ số lạ"; isVoiceCall -> "Cuộc gọi mới từ số lạ"; else -> "Tin nhắn mới từ số lạ" }
                "th" -> when { isVideoCall -> "สายวิดีโอใหม่จากหมายเลขที่ไม่รู้จัก"; isVoiceCall -> "สายเรียกเข้าใหม่จากหมายเลขที่ไม่รู้จัก"; else -> "ข้อความใหม่จากหมายเลขที่ไม่รู้จัก" }
                "uk" -> when { isVideoCall -> "Новий невідомий відеодзвінок"; isVoiceCall -> "Новий невідомий дзвінок"; else -> "Нове невідоме повідомлення" }
                else -> when { isVideoCall -> "A new unknown video call"; isVoiceCall -> "A new unknown call"; else -> "A new unknown message" }
            }
        }
        return when (base) {
            "pt" -> when { isVideoCall -> "Uma nova vídeo chamada de $cleanName"; isVoiceCall -> "Uma nova ligação de $cleanName"; else -> "Uma nova mensagem de $cleanName" }
            "es" -> when { isVideoCall -> "Una nueva videollamada de $cleanName"; isVoiceCall -> "Una nueva llamada de $cleanName"; else -> "Un nuevo mensaje de $cleanName" }
            "fr" -> when { isVideoCall -> "Nouvel appel vidéo de $cleanName"; isVoiceCall -> "Nouvel appel de $cleanName"; else -> "Nouveau message de $cleanName" }
            "de" -> when { isVideoCall -> "Neuer Videoanruf von $cleanName"; isVoiceCall -> "Neuer Anruf von $cleanName"; else -> "Neue Nachricht von $cleanName" }
            "it" -> when { isVideoCall -> "Nuova videochiamata da $cleanName"; isVoiceCall -> "Nuova chiamata da $cleanName"; else -> "Nuovo messaggio da $cleanName" }
            "ru" -> when { isVideoCall -> "Новый видеозвонок от $cleanName"; isVoiceCall -> "Новый звонок от $cleanName"; else -> "Новое сообщение от $cleanName" }
            "ar" -> when { isVideoCall -> "مكالمة فيديو جديدة من $cleanName"; isVoiceCall -> "مكالمة جديدة من $cleanName"; else -> "رسالة جديدة من $cleanName" }
            "hi" -> when { isVideoCall -> "$cleanName से नया वीडियो कॉल"; isVoiceCall -> "$cleanName से नया कॉल"; else -> "$cleanName से नया संदेश" }
            "ja" -> when { isVideoCall -> "${cleanName}さんからの新しいビデオ通話です"; isVoiceCall -> "${cleanName}さんからの新しい着信です"; else -> "${cleanName}さんからの新しいメッセージです" }
            "ko" -> when { isVideoCall -> "${cleanName}님의 새 영상 통화"; isVoiceCall -> "${cleanName}님의 새 전화"; else -> "${cleanName}님의 새 메시지" }
            "zh" -> when { isVideoCall -> "来自${cleanName}的新视频通话"; isVoiceCall -> "来自${cleanName}的新来电"; else -> "来自${cleanName}的新消息" }
            "tr" -> when { isVideoCall -> "$cleanName kişisinden yeni görüntülü arama"; isVoiceCall -> "$cleanName kişisinden yeni arama"; else -> "$cleanName kişisinden yeni mesaj" }
            "pl" -> when { isVideoCall -> "Nowe połączenie wideo od $cleanName"; isVoiceCall -> "Nowe połączenie od $cleanName"; else -> "Nowa wiadomość od $cleanName" }
            "nl" -> when { isVideoCall -> "Nieuw videogesprek van $cleanName"; isVoiceCall -> "Nieuwe oproep van $cleanName"; else -> "Nieuw bericht van $cleanName" }
            "id" -> when { isVideoCall -> "Panggilan video baru dari $cleanName"; isVoiceCall -> "Panggilan baru dari $cleanName"; else -> "Pesan baru dari $cleanName" }
            "vi" -> when { isVideoCall -> "Cuộc gọi video mới từ $cleanName"; isVoiceCall -> "Cuộc gọi mới từ $cleanName"; else -> "Tin nhắn mới từ $cleanName" }
            "th" -> when { isVideoCall -> "สายวิดีโอใหม่จาก $cleanName"; isVoiceCall -> "สายเรียกเข้าใหม่จาก $cleanName"; else -> "ข้อความใหม่จาก $cleanName" }
            "uk" -> when { isVideoCall -> "Новий відеодзвінок від $cleanName"; isVoiceCall -> "Новий дзвінок від $cleanName"; else -> "Нове повідомлення від $cleanName" }
            else -> when { isVideoCall -> "A new video call from $cleanName"; isVoiceCall -> "A new call from $cleanName"; else -> "A new message from $cleanName" }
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

    private fun boostVolumeToMax() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (savedUserVolume < 0) savedUserVolume = cur
            if (cur < max) am.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
        } catch (_: Exception) {}
    }

    private fun restoreUserVolume() {
        try {
            if (savedUserVolume >= 0) {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.setStreamVolume(AudioManager.STREAM_MUSIC, savedUserVolume, 0)
                savedUserVolume = -1
            }
        } catch (_: Exception) { savedUserVolume = -1 }
    }

    private fun requestAudioDucking() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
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
                !it.isNetworkConnectionRequired && (n.contains("afs") || n.contains("ptd") || n.contains("sfg") || n.contains("tpf") || n.contains("ana") || n.contains("female"))
            } ?: langVoices.firstOrNull {
                val n = it.name.lowercase()
                !it.isNetworkConnectionRequired && !n.contains("male") && !n.contains("jab") && !n.contains("wrd")
            } ?: langVoices.firstOrNull()
            if (best != null) tts?.voice = best
        } catch (_: Exception) {}
    }

    private fun processNextInQueue() {
        val nextPhrase = speechQueue.poll() ?: run { restoreUserVolume(); releaseAudioDucking(); return }
        if (!isTtsReady || tts == null) return
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        boostVolumeToMax()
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
        restoreUserVolume()
        releaseAudioDucking()
    }

    override fun onDestroy() {
        stopAndClearAll()
        demoteForeground()
        tts?.shutdown()
        super.onDestroy()
    }
}
