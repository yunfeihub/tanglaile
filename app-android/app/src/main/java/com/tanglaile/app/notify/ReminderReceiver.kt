package com.tanglaile.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate

// 闹钟到点：发通知，并排下一天；开机/改时间/升级后只负责重排，不发通知。
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                Reminder.schedule(context)
                CheckupReminder.schedule(context)
            }

            Reminder.ACTION_REMIND -> {
                val dateIso = intent.getStringExtra(Reminder.EXTRA_DATE) ?: LocalDate.now().toString()
                Reminder.post(context, dateIso)
                Reminder.schedule(context)
            }
        }
    }
}
