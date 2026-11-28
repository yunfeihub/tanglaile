package com.tanglaile.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// 统计口径的红线：安装前、今天未打卡不进分母；漏服由无记录派生；延迟算吃到；一天多剂按剂算
class DoseStatsTest {

    private val today = LocalDate.of(2026, 11, 10)
    private val start = LocalDate.of(2026, 11, 1)
    private val one: (LocalDate) -> Int = { 1 }
    private val two: (LocalDate) -> Int = { 2 }

    private fun rec(date: LocalDate, status: String, slot: Int = 0, minute: Int? = null, reason: String? = null) =
        DoseRecord(date.toString(), slot, status, minute, reason)

    private fun day(date: LocalDate, vararg recs: DoseRecord) = date to recs.toList()

    @Test
    fun missedIsDerivedOnlyBetweenStartAndToday() {
        assertEquals(DStatus.Missed, statusFor(null, start, today, start))
        assertNull("安装前不算漏服", statusFor(null, start.minusDays(1), today, start))
        assertNull("今天还没过完，不派生漏服", statusFor(null, today, today, start))
        assertEquals(DStatus.Taken, statusFor(rec(start, "TAKEN", minute = 1320), start, today, start))
    }

    @Test
    fun countPeriodCountsOnlyKnownDays() {
        val recMap = mapOf(
            day(LocalDate.of(2026, 11, 1), rec(LocalDate.of(2026, 11, 1), "TAKEN")),
            day(LocalDate.of(2026, 11, 2), rec(LocalDate.of(2026, 11, 2), "LATE")),
            day(LocalDate.of(2026, 11, 3), rec(LocalDate.of(2026, 11, 3), "MISSED")),
            day(LocalDate.of(2026, 11, 4), rec(LocalDate.of(2026, 11, 4), "TAKEN")),
        )
        // 窗口从安装前两天开始：那两天无记录也不进分母
        val s = countPeriod(recMap, LocalDate.of(2026, 10, 30), LocalDate.of(2026, 11, 9), today, start, one)
        assertEquals(9, s.due)
        assertEquals(2, s.onTime)
        assertEquals(1, s.late)
        assertEquals(6, s.missed) // 11-03 显式漏服 + 11-05..11-09 派生漏服
        assertEquals(3, s.taken)
        assertEquals(LocalDate.of(2026, 10, 30), s.from)
        assertEquals(LocalDate.of(2026, 11, 9), s.to)
    }

    @Test
    fun emptyRangeIsZero() {
        val s = countPeriod(emptyMap(), today, today.minusDays(1), today, start, one)
        assertEquals(0, s.due)
        assertNull(s.from)
        assertNull(s.to)
    }

    @Test
    fun todayCountsOnlyAfterCheckIn() {
        // 今天没打卡：窗口截止昨天，今天不进分母
        val notYet = reportWindow(today, takenToday = false, spanDays = 3)
        assertEquals(LocalDate.of(2026, 11, 8) to LocalDate.of(2026, 11, 9), notYet)
        // 今天打了卡：今天进窗口
        val done = reportWindow(today, takenToday = true, spanDays = 3)
        assertEquals(LocalDate.of(2026, 11, 8) to today, done)
        // 90 天窗口含首尾共 90 天
        val ninety = reportWindow(today, takenToday = true, spanDays = 90)
        assertEquals(89L, java.time.temporal.ChronoUnit.DAYS.between(ninety.first, ninety.second))
    }

    @Test
    fun reasonsCountMissedAndLateOnly() {
        val recMap = mapOf(
            day(LocalDate.of(2026, 11, 1), rec(LocalDate.of(2026, 11, 1), "TAKEN")),
            day(LocalDate.of(2026, 11, 2), rec(LocalDate.of(2026, 11, 2), "LATE", reason = DoseReason.FORGOT.code)),
            day(LocalDate.of(2026, 11, 3), rec(LocalDate.of(2026, 11, 3), "MISSED", reason = DoseReason.FORGOT.code)),
            day(LocalDate.of(2026, 11, 4), rec(LocalDate.of(2026, 11, 4), "MISSED", reason = DoseReason.NO_PILLS.code)),
            // 11-05 派生漏服，没填原因;11-06 按时,不算
            day(LocalDate.of(2026, 11, 6), rec(LocalDate.of(2026, 11, 6), "TAKEN")),
        )
        val r = reasonCounts(recMap, start, LocalDate.of(2026, 11, 9), today, start, one)
        assertEquals(2, r[DoseReason.FORGOT])
        assertEquals(1, r[DoseReason.NO_PILLS])
        assertEquals(4, r[null]) // 11-05 + 11-07..11-09 派生漏服
        assertEquals(7, r.values.sum()) // 11-02..11-05 与 11-07..11-09
        assertEquals(emptyMap<DoseReason?, Int>(), reasonCounts(emptyMap(), today, today.minusDays(1), today, start, one))
    }

