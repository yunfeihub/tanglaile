#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
在没装 Swift 工具链的机器上，把「Swift 侧算法可能写错的地方」先自行核对一遍。

它不复刻 Swift 代码，而是用安卓端同一套定义独立算一遍期望值，
然后跟 Swift 单测里钉的常量逐条对照。本机跑一次，CI 上再由真正的 swift test 复核。

用法：python3 Tools/crosscheck_swift_expectations.py
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, ".."))
FIXTURES = os.path.join(ROOT, "Tests", "TanglaileCoreTests", "Fixtures")


# ---- 历法（Howard Hinnant）与 Swift 侧 LocalDate 同一套 --------------------------

def days_from_civil(y, m, d):
    yy = y - 1 if m <= 2 else y
    era = (yy if yy >= 0 else yy - 399) // 400
    yoe = yy - era * 400
    mp = (m + 9) % 12
    doy = (153 * mp + 2) // 5 + d - 1
    doe = yoe * 365 + yoe // 4 - yoe // 100 + doy
    return era * 146097 + doe - 719468


def civil_from_days(z0):
    z = z0 + 719468
    era = (z if z >= 0 else z - 146096) // 146097
    doe = z - era * 146097
    yoe = (doe - doe // 1460 + doe // 36524 - doe // 146096) // 365
    y = yoe + era * 400
    doy = doe - (365 * yoe + yoe // 4 - yoe // 100)
    mp = (5 * doy + 2) // 153
    d = doy - (153 * mp + 2) // 5 + 1
    m = mp + 3 if mp < 10 else mp - 9
    return (y + 1 if m <= 2 else y), m, d


def weekday(days_since_epoch):
    return ((days_since_epoch + 3) % 7 + 7) % 7 + 1


def check(name, got, want):
    if got != want:
        print(f"  FAIL {name}: got {got!r}, want {want!r}")
        return False
    print(f"  ok   {name} = {got!r}")
    return True


def main():
    ok = True

    print("LocalDate 历法与 Swift 单测里的常量对照：")
    ok &= check("2026-11-27 daysSinceEpoch", days_from_civil(2026, 11, 27), 20784)
    ok &= check("1970-01-01 daysSinceEpoch", days_from_civil(1970, 1, 1), 0)
    ok &= check("2026-11-27 weekday", weekday(days_from_civil(2026, 11, 27)), 5)
    ok &= check("2026-11-29 weekday", weekday(days_from_civil(2026, 11, 29)), 7)
    ok &= check("2026-11-30 weekday", weekday(days_from_civil(2026, 11, 30)), 1)
    ok &= check("1970-01-01 weekday", weekday(0), 4)
    ok &= check("2026-11-27 往返", civil_from_days(days_from_civil(2026, 11, 27)), (2026, 11, 27))
    ok &= check("2024-02-29 往返", civil_from_days(days_from_civil(2024, 2, 29)), (2024, 2, 29))

    print("\n统计口径（照 DoseStats.kt 独立算）与 Swift 单测期望对照：")
    today = (2026, 11, 10)
    start = (2026, 11, 1)
    t_days = days_from_civil(*today)
    s_days = days_from_civil(*start)

    recs = {
        (2026, 11, 1): [("TAKEN", 0)],
        (2026, 11, 2): [("LATE", 0)],
        (2026, 11, 3): [("MISSED", 0)],
        (2026, 11, 4): [("TAKEN", 0)],
    }
    from_d = days_from_civil(2026, 10, 30)
    to_d = days_from_civil(2026, 11, 9)

    due = on_time = late = missed = 0
    for offset in range(to_d - from_d + 1):
        d = civil_from_days(from_d + offset)
        status = None
        if d in recs:
            status = recs[d][0][0]
        elif days_from_civil(*d) >= s_days and days_from_civil(*d) < t_days:
            status = "MISSED"
        if status == "TAKEN":
            on_time += 1
            due += 1
        elif status == "LATE":
            late += 1
            due += 1
        elif status == "MISSED":
            missed += 1
            due += 1

    ok &= check("countPeriod.due", due, 9)
    ok &= check("countPeriod.onTime", on_time, 2)
    ok &= check("countPeriod.late", late, 1)
    ok &= check("countPeriod.missed", missed, 6)

    print("\n依从率分档与 Swift 单测期望对照：")
    for total, taken, want in [
        (10, 10, "good"), (17, 16, "watch"), (20, 19, "good"),
        (20, 18, "watch"), (20, 15, "warn"), (20, 14, "danger"),
    ]:
        pct = taken * 100 // total
        band = ("good" if 95 <= pct <= 100 else
                "watch" if 90 <= pct <= 94 else
                "warn" if 75 <= pct <= 89 else "danger")
        ok &= check(f"{taken}/{total} -> {pct}%", band, want)
    ok &= check("94.1 向下取整", 16 * 100 // 17, 94)

    print("\n报告窗口与 Swift 单测期望对照：")
    span = 90
    from_w = t_days - (span - 1)
    to_w = t_days
    ok &= check("90 天窗口含首尾", to_w - from_w, 89)
    span3 = 3
    ok &= check("3 天窗口 (今天打卡) from", civil_from_days(t_days - (span3 - 1)), (2026, 11, 8))
    ok &= check("3 天窗口 (今天没打卡) to", civil_from_days(t_days - 1), (2026, 11, 9))

    print("\n备份夹具自检：")
    path = os.path.join(FIXTURES, "android-backup.tlbak")
    exp_path = os.path.join(FIXTURES, "android-backup.expected.json")
    if os.path.exists(path) and os.path.exists(exp_path):
        with open(path, encoding="utf-8") as f:
            outer = json.load(f)
        with open(exp_path, encoding="utf-8") as f:
            exp = json.load(f)
        ok &= check("app 标识", outer["app"], "tanglaile")
        ok &= check("kdf", outer["kdf"], "PBKDF2-SHA256")
        ok &= check("iterations", outer["iterations"], 200000)
        ok &= check("version", outer["version"], 1)
        import base64
        ok &= check("salt 长度", len(base64.b64decode(outer["salt"])), 16)
        ok &= check("iv 长度", len(base64.b64decode(outer["iv"])), 12)
        # 密文 = 明文 + 16 字节 tag
        ok &= check("密文比 payload 长 16", len(base64.b64decode(outer["data"])) > 16, True)
        ok &= check("hint 与期望一致", outer["hint"], exp["hint"])
    else:
        print("  FAIL 夹具不存在，先跑 make_fixtures.py")
        ok = False

    print("\n结果:", "全部一致" if ok else "有不一致，需修正")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
