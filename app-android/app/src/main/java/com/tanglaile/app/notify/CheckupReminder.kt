package com.tanglaile.app.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.tanglaile.app.MainActivity
import com.tanglaile.app.R
import com.tanglaile.app.data.CheckupMeta
import java.time.ZoneId

// 复查提醒：只设一次，到复查日 09:00 提醒；文案中性，不带任何病名
object CheckupReminder {
    const val CHANNEL_ID = "checkup_due"
    const val ACTION_DUE = "com.tanglaile.app.action.CHECKUP"
    private const val NOTIF_ID = 221

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, 22,
            Intent(context, CheckupReceiver::class.java).setAction(ACTION_DUE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val date = CheckupMeta.nextDate(context)
        if (date == null) {
            am.cancel(pi)
            return
        }
        val zone = ZoneId.systemDefault()
        val at = date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        if (at <= System.currentTimeMillis()) {
            am.cancel(pi)
            return
        }
        val show = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) {
            // 与服药提醒同一策略：闹钟式让 MIUI 冻结后台时也会唤醒
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun post(context: Context) {
        if (!Reminder.notificationsGranted(context)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "复查提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "到复查日提醒一次"
                    setShowBadge(true)
                }
            )
        }
        val open = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dose)
            .setContentTitle("该体检了")
            .setContentText("约好的复查日到了，别忘了。")
            .setStyle(NotificationCompat.BigTextStyle().bigText("约好的复查日到了，别忘了。"))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_ID, n)
    }
}

class CheckupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == CheckupReminder.ACTION_DUE) {
            CheckupReminder.post(context.applicationContext)
        }
    }
}