    @Test
    fun longestStreakBreaksOnMiss() {
        val recMap = mapOf(
            day(LocalDate.of(2026, 11, 1), rec(LocalDate.of(2026, 11, 1), "TAKEN")),
            day(LocalDate.of(2026, 11, 2), rec(LocalDate.of(2026, 11, 2), "LATE")),
            day(LocalDate.of(2026, 11, 3), rec(LocalDate.of(2026, 11, 3), "MISSED")),
            day(LocalDate.of(2026, 11, 4), rec(LocalDate.of(2026, 11, 4), "TAKEN")),
            day(LocalDate.of(2026, 11, 5), rec(LocalDate.of(2026, 11, 5), "TAKEN")),
            day(LocalDate.of(2026, 11, 6), rec(LocalDate.of(2026, 11, 6), "TAKEN")),
        )
        val s = longestStreak(recMap, start, LocalDate.of(2026, 11, 6), today, start, one)
        assertEquals(3, s.days)
        assertEquals(LocalDate.of(2026, 11, 4), s.start)
        assertEquals(LocalDate.of(2026, 11, 6), s.end)
    }

    @Test
    fun twoDosesCountEachDoseAndPartialDayIsNotStreak() {
        val d1 = LocalDate.of(2026, 11, 1)
        val d2 = LocalDate.of(2026, 11, 2)
        val recMap = mapOf(
            day(d1, rec(d1, "TAKEN", 0, 480), rec(d1, "TAKEN", 1, 1320)),
            // 第二天只吃了下午那剂：整天不算连续，漏的那一剂进分母
            day(d2, rec(d2, "TAKEN", 1, 1330)),
        )
        val s = countPeriod(recMap, d1, d2, today, start, two)
        assertEquals(4, s.due)
        assertEquals(3, s.onTime)
        assertEquals(1, s.missed)
        assertEquals(DayState.Partial, dayStateFor(recMap[d2].orEmpty(), 2, d2, today, start))
        assertEquals(DayState.Taken, dayStateFor(recMap[d1].orEmpty(), 2, d1, today, start))
        val streak = longestStreak(recMap, d1, d2, today, start, two)
        assertEquals(1, streak.days)
        assertEquals(d1, streak.start)
    }

    // 补记早于开始使用日的日子：有记录就照常显示、照常进统计，和月卡数字对得上；
    // 没有记录的日子仍然留白（不惩罚未知）
    @Test
    fun backfilledDayBeforeStartDateIsShownAndCounted() {
        val startLate = LocalDate.of(2026, 11, 25)
        val later = LocalDate.of(2026, 11, 28)
        val back = LocalDate.of(2026, 11, 20)
        val recs = listOf(rec(back, "LATE"))
        assertEquals(DayState.Late, dayStateFor(recs, 1, back, later, startLate))
        val s = countPeriod(mapOf(day(back, recs.first())), back, back, later, startLate, one)
        assertEquals(1, s.due)
        assertEquals(1, s.late)
        assertNull(dayStateFor(emptyList(), 1, back.minusDays(1), later, startLate))
    }

    @Test
    fun todayPartialIsNotMissedYet() {
        val recMap = mapOf(day(today, rec(today, "TAKEN", 0, 480)))
        assertEquals(DayState.Partial, dayStateFor(recMap[today].orEmpty(), 2, today, today, start))
        // 今天一剂都没打卡：不显示漏服，还是空白格
        assertNull(dayStateFor(emptyList(), 2, today, today, start))
    }

    @Test
    fun adherenceBandsFollowPercent() {
        fun s(due: Int, taken: Int) = PeriodStats(due, onTime = taken, late = 0, missed = due - taken, from = null, to = null)
        assertEquals(100, adherencePercent(s(10, 10)))
        assertEquals(94, adherencePercent(s(17, 16))) // 94.1 向下取整
        assertEquals(AdherenceBand.Good, adherenceBand(s(20, 19)))   // 95%
        assertEquals(AdherenceBand.Watch, adherenceBand(s(20, 18)))  // 90%
        assertEquals(AdherenceBand.Warn, adherenceBand(s(20, 15)))   // 75%
        assertEquals(AdherenceBand.Danger, adherenceBand(s(20, 14))) // 70%
        assertEquals(AdherenceBand.None, adherenceBand(s(0, 0)))
    }

    @Test
    fun planChangeIsNotRetroactive() {
        val regimens = listOf(
            Regimen("2026-11-01", "替拉依", 3, "480"),
            Regimen("2026-11-05", "替拉依", 3, "480,1320"),
        )
        val due = dueCounter(regimens, 22 * 60)
        assertEquals(1, due(LocalDate.of(2026, 11, 4)))
        assertEquals(2, due(LocalDate.of(2026, 11, 5)))
        assertEquals(2, due(LocalDate.of(2026, 11, 20)))
        // 第一版生效日之前：用第一版，不凭空多出历史剂次
        assertEquals("上午 08:00", planAt(regimens, LocalDate.of(2026, 10, 20), 22 * 60).label(0))
    }
}
