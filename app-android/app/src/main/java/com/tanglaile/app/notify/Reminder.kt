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
import com.tanglaile.app.data.Plan
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

// 按方案里每一剂的时间各排一个提醒：调度、通知、文字设置。
// 通知里只有一句「该吃糖了」，不带药名、不带 HIV；点「吃过了」写对应那一剂的记录。
object Reminder {
    const val CHANNEL_ID = "dose_reminder"
    const val ACTION_REMIND = "com.tanglaile.app.action.REMIND"
    const val ACTION_TAKEN = "com.tanglaile.app.action.TAKEN"
    const val ACTION_DISMISS = "com.tanglaile.app.action.DISMISS"
    const val EXTRA_DATE = "date"
    const val EXTRA_SLOT = "slot"

    private const val MAX_SLOTS = 4
    private const val NOTIF_ID = 220
    private const val PREFS = "notify"
    private const val KEY_TITLE = "title"
    private const val KEY_CONTENT = "content"
    private const val DEFAULT_TITLE = "该吃糖了"
    private const val DEFAULT_CONTENT = "这一剂，别忘了。"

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
                description = "按方案时间，每剂各提醒一次；可通过通知按钮直接打卡"
                setShowBadge(true)
            }
            nm.createNotificationChannel(ch)
        }
    }

    // 每一剂下一次响的时刻：今天的时间已过就顺延到明天
    private fun nextFor(minute: Int): LocalDateTime {
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(minute / 60, minute % 60)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return next
    }

    // 给界面用：今天 08:00 / 明天 22:00，避免改完时间误以为今天还会响
    fun nextText(plan: Plan): String {
        if (plan.times.isEmpty()) return "—"
        val next = plan.times.minOf { nextFor(it) }
        val prefix = when (next.toLocalDate()) {
            LocalDate.now() -> "今天"
            LocalDate.now().plusDays(1) -> "明天"
            else -> "${next.monthValue}-${next.dayOfMonth}"
        }
        return "$prefix %02d:%02d".format(next.hour, next.minute)
    }

    // 每一剂各排一个闹钟；plans = 今天、明天各按当天生效的方案。
    // 次数变化次日生效时，今天的旧提醒和明天的新提醒都要在，不能互相覆盖。
    // 幂等：同一 (日偏移, 剂次) 覆盖同一个 PendingIntent；没排到的槽位取消。
    fun schedule(context: Context, plans: List<Plan>) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val zone = ZoneId.systemDefault()
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        val show = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val used = mutableSetOf<Int>()
        for ((dayOffset, plan) in plans.take(2).withIndex()) {
            for ((slot, minute) in plan.times.withIndex()) {
                val at = today.plusDays(dayOffset.toLong()).atTime(minute / 60, minute % 60)
                // 今天已经过的时间不排：旧的会在下面被取消
                if (!at.isAfter(now)) continue
                val rc = 21 + dayOffset * MAX_SLOTS + slot
                used += rc
                val intent = Intent(context, ReminderReceiver::class.java).apply {
                    action = ACTION_REMIND
                    putExtra(EXTRA_DATE, at.toLocalDate().toString())
                    putExtra(EXTRA_SLOT, slot)
                }
                val pi = PendingIntent.getBroadcast(
                    context, rc, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val millis = at.atZone(zone).toInstant().toEpochMilli()
                if (exact) {
                    // 闹钟式精确闹钟：MIUI 的 Greeze 会按住普通精确闹钟（日志 cached alarm!），
                    // 闹钟式让系统把它当用户可见闹钟处理，后台冻结时也更可靠
                    am.setAlarmClock(AlarmManager.AlarmClockInfo(millis, show), pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
                }
            }
        }
        for (rc in 21 until 21 + 2 * MAX_SLOTS) {
            if (rc in used) continue
            val old = PendingIntent.getBroadcast(
                context, rc,
                Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (old != null) am.cancel(old)
        }
    }

    // titleOverride / contentOverride 只给「试发」用：按弹层里还没保存的文字发一条
    fun post(
        context: Context,
        dateIso: String,
        slot: Int,
        titleOverride: String? = null,
        contentOverride: String? = null,
    ) {
        if (!notificationsGranted(context)) return
        ensureChannel(context)
        val titleText = titleOverride ?: title(context)
        val contentText = contentOverride ?: content(context)
        val open = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val taken = PendingIntent.getBroadcast(
            context, 30 + slot,
            Intent(context, DoseActionReceiver::class.java)
                .setAction(ACTION_TAKEN)
                .putExtra(EXTRA_DATE, dateIso)
                .putExtra(EXTRA_SLOT, slot),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val later = PendingIntent.getBroadcast(
            context, 12,
            Intent(context, DoseActionReceiver::class.java).setAction(ACTION_DISMISS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dose)
            .setContentTitle(titleText)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "吃过了", taken)
            .addAction(0, "稍后再说", later)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_ID + slot, n)
    }

    fun cancel(context: Context, slot: Int? = null) {
        val nm = NotificationManagerCompat.from(context)
        if (slot != null) nm.cancel(NOTIF_ID + slot)
        else (0 until MAX_SLOTS).forEach { nm.cancel(NOTIF_ID + it) }
    }
}
