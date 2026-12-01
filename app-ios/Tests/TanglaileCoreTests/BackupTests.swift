import Foundation
import XCTest
@testable import TanglaileCore

// 跨设备互通的护栏：
// 安卓导出的 .tlbak 必须在 iPhone 上解得出、反之亦然。
// 夹具 android-backup.tlbak 由 Tools/make_fixtures.py 按安卓 Backup.kt 的算法真实生成，
// 这里只负责解——解不开就说明两边格式漂了，CI 立刻红。
final class BackupTests: XCTestCase {

    /// 找夹具文件。
    ///
    /// SwiftPM 对 `.copy` 的落盘位置会随「文件」还是「目录」而变化：单个文件被摊平到
    /// bundle 根下，整个目录则原样保留一层。两种都试一遍，免得哪天改了 Package.swift
    /// 的写法，测试就变成「找不到文件」这种和业务无关的失败。
    private func fixture(_ name: String) throws -> String {
        let bundle = Bundle.module
        let url = bundle.url(forResource: name, withExtension: nil)
            ?? bundle.url(forResource: name, withExtension: nil, subdirectory: "Fixtures")
        let found = try XCTUnwrap(url, "夹具 \(name) 没打进测试 bundle")
        return try String(contentsOf: found, encoding: .utf8)
    }

