#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
生成跨平台测试夹具（只在开发机跑，产物提交进仓库）。

为什么要有这个东西：本机没有 Mac，Swift 代码要等 GitHub Actions 的 macOS runner
才能编译。但「安卓导出的 .tlbak 在 iPhone 上能不能解开」这件事不能等，
所以用 Python 严格照安卓端 Backup.kt 的算法造一份真备份，
连同期望解出来的值一起写进 Tests/Fixtures/，让 Swift 单测去解。
解不开 = 两边格式不一致，CI 会红。

安卓端算法（Backup.kt，逐条对齐）：
  - 外层 JSON：app / version / hint / kdf / iterations / salt / iv / data
  - 盐 16 字节、IV 12 字节，Base64 存
  - 密钥 = PBKDF2WithHmacSHA256(密码 NFKC 归一 + trim, 盐, 200000 次, 256 位)
  - 密文 = AES/GCM/NoPadding，128 位 tag，tag 接在密文尾巴上
  - 内层明文 JSON：version 3 + 记录 / 方案 / 体检
"""
import base64
import json
import os
import unicodedata

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.pbkdf2 import PBKDF2HMAC

ITERATIONS = 200_000
KEY_BITS = 256
SALT_BYTES = 16
IV_BYTES = 12
APP_TAG = "tanglaile"

# 固定盐与 IV：夹具必须可重复生成，不能每次跑出不同的文件
FIXED_SALT = bytes(range(16))
FIXED_IV = bytes(range(100, 112))

# 故意用一个「全角 + 首尾空格 + 大小写混合」的密码：
# 归一化只要写错一处，这把锁就打不开，比用纯 ASCII 更能暴露问题
RAW_PASSWORD = "  ＡＢＣ糖来了 123  "
NORMALIZED_PASSWORD = unicodedata.normalize("NFKC", RAW_PASSWORD.strip())

PAYLOAD = {
    "version": 3,
    "startDate": "2026-11-25",
    "exportedAt": "2026-12-01T10:30:00+08:00",
    "records": [
        # 一剂按时、一剂延迟（带原因）、一剂显式漏服
        {"date": "2026-11-25", "slot": 0, "status": "TAKEN", "minute": 1325, "reason": None},
        {"date": "2026-11-26", "slot": 0, "status": "LATE", "minute": 1400, "reason": "FORGOT"},
        {"date": "2026-11-27", "slot": 0, "status": "MISSED", "minute": None, "reason": "NO_PILLS"},
    ],
    "regimens": [
        {
            "effectiveFrom": "2026-11-25",
            "drugName": "替拉依",
            "pills": 3,
            "slotTimes": "1320",
            "presetKey": "tly",
            "components": "TDF,3TC,EFV",
            "slotPills": "3",
        },
        {
            "effectiveFrom": "2026-11-30",
            "drugName": "齐拉依",
            "pills": 2,
            "slotTimes": "600,1320",
            "presetKey": "qly",
            "components": "AZT,3TC,EFV",
            "slotPills": "2,2",
        },
    ],
    "checkups": [
        {
            "date": "2026-11-20",
            "institution": "某某医院",
            "note": "指标全部正常",
            "createdAt": 1763000000000,
            "values": [
                {
                    "metricKey": "CD4",
                    "valueNum": 484.0,
                    "valueText": "484",
                    "unit": "cells/μL",
                    "refLow": 410.0,
                    "refHigh": 1590.0,
                    "refText": "410-1590",
                    "abnormal": False,
                    "pending": False,
                },
                {
                    "metricKey": "VL",
                    "valueNum": None,
                    "valueText": "TND",
                    "unit": "copies/mL",
                    "refLow": None,
                    "refHigh": 20.0,
                    "refText": "<20",
                    "abnormal": False,
                    "pending": True,
                },
            ],
        }
    ],
    "nextCheckupDate": "2027-02-20",
    "nextCheckupItems": "病载 + CD4",
}


def derive(password: str, salt: bytes) -> bytes:
    kdf = PBKDF2HMAC(
        algorithm=hashes.SHA256(),
        length=KEY_BITS // 8,
        salt=salt,
        iterations=ITERATIONS,
    )
    return kdf.derive(password.encode("utf-8"))


def build() -> dict:
    plaintext = json.dumps(PAYLOAD, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    key = derive(NORMALIZED_PASSWORD, FIXED_SALT)
    # AESGCM.encrypt 返回的正是「密文 || tag」，与安卓 Cipher 的输出排布一致
    blob = AESGCM(key).encrypt(FIXED_IV, plaintext, None)
    return {
        "app": APP_TAG,
        "version": 1,
        "hint": "第一次吃糖的那天",
        "kdf": "PBKDF2-SHA256",
        "iterations": ITERATIONS,
        "salt": base64.b64encode(FIXED_SALT).decode(),
        "iv": base64.b64encode(FIXED_IV).decode(),
        "data": base64.b64encode(blob).decode(),
    }


def main() -> None:
    here = os.path.dirname(os.path.abspath(__file__))
    out_dir = os.path.join(here, "..", "Tests", "TanglaileCoreTests", "Fixtures")
    os.makedirs(out_dir, exist_ok=True)

    outer = build()
    path = os.path.join(out_dir, "android-backup.tlbak")
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(outer, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("wrote", os.path.relpath(path, here))

    # 期望值单独存一份，Swift 侧照着断言
    expected = {
        "rawPassword": RAW_PASSWORD,
        "normalizedPassword": NORMALIZED_PASSWORD,
        "iterations": ITERATIONS,
        "startDate": PAYLOAD["startDate"],
        "recordCount": len(PAYLOAD["records"]),
        "regimenCount": len(PAYLOAD["regimens"]),
        "checkupCount": len(PAYLOAD["checkups"]),
        "nextCheckupDate": PAYLOAD["nextCheckupDate"],
        "nextCheckupItems": PAYLOAD["nextCheckupItems"],
        "hint": outer["hint"],
    }
    epath = os.path.join(out_dir, "android-backup.expected.json")
    with open(epath, "w", encoding="utf-8", newline="\n") as f:
        json.dump(expected, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("wrote", os.path.relpath(epath, here))
    print("normalized password =", repr(NORMALIZED_PASSWORD))


if __name__ == "__main__":
    main()
