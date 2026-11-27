package com.tanglaile.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// 统计口径的红线：安装前、今天未打卡不进分母；漏服由无记录派生；延迟算吃到
class DoseStatsTest {

    private val today = LocalDate.of(2026, 11, 10)
    private val start = LocalDate.of(2026, 11, 1)

    private fun rec(date: LocalDate, status: String) =
        date to DoseRecord(date.toString(), status, null)

    @Test
    fun missedIsDerivedOnlyBetweenStartAndToday() {
        assertEquals(DStatus.Missed, statusFor(null, start, today, start))
        assertNull("安装前不算漏服", statusFor(null, start.minusDays(1), today, start))
        assertNull("今天还没过完，不派生漏服", statusFor(null, today, today, start))
        assertEquals(DStatus.Taken, statusFor(DoseRecord(start.toString(), "TAKEN", 1320), start, today, start))
    }

    @Test
    fun countPeriodCountsOnlyKnownDays() {
        val recMap = mapOf(
            rec(LocalDate.of(2026, 11, 1), "TAKEN"),
            rec(LocalDate.of(2026, 11, 2), "LATE"),
            rec(LocalDate.of(2026, 11, 3), "MISSED"),
            rec(LocalDate.of(2026, 11, 4), "TAKEN"),
        )
        // 窗口从安装前两天开始：那两天无记录也不进分母
        val s = countPeriod(recMap, LocalDate.of(2026, 10, 30), LocalDate.of(2026, 11, 9), today, start)
        assertEquals(9, s.days)
        assertEquals(2, s.onTime)
        assertEquals(1, s.late)
        assertEquals(6, s.missed) // 11-03 显式漏服 + 11-05..11-09 派生漏服
        assertEquals(3, s.taken)
        assertEquals(LocalDate.of(2026, 10, 30), s.from)
        assertEquals(LocalDate.of(2026, 11, 9), s.to)
    }

    @Test
    fun emptyRangeIsZero() {
        val s = countPeriod(emptyMap(), today, today.minusDays(1), today, start)
        assertEquals(0, s.days)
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
            rec(LocalDate.of(2026, 11, 1), "TAKEN"),
            LocalDate.of(2026, 11, 2) to DoseRecord("2026-11-02", "LATE", null, DoseReason.FORGOT.code),
            LocalDate.of(2026, 11, 3) to DoseRecord("2026-11-03", "MISSED", null, DoseReason.FORGOT.code),
            LocalDate.of(2026, 11, 4) to DoseRecord("2026-11-04", "MISSED", null, DoseReason.NO_PILLS.code),
            // 11-05 派生漏服，没填原因;11-06 按时,不算
            rec(LocalDate.of(2026, 11, 6), "TAKEN"),
        )
        val r = reasonCounts(recMap, start, LocalDate.of(2026, 11, 9), today, start)
        assertEquals(2, r[DoseReason.FORGOT])
        assertEquals(1, r[DoseReason.NO_PILLS])
        assertEquals(4, r[null]) // 11-05 + 11-07..11-09 派生漏服
        assertEquals(7, r.values.sum()) // 11-02..11-05 与 11-07..11-09
        assertEquals(emptyMap<DoseReason?, Int>(), reasonCounts(emptyMap(), today, today.minusDays(1), today, start))
    }

    @Test
    fun longestStreakBreaksOnMiss() {
        val recMap = mapOf(
            rec(LocalDate.of(2026, 11, 1), "TAKEN"),
            rec(LocalDate.of(2026, 11, 2), "LATE"),
            rec(LocalDate.of(2026, 11, 3), "MISSED"),
            rec(LocalDate.of(2026, 11, 4), "TAKEN"),
            rec(LocalDate.of(2026, 11, 5), "TAKEN"),
            rec(LocalDate.of(2026, 11, 6), "TAKEN"),
        )
        val s = longestStreak(recMap, start, LocalDate.of(2026, 11, 6), today, start)
        assertEquals(3, s.days)
        assertEquals(LocalDate.of(2026, 11, 4), s.start)
        assertEquals(LocalDate.of(2026, 11, 6), s.end)
    }
}
