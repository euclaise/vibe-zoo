package com.analectaday

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object DailyNotifier {
    const val CHANNEL = "daily"
    const val EXTRA_DAY = "com.analectaday.EPOCH_DAY"
    private const val NOTIF_ID = 1
    private const val ALARM_REQ = 100

    fun createChannel(context: Context) {
        val ch = NotificationChannel(CHANNEL, context.getString(R.string.channel_name), NotificationManager.IMPORTANCE_DEFAULT)
        ch.description = context.getString(R.string.channel_desc)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    fun hasPostPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun canExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun alarmIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, ALARM_REQ, Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Next time the alert should fire, strictly in the future. */
    fun nextTrigger(hour: Int, minute: Int, now: LocalDateTime = LocalDateTime.now()): LocalDateTime {
        val at = LocalTime.of(hour, minute)
        var t = now.toLocalDate().atTime(at)
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t
    }

    /** (Re-)arm or cancel the single daily alarm according to the settings. */
    fun schedule(context: Context) {
        val prefs = Prefs(context)
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(context)
        am.cancel(pi)
        if (!prefs.notifyEnabled) return
        val millis = nextTrigger(prefs.notifyHour, prefs.notifyMinute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (canExact(context)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        } else {
            // Inexact, but still allowed to fire in Doze. Usually within minutes.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        }
    }

    /** Post today's passage (computed now, at fire time). */
    fun postToday(context: Context, force: Boolean = false) {
        val prefs = Prefs(context)
        val today = LocalDate.now()
        if (!force && prefs.lastNotifiedDay == today.toEpochDay()) return
        if (!hasPostPermission(context)) return
        createChannel(context)

        val p = Library.get(context).forDay(today)
        val withZh = prefs.showZh
        val big = (if (withZh) p.zh + "\n\n" else "") + p.en + (if (p.note.isNotEmpty()) "\n\n(" + p.note + ")" else "")

        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_DAY, today.toEpochDay())
        val contentPi = PendingIntent.getActivity(
            context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_seal)
            .setColor(ContextCompat.getColor(context, R.color.seal))
            .setContentTitle(p.heading)
            .setContentText(p.en)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID, n)
            // A manual "show now" must not use up the day's scheduled alert.
            if (!force) prefs.lastNotifiedDay = today.toEpochDay()
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post; nothing to do.
        }
    }
}

/** Fires once a day: posts the passage and arms tomorrow's alarm. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                DailyNotifier.postToday(context)
                DailyNotifier.schedule(context)
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/** Alarms don't survive reboots, app updates or clock changes; re-arm after each. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                // If the phone was off at alert time, catch up on today's passage.
                val prefs = Prefs(context)
                val now = LocalDateTime.now()
                val due = now.toLocalDate().atTime(prefs.notifyHour, prefs.notifyMinute)
                if (prefs.notifyEnabled && !now.isBefore(due)) DailyNotifier.postToday(context)
                DailyNotifier.schedule(context)
            }
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> DailyNotifier.schedule(context)
        }
    }
}
