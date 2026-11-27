package com.tanglaile.app.data

import java.time.LocalDate

// 服药状态的唯一映射：记录 → 显示状态。
// 没有记录时，开始使用之后、今天之前 = 派生漏服（不写行）；安装前与今天不算。
enum class DStatus { Taken, Missed, Late }

fun statusFor(rec: DoseRecord?, date: LocalDate, today: LocalDate, startDate: LocalDate): DStatus? = when {
    rec != null -> when (rec.status) {
        "TAKEN" -> DStatus.Taken
        "LATE" -> DStatus.Late
        "MISSED" -> DStatus.Missed
        else -> null
    }
    !date.isBefore(startDate) && date.isBefore(today) -> DStatus.Missed
    else -> null
}

/** 这一天打卡了没有（漏服与否只看 status，延迟也算吃到了） */
fun checkedIn(recMap: Map<LocalDate, DoseRecord>, date: LocalDate): Boolean =
    recMap[date]?.status?.let { it != "MISSED" } ?: false

// 一段窗口的统计。只有「有状态」的日子进分母：安装前、今天没打卡、未来都不算。
data class PeriodStats(
    val days: Int,
    val onTime: Int,
    val late: Int,
    val missed: Int,
    val from: LocalDate?,
    val to: LocalDate?,
) {
    val taken: Int get() = onTime + late
}

// 月卡 monthStats 与正式报告共用这一处计数，避免各算一套（共识 13）
fun countPeriod(
    recMap: Map<LocalDate, DoseRecord>,
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
): PeriodStats {
    if (to.isBefore(from)) return PeriodStats(0, 0, 0, 0, null, null)
    var days = 0
    var onTime = 0
    var late = 0
    var missed = 0
    var d = from
    while (!d.isAfter(to)) {
        when (statusFor(recMap[d], d, today, startDate)) {
            DStatus.Taken -> { onTime++; days++ }
            DStatus.Late -> { late++; days++ }
            DStatus.Missed -> { missed++; days++ }
            null -> Unit
        }
        d = d.plusDays(1)
    }
    return PeriodStats(days, onTime, late, missed, from, to)
}

/** 最长连续天数（延迟也算连续，「晚」没漏） */
data class Streak(val days: Int, val start: LocalDate?, val end: LocalDate?)

fun longestStreak(
    recMap: Map<LocalDate, DoseRecord>,
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
): Streak {
    if (to.isBefore(from)) return Streak(0, null, null)
    var best = 0
    var run = 0
    var runStart: LocalDate? = null
    var bestStart: LocalDate? = null
    var bestEnd: LocalDate? = null
    var d = from
    while (!d.isAfter(to)) {
        val ok = statusFor(recMap[d], d, today, startDate)
            .let { it == DStatus.Taken || it == DStatus.Late }
        if (ok) {
            if (run == 0) runStart = d
            run++
            if (run > best) {
                best = run
                bestStart = runStart
                bestEnd = d
            }
        } else run = 0
        d = d.plusDays(1)
    }
    return Streak(best, bestStart, bestEnd)
}

/** 报告窗口：近 N 天；今天没打卡就不算今天（与月卡「to」规则一致） */
fun reportWindow(today: LocalDate, takenToday: Boolean, spanDays: Int): Pair<LocalDate, LocalDate> {
    val to = if (takenToday) today else today.minusDays(1)
    return today.minusDays((spanDays - 1).toLong()) to to
}

/**
 * 漏服 / 延迟的原因分布：只统计这两类日子，按时不算。
 * key 为 null 表示「没填原因」；没填也计数，分布不骗人。
 */
fun reasonCounts(
    recMap: Map<LocalDate, DoseRecord>,
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
): Map<DoseReason?, Int> {
    val out = LinkedHashMap<DoseReason?, Int>()
    if (to.isBefore(from)) return out
    var d = from
    while (!d.isAfter(to)) {
        val st = statusFor(recMap[d], d, today, startDate)
        if (st == DStatus.Missed || st == DStatus.Late) {
            val r = DoseReason.of(recMap[d]?.reason)
            out[r] = (out[r] ?: 0) + 1
        }
        d = d.plusDays(1)
    }
    return out
}
