package com.lazaro.zenovoice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.util.Locale

class MainActivity : FlutterActivity(), TextToSpeech.OnInitListener {
    private val channelName = "com.lazaro.zenovoice/native"
    private var methodChannel: MethodChannel? = null
    private var previewTts: TextToSpeech? = null
    private var previewReady = false
    private var volumeObserver: ContentObserver? = null
    private var openRenewalPending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openRenewalPending = intent?.getBooleanExtra("open_renewal", false) == true
        previewTts = TextToSpeech(this, this)
        registerVolumeObserver()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("open_renewal", false)) {
            openRenewalPending = true
            methodChannel?.invokeMethod("onOpenRenewalRequested", true)
        }
        if (intent.getBooleanExtra("notif_granted_now", false)) {
            methodChannel?.invokeMethod("onNotificationAccessGranted", true)
        }
    }

    private fun registerVolumeObserver() {
        volumeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                methodChannel?.invokeMethod("onSystemVolumeChanged", cur.toDouble() / max.toDouble())
            }
        }
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver!!)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            previewReady = true
            configureAndWarmUpPreview()
        }
    }

    private fun resolveVoiceLocale(prefs: android.content.SharedPreferences): Locale {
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

    private fun configureAndWarmUpPreview() {
        if (!previewReady || previewTts == null) return
        try {
            val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
            val locale = resolveVoiceLocale(prefs)
            previewTts?.language = locale
            selectInstantFemaleVoice(locale)
            previewTts?.setPitch(1.03f)
            previewTts?.setSpeechRate(0.98f)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            previewTts?.setAudioAttributes(attrs)
            val zeroParams = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0.0f)
            }
            previewTts?.speak(" ", TextToSpeech.QUEUE_FLUSH, zeroParams, "warmup_real")
        } catch (_: Exception) {}
    }
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        methodChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, channelName)
        methodChannel?.setMethodCallHandler { call, result ->
            val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
            when (call.method) {
                "consumeOpenRenewal" -> {
                    val v = openRenewalPending
                    openRenewalPending = false
                    result.success(v)
                }
                "isNotificationServiceEnabled" -> result.success(isNotificationListenerEnabled())
                "openNotificationListenerSettings" -> {
                    prefs.edit().putBoolean("waiting_notif_return", true).apply()
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    result.success(true)
                }
                "isBatteryUnrestricted" -> {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        pm.isIgnoringBatteryOptimizations(packageName)
                    } else true
                    result.success(ok)
                }
                "requestBatteryUnrestricted" -> {
                    try {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    } catch (_: Exception) {
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                    result.success(true)
                }
                "getMediaVolume" -> {
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    result.success(cur.toDouble() / max.toDouble())
                }
                "setMediaVolume" -> {
                    val level = call.argument<Double>("level") ?: 1.0
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val target = (level * max).toInt().coerceIn(0, max)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                    result.success(true)
                }
                "setPausedState" -> {
                    val paused = call.argument<Boolean>("paused") ?: false
                    prefs.edit().putBoolean("is_paused", paused).apply()
                    if (!paused) sendServiceCommand("ACTION_SNAPSHOT_EXISTING")
                    result.success(true)
                }
                "getPausedState" -> result.success(prefs.getBoolean("is_paused", false))
                "setTimerState" -> {
                    val expiry = (call.argument<Number>("expiryMillis") ?: 0L).toLong()
                    val activated = (call.argument<Number>("activatedAt") ?: 0L).toLong()
                    val lang = call.argument<String>("lang") ?: "en"
                    val voiceLang = call.argument<String>("voiceLang") ?: ""
                    val expTitle = call.argument<String>("expiredTitle") ?: "AlertVoice Paused • Time Expired"
                    val expBody = call.argument<String>("expiredBody") ?: "Tap to reactivate."
                    val editor = prefs.edit()
                        .putLong("expiry_millis", expiry)
                        .putLong("activated_at", activated)
                        .putBoolean("is_paused", false)
                        .putString("app_lang", lang)
                        .putString("expired_title", expTitle)
                        .putString("expired_body", expBody)
                    if (voiceLang.isNotEmpty()) editor.putString("voice_lang", voiceLang)
                    editor.apply()
                    if (expiry > System.currentTimeMillis()) {
                        ExpiryAlarmReceiver.scheduleExpiryAlarm(this, expiry)
                        rebindListener()
                        sendServiceCommand("ACTION_START_FOREGROUND")
                    } else {
                        ExpiryAlarmReceiver.cancelExpiryAlarm(this)
                        sendServiceCommand("ACTION_STOP_ALL")
                    }
                    result.success(true)
                }
                "getTimerState" -> result.success(prefs.getLong("expiry_millis", 0L))
                "syncLang" -> {
                    val lang = call.argument<String>("lang") ?: "en"
                    prefs.edit().putString("app_lang", lang).apply()
                    configureAndWarmUpPreview()
                    result.success(true)
                }
                "syncVoiceLang" -> {
                    val voiceLang = call.argument<String>("voiceLang") ?: "en-US"
                    prefs.edit().putString("voice_lang", voiceLang).apply()
                    configureAndWarmUpPreview()
                    result.success(true)
                }
                "testVoice" -> {
                    val text = call.argument<String>("text") ?: "AlertVoice"
                    if (previewReady && previewTts != null) {
                        val params = Bundle().apply {
                            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
                            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                        }
                        previewTts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "preview_${System.currentTimeMillis()}")
                    }
                    result.success(true)
                }
                "stopAllVoice" -> {
                    try { previewTts?.stop() } catch (_: Exception) {}
                    sendServiceCommand("ACTION_STOP_ALL")
                    result.success(true)
                }
                "showSilentExpiredNotification" -> {
                    val title = call.argument<String>("title") ?: "AlertVoice Paused"
                    val body = call.argument<String>("body") ?: "Tap to reactivate."
                    ExpiryAlarmReceiver.showSilentNotification(this, title, body)
                    result.success(true)
                }
                else -> result.notImplemented()
            }
        }
    }

    private fun sendServiceCommand(actionName: String) {
        try {
            val intent = Intent(this, WhatsAppNotificationService::class.java).apply {
                action = actionName
            }
            if (actionName == "ACTION_START_FOREGROUND" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (_: Exception) {}
    }

    private fun selectInstantFemaleVoice(locale: Locale) {
        try {
            val voices = previewTts?.voices ?: return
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
            if (best != null) previewTts?.voice = best
        } catch (_: Exception) {}
    }

    private fun rebindListener() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                NotificationListenerService.requestRebind(
                    ComponentName(this, WhatsAppNotificationService::class.java)
                )
            } catch (_: Exception) {}
        }
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        if (!TextUtils.isEmpty(flat)) {
            val names = flat.split(":")
            for (name in names) {
                val cn = ComponentName.unflattenFromString(name)
                if (cn != null && TextUtils.equals(packageName, cn.packageName)) {
                    return true
                }
            }
        }
        return false
    }

    override fun onDestroy() {
        volumeObserver?.let { contentResolver.unregisterContentObserver(it) }
        try { previewTts?.shutdown() } catch (_: Exception) {}
        super.onDestroy()
    }
}
