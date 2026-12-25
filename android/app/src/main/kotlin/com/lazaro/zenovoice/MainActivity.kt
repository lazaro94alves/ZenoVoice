package com.lazaro.zenovoice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private val channelName = "com.lazaro.zenovoice/native"

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, channelName).setMethodCallHandler { call, result ->
            val prefs = getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
            when (call.method) {
                "isNotificationServiceEnabled" -> {
                    result.success(isNotificationListenerEnabled())
                }
                "openNotificationListenerSettings" -> {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    result.success(true)
                }
                "canDrawOverlays" -> {
                    result.success(Settings.canDrawOverlays(this))
                }
                "openOverlaySettings" -> {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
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
                    } else {
                        ExpiryAlarmReceiver.cancelExpiryAlarm(this)
                    }
                    result.success(true)
                }
                "getTimerState" -> {
                    val expiry = prefs.getLong("expiry_millis", 0L)
                    result.success(expiry)
                }
                "syncLang" -> {
                    val lang = call.argument<String>("lang") ?: "en"
                    prefs.edit().putString("app_lang", lang).apply()
                    result.success(true)
                }

                "testVoice" -> {
                    val text = call.argument<String>("text") ?: "AlertVoice"
                    val lang = call.argument<String>("lang") ?: "en"
                    val intent = Intent(this, WhatsAppNotificationService::class.java).apply {
                        action = "ACTION_TEST_VOICE"
                        putExtra("text", text)
                        putExtra("lang", lang)
                    }
                    startService(intent)
                    result.success(true)
                }
                "stopAllVoice" -> {
                    val intent = Intent(this, WhatsAppNotificationService::class.java).apply {
                        action = "ACTION_STOP_ALL"
                    }
                    startService(intent)
                    result.success(true)
                }
                "showSilentExpiredNotification" -> {
                    val title = call.argument<String>("title") ?: "AlertVoice Paused"
                    val body = call.argument<String>("body") ?: "Tap to reactivate."
                    ExpiryAlarmReceiver.showSilentNotification(this, title, body)
                    result.success(true)
                }
                "setMediaVolume" -> {
                    val level = call.argument<Double>("level") ?: 0.85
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
}
