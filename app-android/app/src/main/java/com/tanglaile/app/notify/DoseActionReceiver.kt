package com.tanglaile.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tanglaile.app.data.AppDb
import com.tanglaile.app.data.DoseRecord
import com.tanglaile.app.data.Meta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

// 通知栏按钮：吃过了 → 写当天的记录（早于 20:00 或隔天补点算延迟）；稍后再说 → 只收起通知。
class DoseActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Reminder.ACTION_DISMISS -> Reminder.cancel(context)

            Reminder.ACTION_TAKEN -> {
                val app = context.applicationContext
                val target = intent.getStringExtra(Reminder.EXTRA_DATE) ?: LocalDate.now().toString()
                val todayIso = LocalDate.now().toString()
                val now = LocalTime.now()
                val minute = now.hour * 60 + now.minute
                // 计划时间前后 2 小时算按时，超过算延迟
                val plan = Meta.planMinute(app)
                val onTime = target == todayIso &&
                    minute >= (plan - 120).coerceAtLeast(0) && minute <= plan + 120
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        val dao = AppDb.get(app).doseDao()
                        val existing = dao.get(target)
                        // 已有记录（在 App 里点过/补记过）不覆盖，只收通知
                        if (existing == null || existing.status == "MISSED") {
                            dao.upsert(
                                DoseRecord(
                                    date = target,
                                    status = if (onTime) "TAKEN" else "LATE",
                                    takenMinuteOfDay = if (target == todayIso) minute else null
                                )
                            )
                        }
                    }
                    Reminder.cancel(app)
                    pending.finish()
                }
            }
        }
    }
}
