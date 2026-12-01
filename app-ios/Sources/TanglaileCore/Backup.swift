import Foundation
import CryptoKit
import Security

// 备份文件 = 明文头（版本 / 密码提示 / 盐 / IV）+ AES-256-GCM 密文。
// 头里没有任何健康信息；密码只存在用户脑子里，忘了就解不开。
//
// 格式必须与安卓端逐字节互通：安卓导出的 .tlbak 要能在 iPhone 上导入，反之亦然。
// 因此这里的 JSON 键名、迭代次数、IV 长度、tag 长度都不许「顺手优化」，
// 任何改动都要两边同时改，否则老备份就是解不开的砖头。

/// 体检归档的备份形态：照片只在本机，path 不进文件
public struct CheckupBackup: Hashable, Sendable {
    public var date: LocalDate
    public var institution: String
    public var note: String
    public var createdAt: Int64
    public var values: [ValueBackup]

    public init(date: LocalDate, institution: String, note: String, createdAt: Int64, values: [ValueBackup]) {
        self.date = date
        self.institution = institution
        self.note = note
        self.createdAt = createdAt
        self.values = values
    }
}

public struct ValueBackup: Hashable, Sendable {
    public var metricKey: String
    public var valueNum: Double?
    public var valueText: String
    public var unit: String
    public var refLow: Double?
    public var refHigh: Double?
    public var refText: String
    public var abnormal: Bool
    public var pending: Bool

    public init(
        metricKey: String, valueNum: Double?, valueText: String, unit: String,
        refLow: Double?, refHigh: Double?, refText: String, abnormal: Bool, pending: Bool
    ) {
        self.metricKey = metricKey
        self.valueNum = valueNum
        self.valueText = valueText
        self.unit = unit
        self.refLow = refLow
        self.refHigh = refHigh
        self.refText = refText
        self.abnormal = abnormal
        self.pending = pending
    }
}

public struct BackupPayload: Sendable {
    public var startDate: LocalDate?
    public var records: [DoseRecord]
    public var regimens: [Regimen]
    public var checkups: [CheckupBackup]
    public var nextCheckupDate: LocalDate?
    public var nextCheckupItems: String

    public init(
        startDate: LocalDate?, records: [DoseRecord], regimens: [Regimen],
        checkups: [CheckupBackup], nextCheckupDate: LocalDate?, nextCheckupItems: String
    ) {
        self.startDate = startDate
        self.records = records
        self.regimens = regimens
        self.checkups = checkups
        self.nextCheckupDate = nextCheckupDate
        self.nextCheckupItems = nextCheckupItems
    }
}

public enum BackupError: Error, Equatable {
    case notOurFile
    case wrongPasswordOrCorrupt
    case unsupportedKdf
}

public enum Backup {
    static let appTag = "tanglaile"
    static let iterations = 200_000
    static let keyBits = 256
    static let saltBytes = 16
    static let ivBytes = 12
    static let tagBytes = 16

