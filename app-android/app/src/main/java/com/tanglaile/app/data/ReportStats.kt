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
    val days: List<DStatus?>,
    val missedDates: List<LocalDate>,
    val planText: String,
    val generatedOn: LocalDate,
)

fun buildReport(
    recMap: Map<LocalDate, DoseRecord>,
    today: LocalDate,
    startDate: LocalDate,
    spanDays: Int,
    planText: String,
    generatedOn: LocalDate = today,
): ReportData {
    val (from, to) = reportWindow(today, checkedIn(recMap, today), spanDays)
    val stats = countPeriod(recMap, from, to, today, startDate)
    val days = if (to.isBefore(from)) emptyList() else
        generateSequence(from) { it.plusDays(1) }
            .takeWhile { !it.isAfter(to) }
            .map { statusFor(recMap[it], it, today, startDate) }
            .toList()
    return ReportData(
        spanDays = spanDays,
        from = from,
        to = to,
        stats = stats,
        rate = if (stats.days == 0) null else stats.taken * 100.0 / stats.days,
        streak = longestStreak(recMap, from, to, today, startDate),
        days = days,
        missedDates = days.withIndex()
            .filter { it.value == DStatus.Missed }
            .map { from.plusDays(it.index.toLong()) },
        planText = planText,
        generatedOn = generatedOn,
    )
}

fun formatRate(rate: Double?): String = when {
    rate == null -> "—"
    rate == rate.toLong().toDouble() -> rate.toLong().toString()
    else -> "%.1f".format(rate)
}
