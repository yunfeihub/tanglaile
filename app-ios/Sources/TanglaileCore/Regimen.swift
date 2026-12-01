import Foundation

/// 方案不是固定死的：药名、成分、每剂片数、每剂时间都可改。
/// 每次改动写一行并带生效日，旧行保留——历史月份的应服数按「那一天当时生效的方案」算，不追溯。
public struct Regimen: Hashable, Sendable {
    public var effectiveFrom: LocalDate
    public var drugName: String
    public var pills: Int
    /// 逗号分隔的分钟数，如 "480,1320"
    public var slotTimes: String
    /// 预设键（tly / qly / custom）与成分编码（如 "TDF,3TC,EFV"）；说明书按成分走
    public var presetKey: String
    public var components: String
    /// 每剂片数（如 "2,2"）；空则回退到 pills
    public var slotPills: String

    public init(
        effectiveFrom: LocalDate,
        drugName: String,
        pills: Int,
        slotTimes: String,
        presetKey: String = "",
        components: String = "",
        slotPills: String = ""
    ) {
        self.effectiveFrom = effectiveFrom
        self.drugName = drugName
        self.pills = pills
        self.slotTimes = slotTimes
        self.presetKey = presetKey
        self.components = components
        self.slotPills = slotPills
    }

    public func times() -> [Int] {
        let parsed = slotTimes
            .split(separator: ",")
            .compactMap { Int($0.trimmingCharacters(in: .whitespaces)) }
            .filter { (0..<1440).contains($0) }
        return Array(Set(parsed)).sorted()
    }

    public func comps() -> [String] {
        components
            .split(separator: ",")
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
    }

    public func pillsPerSlot() -> [Int] {
        let parsed = slotPills
            .split(separator: ",")
            .compactMap { Int($0.trimmingCharacters(in: .whitespaces)) }
            .filter { $0 > 0 }
        let n = max(times().count, 1)
        return parsed.count == n ? parsed : Array(repeating: max(pills, 1), count: n)
    }
}

/// 某一天实际生效的方案
public struct Plan: Hashable, Sendable {
    public var name: String
    public var components: [String]
    public var pills: [Int]
    public var times: [Int]
    public var presetKey: String

    public init(name: String, components: [String], pills: [Int], times: [Int], presetKey: String = presetCustom) {
        self.name = name
        self.components = components
        self.pills = pills
        self.times = times
        self.presetKey = presetKey
    }

    public var doses: Int { times.count }

    public func timeText(_ index: Int) -> String { slotTimeText(times[index]) }

    public func label(_ index: Int) -> String { slotLabel(times[index]) }

    public func pillText(_ index: Int) -> String {
        let p = index < pills.count ? pills[index] : (pills.first ?? 0)
        return "\(p) 片"
    }

    /// 「每天 晚上 22:00 · 3 片」/「每天 2 次（10:00 / 22:00）· 每次 2 片」
    public func summary() -> String {
        // 空方案不该让界面崩：返回一句空话，由页面决定是否显示
        guard !times.isEmpty else { return "还没有设置服药时间" }
        if doses <= 1 { return "每天 \(label(0)) · \(pillText(0))" }
        let samePills = Set(pills).count <= 1
        if samePills {
            let t = (0..<doses).map { timeText($0) }.joined(separator: " / ")
            return "每天 \(doses) 次（\(t)）· 每次 \(pillText(0))"
        }
        let t = (0..<doses).map { "\(timeText($0)) · \(pillText($0))" }.joined(separator: " / ")
        return "每天 \(doses) 次（\(t)）"
    }
}

public func slotTimeText(_ minute: Int) -> String {
    String(format: "%02d:%02d", minute / 60, minute % 60)
}

public func slotPart(_ minute: Int) -> String {
    let h = minute / 60
    if h < 12 { return "上午" }
    if h < 18 { return "下午" }
    return "晚上"
}

public func slotLabel(_ minute: Int) -> String {
    "\(slotPart(minute)) \(slotTimeText(minute))"
}

extension Regimen {
    public func toPlan(fallbackMinute: Int) -> Plan {
        let t = times().isEmpty ? [fallbackMinute] : times()
        let preset = presetFor(presetKey) ?? inferPreset(drugName)
        let comps = self.comps().isEmpty ? (preset?.components ?? []) : self.comps()
        let slotPills = pillsPerSlot()
        return Plan(
            name: drugName,
            components: comps,
            pills: slotPills.count == t.count ? slotPills : Array(repeating: max(pills, 1), count: t.count),
            times: t,
            presetKey: preset?.key ?? presetCustom
        )
    }
}

/// 取某一天生效的方案：effectiveFrom <= 日期 的最后一版；早于第一版则用第一版；没有方案回退默认一处时间
public func planAt(_ regimens: [Regimen], _ date: LocalDate, fallbackMinute: Int) -> Plan {
    let sorted = regimens.sorted { $0.effectiveFrom < $1.effectiveFrom }
    guard let first = sorted.first else {
        return Plan("替拉依", ["TDF", "3TC", "EFV"], [3], [fallbackMinute], presetTLY)
    }
    let hit = sorted.last { $0.effectiveFrom <= date } ?? first
    return hit.toPlan(fallbackMinute: fallbackMinute)
}

/// 统计与界面共用：某一天应服几剂
public func dueCounter(_ regimens: [Regimen], fallbackMinute: Int) -> (LocalDate) -> Int {
    { d in planAt(regimens, d, fallbackMinute: fallbackMinute).doses }
}

/// 点今天格该记哪一剂：在没记的剂里取计划时间离现在最近的那一剂（一样近取早的）。
/// 返回 nil 表示今天都记过了。早于计划 2 小时以上不许记，由界面负责拦下。
public func pickDoseSlot(nowMinute: Int, times: [Int], recordedSlots: Set<Int>) -> Int? {
    times.indices
        .filter { !recordedSlots.contains($0) }
        .min { a, b in
            let da = abs(times[a] - nowMinute)
            let db = abs(times[b] - nowMinute)
            if da != db { return da < db }
            return times[a] < times[b]
        }
}