    /// 只读明文头里的提示；不是糖来了的备份则返回 nil
    public static func hint(_ file: String) -> String? {
        guard let data = file.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data),
              let obj = object as? [String: Any],
              obj["app"] as? String == appTag
        else { return nil }
        return obj["hint"] as? String
    }

    public static func encrypt(
        payload: BackupPayload,
        exportedAt: String,
        hint: String,
        password: String
    ) throws -> String {
        let salt = randomBytes(saltBytes)
        let iv = randomBytes(ivBytes)

        let body = try payloadJSON(payload, exportedAt: exportedAt)
        let key = deriveKey(password: password, salt: salt, iterations: iterations)

        let nonce = try AES.GCM.Nonce(data: iv)
        let sealed = try AES.GCM.seal(body, using: key, nonce: nonce)
        // 安卓的 Cipher 把 tag 接在密文尾巴上，这里必须拼成同一种排布
        var blob = sealed.ciphertext
        blob.append(sealed.tag)

        let outer: [String: Any] = [
            "app": appTag,
            "version": 1,
            "hint": hint,
            "kdf": "PBKDF2-SHA256",
            "iterations": iterations,
            "salt": salt.base64EncodedString(),
            "iv": iv.base64EncodedString(),
            "data": blob.base64EncodedString(),
        ]
        let out = try JSONSerialization.data(withJSONObject: outer)
        guard let text = String(data: out, encoding: .utf8) else { throw BackupError.notOurFile }
        return text
    }

    /// 密码错 / 文件损坏都抛出同一个错（GCM 校验失败即视为解不开）
    public static func decrypt(_ file: String, password: String) throws -> BackupPayload {
        guard let raw = file.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: raw),
              let outer = object as? [String: Any],
              outer["app"] as? String == appTag
        else { throw BackupError.notOurFile }

        guard let kdf = outer["kdf"] as? String, kdf == "PBKDF2-SHA256" else { throw BackupError.unsupportedKdf }
        guard let saltB64 = outer["salt"] as? String,
              let ivB64 = outer["iv"] as? String,
              let dataB64 = outer["data"] as? String,
              let salt = Data(base64Encoded: saltB64),
              let iv = Data(base64Encoded: ivB64),
              let blob = Data(base64Encoded: dataB64),
              blob.count > tagBytes
        else { throw BackupError.wrongPasswordOrCorrupt }

        let iterations = outer["iterations"] as? Int ?? Backup.iterations
        let key = deriveKey(password: password, salt: salt, iterations: iterations)

        // 切出 tag 与密文时显式复制一份：Data 的切片与原值共享存储，
        // 直接把切片交给 SealedBox 容易在别处被连带改写
        let tag = Data(blob.suffix(tagBytes))
        let ciphertext = Data(blob.prefix(blob.count - tagBytes))

        do {
            let nonce = try AES.GCM.Nonce(data: iv)
            let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ciphertext, tag: tag)
            let plain = try AES.GCM.open(box, using: key)
            return try parsePayload(plain)
        } catch {
            throw BackupError.wrongPasswordOrCorrupt
        }
    }
    // MARK: - 口令派生

    /// 密码不限字符（汉字、emoji 都行）。首尾空格忽略、全角按半角算（NFKC），
    /// 换机重输时不至于因为输入法差异解不开；导出和导入用同一套归一化。
    public static func normalizePassword(_ password: String) -> String {
        password.trimmingCharacters(in: .whitespacesAndNewlines)
            .precomposedStringWithCompatibilityMapping
    }

    static func deriveKey(password: String, salt: Data, iterations: Int) -> SymmetricKey {
        let normalized = Data(normalizePassword(password).utf8)
        let derived = pbkdf2SHA256(
            password: normalized, salt: salt, iterations: iterations, keyByteCount: keyBits / 8
        )
        return SymmetricKey(data: derived)
    }

    // MARK: - JSON

    static func payloadJSON(_ p: BackupPayload, exportedAt: String) throws -> Data {
        let obj: [String: Any] = [
            "version": 3,
            "startDate": jsonOrNull(p.startDate?.description),
            "exportedAt": exportedAt,
            "records": p.records.map { r -> [String: Any] in
                [
                    "date": r.date.description,
                    "slot": r.slot,
                    "status": r.status.rawValue,
                    "minute": jsonOrNull(r.takenMinuteOfDay),
                    "reason": jsonOrNull(r.reason),
                ]
            },
            "regimens": p.regimens.map { r -> [String: Any] in
                [
                    "effectiveFrom": r.effectiveFrom.description,
                    "drugName": r.drugName,
                    "pills": r.pills,
                    "slotTimes": r.slotTimes,
                    "presetKey": r.presetKey,
                    "components": r.components,
                    "slotPills": r.slotPills,
                ]
            },
            "checkups": p.checkups.map { c -> [String: Any] in
                [
                    "date": c.date.description,
                    "institution": c.institution,
                    "note": c.note,
                    "createdAt": c.createdAt,
                    "values": c.values.map { v -> [String: Any] in
                        [
                            "metricKey": v.metricKey,
                            "valueNum": jsonOrNull(v.valueNum),
                            "valueText": v.valueText,
                            "unit": v.unit,
                            "refLow": jsonOrNull(v.refLow),
                            "refHigh": jsonOrNull(v.refHigh),
                            "refText": v.refText,
                            "abnormal": v.abnormal,
                            "pending": v.pending,
                        ]
                    },
                ]
            },
            "nextCheckupDate": jsonOrNull(p.nextCheckupDate?.description),
            "nextCheckupItems": p.nextCheckupItems,
        ]
        return try JSONSerialization.data(withJSONObject: obj, options: [.sortedKeys])
    }

    static func parsePayload(_ data: Data) throws -> BackupPayload {
        guard let object = try? JSONSerialization.jsonObject(with: data),
              let obj = object as? [String: Any]
        else { throw BackupError.wrongPasswordOrCorrupt }

        // 旧备份（v1）一天一剂：读成第 1 剂；旧备份没有 reason 字段：读成空，不替用户补
        var records: [DoseRecord] = []
        for item in obj["records"] as? [[String: Any]] ?? [] {
            guard let dateStr = item["date"] as? String, let date = LocalDate(iso: dateStr) else { continue }
            records.append(
                DoseRecord(
                    date: date,
                    slot: item["slot"] as? Int ?? 0,
                    status: DoseStatus(rawValue: item["status"] as? String ?? "TAKEN") ?? .taken,
                    takenMinuteOfDay: item["minute"] as? Int,
                    reason: item["reason"] as? String
                )
            )
        }

        var regimens: [Regimen] = []
        for item in obj["regimens"] as? [[String: Any]] ?? [] {
            guard let eff = item["effectiveFrom"] as? String, let date = LocalDate(iso: eff) else { continue }
            regimens.append(
                Regimen(
                    effectiveFrom: date,
                    drugName: item["drugName"] as? String ?? "替拉依",
                    pills: item["pills"] as? Int ?? 3,
                    slotTimes: item["slotTimes"] as? String ?? "\(22 * 60)",
                    presetKey: item["presetKey"] as? String ?? "",
                    components: item["components"] as? String ?? "",
                    slotPills: item["slotPills"] as? String ?? ""
                )
            )
        }

        // 旧备份没有体检字段：读成空，导入时不动本机体检
        var checkups: [CheckupBackup] = []
        for item in obj["checkups"] as? [[String: Any]] ?? [] {
            guard let dateStr = item["date"] as? String, let date = LocalDate(iso: dateStr) else { continue }
            var values: [ValueBackup] = []
            for v in item["values"] as? [[String: Any]] ?? [] {
                guard let key = v["metricKey"] as? String else { continue }
                values.append(
                    ValueBackup(
                        metricKey: key,
                        valueNum: v["valueNum"] as? Double,
                        valueText: v["valueText"] as? String ?? "",
                        unit: v["unit"] as? String ?? "",
                        refLow: v["refLow"] as? Double,
                        refHigh: v["refHigh"] as? Double,
                        refText: v["refText"] as? String ?? "",
                        abnormal: v["abnormal"] as? Bool ?? false,
                        pending: v["pending"] as? Bool ?? false
                    )
                )
            }
            let createdAt = (item["createdAt"] as? NSNumber)?.int64Value ?? 0
            checkups.append(
                CheckupBackup(
                    date: date, institution: item["institution"] as? String ?? "",
                    note: item["note"] as? String ?? "", createdAt: createdAt, values: values
                )
            )
        }

        return BackupPayload(
            startDate: (obj["startDate"] as? String).flatMap { LocalDate(iso: $0) },
            records: records,
            regimens: regimens,
            checkups: checkups,
            nextCheckupDate: (obj["nextCheckupDate"] as? String).flatMap { LocalDate(iso: $0) },
            nextCheckupItems: obj["nextCheckupItems"] as? String ?? ""
        )
    }
}

