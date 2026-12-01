# app-ios · 糖来了（iOS）

> 与 `app-android` 功能一致的第二端。共用的是**数据表结构、`.tlbak` 备份格式、统计口径与文案**，
> 不是代码——SwiftUI 原生另写一份，不做跨平台重写。

## 现在到哪一步了

**只做了纯逻辑层（`TanglaileCore`），没有界面。** 这一层可以脱离 Mac 验证：没有 UI 就不需要模拟器，
CI 上的 macOS runner 直接 `swift test` 就能编译并跑单测。

| 模块 | 状态 |
|---|---|
| `LocalDate` 日历日期 | ✅ 移植完成，含历法往返、跨月跨年、闰日、ISO 周几 |
| `DoseStats` 统计口径 | ✅ 移植完成（状态映射、窗口计数、连续天数、依从率分档、原因分布） |
| `Regimen` / `Medication` 方案与成分 | ✅ 移植完成（预设绑定、每剂片数、当天生效、点格选剂） |
| `DoseReason` / `DoseRecord` | ✅ 移植完成 |
| `ReportStats` 正式报告 | ✅ 移植完成 |
| `Backup` `.tlbak` 加密备份 | ✅ 移植完成，**已验证安卓导出的备份能解开** |
| SwiftUI 界面 | ⬜ 未开始 |
| 提醒 / 应用锁 / OCR / 体检 | ⬜ 未开始 |

## 为什么先做这一层

本机没有 Mac，Swift 代码在本机**编译不了**。先做纯逻辑层有两个好处：

1. 它能被 CI 完整验证——编译过不过、口径对不对，推上去就知道，不用等你有设备。
2. 它是整个 App 里最不能错的部分。统计口径一旦两边算得不一致，用户看到的历史数字就会对不上；
   备份格式一旦漂了，安卓老用户的记录就导不进 iPhone。这两件事都是**事后无法补救**的。

## 跨设备备份的护栏

`Tests/TanglaileCoreTests/Fixtures/android-backup.tlbak` 是**按安卓 `Backup.kt` 的算法真实生成**的一份备份
（PBKDF2-SHA256 20 万次、AES-256-GCM、tag 接在密文尾巴上、密码做 NFKC 归一）。
Swift 单测负责把它解开并逐字段核对。

**这条测试红了，就说明 iOS 版读不了安卓用户的备份**——这是不能妥协的红线。
夹具由 `Tools/make_fixtures.py` 生成，改动备份格式时两边必须同步改，然后重新生成：

```bash
python3 Tools/make_fixtures.py
```

## 本机能做什么、不能做什么

| | 本机（Windows） | CI（macOS runner） |
|---|---|---|
| 写 Swift 代码 | ✅ | — |
| 编译 / 跑单测 | ❌ 没有 Swift 工具链 | ✅ `swift test` |
| 生成备份夹具、核对算法 | ✅ Python | — |
| 出 `.ipa` 装真机 | ❌ | ⬜ 待接（需要 Apple 开发者账号做签名） |

所以在拿到 Mac 之前，**每次推送后看 Actions 是否变绿，就是这一阶段唯一的验收**。

## 交叉核对工具

| 脚本 | 干什么 | 需要 Swift 吗 |
|---|---|---|
| `Tools/make_fixtures.py` | 按安卓 `Backup.kt` 的算法生成一份真备份，作为跨设备夹具 | 不需要 |
| `Tools/crosscheck_swift_expectations.py` | 独立算一遍历法/统计口径常量，跟单测里钉的值对照 | 不需要 |
| `Tools/verify_test_expectations.py` | 用 Python 复刻整套统计与报告逻辑，逐条跑通 Swift 单测的断言 | 不需要 |

```bash
python3 Tools/make_fixtures.py
python3 Tools/crosscheck_swift_expectations.py
python3 Tools/verify_test_expectations.py
```

这三个脚本**不能代替编译器**——Swift 语法错它们看不出来。
它们保证的是另一件事：单测里的期望值本身没错。
这样 CI 红的时候，能立刻分清是「Swift 代码写错了」还是「我把期望抄错了」。
CI 里也是分成两个 job 跑的，就是为了让这个区分一目了然。

## 与安卓端的行为差异（有意为之）

- **提醒**：安卓用闹钟式精确闹钟（`setAlarmClock`），iOS 没有对应物，改用本地通知。
  好处是杀进程也照响、不受厂商省电策略影响；代价是系统最多保留 64 条待发通知。
- **桌面伪装**：iOS 不允许运行时改应用名与图标，也放不了自定义快捷方式。
  改为打包时预置几个中性图标供用户切换，名字保持中性。
- **检查更新**：iOS 不能自己装自己，这一段逻辑不移植。

## 构建

目前只有 Swift Package（纯逻辑层）：

```bash
cd app-ios
swift test
```

Xcode 工程与签名流水线等拿到 Mac 账号后再接。