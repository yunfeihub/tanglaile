package com.tanglaile.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tanglaile.app.data.AppDb
import com.tanglaile.app.data.Meta
import com.tanglaile.app.data.planAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

// 闹钟到点：发对应那一剂的通知，并排下一天；开机/改时间/升级后只负责重排，不发通知。
// 方案存在库里，重排要读库，所以走 goAsync + 后台协程。
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> reschedule(context)

            Reminder.ACTION_REMIND -> {
                val dateIso = intent.getStringExtra(Reminder.EXTRA_DATE) ?: LocalDate.now().toString()
                val slot = intent.getIntExtra(Reminder.EXTRA_SLOT, 0)
                Reminder.post(context, dateIso, slot)
                reschedule(context)
            }

            Reminder.ACTION_TEST -> {
                // 试发：定时转到后台再发，和真提醒走同一条路
                Reminder.post(
                    context,
                    LocalDate.now().toString(),
                    0,
                    intent.getStringExtra(Reminder.EXTRA_TITLE),
                    intent.getStringExtra(Reminder.EXTRA_CONTENT),
                    demo = true,
                )
            }
        }
    }

    private fun reschedule(context: Context) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val regimens = AppDb.get(app).regimenDao().all()
                val fb = Meta.planMinute(app)
                val now = LocalDate.now()
                Reminder.schedule(
                    app,
                    listOf(planAt(regimens, now, fb), planAt(regimens, now.plusDays(1), fb))
                )
            }
            CheckupReminder.schedule(app)
            pending.finish()
        }
    }
}