// MARK: - 随机数

/// 盐与 IV 必须来自密码学安全的随机源，不能用普通伪随机凑数
func randomBytes(_ count: Int) -> Data {
    var bytes = [UInt8](repeating: 0, count: count)
    let status = SecRandomCopyBytes(kSecRandomDefault, count, &bytes)
    precondition(status == errSecSuccess, "系统随机源不可用")
    return Data(bytes)
}

/// [String: Any] 里表示「没有这个值」必须放 NSNull。
///
/// 这里必须是泛型而不是 `(_ value: Any?) -> Any`：把 `String?` 传给 `Any?` 参数，
/// Swift 会包成「装着 optional 的 Any」，值是 nil 也变成 `.some(nil)`，
/// 于是 `?? NSNull()` 不触发，最后 JSON 里多出一个解不开的 Optional。
func jsonOrNull<T>(_ value: T?) -> Any {
    guard let value else { return NSNull() }
    return value
}

// MARK: - PBKDF2-HMAC-SHA256

/// 只实现备份用到的这一种组合，不写通用 PBKDF2；
/// 参数与安卓 PBEKeySpec(normalized, salt, 200000, 256) 对齐，位长与块数换算不许改
func pbkdf2SHA256(password: Data, salt: Data, iterations: Int, keyByteCount: Int) -> Data {
    let hLen = 32
    let blocks = (keyByteCount + hLen - 1) / hLen
    var derived = Data()

    for block in 1...max(blocks, 1) {
        var beBlock = UInt32(block).bigEndian
        var saltBlock = salt
        withUnsafeBytes(of: &beBlock) { saltBlock.append(contentsOf: $0) }

        var u = hmacSHA256(key: password, data: saltBlock)
        var t = u
        if iterations > 1 {
            for _ in 1..<iterations {
                u = hmacSHA256(key: password, data: u)
                for i in 0..<hLen { t[i] ^= u[i] }
            }
        }
        derived.append(t)
    }

    return derived.prefix(keyByteCount)
}

func hmacSHA256(key: Data, data: Data) -> Data {
    let k = SymmetricKey(data: key)
    let mac = HMAC<SHA256>.authenticationCode(for: data, using: k)
    return Data(mac)
}