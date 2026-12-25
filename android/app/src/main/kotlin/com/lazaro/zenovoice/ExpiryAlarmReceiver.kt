package com.lazaro.zenovoice

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationCompat

class ExpiryAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("AlertVoicePrefs", Context.MODE_PRIVATE)
        val expiryMillis = prefs.getLong("expiry_millis", 0L)
        val now = System.currentTimeMillis()

        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            if (expiryMillis > now) {
                scheduleExpiryAlarm(context, expiryMillis)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    try {
                        NotificationListenerService.requestRebind(
                            ComponentName(context, WhatsAppNotificationService::class.java)
                        )
                    } catch (_: Exception) {}
                }
                return
            } else if (expiryMillis == 0L) {
                return
            }
        }

        if (expiryMillis > 0L && now >= expiryMillis) {
            prefs.edit().putLong("expiry_millis", 0L).apply()
            val title = prefs.getString("expired_title", "AlertVoice Paused • Time Expired") ?: "AlertVoice Paused • Time Expired"
            val body = prefs.getString("expired_body", "Your voice reader timer has ended. Tap to reactivate for 1, 3, or 7 days.") ?: "Tap to reactivate."
            showSilentNotification(context, title, body)
        }
    }

    companion object {
        fun scheduleExpiryAlarm(context: Context, triggerAtMillis: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ExpiryAlarmReceiver::class.java).apply {
                action = "ACTION_TIMER_EXPIRED"
            }
            val pi = PendingIntent.getBroadcast(
                context, 2002, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
                }
            } catch (_: Exception) {}
        }

        fun cancelExpiryAlarm(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ExpiryAlarmReceiver::class.java).apply {
                action = "ACTION_TIMER_EXPIRED"
            }
            val pi = PendingIntent.getBroadcast(
                context, 2002, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
        }

        fun showSilentNotification(context: Context, title: String, body: String) {
            val channelId = "alertvoice_silent_channel"
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId, "AlertVoice Status", NotificationManager.IMPORTANCE_LOW
                ).apply {
                    setSound(null, null)
                    enableVibration(false)
                    enableLights(false)
                }
                manager.createNotificationChannel(channel)
            }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            manager.notify(1001, notification)
        }
    }
}
