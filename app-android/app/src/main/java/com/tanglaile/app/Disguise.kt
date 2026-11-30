package com.tanglaile.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

// 桌面外观：系统不允许运行时改应用名和图标，只能给桌面放一条自定义快捷方式；
// 原来的入口（activity-alias）可以按需隐藏。设置、通知里的应用名始终不变。
object Disguise {
    private const val PREFS = "disguise"
    private const val KEY_NAME = "name"
    private const val KEY_HIDE = "hide_original"
    private const val SHORTCUT_ID = "disguise"
    private const val ENTRY_ALIAS = "HomeEntry"
    private const val ICON_FILE = "disguise.png"
    const val DEFAULT_NAME = "日历"
    const val MAX_NAME = 12

    fun name(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_NAME, DEFAULT_NAME) ?: DEFAULT_NAME

    fun iconFile(context: Context): File = File(context.filesDir, ICON_FILE)

    fun hasIcon(context: Context): Boolean = iconFile(context).exists()

    fun hideOriginal(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HIDE, false)

    // 桌面得支持「添加到主屏幕」才能放自定义图标；不支持时退回改名/隐藏
    fun supported(context: Context): Boolean =
        context.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true

    // 裁成 512 圆的图：圆外透明，放哪家桌面都不会被裁歪
    fun saveIcon(context: Context, uri: Uri): Boolean = runCatching {
        val src = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: return false
        val side = minOf(src.width, src.height)
        if (side <= 0) return false
        val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val size = 512
        val scaled = Bitmap.createScaledBitmap(square, size, size, true)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawOval(RectF(0f, 0f, size.toFloat(), size.toFloat()), paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(scaled, 0f, 0f, paint)
        FileOutputStream(iconFile(context)).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        true
    }.getOrDefault(false)

    // MIUI 给「往桌面添加快捷方式」压了一个特殊权限（AppOps 10017），默认是拒绝；
    // 桌面收到请求会静默失败。这里直接打开系统的应用权限页，让用户自己允许。
    fun openShortcutPermission(context: Context) {
        val editor = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            putExtra("extra_pkgname", context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback = Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(editor) }.isFailure) {
            runCatching { context.startActivity(fallback) }
        }
    }

    // 已经放到桌面的那条才算数：没放就先别藏原图标，免得两个入口都没了
    fun shortcutPinned(context: Context): Boolean =
        context.getSystemService(ShortcutManager::class.java)
            ?.pinnedShortcuts?.any { it.id == SHORTCUT_ID } == true

    fun save(context: Context, name: String, hide: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_NAME, name.take(MAX_NAME))
            .putBoolean(KEY_HIDE, hide)
            .apply()
        applyAlias(context)
        ensureShortcut(context)
    }

    fun setHideOriginal(context: Context, hide: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HIDE, hide).apply()
        applyAlias(context)
    }

    // 启动时也跑一遍：重装后 alias 会回到清单里的默认值
    fun applyAlias(context: Context) {
        val pm = context.packageManager
        val entry = ComponentName(context, "${context.packageName}.$ENTRY_ALIAS")
        val want = if (hideOriginal(context)) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        else PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        if (pm.getComponentEnabledSetting(entry) != want) {
            pm.setComponentEnabledSetting(entry, want, PackageManager.DONT_KILL_APP)
        }
    }

    // 建好或更新桌面快捷方式；桌面不支持时返回 false
    fun ensureShortcut(context: Context): Boolean {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        val label = name(context).take(MAX_NAME)
        val icon = BitmapFactory.decodeFile(iconFile(context).absolutePath)
            ?.let { Icon.createWithBitmap(it) }
            ?: Icon.createWithResource(context, R.mipmap.ic_launcher)
        val target = ComponentName(context, MainActivity::class.java)
        val intent = Intent(Intent.ACTION_MAIN).setComponent(target)
        val info = ShortcutInfo.Builder(context, SHORTCUT_ID)
            .setActivity(target)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(icon)
            .setIntent(intent)
            .build()
        // 同 id 的动态快捷方式先发出去，已经放上桌面的那条才有东西可同步
        runCatching { sm.pushDynamicShortcut(info) }
        val pinned = sm.pinnedShortcuts.any { it.id == SHORTCUT_ID }
        return if (pinned) {
            runCatching { sm.updateShortcuts(listOf(info)) }.isSuccess
        } else {
            runCatching { sm.requestPinShortcut(info, null) }.isSuccess
        }
    }
}
