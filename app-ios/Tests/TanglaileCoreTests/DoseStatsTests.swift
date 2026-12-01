import XCTest
@testable import TanglaileCore

private let today = LocalDate(iso: "2026-11-10")!
private let start = LocalDate(iso: "2026-11-01")!

private func rec(_ date: LocalDate, _ status: DoseStatus, slot: Int = 0, minute: Int? = nil, reason: String? = nil) -> DoseRecord {
    DoseRecord(date: date, slot: slot, status: status, takenMinuteOfDay: minute, reason: reason)
}

private func d(_ s: String) -> LocalDate { LocalDate(iso: s)! }

private let one: (LocalDate) -> Int = { _ in 1 }
private let two: (LocalDate) -> Int = { _ in 2 }

// 统计口径的红线：安装前、今天未打卡不进分母；漏服由无记录派生；延迟算吃到；一天多剂按剂算
final class DoseStatsTests: XCTestCase {

    func testMissedIsDerivedOnlyBetweenStartAndToday() {
        XCTAssertEqual(statusFor(nil, date: start, today: today, startDate: start), .missed)
        XCTAssertNil(statusFor(nil, date: start.addingDays(-1), today: today, startDate: start), "安装前不算漏服")
        XCTAssertNil(statusFor(nil, date: today, today: today, startDate: start), "今天还没过完，不派生漏服")
        XCTAssertEqual(statusFor(rec(start, .taken, minute: 1320), date: start, today: today, startDate: start), .taken)
    }

    func testCountPeriodCountsOnlyKnownDays() {
        let recMap: [LocalDate: [DoseRecord]] = [
            d("2026-11-01"): [rec(d("2026-11-01"), .taken)],
            d("2026-11-02"): [rec(d("2026-11-02"), .late)],
            d("2026-11-03"): [rec(d("2026-11-03"), .missed)],
            d("2026-11-04"): [rec(d("2026-11-04"), .taken)],
        ]
        // 窗口从安装前两天开始：那两天无记录也不进分母
        let s = countPeriod(recMap, from: d("2026-10-30"), to: d("2026-11-09"), today: today, startDate: start, due: one)
        XCTAssertEqual(s.due, 9)
        XCTAssertEqual(s.onTime, 2)
        XCTAssertEqual(s.late, 1)
        XCTAssertEqual(s.missed, 6) // 11-03 显式漏服 + 11-05..11-09 派生漏服
        XCTAssertEqual(s.taken, 3)
        XCTAssertEqual(s.from, d("2026-10-30"))
        XCTAssertEqual(s.to, d("2026-11-09"))
    }

    func testEmptyRangeIsZero() {
        let s = countPeriod([:], from: today, to: today.addingDays(-1), today: today, startDate: start, due: one)
        XCTAssertEqual(s.due, 0)
        XCTAssertNil(s.from)
        XCTAssertNil(s.to)
    }

    func testTodayCountsOnlyAfterCheckIn() {
        // 今天没打卡：窗口截止昨天，今天不进分母
        let notYet = reportWindow(today: today, takenToday: false, spanDays: 3)
        XCTAssertEqual(notYet.from, d("2026-11-08"))
        XCTAssertEqual(notYet.to, d("2026-11-09"))
        // 今天打了卡：今天进窗口
        let done = reportWindow(today: today, takenToday: true, spanDays: 3)
        XCTAssertEqual(done.from, d("2026-11-08"))
        XCTAssertEqual(done.to, today)
        // 90 天窗口含首尾共 90 天
        let ninety = reportWindow(today: today, takenToday: true, spanDays: 90)
        XCTAssertEqual(ninety.from.days(until: ninety.to), 89)
    }

    func testReasonsCountMissedAndLateOnly() {
        let recMap: [LocalDate: [DoseRecord]] = [
            d("2026-11-01"): [rec(d("2026-11-01"), .taken)],
            d("2026-11-02"): [rec(d("2026-11-02"), .late, reason: DoseReason.forgot.rawValue)],
            d("2026-11-03"): [rec(d("2026-11-03"), .missed, reason: DoseReason.forgot.rawValue)],
            d("2026-11-04"): [rec(d("2026-11-04"), .missed, reason: DoseReason.noPills.rawValue)],
            // 11-05 派生漏服，没填原因;11-06 按时,不算
            d("2026-11-06"): [rec(d("2026-11-06"), .taken)],
        ]
        let r = reasonCounts(recMap, from: start, to: d("2026-11-09"), today: today, startDate: start, due: one)
        func count(_ reason: DoseReason?) -> Int? {
            r.first { $0.reason == reason }?.count
        }
        XCTAssertEqual(count(.forgot), 2)
        XCTAssertEqual(count(.noPills), 1)
        XCTAssertEqual(count(nil), 4) // 11-05 + 11-07..11-09 派生漏服
        XCTAssertEqual(r.reduce(0) { $0 + $1.count }, 7)
        // 没填原因的那一行在界面上写「没填」，不替用户猜
        XCTAssertEqual(r.first { $0.reason == nil }?.label, "没填")
        XCTAssertTrue(reasonCounts([:], from: today, to: today.addingDays(-1), today: today, startDate: start, due: one).isEmpty)
    }

