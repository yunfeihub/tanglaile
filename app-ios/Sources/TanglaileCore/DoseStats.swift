import Foundation

/// 服药状态的唯一映射：记录 → 显示状态。
/// 一天多剂时，每一剂单独判断；没有记录时，开始使用之后、今天之前 = 派生漏服（不写行）。
public enum DStatus: Equatable, Hashable, Sendable {
    case taken, missed, late
}

/// 一天在日历 / 报告里怎么显示：全部吃完 = 已服（有延迟则「晚」），部分吃完 = 部分，一剂没吃 = 漏服
public enum DayState: Equatable, Hashable, Sendable {
    case taken, late, partial, missed
}

/// 依从率分档。阈值只在这里定义，页面不得各算一套
public enum AdherenceBand: Equatable, Hashable, Sendable {
    case good, watch, warn, danger, none
}

public func statusFor(
    _ rec: DoseRecord?,
    date: LocalDate,
    today: LocalDate,
    startDate: LocalDate
) -> DStatus? {
    if let rec {
        switch rec.status {
        case .taken: return .taken
        case .late: return .late
        case .missed: return .missed
        }
    }
    if date >= startDate && date < today { return .missed }
    return nil
}

/// 这一天实际吃到的剂数（延迟也算吃到了）
public func takenCount(_ recs: [DoseRecord]) -> Int {
    recs.filter { $0.status != .missed }.count
}

/// 这一天应服的每一剂都吃到了（含晚）
public func dayComplete(_ recs: [DoseRecord], due: Int) -> Bool {
    guard due > 0 else { return false }
    return (0..<due).allSatisfy { i in
        let s = recs.first { $0.slot == i }?.status
        return s == .taken || s == .late
    }
}

/// 这一天打卡了没有（全部剂次都吃到）
public func checkedIn(_ recMap: [LocalDate: [DoseRecord]], date: LocalDate, due: Int) -> Bool {
    dayComplete(recMap[date] ?? [], due: due)
}

public func dayStateFor(
    _ recs: [DoseRecord],
    due: Int,
    date: LocalDate,
    today: LocalDate,
    startDate: LocalDate
) -> DayState? {
    guard due > 0, date <= today else { return nil }
    // 补记可以早于开始使用日（共识 22）：这样的日子有记录就照常显示、照常进统计；
    // 没有记录才留白，不把「开始使用前」的未知日子当成漏服
    if date < startDate && recs.isEmpty { return nil }
    // 只认当天方案范围内的剂次：方案从两次改成一次后，旧的 slot 1 记录不替 slot 0 顶数
    let inRange = recs.filter { $0.slot >= 0 && $0.slot < due }
    let taken = inRange.filter { $0.status != .missed }.count
    let late = inRange.contains { $0.status == .late }
    let explicitMissed = inRange.contains { $0.status == .missed }

    if taken >= due { return late ? .late : .taken }
    if date == today {
        if taken > 0 { return .partial }
        return explicitMissed ? .missed : nil
    }
    return taken > 0 ? .partial : .missed
}

/// 一段窗口的统计，单位是「剂」：只有到期且有状态的剂进分母；安装前、今天没打卡的剂、未来都不算。
public struct PeriodStats: Hashable, Sendable {
    public var due: Int
    public var onTime: Int
    public var late: Int
    public var missed: Int
    public var from: LocalDate?
    public var to: LocalDate?

    public init(due: Int, onTime: Int, late: Int, missed: Int, from: LocalDate?, to: LocalDate?) {
        self.due = due
        self.onTime = onTime
        self.late = late
        self.missed = missed
        self.from = from
        self.to = to
    }

    /// 吃到 = 按时 + 晚
    public var taken: Int { onTime + late }
}

/// 依从率：吃到 ÷ 应服，向下取整。没有应服时返回 0，由 adherenceBand 表达「不表态」
public func adherencePercent(_ stats: PeriodStats) -> Int {
    stats.due == 0 ? 0 : stats.taken * 100 / stats.due
}

public func adherenceBand(_ stats: PeriodStats) -> AdherenceBand {
    guard stats.due != 0 else { return .none }
    switch adherencePercent(stats) {
    case 95...100: return .good
    case 90...94: return .watch
    case 75...89: return .warn
    default: return .danger
    }
}

