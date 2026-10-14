package org.openekg

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.util.Calendar

/** Schedules a daily "take an ECG" notification via AlarmManager, surviving reboot. */
object Reminders {
    private const val CHANNEL = "ecg_reminder"
    private const val NOTIF_ID = 1001
    private const val REQ = 42
    private const val ACTION = "org.openekg.REMINDER"

    fun apply(context: Context, enabled: Boolean, hour: Int, minute: Int) {
        if (enabled) schedule(context, hour, minute) else cancel(context)
    }

    private fun schedule(context: Context, hour: Int, minute: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, next.timeInMillis, AlarmManager.INTERVAL_DAY, pending(context))
    }

    private fun cancel(context: Context) {
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(context))
    }

    private fun pending(context: Context): PendingIntent {
        val intent = Intent(context, Receiver::class.java).setAction(ACTION)
        return PendingIntent.getBroadcast(context, REQ, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun notify(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "ECG reminder", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Time for an ECG")
            .setContentText("Take a quick reading with OpenEKG.")
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { androidx.core.app.NotificationManagerCompat.from(context).notify(NOTIF_ID, n) }
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
                val s = SettingsStore(context).load()
                if (s.reminderEnabled) apply(context, true, s.reminderHour, s.reminderMinute)
            } else {
                notify(context)
            }
        }
    }
}
