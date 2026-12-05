package com.tanglaile.app.notify

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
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
// 通知里只有一句「该吃糖了」，不带药名、不带病名；点「吃过了」写对应那一剂的记录。
object Reminder {
    // 渠道只负责把通知显示出来；声音、振动全部由 app 自己播（见 playSound）。
    // 原因：MIUI 会把系统渠道的声音开关默认关成「无」（框架层有声音、MIUI 层盖掉），
    // 靠渠道声音在小米/红米上根本不响；app 自己播放实测能正常出声，且走铃声流、天然跟随静音。
    private const val CHANNEL_ID = "dose_reminder_v7"
    const val ACTION_REMIND = "com.tanglaile.app.action.REMIND"
    const val ACTION_TAKEN = "com.tanglaile.app.action.TAKEN"
    const val ACTION_DISMISS = "com.tanglaile.app.action.DISMISS"
    const val ACTION_TEST = "com.tanglaile.app.action.TEST"
    const val EXTRA_DATE = "date"
    const val EXTRA_SLOT = "slot"
    const val EXTRA_TITLE = "test_title"
    const val EXTRA_CONTENT = "test_content"

    private const val MAX_SLOTS = 4
    private const val NOTIF_ID = 220
    private const val PREFS = "notify"
    private const val KEY_TITLE = "title"
    private const val KEY_CONTENT = "content"
    private const val KEY_SOUND = "sound"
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

    // 铃声：存用户选的系统铃声 uri；没选过（空串）= 系统默认通知音
    fun soundUri(context: Context): Uri {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SOUND, "") ?: ""
        return if (raw.isBlank()) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) else Uri.parse(raw)
    }

    fun setSound(context: Context, uri: Uri) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SOUND, uri.toString())
            .apply()
    }

    fun soundLabel(context: Context): String {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SOUND, "") ?: ""
        if (raw.isBlank()) return "系统默认"
        return runCatching {
            RingtoneManager.getRingtone(context, Uri.parse(raw))?.getTitle(context)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "系统默认"
    }

    // 应用内铃声列表：MIUI 上系统的 ACTION_RINGTONE_PICKER 没有默认处理者，
    // 只能自己枚举。默认音放第一个，后面是系统里所有通知音，按显示名排序。
    data class SoundOption(val label: String, val uri: Uri)

    fun ringtoneOptions(context: Context): List<SoundOption> {
        val out = ArrayList<SoundOption>()
        out += SoundOption("系统默认", RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
        val rm = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_NOTIFICATION) }
        val cursor = runCatching { rm.cursor }.getOrNull() ?: return out
        cursor.use { c ->
            // 游标只有 _id/title，铃声 uri 要用 getRingtoneUri(position) 从 _id 现拼，
            // 不能读 URI_COLUMN_INDEX（那不是真的 uri，会把所有行去重成一条）
            while (c.moveToNext()) {
                val title = c.getString(RingtoneManager.TITLE_COLUMN_INDEX)
                    ?.removeSuffix("_preview")
                    ?.takeIf { it.isNotBlank() } ?: continue
                val uri = rm.getRingtoneUri(c.position) ?: continue
                // 跳过和「系统默认」同一个 uri 的重复项
                if (out.none { it.uri == uri }) out += SoundOption(title, uri)
            }
        }
        return out
    }

    // 试听：短响一下，帮用户确认挑的是哪个
    fun previewSound(context: Context, uri: Uri) {
        runCatching {
            RingtoneManager.getRingtone(context, uri)?.play()
        }
    }

    // 当前正在响的提醒铃声（提醒类会一直响到用户处理，或来新提醒/取消时停）
    private var ringing: Ringtone? = null

    // 发提醒时自己把铃声响出来：MIUI 会把系统渠道声音默认关成「无」，靠渠道不响；
    // app 自己播不受这个限制，且走铃声流，系统静音/振动模式下会自然被静音（跟随系统）。
    // 用户静音或勿扰时干脆不播，尊重用户的静音选择。
    fun playSound(context: Context) {
        val am = context.getSystemService(AudioManager::class.java) ?: return
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm != null && nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return
        stopSound()
        val tone = runCatching { RingtoneManager.getRingtone(context, soundUri(context)) }.getOrNull() ?: return
        runCatching {
            tone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            tone.play()
            ringing = tone
        }
    }

    fun stopSound() {
        runCatching { ringing?.stop() }
        ringing = null
    }

    fun notificationsGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // 清掉所有旧剂量提醒渠道（旧 v1~v6、按铃声分的那批）
        nm.notificationChannels
            .map { it.id }
            .filter { it.startsWith("dose_reminder") && it != CHANNEL_ID }
            .forEach { nm.deleteNotificationChannel(it) }
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            // 渠道不挂声音：声音由 playSound 自己播（MIUI 会把渠道声音默认关掉，靠它不响）。
            // 重要性仍给 HIGH，让通知能横幅弹出、进通知栏靠前。
            val ch = NotificationChannel(CHANNEL_ID, "服药提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "按方案时间，每剂各提醒一次；可通过通知按钮直接打卡"
                setSound(null, null)
                setShowBadge(true)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 180, 400)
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
    // 今天与明天的提醒都要在，不能互相覆盖。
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

    // 试发不能在应用里直接发：MIUI 会把应用自己在前台时发的那条按静默处理，
    // 测不出真实提醒响不响。改成 5 秒后由闹钟转到后台的接收器去发，和真提醒同一条路。
    fun scheduleTest(context: Context, title: String, content: String) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val show = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pi = PendingIntent.getBroadcast(
            context, 20,
            Intent(context, ReminderReceiver::class.java).apply {
                action = ACTION_TEST
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_CONTENT, content)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = System.currentTimeMillis() + 5_000
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
        } else {
            am.set(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    // titleOverride / contentOverride 只给「试发」用：按弹层里还没保存的文字发一条
    fun post(
        context: Context,
        dateIso: String,
        slot: Int,
        titleOverride: String? = null,
        contentOverride: String? = null,
        demo: Boolean = false,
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
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dose)
            .setContentTitle(titleText)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // 服药是提醒类通知：显式标出来，别被系统当成普通推送压掉
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
        // 试发只是听个响，不给「吃过了」按钮，免得误点记上一剂
        if (!demo) {
            builder.addAction(0, "吃过了", taken)
            builder.addAction(0, "稍后再说", later)
        }
        NotificationManagerCompat.from(context).notify(NOTIF_ID + slot, builder.build())
        // 声音自己播：渠道声音在 MIUI 上会被默认关掉，靠它不响
        playSound(context)
    }

    fun cancel(context: Context, slot: Int? = null) {
        stopSound()
        val nm = NotificationManagerCompat.from(context)
        if (slot != null) nm.cancel(NOTIF_ID + slot)
        else (0 until MAX_SLOTS).forEach { nm.cancel(NOTIF_ID + it) }
    }
}
