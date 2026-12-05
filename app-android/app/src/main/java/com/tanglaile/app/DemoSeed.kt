package com.tanglaile.app

import android.content.Context
import com.tanglaile.app.data.AppDb
import com.tanglaile.app.data.CheckupMeta
import com.tanglaile.app.data.CheckupRecord
import com.tanglaile.app.data.CheckupValue
import com.tanglaile.app.data.DoseRecord
import com.tanglaile.app.data.Meta
import com.tanglaile.app.data.Metrics
import com.tanglaile.app.data.Regimen
import com.tanglaile.app.data.abnormalFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

// 演示包专用：首次启动灌一套贴近真实的模拟数据，只用来录文章动图。
// 只在 BuildConfig.DEMO 的构建里调用；正式包不会执行到这里。
object DemoSeed {

    fun ensure(context: Context) {
        runBlocking {
            withContext(Dispatchers.IO) {
                val db = AppDb.get(context)
                if (db.doseDao().getAll().isNotEmpty()) return@withContext

                val today = LocalDate.now()
                val start = today.minusDays(95)
                val planMinute = (java.time.LocalTime.now().toSecondOfDay() / 60 - 5).coerceAtLeast(0)

                Meta.setStartDate(context, start)
                Meta.setPlanMinute(context, planMinute)

                db.regimenDao().upsert(
                    Regimen(
                        effectiveFrom = start.toString(),
                        drugName = "替拉依",
                        pills = 3,
                        slotTimes = planMinute.toString(),
                        presetKey = "tly",
                        components = "TDF,3TC,EFV",
                        slotPills = "3"
                    )
                )

                // 95 天里：3 天漏服、3 天早服、其余按时；今天留空，录屏时现场打卡
                val missedAgo = setOf(12L, 40L, 72L)
                val lateAgo = setOf(8L, 23L, 55L)
                val records = ArrayList<DoseRecord>()
                for (ago in 95L downTo 1L) {
                    val d = today.minusDays(ago)
                    when {
                        ago in missedAgo && ago == 40L ->
                            records += DoseRecord(d.toString(), 0, "MISSED", null, "FORGOT")
                        ago in missedAgo -> Unit // 不写行：漏服由「已到时间 + 无记录」派生
                        ago in lateAgo ->
                            records += DoseRecord(d.toString(), 0, "LATE", 19 * 60 + 10)
                        else -> {
                            val drift = ((ago * 7) % 50).toInt() - 25
                            records += DoseRecord(d.toString(), 0, "TAKEN", planMinute + drift)
                        }
                    }
                }
                db.doseDao().insertAll(records)

                // 三次化验：病毒载量一路下降、CD4 回升，和真实的随访节奏一致
                // 病载检测下限 20：低于 20 只写 <20（测不到），不写 19 这种不存在的精确值
                seedCheckup(db, today.minusDays(90), "38", 356.0, 41.0, 30.0, 12.5, 78.0, 4.2, 148.0, 210.0)
                seedCheckup(db, today.minusDays(45), "21", 438.0, 33.0, 29.0, 11.8, 74.0, 4.6, 151.0, 225.0)
                seedCheckup(db, today.minusDays(5), "<20", 521.0, 28.0, 26.0, 10.9, 71.0, 5.0, 155.0, 238.0)

                CheckupMeta.setNext(context, today.plusDays(21), "病载 + CD4")
            }
        }
    }

    private suspend fun seedCheckup(
        db: AppDb,
        date: LocalDate,
        viralLoad: String,
        cd4: Double,
        alt: Double,
        ast: Double,
        tbil: Double,
        crea: Double,
        wbc: Double,
        hgb: Double,
        plt: Double,
    ) {
        val values = ArrayList<CheckupValue>()
        // 病载按文本存：可能是 "38" 这种数值，也可能是 "<20"（测不到）
        Metrics.byKey("viral_load")?.let { m ->
            val num = viralLoad.trim().toDoubleOrNull()
            values += CheckupValue(
                recordId = 0,
                metricKey = "viral_load",
                valueNum = num,
                valueText = viralLoad.trim(),
                unit = m.unit,
                refLow = null,
                refHigh = 20.0,
                refText = m.defaultRef,
                abnormal = abnormalFor(m, num, viralLoad, null, 20.0),
                pending = false
            )
        }
        val nums = linkedMapOf(
            "cd4" to Triple(cd4, 410.0, 1590.0),
            "alt" to Triple(alt, 7.0, 40.0),
            "ast" to Triple(ast, 13.0, 35.0),
            "tbil" to Triple(tbil, 3.4, 20.5),
            "crea" to Triple(crea, 57.0, 97.0),
            "wbc" to Triple(wbc, 3.5, 9.5),
            "hgb" to Triple(hgb, 130.0, 175.0),
            "plt" to Triple(plt, 125.0, 350.0),
        )
        for ((key, t) in nums) {
            val m = Metrics.byKey(key) ?: continue
            val (num, low, high) = t
            values += CheckupValue(
                recordId = 0,
                metricKey = key,
                valueNum = num,
                valueText = formatNum(num),
                unit = m.unit,
                refLow = low,
                refHigh = high,
                refText = m.defaultRef,
                abnormal = abnormalFor(m, num, "", low, high),
                pending = false
            )
        }
        for (key in listOf("urine_protein", "urine_blood")) {
            val m = Metrics.byKey(key) ?: continue
            values += CheckupValue(
                recordId = 0,
                metricKey = key,
                valueNum = null,
                valueText = "阴性",
                unit = m.unit,
                refText = m.defaultRef,
                abnormal = abnormalFor(m, null, "阴性", null, null),
                pending = false
            )
        }
        db.checkupDao().save(
            CheckupRecord(
                date = date.toString(),
                institution = "市第三医院",
                note = "",
                createdAt = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            ),
            values
        )
    }

    private fun formatNum(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
}
