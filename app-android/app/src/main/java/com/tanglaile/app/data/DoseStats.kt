package com.tanglaile.app.data

import java.time.LocalDate

// 服药状态的唯一映射：记录 → 显示状态。
// 一天多剂时，每一剂单独判断；没有记录时，开始使用之后、今天之前 = 派生漏服（不写行）。
enum class DStatus { Taken, Missed, Late }

// 一天在日历 / 报告里怎么显示：全部吃完 = 已服（有延迟则「晚」），部分吃完 = 部分，一剂没吃 = 漏服
enum class DayState { Taken, Late, Partial, Missed }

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

/** 这一天实际吃到的剂数（延迟也算吃到了） */
fun takenCount(recs: List<DoseRecord>): Int = recs.count { it.status != "MISSED" }

/** 这一天应服的每一剂都吃到了（含晚） */
fun dayComplete(recs: List<DoseRecord>, due: Int): Boolean =
    due > 0 && (0 until due).all { i ->
        recs.firstOrNull { it.slot == i }?.status.let { it == "TAKEN" || it == "LATE" }
    }

/** 这一天打卡了没有（全部剂次都吃到） */
fun checkedIn(recMap: Map<LocalDate, List<DoseRecord>>, date: LocalDate, due: Int): Boolean =
    dayComplete(recMap[date].orEmpty(), due)

fun dayStateFor(
    recs: List<DoseRecord>,
    due: Int,
    date: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
): DayState? {
    if (due <= 0 || date.isAfter(today)) return null
    // 补记可以早于开始使用日（共识 22）：这样的日子有记录就照常显示、照常进统计；
    // 没有记录才留白，不把「开始使用前」的未知日子当成漏服
    if (date.isBefore(startDate) && recs.isEmpty()) return null
    // 只认当天方案范围内的剂次：方案从两次改成一次后，旧的 slot 1 记录不替 slot 0 顶数
    val inRange = recs.filter { it.slot in 0 until due }
    val taken = inRange.count { it.status != "MISSED" }
    val late = inRange.any { it.status == "LATE" }
    val explicitMissed = inRange.any { it.status == "MISSED" }
    return when {
        taken >= due -> if (late) DayState.Late else DayState.Taken
        date == today -> when {
            taken > 0 -> DayState.Partial
            explicitMissed -> DayState.Missed
            else -> null
        }
        taken > 0 -> DayState.Partial
        else -> DayState.Missed
    }
}

// 一段窗口的统计，单位是「剂」：只有到期且有状态的剂进分母；安装前、今天没打卡的剂、未来都不算。
data class PeriodStats(
    val due: Int,
    val onTime: Int,
    val late: Int,
    val missed: Int,
    val from: LocalDate?,
    val to: LocalDate?,
) {
    val taken: Int get() = onTime + late
}

// 依从率与卡底分档的唯一出处：按时 + 晚都算吃到；没有应服的日子不表态（None）
enum class AdherenceBand { Good, Watch, Warn, Danger, None }

fun adherencePercent(stats: PeriodStats): Int =
    if (stats.due == 0) 0 else stats.taken * 100 / stats.due

fun adherenceBand(stats: PeriodStats): AdherenceBand = when {
    stats.due == 0 -> AdherenceBand.None
    else -> when (adherencePercent(stats)) {
        in 95..100 -> AdherenceBand.Good
        in 90..94 -> AdherenceBand.Watch
        in 75..89 -> AdherenceBand.Warn
        else -> AdherenceBand.Danger
    }
}

// 月卡 monthStats 与正式报告共用这一处计数，避免各算一套（共识 13）
fun countPeriod(
    recMap: Map<LocalDate, List<DoseRecord>>,
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
    due: (LocalDate) -> Int,
): PeriodStats {
    if (to.isBefore(from)) return PeriodStats(0, 0, 0, 0, null, null)
    var days = 0
    var onTime = 0
    var late = 0
    var missed = 0
    var d = from
    while (!d.isAfter(to)) {
        val n = due(d)
        val recs = recMap[d].orEmpty()
        for (slot in 0 until n) {
            when (statusFor(recs.firstOrNull { it.slot == slot }, d, today, startDate)) {
                DStatus.Taken -> { onTime++; days++ }
                DStatus.Late -> { late++; days++ }
                DStatus.Missed -> { missed++; days++ }
                null -> Unit
            }
        }
        d = d.plusDays(1)
    }
    return PeriodStats(days, onTime, late, missed, from, to)
}

/** 最长连续天数：当天应服的每一剂都吃到才算连续（「晚」没漏） */
data class Streak(val days: Int, val start: LocalDate?, val end: LocalDate?)

fun longestStreak(
    recMap: Map<LocalDate, List<DoseRecord>>,
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
    due: (LocalDate) -> Int,
): Streak {
    if (to.isBefore(from)) return Streak(0, null, null)
    var best = 0
    var run = 0
    var runStart: LocalDate? = null
    var bestStart: LocalDate? = null
    var bestEnd: LocalDate? = null
    var d = from
    while (!d.isAfter(to)) {
        val ok = dayComplete(recMap[d].orEmpty(), due(d))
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

/** 报告窗口：近 N 天；今天没打卡（全部剂次）就不算今天（与月卡「to」规则一致） */
fun reportWindow(today: LocalDate, takenToday: Boolean, spanDays: Int): Pair<LocalDate, LocalDate> {
    val to = if (takenToday) today else today.minusDays(1)
    return today.minusDays((spanDays - 1).toLong()) to to
}

/**
 * 漏服 / 延迟的原因分布：按剂统计这两类，按时不算。
 * key 为 null 表示「没填原因」；没填也计数，分布不骗人。
 */
fun reasonCounts(
    recMap: Map<LocalDate, List<DoseRecord>>,
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
    due: (LocalDate) -> Int,
): Map<DoseReason?, Int> {
    val out = LinkedHashMap<DoseReason?, Int>()
    if (to.isBefore(from)) return out
    var d = from
    while (!d.isAfter(to)) {
        val recs = recMap[d].orEmpty()
        for (slot in 0 until due(d)) {
            val rec = recs.firstOrNull { it.slot == slot }
            val st = statusFor(rec, d, today, startDate)
            if (st == DStatus.Missed || st == DStatus.Late) {
                val r = DoseReason.of(rec?.reason)
                out[r] = (out[r] ?: 0) + 1
            }
        }
        d = d.plusDays(1)
    }
    return out
}
