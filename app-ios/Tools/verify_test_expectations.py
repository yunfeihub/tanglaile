#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
把 TanglaileCore 的统计/报告逻辑用 Python 复刻一遍，逐条跑通 Swift 单测里写下的断言。

为什么要有这个：本机没有 Swift 工具链，Swift 代码编译不了、也跑不了。
但「单测里钉的期望值到底对不对」这件事不能只靠眼看——期望写错了，
CI 会红，而那时候要在一堆编译错误里再分辨「是代码错还是期望错」。
所以这里用同一套定义独立算一遍，对不上就当场改。

注意：它验证的是**期望值**，不是 Swift 语法。语法只能等 CI。
"""
import datetime as dt
import os
import sys

FIXTURES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..",
                        "Tests", "TanglaileCoreTests", "Fixtures")

FAILS = []


def check(name, got, want):
    if got != want:
        FAILS.append(f"{name}: got {got!r}, want {want!r}")
        print(f"  FAIL {name}\n       got  {got!r}\n       want {want!r}")
    else:
        print(f"  ok   {name} = {got!r}")


def D(s):
    return dt.date.fromisoformat(s)


# ---------------- 数据模型 ----------------

class Rec:
    def __init__(self, date, status, slot=0, minute=None, reason=None):
        self.date, self.status, self.slot = date, status, slot
        self.minute, self.reason = minute, reason


def status_for(rec, date, today, start):
    if rec is not None:
        return {"TAKEN": "taken", "LATE": "late", "MISSED": "missed"}[rec.status]
    if date >= start and date < today:
        return "missed"
    return None


def day_complete(recs, due):
    if due <= 0:
        return False
    for i in range(due):
        s = next((r.status for r in recs if r.slot == i), None)
        if s not in ("TAKEN", "LATE"):
            return False
    return True


def checked_in(rec_map, date, due):
    return day_complete(rec_map.get(date, []), due)


def day_state_for(recs, due, date, today, start):
    if due <= 0 or date > today:
        return None
    if date < start and not recs:
        return None
    in_range = [r for r in recs if 0 <= r.slot < due]
    taken = sum(1 for r in in_range if r.status != "MISSED")
    late = any(r.status == "LATE" for r in in_range)
    explicit_missed = any(r.status == "MISSED" for r in in_range)
    if taken >= due:
        return "late" if late else "taken"
    if date == today:
        if taken > 0:
            return "partial"
        return "missed" if explicit_missed else None
    return "partial" if taken > 0 else "missed"


def count_period(rec_map, frm, to, today, start, due):
    if to < frm:
        return dict(due=0, onTime=0, late=0, missed=0, frm=None, to=None)
    days = on_time = late = missed = 0
    d = frm
    while d <= to:
        n = max(due(d), 0)
        recs = rec_map.get(d, [])
        for slot in range(n):
            st = status_for(next((r for r in recs if r.slot == slot), None), d, today, start)
            if st == "taken":
                on_time += 1
                days += 1
            elif st == "late":
                late += 1
                days += 1
            elif st == "missed":
                missed += 1
                days += 1
        d += dt.timedelta(days=1)
    return dict(due=days, onTime=on_time, late=late, missed=missed, frm=frm, to=to)


def longest_streak(rec_map, frm, to, today, start, due):
    if to < frm:
        return dict(days=0, start=None, end=None)
    best = run = 0
    run_start = best_start = best_end = None
    d = frm
    while d <= to:
        if day_complete(rec_map.get(d, []), due(d)):
            if run == 0:
                run_start = d
            run += 1
            if run > best:
                best, best_start, best_end = run, run_start, d
        else:
            run = 0
        d += dt.timedelta(days=1)
    return dict(days=best, start=best_start, end=best_end)


def report_window(today, taken_today, span):
    to = today if taken_today else today - dt.timedelta(days=1)
    return today - dt.timedelta(days=span - 1), to


def reason_counts(rec_map, frm, to, today, start, due):
    order, tally = [], {}
    if to < frm:
        return []
    d = frm
    while d <= to:
        recs = rec_map.get(d, [])
        for slot in range(max(due(d), 0)):
            rec = next((r for r in recs if r.slot == slot), None)
            st = status_for(rec, d, today, start)
            if st in ("missed", "late"):
                r = rec.reason if rec else None
                key = r or ""
                if key not in tally:
                    order.append(r)
                tally[key] = tally.get(key, 0) + 1
        d += dt.timedelta(days=1)
    return [(r, tally[r or ""]) for r in order]


def build_report(rec_map, today, start, span, due, plan_times=lambda d: []):
    frm, to = report_window(today, checked_in(rec_map, today, due(today)), span)
    stats = count_period(rec_map, frm, to, today, start, due)

    days = []
    if to >= frm:
        d = frm
        while d <= to:
            days.append(day_state_for(rec_map.get(d, []), due(d), d, today, start))
            d += dt.timedelta(days=1)

    failures = []
    if to >= frm:
        d = frm
        while d <= to:
            times = plan_times(d)
            recs = rec_map.get(d, [])
            slots = min(len(times), due(d))
            for slot in range(max(slots, 0)):
                rec = next((r for r in recs if r.slot == slot), None)
                if rec is None:
                    if d >= start and d < today:
                        failures.append((d, "漏服", "", "未补服"))
                    continue
                reason = {"FORGOT": "忘了", "SIDE_EFFECT": "副作用",
                          "NO_PILLS": "没带药", "OTHER": "其他"}.get(rec.reason, "")
                if rec.status == "MISSED":
                    failures.append((d, "漏服", reason, "未补服"))
                elif rec.status == "LATE":
                    plan = times[slot]
                    if rec.minute is None:
                        kind, action = "延迟", "补服"
                    elif rec.minute >= plan:
                        kind = f"延迟 {rec.minute - plan} 分"
                        action = "%02d:%02d 补服" % (rec.minute // 60, rec.minute % 60)
                    else:
                        kind = f"提前 {plan - rec.minute} 分"
                        action = "%02d:%02d 补服" % (rec.minute // 60, rec.minute % 60)
                    failures.append((d, kind, reason, action))
            d += dt.timedelta(days=1)

    missed_dates = [frm + dt.timedelta(days=i)
                    for i, s in enumerate(days) if s in ("missed", "partial")]
    rate = None if stats["due"] == 0 else stats["onTime"] + stats["late"]
    rate = None if stats["due"] == 0 else (stats["onTime"] + stats["late"]) * 100.0 / stats["due"]
    return dict(span=span, frm=frm, to=to, stats=stats, rate=rate, days=days,
                missed_dates=missed_dates, failures=sorted(failures, key=lambda f: f[0], reverse=True))


def report_note(data):
    s = data["stats"]
    if s["due"] == 0:
        head = "这段时间还没有可算的剂次。"
    elif (data["rate"] or 0) >= 95:
        head = "依从率在 95% 红线之上。"
    else:
        head = "依从率低于 95% 红线。"
    tail = ("这段时间没有漏服或延迟。" if not data["failures"]
            else f"延迟 {s['late']} 次、漏服 {s['missed']} 次，明细见上表。")
    return head + tail + "本报告不含姓名与诊断信息。"


# ---------------- 逐条核对 Swift 单测的断言 ----------------

def main():
    print("== ReportStatsTests ==")
    today, start = D("2026-11-10"), D("2026-11-01")
    one = lambda _: 1

    data = build_report({}, today, start, 30, one)
    check("窗口 to = 昨天", data["to"], D("2026-11-09"))
    check("窗口 from = today-29", data["frm"], today - dt.timedelta(days=29))

    done = build_report({today: [Rec(today, "TAKEN")]}, today, start, 30, one)
    check("今天打卡后 to = 今天", done["to"], today)
    check("done.stats.missed", done["stats"]["missed"], 9)
    check("done.stats.onTime", done["stats"]["onTime"], 1)

    rec_map = {
        D("2026-11-02"): [Rec(D("2026-11-02"), "LATE", minute=1378, reason="FORGOT")],
        D("2026-11-03"): [Rec(D("2026-11-03"), "MISSED", reason="NO_PILLS")],
        D("2026-11-04"): [Rec(D("2026-11-04"), "TAKEN", minute=1320)],
    }
    d2 = build_report(rec_map, today, start, 30, one, lambda _: [22 * 60])
    check("stats.due", d2["stats"]["due"], 9)
    check("stats.onTime", d2["stats"]["onTime"], 1)
    check("stats.late", d2["stats"]["late"], 1)
    check("stats.missed", d2["stats"]["missed"], 7)
    check("failures.count", len(d2["failures"]), 8)
    check("failures == late+missed", len(d2["failures"]),
          d2["stats"]["late"] + d2["stats"]["missed"])
    late_row = next(f for f in d2["failures"] if f[0] == D("2026-11-02"))
    check("late.kind", late_row[1], "延迟 58 分")
    check("late.reason", late_row[2], "忘了")
    check("late.action", late_row[3], "22:58 补服")

    d3 = build_report({D("2026-11-02"): [Rec(D("2026-11-02"), "LATE", minute=None)]},
                      today, start, 30, one, lambda _: [22 * 60])
    row = next(f for f in d3["failures"] if f[0] == D("2026-11-02"))
    check("无分钟: kind", row[1], "延迟")
    check("无分钟: action", row[3], "补服")

    d4 = build_report({D("2026-11-02"): [Rec(D("2026-11-02"), "LATE", minute=1200)]},
                      today, start, 30, one, lambda _: [22 * 60])
    check("提前: kind", next(f for f in d4["failures"] if f[0] == D("2026-11-02"))[1], "提前 120 分")

    good = build_report({D("2026-11-09"): [Rec(D("2026-11-09"), "TAKEN")]},
                        today, D("2026-11-09"), 30, one)
    check("good.rate", good["rate"], 100)
    check("note 含红线之上", "95% 红线之上" in report_note(good), True)
    empty = build_report({}, today, start, 1, lambda _: 0)
    check("空窗口 note", "还没有可算的剂次" in report_note(empty), True)
    check("note 不含姓名", "本报告不含姓名与诊断信息" in report_note(empty), True)

    two = lambda _: 2
    d5 = build_report({D("2026-11-02"): [Rec(D("2026-11-02"), "TAKEN", slot=0, minute=600)]},
                      today, D("2026-11-02"), 9, two, lambda _: [600, 1320])
    check("部分日 from", d5["frm"], D("2026-11-02"))
    check("部分日 dayState", d5["days"][0], "partial")
    check("部分日进 missedDates", D("2026-11-02") in d5["missed_dates"], True)

    print("\n== DoseStatsTests（原因分布）==")
    rm = {
        D("2026-11-01"): [Rec(D("2026-11-01"), "TAKEN")],
        D("2026-11-02"): [Rec(D("2026-11-02"), "LATE", reason="FORGOT")],
        D("2026-11-03"): [Rec(D("2026-11-03"), "MISSED", reason="FORGOT")],
        D("2026-11-04"): [Rec(D("2026-11-04"), "MISSED", reason="NO_PILLS")],
        D("2026-11-06"): [Rec(D("2026-11-06"), "TAKEN")],
    }
    rc = dict(reason_counts(rm, start, D("2026-11-09"), today, start, one))
    check("原因 FORGOT", rc.get("FORGOT"), 2)
    check("原因 NO_PILLS", rc.get("NO_PILLS"), 1)
    check("原因 没填", rc.get(None), 4)
    check("原因合计", sum(rc.values()), 7)

    print("\n== 备份夹具 ==")
    if os.path.exists(os.path.join(FIXTURES, "android-backup.tlbak")):
        check("夹具存在", True, True)
    else:
        check("夹具存在", False, True)

    print("\n== DoseStatsTests（其余断言）==")
    start11, today11 = D("2026-11-01"), D("2026-11-10")
    check("安装前不算漏服", status_for(None, start11 - dt.timedelta(days=1), today11, start11), None)
    check("今天不派生漏服", status_for(None, today11, today11, start11), None)
    check("安装日无记录算漏服", status_for(None, start11, today11, start11), "missed")

    rm2 = {
        D("2026-11-01"): [Rec(D("2026-11-01"), "TAKEN")],
        D("2026-11-02"): [Rec(D("2026-11-02"), "LATE")],
        D("2026-11-03"): [Rec(D("2026-11-03"), "MISSED")],
        D("2026-11-04"): [Rec(D("2026-11-04"), "TAKEN")],
    }
    s = count_period(rm2, D("2026-10-30"), D("2026-11-09"), today11, start11, one)
    check("countPeriod.due", s["due"], 9)
    check("countPeriod.onTime", s["onTime"], 2)
    check("countPeriod.late", s["late"], 1)
    check("countPeriod.missed", s["missed"], 6)

    st = longest_streak({
        D("2026-11-01"): [Rec(D("2026-11-01"), "TAKEN")],
        D("2026-11-02"): [Rec(D("2026-11-02"), "LATE")],
        D("2026-11-03"): [Rec(D("2026-11-03"), "MISSED")],
        D("2026-11-04"): [Rec(D("2026-11-04"), "TAKEN")],
        D("2026-11-05"): [Rec(D("2026-11-05"), "TAKEN")],
        D("2026-11-06"): [Rec(D("2026-11-06"), "TAKEN")],
    }, start11, D("2026-11-06"), today11, start11, one)
    check("streak.days", st["days"], 3)
    check("streak.start", st["start"], D("2026-11-04"))
    check("streak.end", st["end"], D("2026-11-06"))

    d1, d2 = D("2026-11-01"), D("2026-11-02")
    rm3 = {
        d1: [Rec(d1, "TAKEN", 0, 480), Rec(d1, "TAKEN", 1, 1320)],
        d2: [Rec(d2, "TAKEN", 1, 1330)],
    }
    s3 = count_period(rm3, d1, d2, today11, start11, two)
    check("两剂: due", s3["due"], 4)
    check("两剂: onTime", s3["onTime"], 3)
    check("两剂: missed", s3["missed"], 1)
    check("两剂: 第二天 partial", day_state_for(rm3[d2], 2, d2, today11, start11), "partial")
    check("两剂: 第一天 taken", day_state_for(rm3[d1], 2, d1, today11, start11), "taken")
    check("两剂: streak", longest_streak(rm3, d1, d2, today11, start11, two)["days"], 1)

    start_late, later, back = D("2026-11-25"), D("2026-11-28"), D("2026-11-20")
    back_recs = [Rec(back, "LATE")]
    check("补记早于开始日显示", day_state_for(back_recs, 1, back, later, start_late), "late")
    sb = count_period({back: back_recs}, back, back, later, start_late, one)
    check("补记早于开始日计数", sb["due"], 1)
    check("补记早于开始日: late", sb["late"], 1)
    check("前一日仍留白",
          day_state_for([], 1, back - dt.timedelta(days=1), later, start_late), None)

    check("今天部分完成", day_state_for([Rec(today11, "TAKEN", 0, 480)], 2, today11, today11, start11), "partial")
    check("今天零剂仍是空白", day_state_for([], 2, today11, today11, start11), None)

    print("\n== RegimenTests ==")
    times = [600, 1320]

    def pick(now, ts, recorded):
        cand = [i for i in range(len(ts)) if i not in recorded]
        if not cand:
            return None
        return min(cand, key=lambda i: (abs(ts[i] - now), ts[i]))

    check("pick 08:00", pick(480, times, set()), 0)
    check("pick 13:00", pick(780, times, set()), 0)
    check("pick 21:30", pick(1290, times, set()), 1)
    check("pick 13:00 已记上午", pick(780, times, {0}), 1)
    check("pick 全记过", pick(780, times, {0, 1}), None)
    check("pick 一样近取早", pick(660, [600, 720], set()), 0)

    # summary 文案
    def slot_time(m):
        return "%02d:%02d" % (m // 60, m % 60)

    def slot_part(m):
        h = m // 60
        return "上午" if h < 12 else ("下午" if h < 18 else "晚上")

    def summary(times_, pills_):
        if not times_:
            return "还没有设置服药时间"
        if len(times_) <= 1:
            return f"每天 {slot_part(times_[0])} {slot_time(times_[0])} · {pills_[0]} 片"
        if len(set(pills_)) <= 1:
            t = " / ".join(slot_time(x) for x in times_)
            return f"每天 {len(times_)} 次（{t}）· 每次 {pills_[0]} 片"
        t = " / ".join(f"{slot_time(x)} · {p} 片" for x, p in zip(times_, pills_))
        return f"每天 {len(times_)} 次（{t}）"

    qly = summary([600, 1320], [2, 3])
    check("summary 含 10:00 · 2 片", "10:00 · 2 片" in qly, True)
    check("summary 含 22:00 · 3 片", "22:00 · 3 片" in qly, True)
    check("空方案文案", summary([], []), "还没有设置服药时间")
    check("单剂文案", summary([1320], [3]), "每天 晚上 22:00 · 3 片")

    print()
    if FAILS:
        print(f"{len(FAILS)} 条不符：")
        for f in FAILS:
            print("  -", f)
        return 1
    print("全部断言与参考实现一致。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
