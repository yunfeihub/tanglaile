import Foundation
import XCTest
@testable import TanglaileCore

private func d(_ s: String) -> LocalDate { LocalDate(iso: s)! }

// 正式报告与数据层逐剂核对：文书上的数字只能来自 ReportData，
// 页面与 PDF/图片不得各算一份（报告窗口与月卡同一口径）。
final class ReportStatsTests: XCTestCase {

    private let today = d("2026-11-10")
    private let start = d("2026-11-01")
    private let one: (LocalDate) -> Int = { _ in 1 }

    private func rec(
        _ date: LocalDate, _ status: DoseStatus,
        slot: Int = 0, minute: Int? = nil, reason: String? = nil
    ) -> DoseRecord {
        DoseRecord(date: date, slot: slot, status: status, takenMinuteOfDay: minute, reason: reason)
    }

    func testReportWindowFollowsMonthCardRule() {
        // 今天没打卡：窗口截止昨天，今天不进统计（与月卡 to 规则一致）
        let data = buildReport(
            [:], today: today, startDate: start, spanDays: 30, planText: "每天 晚上 22:00 · 3 片", due: one
        )
        XCTAssertEqual(data.to, today.addingDays(-1))
        XCTAssertEqual(data.from, today.addingDays(-29))

        // 今天打了卡：今天进窗口
        let done = buildReport(
            [today: [rec(today, .taken)]], today: today, startDate: start, spanDays: 30, planText: "", due: one
        )
        XCTAssertEqual(done.to, today)
        // 11-01..11-09 无记录派生漏服 9 剂 + 今天 1 剂按时
        XCTAssertEqual(done.stats.missed, 9)
        XCTAssertEqual(done.stats.onTime, 1)
    }

    // 失败事件的条数必须与统计口径逐条对得上，不能一边说漏 7 次、一边只列 3 行
    func testFailuresMatchStatsAndCarryMinuteDelta() {
        let recMap: [LocalDate: [DoseRecord]] = [
            d("2026-11-02"): [rec(d("2026-11-02"), .late, minute: 1378, reason: DoseReason.forgot.rawValue)],
            d("2026-11-03"): [rec(d("2026-11-03"), .missed, reason: DoseReason.noPills.rawValue)],
            d("2026-11-04"): [rec(d("2026-11-04"), .taken, minute: 1320)],
        ]
        let data = buildReport(
            recMap, today: today, startDate: start, spanDays: 30, planText: "每天 晚上 22:00 · 3 片",
            due: one, planName: "替拉依", planTimes: { _ in [22 * 60] }
        )
        // 窗口 10-12 .. 11-09；安装日之前留白，所以漏服只从 11-01 起算：
        // 11-01 派生、11-03 显式、11-05..11-09 派生 = 7 剂漏服，加 11-02 晚 58 分 = 8 条失败事件
        XCTAssertEqual(data.stats.due, 9)
        XCTAssertEqual(data.stats.onTime, 1)
        XCTAssertEqual(data.stats.late, 1)
        XCTAssertEqual(data.stats.missed, 7)
        XCTAssertEqual(data.failures.count, 8)
        XCTAssertEqual(data.failures.count, data.stats.late + data.stats.missed)

        let late = data.failures.first { $0.date == d("2026-11-02") }
        XCTAssertEqual(late?.kind, "延迟 58 分")
        XCTAssertEqual(late?.reason, "忘了")
        XCTAssertEqual(late?.action, "22:58 补服")

        // 原因只在漏服 / 延迟上：按时那剂不带原因
        XCTAssertTrue(data.failures.allSatisfy { $0.kind != "按时" })
    }

    // 补记时选了「晚」但没记时间：只写「延迟」，不编一个分钟数出来
    func testLateWithoutMinuteDoesNotInventNumber() {
        let recMap: [LocalDate: [DoseRecord]] = [
            d("2026-11-02"): [rec(d("2026-11-02"), .late, minute: nil)],
        ]
        let data = buildReport(
            recMap, today: today, startDate: start, spanDays: 30, planText: "",
            due: one, planTimes: { _ in [22 * 60] }
        )
        let late = data.failures.first { $0.date == d("2026-11-02") }
        XCTAssertEqual(late?.kind, "延迟")
        XCTAssertEqual(late?.action, "补服")
    }

    func testEarlyDoseReportsAsEarly() {
        let recMap: [LocalDate: [DoseRecord]] = [
            d("2026-11-02"): [rec(d("2026-11-02"), .late, minute: 1200)],
        ]
        let data = buildReport(
            recMap, today: today, startDate: start, spanDays: 30, planText: "",
            due: one, planTimes: { _ in [22 * 60] }
        )
        XCTAssertEqual(data.failures.first { $0.date == d("2026-11-02") }?.kind, "提前 120 分")
    }

    func testNoteStatesRedLineWithoutNamingAnything() {
        // 只给一天可算的剂次，且按时吃到：依从率 100%，在红线之上
        let good = buildReport(
            [d("2026-11-09"): [rec(d("2026-11-09"), .taken)]],
            today: today, startDate: d("2026-11-09"), spanDays: 30, planText: "", due: one
        )
        XCTAssertEqual(good.rate, 100)
        XCTAssertTrue(reportNote(good).contains("95% 红线之上"))

        let empty = buildReport([:], today: today, startDate: start, spanDays: 1, planText: "", due: { _ in 0 })
        XCTAssertTrue(reportNote(empty).contains("还没有可算的剂次"))
        // 文书不出现姓名与诊断信息
        XCTAssertTrue(reportNote(empty).contains("本报告不含姓名与诊断信息"))
    }

    func testSpanLabelAndRateFormatting() {
        XCTAssertEqual(spanLabel(365), "近 1 年")
        XCTAssertEqual(spanLabel(90), "近 90 天")
        XCTAssertEqual(formatRate(nil), "—")
        XCTAssertEqual(formatRate(100), "100")
        XCTAssertEqual(formatRate(96.7), "96.7")
    }

    // 部分完成的日子也要算「有问题的日子」——它没吃全，但也不是整天空白
    func testMissedDatesIncludePartialDays() {
        let two: (LocalDate) -> Int = { _ in 2 }
        let recMap: [LocalDate: [DoseRecord]] = [
            d("2026-11-02"): [rec(d("2026-11-02"), .taken, slot: 0, minute: 600)],
        ]
        // 窗口 11-02 .. 11-09，覆盖到 11-02 那天
        let data = buildReport(
            recMap, today: today, startDate: d("2026-11-02"), spanDays: 9, planText: "",
            due: two, planTimes: { _ in [600, 1320] }
        )
        XCTAssertEqual(data.from, d("2026-11-02"))
        XCTAssertEqual(data.days.first, DayState.partial)
        XCTAssertTrue(data.missedDates.contains(d("2026-11-02")))
    }
}
