package com.tanglaile.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// 报告窗口必须与月卡同一口径：安装前的空白不进分母，今天没打卡就不算今天
class ReportStatsTest {

    private val today = LocalDate.of(2026, 11, 10)
    private val start = LocalDate.of(2026, 11, 1)
    private val one: (LocalDate) -> Int = { 1 }

    private fun takenMap(days: IntRange, missed: Int): Map<LocalDate, List<DoseRecord>> =
        days.associate { d ->
            val date = start.plusDays((d - 1).toLong())
            date to listOf(
                DoseRecord(date.toString(), 0, if (d == missed) "MISSED" else "TAKEN", 1320)
            )
        }

    @Test
    fun reportUsesTheSameWindowAsTheMonthCard() {
        val report = buildReport(takenMap(1..9, 5), today, start, spanDays = 30, planText = "22:00", due = one)
        assertEquals(LocalDate.of(2026, 10, 12), report.from) // today - 29
        assertEquals(LocalDate.of(2026, 11, 9), report.to) // 今天没打卡就不算今天
        assertEquals(29, report.days.size)
        assertEquals(9, report.stats.due) // 安装前的空白不进分母
        assertEquals(8, report.stats.taken)
        assertEquals(1, report.stats.missed)
        assertEquals("88.9", formatRate(report.rate))
        assertEquals(listOf(LocalDate.of(2026, 11, 5)), report.missedDates)
        assertEquals(4, report.streak.days) // 11-06 → 11-09
    }

    // 失败事件和统计同一口径：补记早于开始使用日照列；今天没到点的不列；方案范围外的旧剂次不算
    // 失败事件和统计同一口径：补记早于开始使用日照列；今天没到点的不列；方案范围外的旧剂次不算
    @Test
    fun failuresFollowTheSameRulesAsCounts() {
        val before = LocalDate.of(2026, 10, 30) // 开始使用前，但在报告窗口内
        val recMap = buildMap {
            put(before, listOf(DoseRecord(before.toString(), 0, "LATE", 22 * 60 + 58)))
            for (d in 1..8) {
                val date = start.plusDays((d - 1).toLong())
                put(date, listOf(DoseRecord(date.toString(), 0, "TAKEN", 1320)))
            }
            // 昨天只有越界的 slot 1：按漏服算
            put(today.minusDays(1), listOf(DoseRecord(today.minusDays(1).toString(), 1, "TAKEN", 1320)))
        }
        val report = buildReport(recMap, today, start, spanDays = 30, planText = "22:00", due = one,
            planTimes = { listOf(1320) })
        assertEquals(10, report.stats.due) // 补记 1 + 8 天按时 + 昨天漏 1
        assertEquals(1, report.stats.late)
        assertEquals(1, report.stats.missed)
        assertEquals(
            listOf(
                DoseFailure(today.minusDays(1), "漏服", "", "未补服"),
                DoseFailure(before, "延迟 58 分", "", "22:58 补服"),
            ),
            report.failures,
        )
    }

    @Test
    fun emptyReportHasNoRate() {
        val report = buildReport(emptyMap(), today, today, spanDays = 90, planText = "22:00", due = one)
        assertNull(report.rate)
        assertEquals("—", formatRate(report.rate))
        assertEquals(0, report.stats.due)
        assertEquals(89, report.days.size) // 近 90 天，今天没打卡：截止昨天
    }
}
