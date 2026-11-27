package com.tanglaile.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tanglaile.app.data.AppDb
import com.tanglaile.app.data.DoseRecord
import com.tanglaile.app.data.Meta
import com.tanglaile.app.data.planAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

// 通知栏按钮：吃过了 → 写通知对应那一剂的记录（按该剂时间的 ±2 小时判按时）；稍后再说 → 只收起通知。
class DoseActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Reminder.ACTION_DISMISS -> Reminder.cancel(context)

            Reminder.ACTION_TAKEN -> {
                val app = context.applicationContext
                val target = intent.getStringExtra(Reminder.EXTRA_DATE) ?: LocalDate.now().toString()
                val slot = intent.getIntExtra(Reminder.EXTRA_SLOT, 0)
                val todayIso = LocalDate.now().toString()
                val now = LocalTime.now()
                val minute = now.hour * 60 + now.minute
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        val db = AppDb.get(app)
                        val plan = planAt(db.regimenDao().all(), LocalDate.parse(target), Meta.planMinute(app))
                        val slotTime = plan.times.getOrNull(slot) ?: plan.times.firstOrNull() ?: Meta.planMinute(app)
                        // 该剂时间前后 2 小时算按时，超过算延迟
                        val onTime = target == todayIso &&
                            minute >= (slotTime - 120).coerceAtLeast(0) && minute <= slotTime + 120
                        val dao = db.doseDao()
                        val existing = dao.getDay(target).firstOrNull { it.slot == slot }
                        // 已有记录（在 App 里点过/补记过）不覆盖，只收通知
                        if (existing == null || existing.status == "MISSED") {
                            dao.upsert(
                                DoseRecord(
                                    date = target,
                                    slot = slot,
                                    status = if (onTime) "TAKEN" else "LATE",
                                    takenMinuteOfDay = if (target == todayIso) minute else null
                                )
                            )
                        }
                    }
                    Reminder.cancel(app, slot)
                    pending.finish()
                }
            }
        }
    }
}
