import XCTest
@testable import TanglaileCore

private func d(_ s: String) -> LocalDate { LocalDate(iso: s)! }

// 方案预设与成分：名称只做显示，说明书按成分；任何改动保存即当天生效
final class RegimenTests: XCTestCase {

    func testQlyPresetBindsFrequencyComponentsAndPerDosePills() {
        let p = presetFor(presetQLY)!
        XCTAssertEqual(p.name, "齐拉依")
        XCTAssertEqual(p.components, ["AZT", "3TC", "EFV"])
        XCTAssertEqual(p.times, [10 * 60, 22 * 60])
        XCTAssertEqual(p.pills, [2, 2])

        let plan = Regimen(
            effectiveFrom: d("2026-11-01"),
            drugName: "齐拉依",
            pills: 2,
            slotTimes: "600,1320",
            presetKey: presetQLY,
            components: "AZT,3TC,EFV",
            slotPills: "2,3"
        ).toPlan(fallbackMinute: 22 * 60)
        XCTAssertEqual(plan.doses, 2)
        XCTAssertEqual(plan.pills, [2, 3])
        XCTAssertEqual(plan.name, "齐拉依")
        XCTAssertEqual(plan.presetKey, presetQLY)
        XCTAssertTrue(plan.summary().contains("10:00 · 2 片"))
        XCTAssertTrue(plan.summary().contains("22:00 · 3 片"))
    }

    func testLegacyRowsInferComponentsFromExactPresetName() {
        let tly = Regimen(effectiveFrom: d("2026-11-01"), drugName: "替拉依", pills: 3, slotTimes: "1320")
            .toPlan(fallbackMinute: 22 * 60)
        XCTAssertEqual(tly.presetKey, presetTLY)
        XCTAssertEqual(tly.components, ["TDF", "3TC", "EFV"])
        XCTAssertEqual(tly.pills, [3])

        // 认不出的名字不猜成分，当自定义
        let custom = Regimen(effectiveFrom: d("2026-11-01"), drugName: "我的方案", pills: 2, slotTimes: "1320")
            .toPlan(fallbackMinute: 22 * 60)
        XCTAssertEqual(custom.presetKey, presetCustom)
        XCTAssertTrue(custom.components.isEmpty)
        XCTAssertEqual(custom.pills, [2])
    }

    func testSlotPillsFallsBackWhenMalformed() {
        let plan = Regimen(
            effectiveFrom: d("2026-11-01"), drugName: "齐拉依", pills: 2,
            slotTimes: "600,1320", presetKey: presetQLY, slotPills: "2"
        ).toPlan(fallbackMinute: 22 * 60)
        XCTAssertEqual(plan.pills, [2, 2])
    }

    func testTapPicksNearestUnrecordedDose() {
        let times = [10 * 60, 22 * 60]
        // 早上、中午都更靠近上午那剂；晚上更靠近晚间那剂
        XCTAssertEqual(pickDoseSlot(nowMinute: 8 * 60, times: times, recordedSlots: []), 0)
        XCTAssertEqual(pickDoseSlot(nowMinute: 13 * 60, times: times, recordedSlots: []), 0)
        XCTAssertEqual(pickDoseSlot(nowMinute: 21 * 60 + 30, times: times, recordedSlots: []), 1)
        // 上午记了就只剩晚间
        XCTAssertEqual(pickDoseSlot(nowMinute: 13 * 60, times: times, recordedSlots: [0]), 1)
        // 都记过返回 nil
        XCTAssertNil(pickDoseSlot(nowMinute: 13 * 60, times: times, recordedSlots: [0, 1]))
        // 一样近取早的
        XCTAssertEqual(pickDoseSlot(nowMinute: 11 * 60, times: [10 * 60, 12 * 60], recordedSlots: []), 0)
    }

    func testSameDayRegimenRowAppliesToday() {
        let today = d("2026-11-27")
        let regs = [
            Regimen(effectiveFrom: d("2026-11-01"), drugName: "替拉依", pills: 3, slotTimes: "1320",
                    presetKey: presetTLY, components: "TDF,3TC,EFV", slotPills: "3"),
            Regimen(effectiveFrom: today, drugName: "齐拉依", pills: 2, slotTimes: "600,1320",
                    presetKey: presetQLY, components: "AZT,3TC,EFV", slotPills: "2,2"),
        ]
        // 次数变化当天写的那一行，当天就按它算
        let plan = planAt(regs, today, fallbackMinute: 22 * 60)
        XCTAssertEqual(plan.doses, 2)
        XCTAssertEqual(plan.presetKey, presetQLY)
        // 昨天仍按旧版，不追溯
        XCTAssertEqual(planAt(regs, today.addingDays(-1), fallbackMinute: 22 * 60).doses, 1)
    }

