import Foundation

/// 失败明细：报告的「失败事件」表用，数据只从已有记录和当时的方案推出来
public struct DoseFailure: Hashable, Sendable {
    public var date: LocalDate
    /// 「漏服」或「延迟 58 分」
    public var kind: String
    /// 用户填的原因；没填是空串
    public var reason: String
    /// 「未补服」或「22:58 补服」
    public var action: String

    public init(date: LocalDate, kind: String, reason: String, action: String) {
        self.date = date
        self.kind = kind
        self.reason = reason
        self.action = action
    }
}

/// 正式报告的数据：页面与导出文书共用，数字只在这里算一次
public struct ReportData: Sendable {
    public var spanDays: Int
    public var from: LocalDate
    public var to: LocalDate
    public var stats: PeriodStats
    public var rate: Double?
    public var streak: Streak
    public var days: [DayState?]
    public var missedDates: [LocalDate]
    public var failures: [DoseFailure]
    public var planName: String
    public var planText: String
    public var generatedOn: LocalDate

    public init(
        spanDays: Int, from: LocalDate, to: LocalDate, stats: PeriodStats, rate: Double?,
        streak: Streak, days: [DayState?], missedDates: [LocalDate], failures: [DoseFailure],
        planName: String, planText: String, generatedOn: LocalDate
    ) {
        self.spanDays = spanDays
        self.from = from
        self.to = to
        self.stats = stats
        self.rate = rate
        self.streak = streak
        self.days = days
        self.missedDates = missedDates
        self.failures = failures
        self.planName = planName
        self.planText = planText
        self.generatedOn = generatedOn
    }
}

public func buildReport(
    _ recMap: [LocalDate: [DoseRecord]],
    today: LocalDate,
    startDate: LocalDate,
    spanDays: Int,
    planText: String,
    due: (LocalDate) -> Int,
    planName: String = "",
    planTimes: (LocalDate) -> [Int] = { _ in [] },
    generatedOn: LocalDate? = nil
) -> ReportData {
    let w = reportWindow(today: today, takenToday: checkedIn(recMap, date: today, due: due(today)), spanDays: spanDays)
    let stats = countPeriod(recMap, from: w.from, to: w.to, today: today, startDate: startDate, due: due)

    var days: [DayState?] = []
    if w.to >= w.from {
        var d = w.from
        while d <= w.to {
            days.append(dayStateFor(recMap[d] ?? [], due: due(d), date: d, today: today, startDate: startDate))
            d = d.addingDays(1)
        }
    }

    // 失败事件与统计同一口径逐剂核对：有记录看记录（补记可以早于开始使用日）；
    // 没记录只有「开始使用后、今天之前」才派生漏服，今天未到点的不算
    var failures: [DoseFailure] = []
    if w.to >= w.from {
        var d = w.from
        while d <= w.to {
            let times = planTimes(d)
            let recs = recMap[d] ?? []
            let slots = min(times.count, due(d))
            for slot in 0..<max(slots, 0) {
                guard let rec = recs.first(where: { $0.slot == slot }) else {
                    // 没有记录：只有「开始使用后、今天之前」才派生漏服
                    if d >= startDate && d < today {
                        failures.append(DoseFailure(date: d, kind: "漏服", reason: "", action: "未补服"))
                    }
                    continue
                }
                let reason = DoseReason.of(rec.reason)?.label ?? ""
                switch rec.status {
                case .missed:
                    failures.append(DoseFailure(date: d, kind: "漏服", reason: reason, action: "未补服"))
                case .late:
                    let plan = times[slot]
                    // 没有打卡时刻（补记时选了「晚」但没记时间）就只写「延迟」，不编分钟数
                    let kind: String
                    let action: String
                    if let taken = rec.takenMinuteOfDay {
                        kind = taken >= plan ? "延迟 \(taken - plan) 分" : "提前 \(plan - taken) 分"
                        action = String(format: "%02d:%02d 补服", taken / 60, taken % 60)
                    } else {
                        kind = "延迟"
                        action = "补服"
                    }
                    failures.append(DoseFailure(date: d, kind: kind, reason: reason, action: action))
                case .taken:
                    break
                }
            }
            d = d.addingDays(1)
        }
    }

    var missedDates: [LocalDate] = []
    for (index, state) in days.enumerated() {
        if state == .missed || state == .partial {
            missedDates.append(w.from.addingDays(index))
        }
    }

    return ReportData(
        spanDays: spanDays,
        from: w.from,
        to: w.to,
        stats: stats,
        rate: stats.due == 0 ? nil : Double(stats.taken) * 100.0 / Double(stats.due),
        streak: longestStreak(recMap, from: w.from, to: w.to, today: today, startDate: startDate, due: due),
        days: days,
        missedDates: missedDates,
        failures: failures.sorted { $0.date > $1.date },
        planName: planName,
        planText: planText,
        generatedOn: generatedOn ?? today
    )
}

/// 备注只有这一句话，页面与导出文书共用
public func reportNote(_ data: ReportData) -> String {
    let head: String
    if data.stats.due == 0 {
        head = "这段时间还没有可算的剂次。"
    } else if (data.rate ?? 0) >= 95 {
        head = "依从率在 95% 红线之上。"
    } else {
        head = "依从率低于 95% 红线。"
    }
    let tail = data.failures.isEmpty
        ? "这段时间没有漏服或延迟。"
        : "延迟 \(data.stats.late) 次、漏服 \(data.stats.missed) 次，明细见上表。"
    return head + tail + "本报告不含姓名与诊断信息。"
}

/// 报告窗口的显示名：365 天叫「近 1 年」，其余近 N 天
public func spanLabel(_ spanDays: Int) -> String {
    spanDays == 365 ? "近 1 年" : "近 \(spanDays) 天"
}

public func formatRate(_ rate: Double?) -> String {
    guard let rate else { return "—" }
    if rate == rate.rounded() { return String(Int(rate)) }
    return String(format: "%.1f", rate)
}
