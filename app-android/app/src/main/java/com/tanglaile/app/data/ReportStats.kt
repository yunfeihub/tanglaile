package com.tanglaile.app.data

import java.time.LocalDate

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
    generatedOn: LocalDate = today,
): ReportData {
    val (from, to) = reportWindow(today, checkedIn(recMap, today, due(today)), spanDays)
    val stats = countPeriod(recMap, from, to, today, startDate, due)
    val days = if (to.isBefore(from)) emptyList() else
        generateSequence(from) { it.plusDays(1) }
            .takeWhile { !it.isAfter(to) }
            .map { dayStateFor(recMap[it].orEmpty(), due(it), it, today, startDate) }
            .toList()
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
        planText = planText,
        generatedOn = generatedOn,
    )
}

// 报告窗口的显示名：365 天叫「近 1 年」，其余近 N 天
fun spanLabel(spanDays: Int): String = if (spanDays == 365) "近 1 年" else "近 $spanDays 天"

fun formatRate(rate: Double?): String = when {
    rate == null -> "—"
    rate == rate.toLong().toDouble() -> rate.toLong().toString()
    else -> "%.1f".format(rate)
}