    // 坏数据不能让界面崩：空方案、脏 slotTimes 都要退化成一句人话
    func testEmptyOrDirtyPlanDoesNotCrash() {
        let empty = Plan(name: "空", components: [], pills: [], times: [])
        XCTAssertEqual(empty.doses, 0)
        XCTAssertEqual(empty.summary(), "还没有设置服药时间")

        // slotTimes 全是垃圾时退回回退时间，而不是变成 0 剂
        let dirty = Regimen(effectiveFrom: d("2026-11-01"), drugName: "替拉依", pills: 3,
                            slotTimes: "abc,-5,2000")
        XCTAssertEqual(dirty.times(), [])
        let plan = dirty.toPlan(fallbackMinute: 22 * 60)
        XCTAssertEqual(plan.doses, 1)
        XCTAssertEqual(plan.times, [22 * 60])
    }
}

// 日期算术：跨月、跨年、闰日、周几，全部靠天数差，不能碰 Date
final class LocalDateTests: XCTestCase {

    func testRoundTripAndRejectsInvalidDates() {
        XCTAssertEqual(LocalDate(iso: "2026-11-27")!.description, "2026-11-27")
        XCTAssertNil(LocalDate(iso: "2026-02-30"))
        XCTAssertNil(LocalDate(iso: "2026-13-01"))
        XCTAssertNil(LocalDate(iso: "2026-11"))
        XCTAssertEqual(LocalDate(iso: "2024-02-29")!.description, "2024-02-29", "闰年 2 月 29 日必须合法")
    }

    func testAddingDaysCrossesMonthAndYear() {
        XCTAssertEqual(d("2026-11-30").addingDays(1), d("2026-12-01"))
        XCTAssertEqual(d("2026-12-31").addingDays(1), d("2027-01-01"))
        XCTAssertEqual(d("2027-01-01").addingDays(-1), d("2026-12-31"))
        XCTAssertEqual(d("2024-02-28").addingDays(1), d("2024-02-29"), "闰年")
        XCTAssertEqual(d("2025-02-28").addingDays(1), d("2025-03-01"), "平年")
        XCTAssertEqual(d("2026-11-27").days(until: d("2026-11-28")), 1)
    }

    func testAddingMonthsClampsToMonthEnd() {
        XCTAssertEqual(d("2026-01-31").addingMonths(1), d("2026-02-28"))
        XCTAssertEqual(d("2024-01-31").addingMonths(1), d("2024-02-29"), "闰年收到 29")
        XCTAssertEqual(d("2026-11-15").addingMonths(-1), d("2026-10-15"))
        XCTAssertEqual(d("2026-12-15").addingMonths(1), d("2027-01-15"), "跨年")
        XCTAssertEqual(d("2026-11-15").firstDayOfMonth, d("2026-11-01"))
        XCTAssertEqual(d("2026-02-10").daysInMonth, 28)
    }

    func testWeekdayIsISO() {
        // 2026-11-27 是周五（ISO 里 5）
        XCTAssertEqual(d("2026-11-27").weekday, 5)
        XCTAssertEqual(d("2026-11-27").weekdayText, "五")
        XCTAssertEqual(d("1970-01-01").weekday, 4, "1970-01-01 是周四")
        // 2026-11-29 周日 = 7，2026-11-30 周一 = 1
        XCTAssertEqual(d("2026-11-29").weekday, 7)
        XCTAssertEqual(d("2026-11-30").weekday, 1)
    }

    func testEpochMathMatchesKnownDates() {
        XCTAssertEqual(d("1970-01-01").daysSinceEpoch, 0)
        XCTAssertEqual(d("1970-01-02").daysSinceEpoch, 1)
        XCTAssertEqual(d("1969-12-31").daysSinceEpoch, -1)
        // 2026-11-27 与 1970-01-01 相距 20784 天（用 Get-Date 的 (date - epoch).Days 核过）
        XCTAssertEqual(d("2026-11-27").daysSinceEpoch, 20784)
    }
}
