package com.tanglaile.app.data

import java.time.LocalDate

// 失败明细：报告的「失败事件」表用，数据只从已有记录和当时的方案推出来
data class DoseFailure(
    val date: LocalDate,
    val kind: String,   // 「漏服」或「延迟 58 分」
    val reason: String, // 用户填的原因；没填是空串
    val action: String, // 「未补服」或「22:58 补服」
)

// 正式报告的数据：页面与导出文书共用，数字只在这里算一次
data class ReportData(
    val spanDays: Int,
    val from: LocalDate,
    val to: LocalDate,
    val stats: PeriodStats,
    val rate: Double?,
    val streak: Streak,
    val days: List<DayState?>,
    val missedDates: List<LocalDate>,
    val failures: List<DoseFailure>,
    val planName: String,
    val planText: String,
    val generatedOn: LocalDate,
)

fun buildReport(
    recMap: Map<LocalDate, List<DoseRecord>>,
    today: LocalDate,
    startDate: LocalDate,
    spanDays: Int,
    planText: String,
    due: (LocalDate) -> Int,
    planName: String = "",
    planTimes: (LocalDate) -> List<Int> = { emptyList() },
    generatedOn: LocalDate = today,
): ReportData {
    val (from, to) = reportWindow(today, checkedIn(recMap, today, due(today)), spanDays)
    val stats = countPeriod(recMap, from, to, today, startDate, due)
    val days = if (to.isBefore(from)) emptyList() else
        generateSequence(from) { it.plusDays(1) }
            .takeWhile { !it.isAfter(to) }
            .map { dayStateFor(recMap[it].orEmpty(), due(it), it, today, startDate) }
            .toList()
    // 失败事件与统计同一口径逐剂核对：有记录看记录（补记可以早于开始使用日）；
    // 没记录只有「开始使用后、今天之前」才派生漏服，今天未到点的不算
    val failures = mutableListOf<DoseFailure>()
    if (!to.isBefore(from)) {
        var d = from
        while (!d.isAfter(to)) {
            val times = planTimes(d)
            val recs = recMap[d].orEmpty()
            val slots = times.size.coerceAtMost(due(d))
            for (slot in 0 until slots) {
                val rec = recs.firstOrNull { it.slot == slot }
                if (rec == null) {
                    if (!d.isBefore(startDate) && d.isBefore(today)) {
                        failures += DoseFailure(d, "漏服", "", "未补服")
                    }
                    continue
                }
                val reason = DoseReason.of(rec.reason)?.label ?: ""
                when (rec.status) {
                    "MISSED" -> failures += DoseFailure(d, "漏服", reason, "未补服")
                    "LATE" -> {
                        val plan = times[slot]
                        val taken = rec.takenMinuteOfDay
                        val kind = when {
                            taken == null -> "延迟"
                            taken >= plan -> "延迟 ${taken - plan} 分"
                            else -> "提前 ${plan - taken} 分"
                        }
                        val action = if (taken == null) "补服" else "%02d:%02d 补服".format(taken / 60, taken % 60)
                        failures += DoseFailure(d, kind, reason, action)
                    }
                }
            }
            d = d.plusDays(1)
        }
    }
    return ReportData(
        spanDays = spanDays,
        from = from,
        to = to,
        stats = stats,
        rate = if (stats.due == 0) null else stats.taken * 100.0 / stats.due,
        streak = longestStreak(recMap, from, to, today, startDate, due),
        days = days,
        missedDates = days.withIndex()
            .filter { it.value == DayState.Missed || it.value == DayState.Partial }
            .map { from.plusDays(it.index.toLong()) },
        failures = failures.sortedWith(compareByDescending<DoseFailure> { it.date }),
        planName = planName,
        planText = planText,
        generatedOn = generatedOn,
    )
}

// 备注只有这一句话，页面与导出文书共用
fun reportNote(data: ReportData): String {
    val head = when {
        data.stats.due == 0 -> "这段时间还没有可算的剂次。"
        (data.rate ?: 0.0) >= 95 -> "依从率在 95% 红线之上。"
        else -> "依从率低于 95% 红线。"
    }
    val tail = if (data.failures.isEmpty()) "这段时间没有漏服或延迟。"
    else "延迟 ${data.stats.late} 次、漏服 ${data.stats.missed} 次，明细见上表。"
    return head + tail + "本报告不含姓名与诊断信息。"
}

// 体检摘要与下次复查：来自体检库和 CheckupMeta，页面与文书共用这一份
data class ReportExtras(
    val checkupLine: String,
    val nextLine: String,
)

// 报告窗口的显示名：365 天叫「近 1 年」，其余近 N 天
fun spanLabel(spanDays: Int): String = if (spanDays == 365) "近 1 年" else "近 $spanDays 天"

fun formatRate(rate: Double?): String = when {
    rate == null -> "—"
    rate == rate.toLong().toDouble() -> rate.toLong().toString()
    else -> "%.1f".format(rate)
}
