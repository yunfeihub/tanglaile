import Foundation

/// 成分表：说明书的身份是单药通用名，不是「替拉依」这种合并叫法。
/// key 存进方案，label 给人看，generic 用于以后按通用名取官方说明书。
public struct MedComponent: Hashable, Sendable {
    public let key: String
    public let label: String
    public let generic: String

    public init(key: String, label: String, generic: String) {
        self.key = key
        self.label = label
        self.generic = generic
    }
}

public let medComponents: [MedComponent] = [
    MedComponent(key: "TDF", label: "替诺福韦", generic: "富马酸替诺福韦二吡呋酯"),
    MedComponent(key: "3TC", label: "拉米夫定", generic: "拉米夫定"),
    MedComponent(key: "EFV", label: "依非韦伦", generic: "依非韦伦"),
    MedComponent(key: "AZT", label: "齐多夫定", generic: "齐多夫定"),
    MedComponent(key: "DTG", label: "多替拉韦", generic: "多替拉韦钠"),
    // 克力芝是复方单片，说明书按这个产品本身走
    MedComponent(key: "LPVR", label: "克力芝", generic: "洛匹那韦/利托那韦"),
    MedComponent(key: "RPV", label: "利匹韦林", generic: "盐酸利匹韦林"),
]

public func componentLabel(_ key: String) -> String {
    medComponents.first { $0.key == key }?.label ?? key
}

public func componentsText(_ keys: [String]) -> String {
    keys.map { componentLabel($0) }.joined(separator: " + ")
}

public let presetTLY = "tly"
public let presetQLY = "qly"
public let presetCustom = "custom"

/// 预设把名称、次数、成分绑死：替拉依一天一次，齐拉依一天两次（齐多夫定每 12 小时一次）。
/// 时间与每剂片数只是默认值，用户可以改；次数不跟随名称自由改，避免配出不存在的组合。
public struct RegimenPreset: Hashable, Sendable {
    public let key: String
    public let name: String
    public let components: [String]
    public let times: [Int]
    public let pills: [Int]
    public let note: String

    public init(key: String, name: String, components: [String], times: [Int], pills: [Int], note: String) {
        self.key = key
        self.name = name
        self.components = components
        self.times = times
        self.pills = pills
        self.note = note
    }
}

public let regimenPresets: [RegimenPreset] = [
    RegimenPreset(
        key: presetTLY, name: "替拉依", components: ["TDF", "3TC", "EFV"],
        times: [22 * 60], pills: [3],
        note: "一天一次 · 三颗同服"
    ),
    RegimenPreset(
        key: presetQLY, name: "齐拉依", components: ["AZT", "3TC", "EFV"],
        times: [10 * 60, 22 * 60], pills: [2, 2],
        note: "一天两次 · 12 小时"
    ),
]

public func presetFor(_ key: String) -> RegimenPreset? {
    regimenPresets.first { $0.key == key }
}

/// 旧方案没有存预设：只认精确名字，认不出就当自定义，不替用户猜成分
public func inferPreset(_ name: String) -> RegimenPreset? {
    switch name.trimmingCharacters(in: .whitespaces) {
    case "替拉依": return presetFor(presetTLY)
    case "齐拉依": return presetFor(presetQLY)
    default: return nil
    }
}
