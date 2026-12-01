import Foundation

/// 只表示「日历上的一天」，不带时刻与时区。
///
/// 统计、月历、补记窗口全靠它。任何地方都不允许拿 `Date` 直接比大小——
/// `Date` 带时刻，跨时区或夏令时会算出「差一天」的假结果，
/// 而这个 App 的全部口径（应服几天、漏了几剂、连续几天）都建立在「哪一天」上。
///
/// 内部统一用「距 1970-01-01 的天数」做加减，年月日只在边界处转换，
/// 换算用 Howard Hinnant 的 civil-from-days / days-from-civil 算法。
public struct LocalDate: Comparable, Hashable, CustomStringConvertible, Sendable {
    public let year: Int
    public let month: Int
    public let day: Int
    /// 距 1970-01-01 的天数（可为负）
    public let daysSinceEpoch: Int

    // 不实现 Codable：合成的解码器会绕过 init 的校验，能造出「2 月 30 日」这种
    // 内部不一致的值。备份与数据库都用 "yyyy-MM-dd" 字符串，走 iso 那条路。

    /// 非法日期（2 月 30 日、13 月）返回 nil，不静默纠正
    public init?(year: Int, month: Int, day: Int) {
        guard (1...12).contains(month), (1...31).contains(day) else { return nil }
        let raw = LocalDate.daysFromCivil(y: year, m: month, d: day)
        let back = LocalDate.civilFromDays(raw)
        guard back.y == year, back.m == month, back.d == day else { return nil }
        self.year = year
        self.month = month
        self.day = day
        self.daysSinceEpoch = raw
    }

    /// 解析 "yyyy-MM-dd"。数据库、备份文件、方案生效日都用这个格式
    public init?(iso: String) {
        let parts = iso.split(separator: "-", omittingEmptySubsequences: false)
        guard parts.count == 3,
              parts[0].count == 4,
              let y = Int(parts[0]), let m = Int(parts[1]), let d = Int(parts[2])
        else { return nil }
        self.init(year: y, month: m, day: d)
    }

    private init(rawDays: Int) {
        let c = LocalDate.civilFromDays(rawDays)
        self.year = c.y
        self.month = c.m
        self.day = c.d
        self.daysSinceEpoch = rawDays
    }

    // MARK: - 加减

    public func addingDays(_ n: Int) -> LocalDate {
        LocalDate(rawDays: daysSinceEpoch + n)
    }

    /// 按月平移，日期超出目标月时收敛到该月最后一天
    public func addingMonths(_ n: Int) -> LocalDate {
        let total = year * 12 + (month - 1) + n
        let y = total / 12
        let m = total % 12 + 1
        let d = min(day, LocalDate.monthLength(year: y, month: m))
        return LocalDate(year: y, month: m, day: d) ?? self
    }

    public static func monthLength(year: Int, month: Int) -> Int {
        switch month {
        case 1, 3, 5, 7, 8, 10, 12: return 31
        case 4, 6, 9, 11: return 30
        case 2: return isLeap(year) ? 29 : 28
        default: return 0
        }
    }

    public static func isLeap(_ y: Int) -> Bool {
        (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
    }

    public var daysInMonth: Int { LocalDate.monthLength(year: year, month: month) }

    public var firstDayOfMonth: LocalDate { LocalDate(year: year, month: month, day: 1) ?? self }

    /// 周一 = 1 … 周日 = 7（ISO 8601）。1970-01-01 是周四
    public var weekday: Int {
        ((daysSinceEpoch + 3) % 7 + 7) % 7 + 1
    }

    /// 星期几的中文单字，今天页抬头用
    public var weekdayText: String {
        ["一", "二", "三", "四", "五", "六", "日"][weekday - 1]
    }

    public func days(until other: LocalDate) -> Int {
        other.daysSinceEpoch - daysSinceEpoch
    }

    public var description: String {
        String(format: "%04d-%02d-%02d", year, month, day)
    }

    // MARK: - 与系统时钟的唯一边界

    /// 取「系统认为的今天」。整个 App 只有这里碰 Date / Calendar / TimeZone
    public static func today(calendar: Calendar = .current, now: Date = Date()) -> LocalDate {
        let c = calendar.dateComponents([.year, .month, .day], from: now)
        return LocalDate(year: c.year ?? 1970, month: c.month ?? 1, day: c.day ?? 1)
            ?? LocalDate(year: 1970, month: 1, day: 1)!
    }

    // MARK: - 比较

    public static func < (lhs: LocalDate, rhs: LocalDate) -> Bool {
        lhs.daysSinceEpoch < rhs.daysSinceEpoch
    }

    public static func == (lhs: LocalDate, rhs: LocalDate) -> Bool {
        lhs.daysSinceEpoch == rhs.daysSinceEpoch
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(daysSinceEpoch)
    }

    // MARK: - 历法换算（Howard Hinnant）

    static func daysFromCivil(y: Int, m: Int, d: Int) -> Int {
        let yy = m <= 2 ? y - 1 : y
        let era = (yy >= 0 ? yy : yy - 399) / 400
        let yoe = yy - era * 400                                     // [0, 399]
        let mp = (m + 9) % 12                                        // 3 月 = 0
        let doy = (153 * mp + 2) / 5 + d - 1                         // [0, 365]
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy              // [0, 146096]
        return era * 146097 + doe - 719468
    }

    static func civilFromDays(_ z0: Int) -> (y: Int, m: Int, d: Int) {
        let z = z0 + 719468
        let era = (z >= 0 ? z : z - 146096) / 146097
        let doe = z - era * 146097                                   // [0, 146096]
        let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        let y = yoe + era * 400
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)            // [0, 365]
        let mp = (5 * doy + 2) / 153                                 // [0, 11]
        let d = doy - (153 * mp + 2) / 5 + 1                         // [1, 31]
        let m = mp < 10 ? mp + 3 : mp - 9                            // [1, 12]
        return (y: m <= 2 ? y + 1 : y, m: m, d: d)
    }
}