    private func expected() throws -> [String: Any] {
        let text = try fixture("android-backup.expected.json")
        let data = try XCTUnwrap(text.data(using: .utf8))
        return try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    func testDecryptsBackupMadeOnAndroid() throws {
        let file = try fixture("android-backup.tlbak")
        let exp = try expected()
        let password = try XCTUnwrap(exp["rawPassword"] as? String)
        let payload = try Backup.decrypt(file, password: password)

        XCTAssertEqual(payload.startDate?.description, exp["startDate"] as? String)
        XCTAssertEqual(payload.records.count, try XCTUnwrap(exp["recordCount"] as? Int))
        XCTAssertEqual(payload.regimens.count, try XCTUnwrap(exp["regimenCount"] as? Int))
        XCTAssertEqual(payload.checkups.count, try XCTUnwrap(exp["checkupCount"] as? Int))
        XCTAssertEqual(payload.nextCheckupDate?.description, exp["nextCheckupDate"] as? String)
        XCTAssertEqual(payload.nextCheckupItems, exp["nextCheckupItems"] as? String)
    }

    func testDecryptedRecordsKeepStatusMinuteAndReason() throws {
        let file = try fixture("android-backup.tlbak")
        let exp = try expected()
        let payload = try Backup.decrypt(file, password: XCTUnwrap(exp["rawPassword"] as? String))

        let byDate = Dictionary(uniqueKeysWithValues: payload.records.map { ($0.date.description, $0) })

        let taken = try XCTUnwrap(byDate["2026-11-25"])
        XCTAssertEqual(taken.status, .taken)
        XCTAssertEqual(taken.takenMinuteOfDay, 1325)
        XCTAssertNil(taken.reason, "按时不存原因")

        let late = try XCTUnwrap(byDate["2026-11-26"])
        XCTAssertEqual(late.status, .late)
        XCTAssertEqual(late.reason, DoseReason.forgot.rawValue)
        XCTAssertEqual(DoseReason.of(late.reason)?.label, "忘了")

        let missed = try XCTUnwrap(byDate["2026-11-27"])
        XCTAssertEqual(missed.status, .missed)
        XCTAssertNil(missed.takenMinuteOfDay, "漏服不存时间")
        XCTAssertEqual(missed.reason, DoseReason.noPills.rawValue)
    }

    func testDecryptedRegimensKeepPlanHistory() throws {
        let file = try fixture("android-backup.tlbak")
        let exp = try expected()
        let payload = try Backup.decrypt(file, password: XCTUnwrap(exp["rawPassword"] as? String))

        XCTAssertEqual(payload.regimens.count, 2)
        let second = try XCTUnwrap(payload.regimens.first { $0.effectiveFrom.description == "2026-11-30" })
        XCTAssertEqual(second.drugName, "齐拉依")
        XCTAssertEqual(second.times(), [600, 1320])
        XCTAssertEqual(second.pillsPerSlot(), [2, 2])
        XCTAssertEqual(second.comps(), ["AZT", "3TC", "EFV"])

        // 拆包后的历史照样能按日回推：11-27 一天一剂，11-30 起一天两剂
        XCTAssertEqual(planAt(payload.regimens, LocalDate(iso: "2026-11-27")!, fallbackMinute: 1320).doses, 1)
        XCTAssertEqual(planAt(payload.regimens, LocalDate(iso: "2026-11-30")!, fallbackMinute: 1320).doses, 2)
    }

    func testDecryptedCheckupKeepsPerRowReferenceRange() throws {
        let file = try fixture("android-backup.tlbak")
        let exp = try expected()
        let payload = try Backup.decrypt(file, password: XCTUnwrap(exp["rawPassword"] as? String))

        let checkup = try XCTUnwrap(payload.checkups.first)
        XCTAssertEqual(checkup.institution, "某某医院")
        XCTAssertEqual(checkup.values.count, 2)

        let cd4 = try XCTUnwrap(checkup.values.first { $0.metricKey == "CD4" })
        XCTAssertEqual(cd4.valueNum, 484)
        XCTAssertEqual(cd4.refLow, 410)
        XCTAssertEqual(cd4.refHigh, 1590)
        XCTAssertFalse(cd4.abnormal)
        XCTAssertFalse(cd4.pending)

        // 结果格整个漏认的形态：值缺失、待确认，不拿参考值顶替
        let vl = try XCTUnwrap(checkup.values.first { $0.metricKey == "VL" })
        XCTAssertNil(vl.valueNum)
        XCTAssertEqual(vl.valueText, "TND")
        XCTAssertTrue(vl.pending)
    }

    func testWrongPasswordIsRejectedNotCrashed() throws {
        let file = try fixture("android-backup.tlbak")
        XCTAssertThrowsError(try Backup.decrypt(file, password: "wrong-password")) { error in
            XCTAssertEqual(error as? BackupError, .wrongPasswordOrCorrupt)
        }
    }

    func testEmptyOrForeignFileIsRejected() {
        XCTAssertThrowsError(try Backup.decrypt("{}", password: "x")) { error in
            XCTAssertEqual(error as? BackupError, .notOurFile)
        }
        XCTAssertThrowsError(try Backup.decrypt("not json at all", password: "x")) { error in
            XCTAssertEqual(error as? BackupError, .notOurFile)
        }
    }

    // 归一化：首尾空格忽略、全角按半角算。夹具的密码是「　ＡＢＣ糖来了 123　」这种最难输的形态，
    // 上面的解密能过就说明归一化与安卓一致；这里再单独钉住规则本身
    func testPasswordNormalizationMatchesAndroid() throws {
        let exp = try expected()
        let raw = try XCTUnwrap(exp["rawPassword"] as? String)
        let normalized = try XCTUnwrap(exp["normalizedPassword"] as? String)
        XCTAssertEqual(Backup.normalizePassword(raw), normalized)
        XCTAssertEqual(Backup.normalizePassword("  22:00  "), "22:00")
        XCTAssertNotEqual(Backup.normalizePassword("Abc"), Backup.normalizePassword("abc"), "大小写敏感")
    }

    func testHintIsReadableWithoutPassword() throws {
        let file = try fixture("android-backup.tlbak")
        let exp = try expected()
        // 提示是明文头，换机时靠它回忆密码；但不该包含任何健康信息
        XCTAssertEqual(Backup.hint(file), exp["hint"] as? String)
        XCTAssertNil(Backup.hint("{}"))
    }

    // 反向：iOS 导出的文件自己解得开，且结构没丢
    func testRoundTripOwnEncryption() throws {
        let payload = BackupPayload(
            startDate: LocalDate(iso: "2026-11-25"),
            records: [DoseRecord(date: LocalDate(iso: "2026-11-25")!, status: .taken, takenMinuteOfDay: 1325)],
            regimens: [Regimen(effectiveFrom: LocalDate(iso: "2026-11-25")!, drugName: "替拉依", pills: 3,
                               slotTimes: "1320", presetKey: presetTLY, components: "TDF,3TC,EFV", slotPills: "3")],
            checkups: [],
            nextCheckupDate: LocalDate(iso: "2027-02-20"),
            nextCheckupItems: "病载 + CD4"
        )
        let file = try Backup.encrypt(payload: payload, exportedAt: "2026-12-01T10:30:00+08:00",
                                      hint: "第一次吃糖的那天", password: "  ＡＢＣ糖来了 123  ")
        let back = try Backup.decrypt(file, password: "  ＡＢＣ糖来了 123  ")
        XCTAssertEqual(back.records.count, 1)
        XCTAssertEqual(back.records[0].takenMinuteOfDay, 1325)
        XCTAssertEqual(back.nextCheckupItems, "病载 + CD4")
        XCTAssertEqual(Backup.hint(file), "第一次吃糖的那天")

        // 归一化只在「首尾空格 + 全角转半角」上动手，不替用户改大小写与字符本身
        let compact = try Backup.decrypt(file, password: "ABC糖来了 123")
        XCTAssertEqual(compact.records.count, 1)
        XCTAssertThrowsError(try Backup.decrypt(file, password: "abc糖来了 123")) { error in
            XCTAssertEqual(error as? BackupError, .wrongPasswordOrCorrupt, "大小写不同就是不同的密码")
        }
    }

    // 每次导出的盐与 IV 必须不同，否则同一密码的两份备份能互相看出是同一段明文
    func testEachExportUsesFreshSaltAndIv() throws {
        let payload = BackupPayload(startDate: nil, records: [], regimens: [], checkups: [],
                                    nextCheckupDate: nil, nextCheckupItems: "")
        let a = try Backup.encrypt(payload: payload, exportedAt: "t", hint: "h", password: "p")
        let b = try Backup.encrypt(payload: payload, exportedAt: "t", hint: "h", password: "p")
        func field(_ json: String, _ key: String) -> String? {
            guard let data = json.data(using: .utf8),
                  let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
            else { return nil }
            return obj[key] as? String
        }
        XCTAssertNotEqual(field(a, "salt"), field(b, "salt"))
        XCTAssertNotEqual(field(a, "iv"), field(b, "iv"))
        XCTAssertNotEqual(field(a, "data"), field(b, "data"))
    }
}
