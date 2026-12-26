package com.lazaro.zenovoice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
    private var previewTts: TextToSpeech? = null
    private var previewReady = false
    private var previewEnhancer: LoudnessEnhancer? = null
    private val previewSessionId = 48292

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        previewTts = TextToSpeech(this, this, "com.google.android.tts")
        try {
            previewEnhancer = LoudnessEnhancer(previewSessionId).apply {
                setTargetGain(950)
                enabled = true
            }
        } catch (_: Exception) {}
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            previewReady = true
        } else {
            previewTts = TextToSpeech(this) { s ->
                if (s == TextToSpeech.SUCCESS) previewReady = true
            }
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, channelName).setMethodCallHandler { call, result ->
            val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
            when (call.method) {
                "isNotificationServiceEnabled" -> result.success(isNotificationListenerEnabled())
                "openNotificationListenerSettings" -> {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    result.success(true)
                }
                "canDrawOverlays" -> result.success(Settings.canDrawOverlays(this))
                "openOverlaySettings" -> {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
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

                "setTimerState" -> {
                    val expiry = (call.argument<Number>("expiryMillis") ?: 0L).toLong()
                    val activated = (call.argument<Number>("activatedAt") ?: 0L).toLong()
                    val lang = call.argument<String>("lang") ?: "en"
                    val expTitle = call.argument<String>("expiredTitle") ?: "AlertVoice Paused • Time Expired"
                    val expBody = call.argument<String>("expiredBody") ?: "Tap to reactivate."
                    prefs.edit()
                        .putLong("expiry_millis", expiry)
                        .putLong("activated_at", activated)
                        .putString("app_lang", lang)
                        .putString("expired_title", expTitle)
                        .putString("expired_body", expBody)
                        .apply()
                    if (expiry > System.currentTimeMillis()) {
                        ExpiryAlarmReceiver.scheduleExpiryAlarm(this, expiry)
                        rebindListener()
                        try {
                            val snap = Intent(this, WhatsAppNotificationService::class.java).apply {
                                action = "ACTION_SNAPSHOT_EXISTING"
                            }
                            startService(snap)
                        } catch (_: Exception) {}
                    } else {
                        ExpiryAlarmReceiver.cancelExpiryAlarm(this)
                    }
                    result.success(true)
                }
                "getTimerState" -> result.success(prefs.getLong("expiry_millis", 0L))
                "syncLang" -> {
                    val lang = call.argument<String>("lang") ?: "en"
                    prefs.edit().putString("app_lang", lang).apply()
                    result.success(true)
                }
                "testVoice" -> {
                    val text = call.argument<String>("text") ?: "AlertVoice"
                    val lang = call.argument<String>("lang") ?: "en"
                    speakPreview(text, lang)
                    result.success(true)
                }
                "stopAllVoice" -> {
                    try { previewTts?.stop() } catch (_: Exception) {}
                    try {
                        val intent = Intent(this, WhatsAppNotificationService::class.java).apply {
                            action = "ACTION_STOP_ALL"
                        }
                        startService(intent)
                    } catch (_: Exception) {}
                    result.success(true)
                }
                "showSilentExpiredNotification" -> {
                    val title = call.argument<String>("title") ?: "AlertVoice Paused"
                    val body = call.argument<String>("body") ?: "Tap to reactivate."
                    ExpiryAlarmReceiver.showSilentNotification(this, title, body)
                    result.success(true)
                }
                "setMediaVolume" -> {
                    val level = call.argument<Double>("level") ?: 0.90
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val target = (level * max).toInt().coerceIn(0, max)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                    result.success(true)
                }
                else -> result.notImplemented()
            }
        }
    }

    private fun speakPreview(text: String, lang: String) {
        if (!previewReady || previewTts == null) return
        val locale = when (lang) {
            "pt" -> Locale("pt", "BR")
            "es" -> Locale("es", "ES")
            else -> Locale.US
        }
        previewTts?.language = locale
        try {
            val voices = previewTts?.voices
            val best = voices?.firstOrNull {
                it.locale.language.equals(locale.language, true) &&
                (!it.locale.country.equals("PT", true) || !locale.language.equals("pt", true)) &&
                (it.name.lowercase().contains("afs") || it.name.lowercase().contains("ptd") ||
                 it.name.lowercase().contains("sfg") || it.name.lowercase().contains("female")) &&
                it.name.lowercase().contains("network")
            } ?: voices?.firstOrNull {
                it.locale.language.equals(locale.language, true) && it.name.lowercase().contains("network")
            }
            if (best != null) previewTts?.voice = best
        } catch (_: Exception) {}

        previewTts?.setPitch(1.03f)
        previewTts?.setSpeechRate(0.98f)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        previewTts?.setAudioAttributes(attrs)
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, previewSessionId)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        previewTts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "preview_${System.currentTimeMillis()}")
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
        try { previewEnhancer?.release() } catch (_: Exception) {}
        try { previewTts?.shutdown() } catch (_: Exception) {}
        super.onDestroy()
    }
}
