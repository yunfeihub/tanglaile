package com.tanglaile.app.notify

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.tanglaile.app.MainActivity
import com.tanglaile.app.R
import com.tanglaile.app.data.Meta
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

// 每天按用户设定的时间提醒：调度、通知、文字设置。
// 通知里只有「该吃糖了」，不带药名、不带 HIV；点「吃过了」直接写记录。
object Reminder {
    const val CHANNEL_ID = "dose_reminder"
    const val ACTION_REMIND = "com.tanglaile.app.action.REMIND"
    const val ACTION_TAKEN = "com.tanglaile.app.action.TAKEN"
    const val ACTION_DISMISS = "com.tanglaile.app.action.DISMISS"
    const val EXTRA_DATE = "date"

    private const val NOTIF_ID = 220
    private const val PREFS = "notify"
    private const val KEY_TITLE = "title"
    private const val KEY_CONTENT = "content"
    private const val DEFAULT_TITLE = "该吃糖了"
    private const val DEFAULT_CONTENT = "今晚这颗，别忘了。"

    fun title(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TITLE, DEFAULT_TITLE) ?: DEFAULT_TITLE

    fun content(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CONTENT, DEFAULT_CONTENT) ?: DEFAULT_CONTENT

    fun setText(context: Context, title: String, content: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TITLE, title.trim())
            .putString(KEY_CONTENT, content.trim())
            .apply()
    }

    fun notificationsGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, "服药提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "每天一次，提醒吃药；可通过通知按钮直接打卡"
                setShowBadge(true)
            }
            nm.createNotificationChannel(ch)
        }
    }

    // 下一次提醒的时刻：今天的时间已过就顺延到明天
    fun nextTrigger(context: Context): LocalDateTime {
        val now = LocalDateTime.now()
        val plan = Meta.planMinute(context)
        var next = now.toLocalDate().atTime(plan / 60, plan % 60)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return next
    }

    // 给界面用：今晚 21:06 / 明天 21:06，避免改完时间误以为今晚会响
    fun nextText(context: Context): String {
        val next = nextTrigger(context)
        val prefix = when (next.toLocalDate()) {
            LocalDate.now() -> "今晚"
            LocalDate.now().plusDays(1) -> "明天"
            else -> "${next.monthValue}-${next.dayOfMonth}"
        }
        return "$prefix %02d:%02d".format(next.hour, next.minute)
    }

    // 排下一次提醒；精确权限不可用时退化为允许待机的非精确闹钟。
    // 幂等：重复调用只会覆盖同一个 PendingIntent。
    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val zone = ZoneId.systemDefault()
        val next = nextTrigger(context)
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMIND
            putExtra(EXTRA_DATE, next.toLocalDate().toString())
        }
        val pi = PendingIntent.getBroadcast(
            context, 21, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = next.atZone(zone).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) {
            // 闹钟式精确闹钟：MIUI 的 Greeze 会按住普通精确闹钟（日志 cached alarm!），
            // 闹钟式让系统把它当用户可见闹钟处理，后台冻结时也更可靠
            val show = PendingIntent.getActivity(
                context, 10,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun post(context: Context, dateIso: String) {
        if (!notificationsGranted(context)) return
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val taken = PendingIntent.getBroadcast(
            context, 11,
            Intent(context, DoseActionReceiver::class.java)
                .setAction(ACTION_TAKEN)
                .putExtra(EXTRA_DATE, dateIso),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val later = PendingIntent.getBroadcast(
            context, 12,
            Intent(context, DoseActionReceiver::class.java).setAction(ACTION_DISMISS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dose)
            .setContentTitle(title(context))
            .setContentText(content(context))
            .setStyle(NotificationCompat.BigTextStyle().bigText(content(context)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "吃过了", taken)
            .addAction(0, "稍后再说", later)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_ID, n)
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIF_ID)
    }
}
