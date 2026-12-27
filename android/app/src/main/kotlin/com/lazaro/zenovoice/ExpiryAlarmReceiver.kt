package com.lazaro.zenovoice

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

class ExpiryAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val prefs = context.getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            val expiry = prefs.getLong("expiry_millis", 0L)
            if (expiry > System.currentTimeMillis()) {
                scheduleExpiryAlarm(context, expiry)
            }
            return
        }

        val title = prefs.getString("expired_title", "AlertVoice Paused • Time Expired")
            ?: "AlertVoice Paused • Time Expired"
        val body = prefs.getString("expired_body", "Your voice reader timer has ended. Tap to reactivate for 1, 3, or 7 days.")
            ?: "Your voice reader timer has ended. Tap to reactivate for 1, 3, or 7 days."

        prefs.edit().putLong("expiry_millis", 0L).putBoolean("is_paused", false).apply()

        try {
            val stopIntent = Intent(context, WhatsAppNotificationService::class.java).apply {
                action = "ACTION_STOP_ALL"
            }
            context.startService(stopIntent)
        } catch (_: Exception) {}

        showSilentNotification(context, title, body)
    }

    companion object {
        fun scheduleExpiryAlarm(context: Context, triggerAtMillis: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ExpiryAlarmReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context, 7001, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        }

        fun cancelExpiryAlarm(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ExpiryAlarmReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context, 7001, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
        }

        fun showSilentNotification(context: Context, title: String, body: String) {
            val channelId = "alertvoice_silent_expiry"
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(channelId, "AlertVoice Status", NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(ch)
            }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                putExtra("open_renewal", true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val contentPi = PendingIntent.getActivity(
                context, 7002, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .setAutoCancel(true)
                .setContentIntent(contentPi)
                .build()
            nm.notify(7003, notif)
        }
    }
}