/// 月卡与正式报告共用这一处计数，避免各算一套（共识 13）
public func countPeriod(
    _ recMap: [LocalDate: [DoseRecord]],
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
    due: (LocalDate) -> Int
) -> PeriodStats {
    guard to >= from else { return PeriodStats(due: 0, onTime: 0, late: 0, missed: 0, from: nil, to: nil) }
    var days = 0
    var onTime = 0
    var late = 0
    var missed = 0
    var d = from
    while d <= to {
        let n = max(due(d), 0)
        let recs = recMap[d] ?? []
        for slot in 0..<n {
            // 这里是 Optional<DStatus>，别用 switch 直接匹配 .taken——可选层要显式拆开
            let st = statusFor(recs.first { $0.slot == slot }, date: d, today: today, startDate: startDate)
            if st == .taken {
                onTime += 1
                days += 1
            } else if st == .late {
                late += 1
                days += 1
            } else if st == .missed {
                missed += 1
                days += 1
            }
        }
        d = d.addingDays(1)
    }
    return PeriodStats(due: days, onTime: onTime, late: late, missed: missed, from: from, to: to)
}

/// 最长连续天数：当天应服的每一剂都吃到才算连续（「晚」没漏）
public struct Streak: Hashable, Sendable {
    public var days: Int
    public var start: LocalDate?
    public var end: LocalDate?

    public init(days: Int, start: LocalDate?, end: LocalDate?) {
        self.days = days
        self.start = start
        self.end = end
    }
}

public func longestStreak(
    _ recMap: [LocalDate: [DoseRecord]],
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
    due: (LocalDate) -> Int
) -> Streak {
    guard to >= from else { return Streak(days: 0, start: nil, end: nil) }
    var best = 0
    var run = 0
    var runStart: LocalDate?
    var bestStart: LocalDate?
    var bestEnd: LocalDate?
    var d = from
    while d <= to {
        if dayComplete(recMap[d] ?? [], due: due(d)) {
            if run == 0 { runStart = d }
            run += 1
            if run > best {
                best = run
                bestStart = runStart
                bestEnd = d
            }
        } else {
            run = 0
        }
        d = d.addingDays(1)
    }
    return Streak(days: best, start: bestStart, end: bestEnd)
}

/// 报告窗口：近 N 天；今天没打卡（全部剂次）就不算今天（与月卡「to」规则一致）
public func reportWindow(today: LocalDate, takenToday: Bool, spanDays: Int) -> (from: LocalDate, to: LocalDate) {
    let to = takenToday ? today : today.addingDays(-1)
    return (from: today.addingDays(-(spanDays - 1)), to: to)
}

/// 漏服 / 延迟的原因分布里的一行。`reason` 为 nil 表示「没填原因」。
public struct ReasonCount: Equatable, Hashable, Sendable {
    public let reason: DoseReason?
    public let count: Int

    public init(reason: DoseReason?, count: Int) {
        self.reason = reason
        self.count = count
    }

    /// 分布表的文案：没填的原因如实写「没填」，不替用户猜
    public var label: String { reason?.label ?? "没填" }
}

/// 漏服 / 延迟的原因分布：按剂统计这两类，按时不算。
/// 按首次出现顺序返回（对应安卓端 LinkedHashMap 的顺序），界面再做降序排序。
public func reasonCounts(
    _ recMap: [LocalDate: [DoseRecord]],
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    startDate: LocalDate,
    due: (LocalDate) -> Int
) -> [ReasonCount] {
    var order: [DoseReason?] = []
    var tally: [String: Int] = [:]
    guard to >= from else { return [] }
    var d = from
    while d <= to {
        let recs = recMap[d] ?? []
        let n = max(due(d), 0)
        for slot in 0..<n {
            let rec = recs.first { $0.slot == slot }
            let st = statusFor(rec, date: d, today: today, startDate: startDate)
            if st == .missed || st == .late {
                let r = DoseReason.of(rec?.reason)
                // 字典键用字符串而不是 Optional<DoseReason>：
                // Optional 当字典键在 Swift 里能编译但极易和「取下标」混淆，这里绕开
                let key = r?.rawValue ?? ""
                if tally[key] == nil { order.append(r) }
                tally[key, default: 0] += 1
            }
        }
        d = d.addingDays(1)
    }
    return order.map { ReasonCount(reason: $0, count: tally[$0?.rawValue ?? ""] ?? 0) }
}