    func testLongestStreakBreaksOnMiss() {
        let recMap: [LocalDate: [DoseRecord]] = [
            d("2026-11-01"): [rec(d("2026-11-01"), .taken)],
            d("2026-11-02"): [rec(d("2026-11-02"), .late)],
            d("2026-11-03"): [rec(d("2026-11-03"), .missed)],
            d("2026-11-04"): [rec(d("2026-11-04"), .taken)],
            d("2026-11-05"): [rec(d("2026-11-05"), .taken)],
            d("2026-11-06"): [rec(d("2026-11-06"), .taken)],
        ]
        let s = longestStreak(recMap, from: start, to: d("2026-11-06"), today: today, startDate: start, due: one)
        XCTAssertEqual(s.days, 3)
        XCTAssertEqual(s.start, d("2026-11-04"))
        XCTAssertEqual(s.end, d("2026-11-06"))
    }

    func testTwoDosesCountEachDoseAndPartialDayIsNotStreak() {
        let d1 = d("2026-11-01")
        let d2 = d("2026-11-02")
        let recMap: [LocalDate: [DoseRecord]] = [
            d1: [rec(d1, .taken, slot: 0, minute: 480), rec(d1, .taken, slot: 1, minute: 1320)],
            // 第二天只吃了下午那剂：整天不算连续，漏的那一剂进分母
            d2: [rec(d2, .taken, slot: 1, minute: 1330)],
        ]
        let s = countPeriod(recMap, from: d1, to: d2, today: today, startDate: start, due: two)
        XCTAssertEqual(s.due, 4)
        XCTAssertEqual(s.onTime, 3)
        XCTAssertEqual(s.missed, 1)
        XCTAssertEqual(dayStateFor(recMap[d2]!, due: 2, date: d2, today: today, startDate: start), .partial)
        XCTAssertEqual(dayStateFor(recMap[d1]!, due: 2, date: d1, today: today, startDate: start), .taken)
        let streak = longestStreak(recMap, from: d1, to: d2, today: today, startDate: start, due: two)
        XCTAssertEqual(streak.days, 1)
        XCTAssertEqual(streak.start, d1)
    }

    // 补记早于开始使用日的日子：有记录就照常显示、照常进统计，和月卡数字对得上；
    // 没有记录的日子仍然留白（不惩罚未知）
    func testBackfilledDayBeforeStartDateIsShownAndCounted() {
        let startLate = d("2026-11-25")
        let later = d("2026-11-28")
        let back = d("2026-11-20")
        let recs = [rec(back, .late)]
        XCTAssertEqual(dayStateFor(recs, due: 1, date: back, today: later, startDate: startLate), .late)
        let s = countPeriod([back: recs], from: back, to: back, today: later, startDate: startLate, due: one)
        XCTAssertEqual(s.due, 1)
        XCTAssertEqual(s.late, 1)
        XCTAssertNil(dayStateFor([], due: 1, date: back.addingDays(-1), today: later, startDate: startLate))
    }

    func testTodayPartialIsNotMissedYet() {
        let recMap: [LocalDate: [DoseRecord]] = [today: [rec(today, .taken, slot: 0, minute: 480)]]
        XCTAssertEqual(dayStateFor(recMap[today]!, due: 2, date: today, today: today, startDate: start), .partial)
        // 今天一剂都没打卡：不显示漏服，还是空白格
        XCTAssertNil(dayStateFor([], due: 2, date: today, today: today, startDate: start))
    }

    func testAdherenceBandsFollowPercent() {
        func s(due: Int, taken: Int) -> PeriodStats {
            PeriodStats(due: due, onTime: taken, late: 0, missed: due - taken, from: nil, to: nil)
        }
        XCTAssertEqual(adherencePercent(s(due: 10, taken: 10)), 100)
        XCTAssertEqual(adherencePercent(s(due: 17, taken: 16)), 94) // 94.1 向下取整
        XCTAssertEqual(adherenceBand(s(due: 20, taken: 19)), .good)   // 95%
        XCTAssertEqual(adherenceBand(s(due: 20, taken: 18)), .watch)  // 90%
        XCTAssertEqual(adherenceBand(s(due: 20, taken: 15)), .warn)   // 75%
        XCTAssertEqual(adherenceBand(s(due: 20, taken: 14)), .danger) // 70%
        XCTAssertEqual(adherenceBand(s(due: 0, taken: 0)), .none)
    }

    func testPlanChangeIsNotRetroactive() {
        let regimens = [
            Regimen(effectiveFrom: d("2026-11-01"), drugName: "替拉依", pills: 3, slotTimes: "480"),
            Regimen(effectiveFrom: d("2026-11-05"), drugName: "替拉依", pills: 3, slotTimes: "480,1320"),
        ]
        let due = dueCounter(regimens, fallbackMinute: 22 * 60)
        XCTAssertEqual(due(d("2026-11-04")), 1)
        XCTAssertEqual(due(d("2026-11-05")), 2)
        XCTAssertEqual(due(d("2026-11-20")), 2)
        // 第一版生效日之前：用第一版，不凭空多出历史剂次
        XCTAssertEqual(planAt(regimens, d("2026-10-20"), fallbackMinute: 22 * 60).label(0), "上午 08:00")
    }
}
