# 糖来了

隐私优先的服药提醒 App：Kotlin + Jetpack Compose，记录只留在你自己的手机上，没有账号，也没有服务器。

A privacy-first medication reminder for Android. All data stays on your device.

## 它做什么

- **日历打卡**：一天一剂或一天几剂；点今天格「合上」即完成打卡，漏服自动标出，不写脏数据。
- **按方案提醒**：按每天实际生效的方案，每剂各提醒一次；通知里只有你自己写的那句话。
- **统计与报告**：月视图、依从率、近 30 天 / 90 天 / 1 年正式报告，可导出 PDF 与图片。
- **体检记录**：化验单拍照识别，按参考范围标异常，复查日期到点提醒。
- **应用锁**：4 位密码 + 指纹；锁屏期间不渲染主界面。
- **加密备份**：`.tlbak` 文件，PBKDF2-SHA256 + AES-256-GCM，可跨设备导入。
- **检查更新**：通过 GitHub Releases 分发；App 内发现新版本后会提醒，下载后交给系统安装器确认。

## 隐私

- 没有账号、没有云端，记录只写在本机的 SQLCipher 加密数据库里。
- App 唯一的联网用途是**检查更新**：冷启动时间隔 6 小时向 GitHub 读一次版本号，只发 GET，不上传任何本机数据；也可以完全断网使用。
- 通知和界面不出现病名、药名；导出与备份文件都自带加密。
- 备份口令只在你手上，服务端（如果将来有）只会接触已加密的文件。

## 构建

需要 JDK 17 和 Android SDK（compileSdk 35，minSdk 26）。

仓库不带 Gradle Wrapper，用 Gradle 8.9：

```bash
cd app-android
gradle assembleDebug
```

首次构建前在 `app-android/local.properties` 写 `sdk.dir=...`（或设置 `ANDROID_HOME`）。

## 技术栈

- Jetpack Compose（Material 3）
- Room + SQLCipher for Android，Keystore 包裹数据库口令
- ML Kit 中文文字识别（报告解析）
- 闹钟式精确闹钟（`setAlarmClock`），提醒不依赖后台存活

## 第三方组件

| 组件 | 许可 |
|---|---|
| AndroidX / Compose / Room | Apache-2.0 |
| SQLCipher for Android | BSD |
| ML Kit（Google） | 闭源 SDK |

ML Kit 是闭源依赖，所以本项目不能直接进 F-Droid；想要完全开源的构建，需要把 OCR 换成 Tesseract 之类的开源实现。

## 免责声明

这是一个提醒工具，不构成医疗建议。用药方案、剂量与复查请遵医嘱。

## 许可证

[GPLv3](LICENSE)。名称「糖来了」、应用图标不属于代码许可范围。

Copyright (C) 2026 糖来了 contributors
