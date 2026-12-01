import Foundation

/// 漏服 / 延迟的原因：只存代码，界面文案从这里取。
/// 按时（TAKEN）不存原因；没填就是空，不替用户猜。
public enum DoseReason: String, CaseIterable, Sendable {
    case forgot = "FORGOT"
    case sideEffect = "SIDE_EFFECT"
    case noPills = "NO_PILLS"
    case other = "OTHER"

    public var label: String {
        switch self {
        case .forgot: return "忘了"
        case .sideEffect: return "副作用"
        case .noPills: return "没带药"
        case .other: return "其他"
        }
    }

    /// 认不出的代码读成 nil（旧数据 / 手改过的备份不炸）
    public static func of(_ code: String?) -> DoseReason? {
        guard let code else { return nil }
        return DoseReason(rawValue: code)
    }
}

/// 一剂的状态。原始值必须与安卓端完全一致，备份文件靠它跨设备互通
public enum DoseStatus: String, Sendable {
    case taken = "TAKEN"
    case late = "LATE"
    case missed = "MISSED"
}

/// 一天可以有多剂：主键 = 日期 + 剂次下标（0 起，按当天方案的用时先后）。
public struct DoseRecord: Hashable, Sendable {
    public var date: LocalDate
    public var slot: Int
    public var status: DoseStatus
    public var takenMinuteOfDay: Int?
    /// 漏服 / 延迟的原因代码，按时不存
    public var reason: String?

    public init(date: LocalDate, slot: Int = 0, status: DoseStatus, takenMinuteOfDay: Int? = nil, reason: String? = nil) {
        self.date = date
        self.slot = slot
        self.status = status
        self.takenMinuteOfDay = takenMinuteOfDay
        self.reason = reason
    }
}
