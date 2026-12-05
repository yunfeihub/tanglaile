package com.tanglaile.app

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.room.withTransaction
import com.tanglaile.app.data.AppDb
import com.tanglaile.app.data.AppLock
import com.tanglaile.app.data.Backup
import com.tanglaile.app.data.CheckupMeta
import com.tanglaile.app.data.CheckupRecord
import com.tanglaile.app.data.CheckupValue
import com.tanglaile.app.data.AdherenceBand
import com.tanglaile.app.data.DStatus
import com.tanglaile.app.data.DayState
import com.tanglaile.app.data.adherenceBand
import com.tanglaile.app.data.adherencePercent
import com.tanglaile.app.data.DoseDao
import com.tanglaile.app.data.DoseReason
import com.tanglaile.app.data.DoseRecord
import com.tanglaile.app.data.MED_COMPONENTS
import com.tanglaile.app.data.Meta
import com.tanglaile.app.data.PRESET_CUSTOM
import com.tanglaile.app.data.PRESET_TLY
import com.tanglaile.app.data.PeriodStats
import com.tanglaile.app.data.Plan
import com.tanglaile.app.data.REGIMEN_PRESETS
import com.tanglaile.app.data.Regimen
import com.tanglaile.app.data.RegimenDao
import com.tanglaile.app.data.RegimenPreset
import com.tanglaile.app.data.Streak
import com.tanglaile.app.data.Update
import com.tanglaile.app.data.componentsText
import com.tanglaile.app.data.presetFor
import com.tanglaile.app.data.toPlan
import com.tanglaile.app.data.checkedIn
import com.tanglaile.app.data.countPeriod
import com.tanglaile.app.data.dayStateFor
import com.tanglaile.app.data.dueCounter
import com.tanglaile.app.data.longestStreak
import com.tanglaile.app.data.pickDoseSlot
import com.tanglaile.app.data.planAt
import com.tanglaile.app.data.reasonCounts
import com.tanglaile.app.data.slotLabel
import com.tanglaile.app.data.slotPart
import com.tanglaile.app.data.slotTimeText
import com.tanglaile.app.data.statusFor
import com.tanglaile.app.data.takenCount
import com.tanglaile.app.notify.CheckupReminder
import com.tanglaile.app.notify.Reminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal val Bg = Color(0xFFE9EAE4)
internal val Card = Color(0xFFF4F5F0)
internal val Paper = Color(0xFFFAFBF7)
internal val Ink = Color(0xFF1D1D1A)
internal val Mid = Color(0xFF61625B)
internal val Faint = Color(0xFFB9BAB2)
internal val Sugar = Color(0xFFAD5A22)
internal val SugarDeep = Color(0xFF8F4A1F)
internal val Green = Color(0xFF5E7A57)
internal val Navy = Color(0xFF2A3A55)
internal val Miss = Color(0xFFA6473B)
// 「看分析」卡底：按依从率分档的深色底，文字一律奶白，保证对比度
internal val AdhGood = Color(0xFF3C5A3D)
internal val AdhWatch = Color(0xFF6B5A2E)
internal val AdhWarn = Color(0xFF8A5424)
internal val AdhDanger = Color(0xFF8E3B31)
internal val AdhNone = Color(0xFF3E3E38)
internal val TodayFill = Color(0xFFE7EEE3)

// 计划服药时间的回退值存在 Meta.planMinute：方案的每剂时间才是页面文案、提醒调度、按时窗口的出处
private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

private val WEEK = listOf("日", "一", "二", "三", "四", "五", "六")
private val MONTH_NAMES = listOf("一月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "十一月", "十二月")

// 药盒月卡与分析页共用同一个月统计口径（用户共识第 13 条）；计数走 data/DoseStats 的 countPeriod
private fun monthStats(
    recMap: Map<LocalDate, List<DoseRecord>>,
    shown: YearMonth,
    today: LocalDate,
    startDate: LocalDate,
    floorDate: LocalDate,
    due: (LocalDate) -> Int,
): PeriodStats {
    val isCurrent = YearMonth.from(today) == shown
    val from = if (shown == YearMonth.from(floorDate)) floorDate else shown.atDay(1)
    val to = when {
        !isCurrent -> shown.atEndOfMonth()
        checkedIn(recMap, today, due(today)) -> today
        else -> today.minusDays(1)
    }
    return countPeriod(recMap, from, to, today, startDate, due)
}

// 今天快记：点击时刻即服药时刻；计划时间前后 2 小时内算按时，否则算晚
private suspend fun quickRecord(dao: DoseDao, date: LocalDate, slot: Int, slotMinute: Int) {
    val now = LocalTime.now()
    val minute = now.hour * 60 + now.minute
    val onTime = minute >= (slotMinute - 120).coerceAtLeast(0) && minute <= slotMinute + 120
    dao.upsert(
        DoseRecord(
            date = date.toString(),
            slot = slot,
            status = if (onTime) "TAKEN" else "LATE",
            takenMinuteOfDay = minute
        )
    )
}

// 今天格打卡动作「合上」的请求：只带剂次，其余文案与时间都从当天方案读
private data class CheckinReq(val slot: Int)

// 药片掉落的分段缓动：落下加速、触底弹起减速、再落下加速；纸套合上也用同一条顺滑曲线
private val FallEaseDown = CubicBezierEasing(.45f, 0f, .9f, .55f)
private val FallEaseUp = CubicBezierEasing(.18f, .62f, .36f, 1f)
private val FallEaseOut = CubicBezierEasing(.5f, 0f, .95f, .5f)
private val LidEase = CubicBezierEasing(.22f, 1f, .36f, 1f)

// 应用锁的会话记忆：同一进程内解开过就不再重复问（转屏重建也不问）；进程被杀后重新上锁
private object LockSession {
    var unlocked = false
}

class MainActivity : FragmentActivity() {
    private var notifGranted by mutableStateOf(false)
    private var unlocked by mutableStateOf(false)
    private var leftAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 演示包：先灌模拟数据、跳过通知门槛，专供录屏；正式包不受影响
        if (BuildConfig.DEMO) DemoSeed.ensure(this)
        notifGranted = BuildConfig.DEMO || Reminder.notificationsGranted(this)
        Reminder.ensureChannel(this)
        // 桌面外观：重装后 alias 会回到默认，按用户的开关重新对一遍。
        // 演示包不跑：alias 在清单里按 namespace 命名（.HomeEntry），演示包名不同，系统会判它不存在
        if (!BuildConfig.DEMO) {
            Disguise.applyAlias(this)
            scheduleReminders()
        }
        // 冷启动：开了应用锁就先锁着
        unlocked = !AppLock.enabled(this) || LockSession.unlocked
        setContent {
            if (!unlocked) LockScreen(onUnlocked = { LockSession.unlocked = true; unlocked = true })
            else if (notifGranted) App()
            else NotifGate(onRefresh = { notifGranted = Reminder.notificationsGranted(this) })
        }
    }

    // 方案在库里：读出来再按每剂时间排提醒（主线程不碰数据库）；
    // 今天和明天各按当天生效的方案排，今天剩下的剂与明天的新剂都不丢
    private fun scheduleReminders() {
        lifecycleScope.launch {
            val plans = withContext(Dispatchers.IO) {
                val db = AppDb.get(this@MainActivity)
                val regimens = db.regimenDao().all()
                val fb = Meta.planMinute(this@MainActivity)
                val now = LocalDate.now()
                listOf(planAt(regimens, now, fb), planAt(regimens, now.plusDays(1), fb))
            }
            Reminder.schedule(this@MainActivity, plans)
            CheckupReminder.schedule(this@MainActivity)
        }
    }

    // 离开超过 1 分钟再回来要重新解锁；短暂切走（看通知、拍照回来）不打断
    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        if (leftAt > 0L &&
            SystemClock.elapsedRealtime() - leftAt >= 60_000L &&
            AppLock.enabled(this)
        ) {
            LockSession.unlocked = false
            unlocked = false
        }
        leftAt = 0L
    }

    override fun onResume() {
        super.onResume()
        // 用户打开了 app，说明已经注意到提醒：把还在响的铃声停掉
        Reminder.stopSound()
        // 演示包不设门槛：录屏时直接进主界面
        if (BuildConfig.DEMO) return
        // 用户可能去系统设置里开了通知/精确闹钟，回到前台时刷新门槛状态
        notifGranted = Reminder.notificationsGranted(this)
        if (notifGranted) scheduleReminders()
    }
}

// 通知权限是硬门槛：没开通知就不进主界面（用户共识第 6 条）。
// 精确闹钟、电池白名单、自启动是建议项，不拦人。
@Composable
private fun NotifGate(onRefresh: () -> Unit) {
    val context = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val sdk33 = Build.VERSION.SDK_INT >= 33
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        asked = true
        onRefresh()
    }

    Box(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
        ) {
            Spacer(Modifier.height(30.dp))
            Text("通知", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 2.sp)
            Spacer(Modifier.height(6.dp))
            Text("先打开提醒", fontSize = 28.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(8.dp))
            Text(
                "不开通知，提醒就不会响，所以这一步不能跳过。\n通知里只写你设定的那句话，不带药名，也不带病名。",
                fontSize = 14.sp, color = Mid, lineHeight = 22.sp
            )

            Spacer(Modifier.height(20.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("通知", modifier = Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Black, color = Ink)
                        Text("必须", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Miss)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "按方案里每一剂的时间各提醒一次；点通知上的「吃过了」，直接在通知栏打卡。",
                        fontSize = 12.5.sp, color = Mid, lineHeight = 19.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    InkButton(if (sdk33 && !asked) "开启通知" else "去系统设置打开") {
                        if (sdk33 && !asked) {
                            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            startGate(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("开好回到这里，会自动继续。", fontSize = 11.sp, color = Mid)
                }
            }

            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(horizontal = 16.dp, vertical = 4.dp)) {
                Column { SystemGateRows() }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "这三项是建议，不开也能用；开了，深夜的提醒才更稳。",
                modifier = Modifier.padding(horizontal = 4.dp),
                fontSize = 11.sp, color = Mid, lineHeight = 18.sp
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun GateRow(title: String, desc: String, action: String, ok: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
            Spacer(Modifier.height(2.dp))
            Text(desc, fontSize = 11.5.sp, color = Mid, lineHeight = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            action,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .then(if (ok) Modifier else Modifier.clickable(onClick = onClick))
                .border(1.dp, if (ok) Color.Transparent else Color(0x331D1D1A), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp),
            fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
            color = if (ok) Green else Ink
        )
    }
}

// 回前台就 +1：从系统设置返回后，精确闹钟/电池白名单要重新读一遍
@Composable
private fun rememberResumeTick(): Int {
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return tick
}

private fun exactAlarmOk(context: Context): Boolean =
    Build.VERSION.SDK_INT < 31 ||
        (context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() ?: false)

private fun batteryOk(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: false

// 三项系统设置：门槛页和「我的 → 准点与后台」共用
@Composable
private fun SystemGateRows() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val exactOk = remember(tick) { exactAlarmOk(context) }
    val batteryOk = remember(tick) { batteryOk(context) }

    GateRow(
        "精确闹钟", "让提醒准点响；没开也能收到，但可能晚几分钟。",
        if (exactOk) "已开" else "去设置", ok = exactOk
    ) {
        if (Build.VERSION.SDK_INT >= 31) {
            startGate(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
        }
    }
    GateRow(
        "电池优化", "MIUI 会限制后台，允许后台运行后提醒更可靠。",
        if (batteryOk) "已允许" else "去设置", ok = batteryOk
    ) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        if (!startGate(context, direct)) startGate(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
    GateRow("自启动", "重启手机后，提醒要能自己排上。", "去设置", ok = false) {
        val miui = Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        )
        if (!startGate(context, miui)) {
            startGate(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        }
    }
}

private fun startGate(context: android.content.Context, intent: Intent): Boolean = runCatching {
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
}.getOrDefault(false)

@Composable
fun App() {
    val context = LocalContext.current
    val db = remember { AppDb.get(context) }
    val dao = remember { db.doseDao() }
    val regimenDao = remember { db.regimenDao() }
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    // 导入备份后开始使用日会被改写，所以是可变状态而不是一次性读取
    var startDate by remember { mutableStateOf(Meta.startDate(context)) }
    val fallbackMinute = remember { Meta.planMinute(context) }
    // 方案历史：药名 / 片数 / 每日几次 / 每剂时间；为空时先落一条默认方案
    val regimens by remember { regimenDao.observeAll() }.collectAsState(initial = emptyList())
    // 首次启动先落一条默认方案（替拉依）；之后一切以库里的方案历史为准
    LaunchedEffect(Unit) {
        if (regimenDao.all().isEmpty()) {
            val p = presetFor(PRESET_TLY)
            regimenDao.upsert(
                Regimen(
                    Meta.startDate(context).toString(), p?.name ?: "替拉依",
                    p?.pills?.firstOrNull() ?: 3, Meta.planMinute(context).toString(),
                    presetKey = PRESET_TLY,
                    components = p?.components?.joinToString(",") ?: "TDF,3TC,EFV",
                    slotPills = p?.pills?.joinToString(",") ?: "3"
                )
            )
        }
    }
    // 老版本把「次数变化」只得存成明天生效；现在规则是保存即当天生效。
    // 见到只有明天那一版（旧版强制的待生效）就落到今天：只发生一次，之后保存都会清掉未来行
    LaunchedEffect(regimens) {
        val pendingRow = regimens.lastOrNull { it.effectiveFrom == today.plusDays(1).toString() }
        if (pendingRow != null) {
            withContext(Dispatchers.IO) {
                regimenDao.deleteAfter(today.toString())
                regimenDao.upsert(pendingRow.copy(effectiveFrom = today.toString()))
                // 落到今天后按新方案重排今天 + 明天的提醒
                val regs = regimenDao.all()
                Reminder.schedule(
                    context,
                    listOf(
                        planAt(regs, today, fallbackMinute),
                        planAt(regs, today.plusDays(1), fallbackMinute)
                    )
                )
            }
        }
    }
    val due = remember(regimens, fallbackMinute) { dueCounter(regimens, fallbackMinute) }
    val planToday = remember(regimens, fallbackMinute, today) { planAt(regimens, today, fallbackMinute) }
    val curMonth = remember(today) { YearMonth.from(today) }
    // 月历下界与补记窗口对齐：最近 90 天、安装日、最早记录三者取最早
    val earliestIso by remember { dao.observeEarliest() }.collectAsState(initial = null)
    val floorDate = remember(startDate, earliestIso, today) {
        val e = earliestIso?.let { LocalDate.parse(it) }
        minOf(startDate, e ?: startDate, today.minusDays(90))
    }
    val firstMonth = remember(floorDate) { YearMonth.from(floorDate) }
    var tab by remember { mutableStateOf(0) }
    var shown by remember { mutableStateOf(curMonth) }
    // 正式报告是全屏页：进去后隐藏底栏，像一份文书而不是第六个 tab
    var showReport by remember { mutableStateOf(false) }
    // 关于我们也是全屏页，从我的页最底部进入
    var showAbout by remember { mutableStateOf(false) }
    // 更新：冷启动静默查一次，同一版本只弹一次，之后只留关于入口的小红点
    var updateInfo by remember { mutableStateOf<Update.Info?>(null) }
    var showUpdate by remember { mutableStateOf(false) }
    val versionName = BuildConfig.VERSION_NAME
    LaunchedEffect(Unit) {
        if (!BuildConfig.DEMO && Update.due(context)) {
            val info = Update.fetchLatest()
            Update.markChecked(context)
            if (info != null && Update.isNewer(info.version, versionName)) {
                updateInfo = info
                if (Update.dismissedVersion(context) != info.version) showUpdate = true
            }
        }
    }
    val canPrev = shown > firstMonth
    val canNext = shown < curMonth

    // 当前显示月的记录；Flow 驱动，写入后界面自动刷新
    val records by remember(shown) {
        dao.observeRange(shown.atDay(1).toString(), shown.atEndOfMonth().toString())
    }.collectAsState(initial = emptyList())
    val recMap = remember(records) { records.groupBy { LocalDate.parse(it.date) } }

    // 报告页用 -1、关于页用 -2 当页面键：全屏页从纸上落下；切 tab = 顺着 tab 的方向轻推一下
    val pageKey = when {
        showReport -> -1
        showAbout -> -2
        else -> tab
    }

    // 打卡动作「合上」盖在整屏之上（含底栏），所以放在根 Box 里
    var checkin by remember { mutableStateOf<CheckinReq?>(null) }
    // 今天格在屏幕上的位置：动作收尾时盒子缩进格子里
    var todayCellRect by remember { mutableStateOf<Rect?>(null) }
    // 章真正落进格子的那一刻才起播；和记录写入分开计数
    var checkinPop by remember { mutableIntStateOf(0) }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = pageKey,
                    transitionSpec = {
                        if (targetState < 0 || initialState < 0) {
                            (fadeIn(tween(240, delayMillis = 40), initialAlpha = 0f) +
                                scaleIn(tween(240, easing = FastOutSlowInEasing), initialScale = 0.985f)) togetherWith
                                fadeOut(tween(120))
                        } else {
                            val dir = if (targetState > initialState) 1 else -1
                            (fadeIn(tween(200)) + slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 20 * dir }) togetherWith
                                (fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { -it / 20 * dir })
                        }
                    },
                    label = "page"
                ) { key ->
                    when (key) {
                        -1 -> ReportPage(
                            today = today, startDate = startDate, dao = dao,
                            regimens = regimens, fallbackMinute = fallbackMinute,
                            onClose = { showReport = false }
                        )
                        -2 -> AboutPage(
                            version = versionName,
                            updateInfo = updateInfo,
                            onBack = { showAbout = false },
                            onShowUpdate = { showUpdate = true },
                            onFound = { info -> updateInfo = info }
                        )
                        1 -> RecordPage(
                            today = today, startDate = startDate, shown = shown,
                            canPrev = canPrev, canNext = canNext,
                            onPrev = { shown = shown.minusMonths(1) },
                            onNext = { shown = shown.plusMonths(1) },
                            recMap = recMap,
                            planFor = { d -> planAt(regimens, d, fallbackMinute) },
                            dao = dao, scope = scope
                        )
                        2 -> CheckupPage(today = today)
                        3 -> AnalysisPage(
                            today = today, startDate = startDate, floorDate = floorDate, shown = shown,
                            canPrev = canPrev, canNext = canNext,
                            onPrev = { shown = shown.minusMonths(1) },
                            onNext = { shown = shown.plusMonths(1) },
                            recMap = recMap, due = due,
                            onOpenReport = { showReport = true }
                        )
                        4 -> MinePage(
                            today = today, dao = dao, regimenDao = regimenDao, plan = planToday,
                            fallbackMinute = fallbackMinute, scope = scope,
                            updateAvailable = updateInfo?.let { Update.isNewer(it.version, versionName) } == true,
                            onOpenAbout = { showAbout = true },
                            onImported = { startDate = Meta.startDate(context) }
                        )
                        else -> TodayPage(
                            today = today, startDate = startDate, floorDate = floorDate, shown = shown, curMonth = curMonth,
                            canPrev = canPrev, canNext = canNext,
                            onPrev = { shown = shown.minusMonths(1) },
                            onNext = { shown = shown.plusMonths(1) },
                            recMap = recMap, plan = planToday, due = due,
                            planFor = { d -> planAt(regimens, d, fallbackMinute) },
                            dao = dao, scope = scope,
                            onOpenAnalysis = { tab = 3 },
                            onOpenCheckup = { tab = 2 },
                            popKey = checkinPop,
                            onAct = { checkin = CheckinReq(it) },
                            onTodayBounds = { todayCellRect = it }
                        )
                    }
                }
            }
            if (!showReport && !showAbout) TabBar(selected = tab, onSelect = { tab = it })
        }
    checkin?.let { req ->
        val slotMinute = planToday.times.getOrElse(req.slot) { planToday.times.firstOrNull() ?: 0 }
        CheckinAct(
            date = today,
            slot = req.slot,
            slotMinute = slotMinute,
            doses = planToday.doses,
            planName = planToday.name,
            pillText = planToday.pillText(req.slot),
            cellRect = todayCellRect,
            onCommit = {
                // 合上的一刻就写库：动画只负责把已经发生的事送到格子里
                scope.launch(Dispatchers.IO) { quickRecord(dao, today, req.slot, slotMinute) }
            },
            onFinish = {
                checkin = null
                checkinPop++
            }
        )
    }
    // 新版本提示：弹窗本身处理下载与安装，关掉后红点留在关于入口
    updateInfo?.let { info ->
        if (showUpdate) UpdatePrompt(info, versionName, onDismiss = { showUpdate = false })
    }
    }
}

// 倒计时说人话：一小时内只报分钟，整点报小时，其余「X 小时 Y 分」
private fun durationText(mins: Int): String {
    val h = mins / 60
    val m = mins % 60
    return when {
        h == 0 -> "$m 分钟"
        m == 0 -> "$h 小时"
        else -> "$h 小时 $m 分"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodayPage(
    today: LocalDate,
    startDate: LocalDate,
    floorDate: LocalDate,
    shown: YearMonth,
    curMonth: YearMonth,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    recMap: Map<LocalDate, List<DoseRecord>>,
    plan: Plan,
    due: (LocalDate) -> Int,
    planFor: (LocalDate) -> Plan,
    dao: DoseDao,
    scope: CoroutineScope,
    onOpenAnalysis: () -> Unit,
    onOpenCheckup: () -> Unit,
    popKey: Int,
    onAct: (Int) -> Unit,
    onTodayBounds: (Rect) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var undoSlot by remember { mutableStateOf<Int?>(null) }
    var showDoses by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(3500)
            toast = null
        }
    }
    // 「还没到点」的拦截提示显示在日历下方的留白正中；普通反馈仍走底部轻提示
    var hint by remember { mutableStateOf<String?>(null) }
    var hintTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(hintTick) {
        if (hint != null) {
            delay(3500)
            hint = null
        }
    }
    val isCurrent = shown == curMonth
    val density = LocalDensity.current
    var drag by remember { mutableStateOf(0f) }
    val scopeIO = scope

    val single = plan.doses == 1
    val planText = plan.timeText(0)
    val todayRecs = recMap[today].orEmpty()
    val takenTodayCount = takenCount(todayRecs)
    val takenToday = plan.doses > 0 && takenTodayCount >= plan.doses
    fun slotTakenAt(slot: Int): LocalTime? =
        todayRecs.firstOrNull { it.slot == slot }?.takenMinuteOfDay?.let { LocalTime.of(it / 60, it % 60) }
    val nextSlot = (0 until plan.doses).firstOrNull { i ->
        todayRecs.firstOrNull { it.slot == i }?.status.let { it != "TAKEN" && it != "LATE" }
    }
    val minutesToNext = nextSlot?.let { i ->
        ChronoUnit.MINUTES.between(LocalTime.now(), LocalTime.of(plan.times[i] / 60, plan.times[i] % 60)).toInt()
    }

    // 早上补昨天最后一剂：真实吃药时间不知道，按该剂的准点记
    fun markYesterday(slot: Int) {
        val y = today.minusDays(1)
        val t = planFor(y).times.getOrNull(slot) ?: 0
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scopeIO.launch(Dispatchers.IO) {
            dao.upsert(DoseRecord(y.toString(), slot, "TAKEN", t))
        }
        toast = "补在昨天 ${slotTimeText(t)}"
    }

    val nowMinute = LocalTime.now().let { it.hour * 60 + it.minute }
    val recordedSlots = todayRecs.map { it.slot }.toSet()
    // 点格该记哪一剂：没记的剂里离现在最近的那剂
    val pickSlot = if (!single && !takenToday) pickDoseSlot(nowMinute, plan.times, recordedSlots) else null
    // 多剂：还没到今天第一剂的时间、昨天最后一剂又没记，点格默认补昨天
    val yesterdaySlot = if (!single && isCurrent && !takenToday &&
        nowMinute < (plan.times.firstOrNull() ?: 0)
    ) {
        val y = today.minusDays(1)
        val yp = planFor(y)
        val last = yp.doses - 1
        val rec = recMap[y].orEmpty().firstOrNull { it.slot == last }
        if (yp.doses > 0 && !y.isBefore(startDate) && rec?.status != "TAKEN" && rec?.status != "LATE") last else null
    } else null

    // 抬头下那一行：每剂事实 + 下一剂的倒计时；昨天没记就先报昨天
    fun statusLine(): String {
        val ys = yesterdaySlot
        if (ys != null) {
            return "昨天 ${slotTimeText(planFor(today.minusDays(1)).times[ys])} 没记，点格子补上"
        }
        return (0 until plan.doses).joinToString(" · ") { slot ->
            val rec = todayRecs.firstOrNull { it.slot == slot }
            val t = plan.times[slot]
            val taken = rec?.status == "TAKEN" || rec?.status == "LATE"
            when {
                taken -> "${slotPart(t)} ✓ " +
                    (rec?.takenMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "已记")
                slot == pickSlot && t > nowMinute -> {
                    val mins = t - nowMinute
                    "${slotPart(t)} ${slotTimeText(t)} 还有 ${durationText(mins)}"
                }
                t < nowMinute -> "${slotPart(t)} ${slotTimeText(t)} 过点了"
                else -> "${slotPart(t)} ${slotTimeText(t)}"
            }
        }
    }

    // 早于计划 2 小时以上不许记：没有真实发生的事，别替用户编
    fun blockedHint(t: Int) {
        hint = "离 ${slotTimeText(t)} 还早 · 漏了去记录页补记"
        hintTick++
    }

    val days = shown.lengthOfMonth()
    val offset = shown.atDay(1).dayOfWeek.value % 7
    val rows = ((offset + days) + 6) / 7
    // 统计口径与分析页共用：最早记录（或开始使用日）起、显示月内；今天只有打了卡才进分母
    val stats = monthStats(recMap, shown, today, startDate, floorDate, due)
    // 「晚」仍算服了，只有漏服不进按时数
    val takenCountStat = stats.onTime + stats.late
    val missedText = when {
        stats.missed == 0 -> ""
        else -> "${stats.missed} 剂漏服"
    }
    // 分析卡底色只由依从率分档决定（阈值与文案的唯一出处 DoseStats）
    val band = adherenceBand(stats)
    val adhPct = adherencePercent(stats)

    // 轻提示浮在页面底部：推断替用户做了决定，就要说清记了哪一剂
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f)) {
            Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "‹",
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = canPrev, onClick = onPrev)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        color = if (canPrev) Ink else Color(0x221D1D1A)
                    )
                    Text(
                        "${MONTH_NAMES[shown.monthValue - 1]} · 糖盒",
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid,
                        letterSpacing = 2.sp, textAlign = TextAlign.Center
                    )
                    Text(
                        "›",
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = canNext, onClick = onNext)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        color = if (canNext) Ink else Color(0x221D1D1A)
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (isCurrent) {
                    Text(
                        when {
                            single && takenToday -> "今天这剂，已经吃了。"
                            single -> "今天 ${plan.label(0)}，${plan.name} ${plan.pillText(0)}"
                            takenToday -> "今天 ${plan.doses} 剂，都吃了。"
                            else -> "今天 ${plan.doses} 剂，${plan.name}"
                        },
                        fontSize = 26.sp, fontWeight = FontWeight.Black, color = Ink
                    )
                    Spacer(Modifier.height(4.dp))
                    if (single) {
                        Text(
                            when {
                                takenToday -> "${slotTakenAt(0)?.format(TIME_FMT)} 记录，点 ${today.dayOfMonth} 号那格可以撤销。"
                                minutesToNext != null && minutesToNext >= 0 -> "还有 ${durationText(minutesToNext)}。点 ${today.dayOfMonth} 号那格，把糖吃掉。"
                                else -> "过点了。点 ${today.dayOfMonth} 号那格，把糖补上。"
                            },
                            fontSize = 13.sp, color = Mid
                        )
                    } else {
                        // 多剂：一行装下每剂事实与倒计时；点开是更正 / 撤销面板
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showDoses = true
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                statusLine(), modifier = Modifier.weight(1f),
                                fontSize = 13.sp, color = Mid,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("›", fontSize = 13.sp, color = Mid)
                        }
                    }
                } else {
                    Text(
                        if (stats.due == 0) "${MONTH_NAMES[shown.monthValue - 1]}：没有记录"
                        else "${MONTH_NAMES[shown.monthValue - 1]}：${takenCountStat} / ${stats.due} 剂按时",
                        fontSize = 26.sp, fontWeight = FontWeight.Black, color = Ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (stats.due == 0) "补记过的日子会出现在这里。"
                        else "漏服 ${stats.missed} 剂 · 延迟 ${stats.late} 剂。改记录去记录页。",
                        fontSize = 13.sp, color = Mid
                    )
                }
            }

            // 日历卡往上收，下面留一块空白：「还没到点」的拦截提示显示在留白正中
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 18.dp, end = 18.dp, top = 8.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .pointerInput(canPrev, canNext) {
                            val threshold = with(density) { 60.dp.toPx() }
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (drag > threshold && canPrev) onPrev()
                                    else if (drag < -threshold && canNext) onNext()
                                    drag = 0f
                                },
                                onDragCancel = { drag = 0f }
                            ) { change, amount ->
                                change.consume()
                                drag += amount
                            }
                        }
                ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Card)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(Modifier.fillMaxWidth()) {
                        WEEK.forEach {
                            Text(
                                it, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                                fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0x941D1D1A)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Column(Modifier.weight(1f)) {
                        for (row in 0 until rows) {
                            Row(Modifier.weight(1f).fillMaxWidth()) {
                                for (col in 0 until 7) {
                                    val dayNum = row * 7 + col - offset + 1
                                    Box(Modifier.weight(1f).fillMaxHeight().padding(3.dp)) {
                                        if (dayNum in 1..days) {
                                            val date = shown.atDay(dayNum)
                                            val recs = recMap[date].orEmpty()
                                            val dayDue = due(date)
                                            val state = dayStateFor(recs, dayDue, date, today, startDate)
                                            Cell(
                                                day = dayNum,
                                                state = state,
                                                partialText = if (state == DayState.Partial) "${takenCount(recs)}/$dayDue" else null,
                                                isToday = isCurrent && date == today,
                                                todayTimeLabel = if (single) {
                                                    slotTakenAt(0)?.format(TIME_FMT) ?: planText
                                                } else {
                                                    "${takenCount(recs)}/$dayDue"
                                                },
                                                popKey = popKey,
                                                onTap = {
                                                    if (single) {
                                                        when {
                                                            takenToday -> undoSlot = 0
                                                            plan.times[0] - nowMinute > 120 -> blockedHint(plan.times[0])
                                                            else -> onAct(0)
                                                        }
                                                    } else {
                                                        val ys = yesterdaySlot
                                                        val slot = pickSlot
                                                        when {
                                                            takenToday -> {
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                showDoses = true
                                                            }
                                                            ys != null -> markYesterday(ys)
                                                            slot == null -> showDoses = true
                                                            plan.times[slot] - nowMinute > 120 -> blockedHint(plan.times[slot])
                                                            else -> onAct(slot)
                                                        }
                                                    }
                                                },
                                                onBounds = if (isCurrent && date == today) onTodayBounds else null
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Stamp(15.dp)
                        Spacer(Modifier.width(5.dp))
                        Text("已服", fontSize = 11.sp, color = Mid)
                        // 一天一剂的人不会出现「部分完成」，图例跟着方案走
                        if (!single) {
                            Spacer(Modifier.width(14.dp))
                            Box(Modifier.graphicsLayer { alpha = 0.4f }) { Stamp(15.dp) }
                            Spacer(Modifier.width(5.dp))
                            Text("部分", fontSize = 11.sp, color = Mid)
                        }
                        Spacer(Modifier.width(14.dp))
                        MissMark(13.dp)
                        Spacer(Modifier.width(5.dp))
                        Text("漏服", fontSize = 11.sp, color = Mid)
                        Spacer(Modifier.width(14.dp))
                        Text("晚", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = SugarDeep)
                        Spacer(Modifier.width(5.dp))
                        Text("延迟", fontSize = 11.sp, color = Mid)
                    }
                }
                }

                Box(Modifier.fillMaxWidth().height(78.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = hint != null,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(160))
                    ) {
                        Text(
                            hint.orEmpty(),
                            fontSize = 13.sp, color = Mid,
                            textAlign = TextAlign.Center, lineHeight = 19.sp
                        )
                    }
                }
            }
        }

        val nextCheckup = remember { CheckupMeta.nextDate(context) }
        if (nextCheckup != null) {
            val daysLeft = ChronoUnit.DAYS.between(today, nextCheckup).toInt()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onOpenCheckup() }
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    when {
                        daysLeft > 0 -> "复查 · ${nextCheckup.monthValue} 月 ${nextCheckup.dayOfMonth} 日 · 还有 $daysLeft 天"
                        daysLeft == 0 -> "复查 · 就是今天"
                        else -> "复查日过了 · 去改个日子"
                    },
                    modifier = Modifier.weight(1f),
                    fontSize = 11.5.sp, color = Mid
                )
                Text("体检 ›", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Sugar)
            }
        }

        Box(
            Modifier
                .padding(horizontal = 18.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(
                    when (band) {
                        AdherenceBand.Good -> AdhGood
                        AdherenceBand.Watch -> AdhWatch
                        AdherenceBand.Warn -> AdhWarn
                        AdherenceBand.Danger -> AdhDanger
                        AdherenceBand.None -> AdhNone
                    }
                )
                .clickable { onOpenAnalysis() }
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(
                        if (isCurrent) "这个月" else "${MONTH_NAMES[shown.monthValue - 1]}",
                        fontSize = 11.sp, color = Color(0xB3F4F5F0)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        when {
                            stats.due == 0 && isCurrent -> "第一剂还在路上"
                            stats.due == 0 -> "没有记录"
                            missedText.isEmpty() -> "$takenCountStat / ${stats.due} 剂按时"
                            else -> "$takenCountStat / ${stats.due} 剂按时 · $missedText"
                        },
                        fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0)
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (band != AdherenceBand.None) {
                        Text("依从 $adhPct%", fontSize = 11.sp, color = Color(0xCCF4F5F0))
                        Spacer(Modifier.height(3.dp))
                    }
                    Text("看分析", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
    ToastBar(toast)
    }

    undoSlot?.let { slot ->
        val at = slotTakenAt(slot)
        ModalBottomSheet(
            onDismissRequest = { undoSlot = null },
            containerColor = Paper,
            contentColor = Ink,
            dragHandle = { SheetHandle() }
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 30.dp)) {
                Text(
                    "今天 · ${slotLabel(plan.times.getOrElse(slot) { plan.times.first() })} 已记录",
                    fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "${plan.name} ${plan.pillText(slot)}${if (at != null) "，${at.format(TIME_FMT)} 点的章" else ""}。撤销后这一剂回到未服。",
                    fontSize = 13.sp, color = Mid
                )
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Miss.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .clickable {
                                scope.launch(Dispatchers.IO) { dao.delete(today.toString(), slot) }
                                undoSlot = null
                            }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("撤销这一剂", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Miss)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Ink)
                            .clickable { undoSlot = null }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("知道了", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0))
                    }
                }
            }
        }
    }

    if (showDoses) {
        ModalBottomSheet(
            onDismissRequest = { showDoses = false },
            containerColor = Paper,
            contentColor = Ink,
            dragHandle = { SheetHandle() }
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 30.dp)) {
                Text("今天 · ${plan.doses} 剂", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (takenToday) "都点过章了。点一行可以撤销那一剂。" else "点一行记下那一剂；已经吃了的点一下可以撤销。",
                    fontSize = 13.sp, color = Mid
                )
                Spacer(Modifier.height(16.dp))
                for (slot in 0 until plan.doses) {
                    val rec = todayRecs.firstOrNull { it.slot == slot }
                    DoseRow(
                        label = slotPart(plan.times[slot]),
                        timeText = plan.timeText(slot),
                        pillText = plan.pillText(slot),
                        rec = rec,
                        onClick = {
                            showDoses = false
                            if (rec?.status == "TAKEN" || rec?.status == "LATE") undoSlot = slot
                            else onAct(slot)
                        }
                    )
                    if (slot != plan.doses - 1) Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

// 今天格的打卡动作「合上」：纸套往下推，药片被挤出来，在屏幕底边弹一下穿出屏幕，
// 盒子再缩进今天格里盖章。记录在合上那一刻写下，动画只负责把它送到格子里。
@Composable
private fun CheckinAct(
    date: LocalDate,
    slot: Int,
    slotMinute: Int,
    doses: Int,
    planName: String,
    pillText: String,
    cellRect: Rect?,
    onCommit: () -> Unit,
    onFinish: () -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val boxSize = 272.dp
    val boxPx = with(density) { boxSize.toPx() }
    val pillW = 42.dp
    val pillH = 20.dp
    val pillWPx = with(density) { pillW.toPx() }
    val pillHPx = with(density) { pillH.toPx() }
    // 纸套下沿离药片还有 24dp 就开始掉：药片在套子前沿被挤出来，而不是被盖住
    val triggerPx = with(density) { 84.dp.toPx() }
    val commitPx = with(density) { 48.dp.toPx() }
    val bouncePx = with(density) { 88.dp.toPx() }
    val outPx = with(density) { 42.dp.toPx() }
    val driftPx = with(density) { 1.dp.toPx() }

    val lidY = remember { Animatable(-boxPx / 2f) }
    val dropP = remember { Animatable(0f) }
    val morphP = remember { Animatable(0f) }
    var busy by remember { mutableStateOf(false) }
    var dropped by remember { mutableStateOf(false) }
    var dropJob by remember { mutableStateOf<Job?>(null) }
    var pillTopLeft by remember { mutableStateOf(Offset.Zero) }
    var boxBounds by remember { mutableStateOf<Rect?>(null) }
    var overlayH by remember { mutableFloatStateOf(0f) }
    var fallD1 by remember { mutableFloatStateOf(0f) }
    var fallApex by remember { mutableFloatStateOf(0f) }
    var fallOut by remember { mutableFloatStateOf(0f) }

    // 药片从内衬里掉出来：落到屏幕底边、弹起 88dp、再落出屏幕
    fun fireDrop() {
        if (dropped) return
        val rot = (72.0 * PI / 180.0).toFloat()
        val rotH = abs(pillWPx * sin(rot)) + abs(pillHPx * cos(rot))
        val d1 = overlayH - pillTopLeft.y - pillHPx - (rotH - pillHPx) / 2f
        fallD1 = d1
        fallApex = d1 - bouncePx
        fallOut = d1 + pillHPx + outPx
        dropped = true
        dropJob = scope.launch { dropP.animateTo(1f, tween(820, easing = LinearEasing)) }
    }

    fun commit() {
        if (busy) return
        busy = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onCommit()
        scope.launch {
            // 合上的过程中每一帧盯住套子下沿：到位置就把药片挤出去
            lidY.animateTo(0f, tween(400, easing = LidEase)) {
                if (!dropped && this.value >= -triggerPx) fireDrop()
            }
            if (!dropped) fireDrop()
            dropJob?.join()
            val tr = cellRect
            val br = boxBounds
            if (tr != null && br != null && br.width > 0f && br.height > 0f) {
                morphP.animateTo(1f, tween(640, easing = LidEase))
            }
            onFinish()
        }
    }

    fun springBack() {
        scope.launch {
            lidY.animateTo(-boxPx / 2f, spring(dampingRatio = 0.6f, stiffness = 380f))
        }
    }

    val tapMod = Modifier.pointerInput(busy) {
        if (!busy) detectTapGestures { commit() }
    }
    val dragMod = Modifier.pointerInput(busy) {
        if (!busy) {
            detectVerticalDragGestures(
                onDragEnd = {
                    if (!busy) {
                        if (dropped || lidY.value > -boxPx / 2f + commitPx) commit() else springBack()
                    }
                },
                onDragCancel = { if (!busy) springBack() }
            ) { change, amount ->
                change.consume()
                if (!busy) {
                    val next = (lidY.value + amount).coerceIn(-boxPx / 2f, 0f)
                    // 立即落值，别把 snap 排到队尾去打断合上动画
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { lidY.snapTo(next) }
                    if (next >= -triggerPx && !dropped) fireDrop()
                }
            }
        }
    }

    val meta = if (doses <= 1) {
        "$planName $pillText · ${slotLabel(slotMinute)}"
    } else {
        "$planName · ${slotLabel(slotMinute)} 那剂 · 今天 $doses 剂"
    }
    val trayNote = if (doses <= 1) "今天 · 1 粒" else "今天 · 第 ${slot + 1} 剂"

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayH = it.size.height.toFloat() }
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        // 纸色底要在 layer 里面：alpha 才会真的退掉，露出下面的月历
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - morphP.value * 1.35f).coerceIn(0f, 1f) }
                .background(Bg)
        )
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(
                Modifier
                    .padding(start = 22.dp, end = 22.dp, top = 12.dp)
                    .graphicsLayer { alpha = (1f - morphP.value * 1.6f).coerceIn(0f, 1f) }
            ) {
                Text(
                    "今天 · 星期${WEEK[date.dayOfWeek.value % 7]}",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 2.sp
                )
                Spacer(Modifier.height(8.dp))
                Text("把今天收好", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Ink)
                Spacer(Modifier.height(4.dp))
                Text(meta, fontSize = 13.sp, color = Mid, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    Modifier
                        .size(boxSize)
                        .onGloballyPositioned { boxBounds = it.boundsInRoot() }
                        .graphicsLayer {
                            val p = morphP.value
                            val br = boxBounds
                            val tr = cellRect
                            if (p > 0f && br != null && tr != null && br.width > 0f && br.height > 0f) {
                                translationX = (tr.center.x - br.center.x) * p
                                translationY = (tr.center.y - br.center.y) * p
                                scaleX = 1f + (tr.width / br.width - 1f) * p
                                scaleY = 1f + (tr.height / br.height - 1f) * p
                            }
                        }
                        .then(tapMod)
                        .then(dragMod)
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .shadow(12.dp, RoundedCornerShape(10.dp))
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFD3D5CD))
                    ) {
                        // 内衬：今天这粒躺在里面
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(10.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    Brush.verticalGradient(listOf(Color(0xFFF6F7F1), Color(0xFFECEDE6)))
                                )
                                .border(1.dp, Color(0x121D1D1A), RoundedCornerShape(4.dp))
                        ) {
                            Column(
                                Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(trayNote, fontSize = 11.sp, color = Mid, letterSpacing = 1.sp)
                                Spacer(Modifier.height(14.dp))
                                Box(
                                    Modifier
                                        .size(pillW, pillH)
                                        .onGloballyPositioned { pillTopLeft = it.boundsInRoot().topLeft }
                                        .graphicsLayer { alpha = if (dropped) 0f else 1f }
                                ) { SugarPill(pillW, pillH) }
                            }
                        }
                        // 纸套：推下去就盖住今天，套面写着今天
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { translationY = lidY.value }
                                .shadow(14.dp, RoundedCornerShape(10.dp))
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFE6E7E0))
                        ) {
                            Column(
                                Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 22.dp)
                            ) {
                                Text(
                                    "星期${WEEK[date.dayOfWeek.value % 7]}",
                                    fontSize = 12.sp, color = Mid
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "${date.monthValue}月${date.dayOfMonth}日",
                                    fontSize = 27.sp, fontWeight = FontWeight.Black, color = Ink,
                                    letterSpacing = (-0.3).sp
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(26.dp))
                Text(
                    "把纸套往下推，盖住今天",
                    modifier = Modifier.graphicsLayer {
                        alpha = (1f - morphP.value * 1.6f).coerceIn(0f, 1f)
                    },
                    fontSize = 13.sp, color = Mid
                )
            }
        }
        // 落出来的那片药：落到屏幕底边弹起，再落出屏幕
        if (dropped) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .size(pillW, pillH)
                    .graphicsLayer {
                        val p = dropP.value
                        val y = when {
                            p <= 0.44f -> fallD1 * FallEaseDown.transform(p / 0.44f)
                            p <= 0.63f -> fallD1 + (fallApex - fallD1) * FallEaseUp.transform((p - 0.44f) / 0.19f)
                            else -> fallApex + (fallOut - fallApex) * FallEaseOut.transform((p - 0.63f) / 0.37f)
                        }
                        val x = when {
                            p <= 0.44f -> 6f * driftPx * FallEaseDown.transform(p / 0.44f)
                            p <= 0.63f -> 6f * driftPx + 3f * driftPx * FallEaseUp.transform((p - 0.44f) / 0.19f)
                            else -> 9f * driftPx + 9f * driftPx * FallEaseOut.transform((p - 0.63f) / 0.37f)
                        }
                        translationX = pillTopLeft.x + x
                        translationY = pillTopLeft.y + y
                        rotationZ = when {
                            p <= 0.44f -> 72f * FallEaseDown.transform(p / 0.44f)
                            p <= 0.63f -> 72f + 54f * FallEaseUp.transform((p - 0.44f) / 0.19f)
                            else -> 126f + 86f * FallEaseOut.transform((p - 0.63f) / 0.37f)
                        }
                    }
            ) { SugarPill(pillW, pillH) }
        }
    }
}

// 橙色长药片：哑光橙、中缝一条压线；今天格和打卡动作共用这一片
@Composable
private fun SugarPill(width: Dp, height: Dp) {
    val shape = RoundedCornerShape(height / 2)
    Box(
        Modifier
            .size(width, height)
            .shadow(2.dp, shape)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    0f to Color(0xFFE09A5E),
                    0.54f to Color(0xFFD08345),
                    1f to Color(0xFFB96A32)
                )
            )
            .drawBehind {
                val inset = size.height * 0.27f
                val x = size.width / 2f
                val sw = 1.5.dp.toPx()
                drawLine(Color(0x337A3A12), Offset(x - sw, inset), Offset(x - sw, size.height - inset), sw)
                drawLine(Color(0x55FFECD6), Offset(x + sw, inset), Offset(x + sw, size.height - inset), sw)
            }
    )
}

// 今天页 / 补剂面板里的单剂行：左侧时段与计划时间，右侧已服时间或未服
@Composable
private fun DoseRow(
    label: String,
    timeText: String,
    pillText: String,
    rec: DoseRecord?,
    onClick: () -> Unit,
) {
    val taken = rec?.status == "TAKEN" || rec?.status == "LATE"
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
            Spacer(Modifier.height(1.dp))
            Text("计划 $timeText · $pillText", fontSize = 11.5.sp, color = Mid)
        }
        when {
            taken -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✓", fontSize = 15.sp, fontWeight = FontWeight.Black, color = Green)
                Spacer(Modifier.width(5.dp))
                Text(
                    rec?.takenMinuteOfDay?.let { LocalTime.of(it / 60, it % 60).format(TIME_FMT) } ?: "已记",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Green
                )
                if (rec?.status == "LATE") {
                    Spacer(Modifier.width(6.dp))
                    Text("晚", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Sugar)
                }
            }
            rec?.status == "MISSED" -> Text("补记为漏服", fontSize = 12.sp, color = Miss)
            else -> Text("未服 · 点一下", fontSize = 12.sp, color = Color(0x941D1D1A))
        }
    }
}

// 分析页：按月看依从率、每天一格与连续天数；口径与药盒月卡共用 monthStats
@Composable
private fun AnalysisPage(
    today: LocalDate,
    startDate: LocalDate,
    floorDate: LocalDate,
    shown: YearMonth,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    recMap: Map<LocalDate, List<DoseRecord>>,
    due: (LocalDate) -> Int,
    onOpenReport: () -> Unit,
) {
    val stats = monthStats(recMap, shown, today, startDate, floorDate, due)
    val adherent = stats.onTime + stats.late
    val rate = if (stats.due == 0) null else adherent * 100.0 / stats.due
    val rateText = when {
        rate == null -> "—"
        rate == rate.toInt().toDouble() -> rate.toInt().toString()
        else -> "%.1f".format(rate)
    }

    val from = stats.from
    val to = stats.to
    val best = if (from != null && to != null) longestStreak(recMap, from, to, today, startDate, due)
    else Streak(0, null, null)
    val streakRange = if (best.start != null && best.end != null)
        "${best.start!!.format(DATE_FMT)} → ${best.end!!.format(DATE_FMT)}"
    else "还没有连续记录"
    val reasons = if (from != null && to != null) reasonCounts(recMap, from, to, today, startDate, due)
    else emptyMap()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "‹",
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = canPrev, onClick = onPrev)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = if (canPrev) Ink else Color(0x221D1D1A)
                )
                Text(
                    "${MONTH_NAMES[shown.monthValue - 1]} · 分析",
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid,
                    letterSpacing = 2.sp, textAlign = TextAlign.Center
                )
                Text(
                    "›",
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = canNext, onClick = onNext)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = if (canNext) Ink else Color(0x221D1D1A)
                )
            }
            // 报告入口放页首（spec 信息架构），复查要出示时不用翻到页尾
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenReport)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("正式报告 · 复查时给医生看", modifier = Modifier.weight(1f), fontSize = 11.5.sp, color = Mid)
                Text("生成 ›", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Sugar)
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(rateText, fontSize = 62.sp, fontWeight = FontWeight.Black, color = Ink)
                Text(
                    "%", modifier = Modifier.padding(bottom = 12.dp),
                    fontSize = 26.sp, fontWeight = FontWeight.Black, color = Ink
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.padding(bottom = 8.dp)) {
                    Text(
                        if (shown == YearMonth.from(today)) "本月依从率"
                        else "${MONTH_NAMES[shown.monthValue - 1]}依从率",
                        fontSize = 13.sp, color = Mid
                    )
                    Text(
                        when {
                            rate == null -> "还没有可算的日子"
                            rate >= 95 -> "在 95% 红线之上"
                            else -> "低于 95% 红线"
                        },
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = when {
                            rate == null -> Mid
                            rate >= 95 -> Green
                            else -> Miss
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.padding(horizontal = 18.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)
        ) {
            Column {
                Text(
                    "每天一格 · ${MONTH_NAMES[shown.monthValue - 1]}",
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.2.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (dayNum in 1..shown.lengthOfMonth()) {
                        val date = shown.atDay(dayNum)
                        val recs = recMap[date].orEmpty()
                        val dayDue = due(date)
                        val st = dayStateFor(recs, dayDue, date, today, startDate)
                        val isToday = date == today
                        Box(
                            Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    when (st) {
                                        DayState.Taken -> Green
                                        DayState.Late -> SugarDeep
                                        DayState.Partial -> Sugar.copy(alpha = 0.38f)
                                        DayState.Missed -> Miss.copy(alpha = 0.16f)
                                        null -> Color(0x0F1D1D1A)
                                    }
                                )
                                .then(
                                    if (isToday && st == null)
                                        Modifier.border(1.dp, Green.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                    else Modifier
                                )
                        ) {
                            if (st == DayState.Partial) {
                                Text(
                                    "${takenCount(recs)}/$dayDue",
                                    modifier = Modifier.align(Alignment.Center),
                                    fontSize = 8.sp, fontWeight = FontWeight.Black, color = Color(0xFF6B4B22)
                                )
                            }
                            if (st == DayState.Missed) {
                                Canvas(Modifier.matchParentSize()) {
                                    val step = 6.dp.toPx()
                                    var x = -size.height
                                    while (x < size.width) {
                                        drawLine(
                                            Miss.copy(alpha = 0.5f),
                                            Offset(x, size.height), Offset(x + size.height, 0f),
                                            1.dp.toPx()
                                        )
                                        x += step
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("1", fontSize = 10.sp, color = Faint)
                    Text("15", fontSize = 10.sp, color = Faint)
                    Text("${shown.lengthOfMonth()}", fontSize = 10.sp, color = Faint)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LegendDot(Green, "已服")
                    LegendDot(SugarDeep, "延迟")
                    LegendDot(Sugar.copy(alpha = 0.38f), "部分")
                    LegendDot(Miss.copy(alpha = 0.28f), "漏服")
                    LegendDot(Color(0x1A1D1D1A), "无记录")
                }
                if (rate != null) {
                    Spacer(Modifier.height(12.dp))
                    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                        val h = 4.dp.toPx()
                        val y = (size.height - h) / 2f
                        drawRoundRect(Color(0x141D1D1A), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2f))
                        val w = size.width * (rate / 100.0).toFloat()
                        if (w > 0f) {
                            drawRoundRect(
                                if (rate >= 95) Green else SugarDeep,
                                Offset(0f, y), Size(w, h), CornerRadius(h / 2f)
                            )
                        }
                        val tickX = size.width * 0.95f
                        drawLine(Miss, Offset(tickX, 0f), Offset(tickX, size.height), 1.5.dp.toPx())
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth()) {
                        Text("0", Modifier.align(Alignment.CenterStart), fontSize = 10.sp, color = Faint)
                        Text("100", Modifier.align(Alignment.CenterEnd), fontSize = 10.sp, color = Faint)
                        Text(
                            "95% 红线", Modifier.align(Alignment.CenterEnd).padding(end = 20.dp),
                            fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Miss
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text("破线就是耐药风险开始累积", fontSize = 11.sp, color = Mid)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.padding(horizontal = 18.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Card).padding(14.dp)) {
                Column {
                    Text("本月最长连续", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${best.days}", fontSize = 32.sp, fontWeight = FontWeight.Black, color = Ink)
                        Text(" 天", fontSize = 13.sp, color = Mid, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    Text(streakRange, fontSize = 11.sp, color = Mid)
                }
            }
            Box(Modifier.weight(1.2f).clip(RoundedCornerShape(14.dp)).background(Card).padding(14.dp)) {
                Column {
                    Text("这个月", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid)
                    Spacer(Modifier.height(6.dp))
                    CountRow("已服", adherent, Green, "剂")
                    CountRow("其中延迟", stats.late, SugarDeep, "剂")
                    CountRow("漏服", stats.missed, Miss, "剂")
                    Spacer(Modifier.height(4.dp))
                    Text("按剂次算。延迟也算吃到了，只有漏服不计。", fontSize = 10.5.sp, color = Mid, lineHeight = 15.sp)
                }
            }
        }

        // 原因分布：只统计漏服与延迟；没填也占一行，分布不骗人
        if (reasons.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.padding(horizontal = 18.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)
            ) {
                Column {
                    Text(
                        "漏服与延迟的原因",
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.2.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    val maxCount = reasons.values.maxOrNull() ?: 1
                    reasons.entries
                        .sortedWith(compareBy({ it.key == null }, { -it.value }))
                        .forEach { (r, n) ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    r?.label ?: "没填",
                                    modifier = Modifier.width(52.dp),
                                    fontSize = 12.sp, color = if (r == null) Faint else Mid
                                )
                                Box(
                                    Modifier.weight(1f).height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)).background(Color(0x0F1D1D1A))
                                ) {
                                    Box(
                                        Modifier.fillMaxHeight()
                                            .fillMaxWidth(n / maxCount.toFloat())
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (r == null) Color(0x331D1D1A) else Miss.copy(alpha = 0.7f))
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text("$n 剂", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
                            }
                        }
                    Spacer(Modifier.height(6.dp))
                    Text("在记录页点开那一剂填写，可以不填。", fontSize = 10.5.sp, color = Mid, lineHeight = 15.sp)
                }
            }
        }

        // 体检提醒：固定读最近一次体检，不随翻月变；没有体检记录时整块不出现
        CheckupReminderCard()

        Spacer(Modifier.height(14.dp))
        Text(
            when {
                stats.due == 0 -> "从第一剂开始，这里会长出你的节奏。"
                stats.missed == 0 -> "这个月没有漏服。"
                else -> "漏了就记上，数据不会骂你。"
            },
            Modifier.padding(horizontal = 22.dp),
            fontSize = 12.sp, color = Mid, lineHeight = 18.sp
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
internal fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(8.dp).height(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.sp, color = Mid)
    }
}

@Composable
private fun CountRow(label: String, value: Int, color: Color, unit: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 12.sp, color = Mid)
        Text("$value $unit", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

// 记录页的一条：某天某一剂漏了或晚了
private data class RecordEvent(val date: LocalDate, val slot: Int, val st: DStatus, val rec: DoseRecord?)

// 「补记一剂」：虚线框是「补一笔」的次要动作，不抢今天页的主任务
@Composable
private fun AddDoseCard(onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .drawBehind {
                drawRoundRect(
                    color = Faint,
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))
                    )
                )
            }
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("补记一剂", fontSize = 14.sp, color = Mid)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordPage(
    today: LocalDate,
    startDate: LocalDate,
    shown: YearMonth,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    recMap: Map<LocalDate, List<DoseRecord>>,
    planFor: (LocalDate) -> Plan,
    dao: DoseDao,
    scope: CoroutineScope,
) {
    // 正在补记的是「哪一天的第几剂」
    var edit by remember { mutableStateOf<Pair<LocalDate, Int>?>(null) }
    // 补记窗口：最近 90 天；安装前无记录的日子不派生漏服
    val windowStart = today.minusDays(90)

    val from = maxOf(shown.atDay(1), windowStart)
    val until = minOf(shown.atEndOfMonth(), today.minusDays(1))
    val days = if (until.isBefore(from)) emptyList() else
        generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(until) }.toList()
    val events = days.flatMap { d ->
        val recs = recMap[d].orEmpty()
        (0 until planFor(d).doses).mapNotNull { slot ->
            val rec = recs.firstOrNull { it.slot == slot }
            when (statusFor(rec, d, today, startDate)) {
                DStatus.Missed -> RecordEvent(d, slot, DStatus.Missed, rec)
                DStatus.Late -> RecordEvent(d, slot, DStatus.Late, rec)
                else -> null
            }
        }
    }.sortedWith(compareByDescending<RecordEvent> { it.date }.thenBy { it.slot })
    val missedCount = events.count { it.st == DStatus.Missed }
    val lateCount = events.count { it.st == DStatus.Late }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "‹",
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = canPrev, onClick = onPrev)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = if (canPrev) Ink else Color(0x221D1D1A)
                )
                Text(
                    "${MONTH_NAMES[shown.monthValue - 1]} · 记录",
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid,
                    letterSpacing = 2.sp, textAlign = TextAlign.Center
                )
                Text(
                    "›",
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = canNext, onClick = onNext)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = if (canNext) Ink else Color(0x221D1D1A)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "漏了就记上，数据不会骂你",
                fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (events.isEmpty()) "这个月没有漏服，也没有延迟。"
                else "本月 ${missedCount} 剂漏服，${lateCount} 剂延迟。都记在这里。",
                fontSize = 13.sp, color = Mid
            )
        }

        BoxWithConstraints(Modifier.weight(1f)) {
            val viewportPx = constraints.maxHeight
            var eventsPx by remember { mutableIntStateOf(0) }
            var tipPx by remember { mutableIntStateOf(0) }
            // 按钮块（虚线按钮 48dp + 下方 18dp）按设计值折算：内容加按钮超过一屏，就把它钉到底部
            val buttonBlockPx = with(LocalDensity.current) { 66.dp.roundToPx() }
            val pinned = viewportPx > 0 && eventsPx > 0 && eventsPx + tipPx + buttonBlockPx > viewportPx
            val beginAdd: () -> Unit = {
                // 从今天开：常补的是今天几小时前那剂；更早的日子用弹层顶部 ‹ › 往前翻
                val recs = recMap[today].orEmpty()
                val slot = (0 until planFor(today).doses).firstOrNull { i ->
                    recs.none { it.slot == i }
                } ?: 0
                edit = today to slot
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 14.dp)
            ) {
                Column(Modifier.onSizeChanged { eventsPx = it.height }) {
                    events.forEach { e ->
                        EventCard(e.date, e.slot, planFor(e.date), e.st, e.rec) { edit = e.date to e.slot }
                        Spacer(Modifier.height(10.dp))
                    }
                    if (events.isEmpty()) {
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card).padding(16.dp)
                        ) {
                            Text(
                                if (days.none { !recMap[it].isNullOrEmpty() }) "这个月还没有记录。想起来的，点下面补记。"
                                else "这几天都记上了。有漏掉的，点下面补记。",
                                fontSize = 13.sp, color = Mid
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                if (!pinned) {
                    AddDoseCard(beginAdd)
                    Spacer(Modifier.height(18.dp))
                }
                Column(Modifier.onSizeChanged { tipPx = it.height }) {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Sugar.copy(alpha = 0.07f)).padding(14.dp)) {
                        Column {
                            Text("漏服之后", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SugarDeep)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "尽快补服；距下次不到 4 小时就跳过，别吃双倍。偶尔一次不会前功尽弃，反复漏才是耐药的原因。",
                                fontSize = 13.sp, color = Ink, lineHeight = 21.sp
                            )
                        }
                    }
                }
                Spacer(Modifier.height(if (pinned) 88.dp else 16.dp))
            }

            if (pinned) {
                // 钉底：纸色底 + 一根细线，列表从栏后滑过；末尾留白保证最后一张卡能完整露出来
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Bg)
                ) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1F1D1D1A)))
                    Box(Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 12.dp)) {
                        AddDoseCard(beginAdd)
                    }
                }
            }
        }
    }

    val editing = edit
    if (editing != null) {
        val d = editing.first
        val slot = editing.second
        EditSheet(
            date = d,
            slot = slot,
            plan = planFor(d),
            minDate = windowStart,
            maxDate = today,
            rec = recMap[d].orEmpty().firstOrNull { it.slot == slot },
            onMove = { newDate ->
                edit = newDate to slot.coerceAtMost(planFor(newDate).doses - 1)
            },
            onSlot = { s -> edit = d to s },
            onApply = { status, reason ->
                // 补记记不清真实钟点：按时记准点，晚记超窗多一分钟；漏不记时间
                val slotTime = planFor(d).times.getOrNull(slot) ?: 0
                val minute = when (status) {
                    "TAKEN" -> slotTime
                    "LATE" -> (slotTime + 121).coerceAtMost(1439)
                    else -> null
                }
                scope.launch(Dispatchers.IO) {
                    dao.upsert(DoseRecord(d.toString(), slot, status, minute, reason))
                }
                edit = null
            },
            onDelete = {
                scope.launch(Dispatchers.IO) { dao.delete(d.toString(), slot) }
                edit = null
            },
            onDismiss = { edit = null }
        )
    }
}

@Composable
private fun EventCard(d: LocalDate, slot: Int, plan: Plan, st: DStatus, rec: DoseRecord?, onClick: () -> Unit) {
    val isMissed = st == DStatus.Missed
    val timeText = rec?.takenMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }
    val slotText = slotLabel(plan.times.getOrElse(slot) { plan.times.first() })
    val detail = when {
        isMissed && rec != null -> "这一剂记下了漏服。点开可以改。"
        isMissed -> "这一剂没有记录。点开可以补记。"
        timeText != null -> "$timeText 吃的，超出了窗口。"
        else -> "补记的延迟。"
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "%02d-%02d".format(d.monthValue, d.dayOfMonth),
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("周${WEEK[d.dayOfWeek.value % 7]}", fontSize = 12.sp, color = Mid)
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isMissed) Miss.copy(alpha = 0.08f) else Sugar.copy(alpha = 0.10f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        if (isMissed) "漏服" else "延迟",
                        fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        color = if (isMissed) Miss else SugarDeep
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(slotText, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Mid)
            Spacer(Modifier.height(3.dp))
            Text(detail, fontSize = 13.sp, color = Mid)
            val reasonLabel = DoseReason.of(rec?.reason)?.label
            if (reasonLabel != null) {
                Spacer(Modifier.height(5.dp))
                Text("原因 · $reasonLabel", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SugarDeep)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditSheet(
    date: LocalDate,
    slot: Int,
    plan: Plan,
    minDate: LocalDate,
    maxDate: LocalDate,
    rec: DoseRecord?,
    onMove: (LocalDate) -> Unit,
    onSlot: (Int) -> Unit,
    onApply: (String, String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pick by remember(date, slot, rec) { mutableStateOf(rec?.status ?: "MISSED") }
    var reason by remember(date, slot, rec) { mutableStateOf(rec?.reason) }
    val options = listOf("TAKEN" to "按时吃了", "LATE" to "晚吃了", "MISSED" to "漏服")
    val slotSafe = slot.coerceIn(0, plan.doses - 1)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 30.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = date > minDate) { onMove(date.minusDays(1)) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "‹", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        color = if (date > minDate) Ink else Color(0x221D1D1A)
                    )
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "${date.monthValue} 月 ${date.dayOfMonth} 日 · 周${WEEK[date.dayOfWeek.value % 7]}",
                        fontSize = 16.sp, fontWeight = FontWeight.Black, color = Ink,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        slotLabel(plan.times.getOrElse(slotSafe) { plan.times.first() }) + " 这一剂",
                        fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Mid,
                        textAlign = TextAlign.Center
                    )
                }
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = date < maxDate) { onMove(date.plusDays(1)) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "›", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        color = if (date < maxDate) Ink else Color(0x221D1D1A)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "补记不扣分。它只是让数据更接近真实。",
                modifier = Modifier.fillMaxWidth(),
                fontSize = 12.sp, color = Mid, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "可补 ${minDate.monthValue} 月 ${minDate.dayOfMonth} 日 至今",
                modifier = Modifier.fillMaxWidth(),
                fontSize = 11.sp, color = Color(0x991D1D1A), textAlign = TextAlign.Center
            )
            if (plan.doses > 1) {
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 0 until plan.doses) {
                        val on = i == slotSafe
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (on) SugarDeep else Color(0x0F1D1D1A))
                                .clickable { onSlot(i) }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                slotLabel(plan.times[i]),
                                fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                color = if (on) Color(0xFFF7F1E6) else Ink
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (value, label) ->
                    val selected = pick == value
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) Ink else Color(0x0F1D1D1A))
                            .clickable { pick = value }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            color = if (selected) Color(0xFFF2F3EC) else Ink
                        )
                    }
                }
            }
            // 原因只在漏服 / 延迟时问，按时不存原因；再点一次取消，可以不填
            if (pick != "TAKEN") {
                Spacer(Modifier.height(18.dp))
                Text(
                    "原因 · 可不填",
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.2.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DoseReason.entries.forEach { r ->
                        val on = reason == r.code
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (on) SugarDeep else Color(0x0F1D1D1A))
                                .clickable { reason = if (on) null else r.code }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                r.label,
                                fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                color = if (on) Color(0xFFF7F1E6) else Ink
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Ink)
                    .clickable { onApply(pick, if (pick == "TAKEN") null else reason) }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("记上", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF2F3EC))
            }
            if (rec != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "清除这条记录",
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDelete)
                        .padding(vertical = 8.dp),
                    fontSize = 13.sp, color = Miss, textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
internal fun SheetHandle() {
    Box(
        Modifier
            .padding(top = 10.dp, bottom = 4.dp)
            .width(32.dp)
            .height(4.dp)
            .clip(CircleShape)
            .background(Color(0x221D1D1A))
    )
}

@Composable
private fun Cell(
    day: Int,
    state: DayState?,
    partialText: String?,
    isToday: Boolean,
    todayTimeLabel: String,
    popKey: Int,
    onTap: () -> Unit,
    // 今天格把屏幕位置报给打卡动作，收尾时盒子缩进这个格子
    onBounds: ((Rect) -> Unit)? = null
) {
    // 今天格打卡：章出现的那一刻才播压回（记录从库里回来晚于点击，不能按点击起播）
    val pop = remember { Animatable(1f) }
    LaunchedEffect(popKey, state) {
        if (isToday && popKey > 0 && state != null && state != DayState.Missed) {
            pop.snapTo(1.45f)
            pop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 300f))
        }
    }
    val shape = RoundedCornerShape(if (isToday) 10.dp else 8.dp)
    val boundsMod = if (onBounds != null) {
        Modifier.onGloballyPositioned { onBounds(it.boundsInRoot()) }
    } else Modifier
    Box(
        Modifier
            .fillMaxSize()
            .then(boundsMod)
            .clip(shape)
            // 只有今天格有淡绿底；其余日子不画格子框
            .background(if (isToday) TodayFill else Color.Transparent)
            .clickable(enabled = isToday, onClick = onTap),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "$day",
            // 日期、星期、印章走同一条竖线
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 5.dp),
            fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = Color(0x851D1D1A)
        )
        if (!isToday) {
            when (state) {
                DayState.Missed -> MissMark(22.dp)
                DayState.Taken -> Stamp(22.dp)
                DayState.Late -> Stamp(22.dp)
                // 一天多剂只吃了一部分：淡章 + 还差几剂
                DayState.Partial -> Box(Modifier.graphicsLayer { alpha = 0.4f }) { Stamp(22.dp) }
                null -> Unit
            }
            when (state) {
                DayState.Late -> Text(
                    "晚", modifier = Modifier.align(Alignment.BottomEnd).padding(end = 5.dp, bottom = 4.dp),
                    fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = SugarDeep
                )
                DayState.Partial -> if (partialText != null) Text(
                    partialText, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 3.dp),
                    fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = SugarDeep
                )
                else -> Unit
            }
        }
        if (isToday) {
            Column(
                Modifier.align(Alignment.Center).padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (state != null && state != DayState.Missed) {
                    Box(Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
                        // 多剂只记了一部分：和别的日子一样用淡章
                        Box(Modifier.graphicsLayer { alpha = if (state == DayState.Partial) 0.4f else 1f }) {
                            Stamp(22.dp)
                        }
                    }
                } else {
                    Box(
                        Modifier
                            .width(34.dp)
                            .height(17.dp)
                            .clip(CircleShape)
                            .background(Brush.verticalGradient(listOf(Color(0xFFC97A49), Sugar, SugarDeep)))
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    todayTimeLabel,
                    fontSize = 9.sp, fontWeight = FontWeight.Bold, color = SugarDeep
                )
            }
        }
    }
}

// 已服：豆绿圆环 + 对勾，微斜像手盖的章
@Composable
private fun Stamp(size: Dp) {
    Box(
        Modifier
            .size(size)
            .rotate(-8f)
            .border(2.dp, Green.copy(alpha = 0.9f), CircleShape)
    ) {
        Canvas(Modifier.fillMaxSize().padding(size * 0.24f)) {
            val stroke = 1.9.dp.toPx()
            drawLine(
                Green, Offset(this.size.width * 0.02f, this.size.height * 0.52f),
                Offset(this.size.width * 0.38f, this.size.height * 0.90f),
                stroke, StrokeCap.Round
            )
            drawLine(
                Green, Offset(this.size.width * 0.38f, this.size.height * 0.90f),
                Offset(this.size.width * 0.98f, this.size.height * 0.10f),
                stroke, StrokeCap.Round
            )
        }
    }
}

// 漏服：红色叉
@Composable
private fun MissMark(size: Dp) {
    Canvas(Modifier.size(size)) {
        val stroke = 2.dp.toPx()
        drawLine(
            Miss.copy(alpha = 0.85f), Offset(this.size.width * 0.06f, this.size.height * 0.06f),
            Offset(this.size.width * 0.94f, this.size.height * 0.94f),
            stroke, StrokeCap.Round
        )
        drawLine(
            Miss.copy(alpha = 0.85f), Offset(this.size.width * 0.94f, this.size.height * 0.06f),
            Offset(this.size.width * 0.06f, this.size.height * 0.94f),
            stroke, StrokeCap.Round
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MinePage(
    today: LocalDate,
    dao: DoseDao,
    regimenDao: RegimenDao,
    plan: Plan,
    fallbackMinute: Int,
    scope: CoroutineScope,
    updateAvailable: Boolean,
    onOpenAbout: () -> Unit,
    onImported: () -> Unit,
) {
    val context = LocalContext.current
    var toast by remember { mutableStateOf<String?>(null) }
    var showExport by remember { mutableStateOf(false) }
    var importRaw by remember { mutableStateOf<String?>(null) }
    var importHint by remember { mutableStateOf("") }
    var pendingBytes by remember { mutableStateOf<ByteArray?>(null) }
    var showReminder by remember { mutableStateOf(false) }
    var showRegimen by remember { mutableStateOf(false) }
    var showSetup by remember { mutableStateOf(false) }
    var showLockSheet by remember { mutableStateOf(false) }
    var showDisguise by remember { mutableStateOf(false) }
    var disguiseVersion by remember { mutableIntStateOf(0) }
    var lockTick by remember { mutableStateOf(0) }
    var notifyVersion by remember { mutableStateOf(0) }
    val count by remember { dao.observeCount() }.collectAsState(initial = 0)
    val checkupDao = remember { AppDb.get(context).checkupDao() }
    val checkupCount by remember { checkupDao.observeRecordCount() }.collectAsState(initial = 0)
    val notifTitle = remember(notifyVersion) { Reminder.title(context) }
    val notifContent = remember(notifyVersion) { Reminder.content(context) }
    val nextText = remember(notifyVersion, plan) { Reminder.nextText(plan) }
    val resumeTick = rememberResumeTick()
    val exactOn = remember(resumeTick) { exactAlarmOk(context) }
    val batteryOn = remember(resumeTick) { batteryOk(context) }
    val lockOn = remember(resumeTick, lockTick) { AppLock.enabled(context) }
    // 系统设置只在有问题时占一行；详情都在弹层里（渐进式披露）
    val setupIssues = (if (exactOn) 0 else 1) + (if (batteryOn) 0 else 1)

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(3500)
            toast = null
        }
    }

    // 导出：先在后台加密，再弹系统的「保存到」选择器
    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val bytes = pendingBytes
        pendingBytes = null
        if (uri != null && bytes != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val out = context.contentResolver.openOutputStream(uri) ?: error("no stream")
                        out.use { it.write(bytes) }
                    }.isSuccess
                }
                toast = if (ok) "备份已导出" else "没写成功，换个位置再试一次。"
            }
        }
    }

    // 导入：先读文件、只看明文头里的提示，密码在弹层里输
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    }.getOrNull()
                }
                val hint = text?.let { Backup.hint(it) }
                when {
                    text == null -> toast = "读不到这个文件。"
                    hint == null -> toast = "这不是糖来了的备份。"
                    else -> {
                        importRaw = text
                        importHint = hint
                    }
                }
            }
        }
    }

    // 桌面图标：选一张图，裁成圆图存在本机；点弹层里的保存才放到桌面
    val iconLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (Disguise.saveIcon(context, uri)) {
            disguiseVersion++
            toast = "图已选好，点保存才放到桌面"
        } else {
            toast = "这张图打不开，换一张试试。"
        }
    }

    // 铃声：系统铃声选择器在 MIUI 上没有默认处理者（实测 unable to resolve），
    // 所以改成应用内自绘列表——用 RingtoneManager 枚举系统铃声让用户挑，不依赖任何系统 activity
    val soundOptions = remember(notifyVersion) { Reminder.ringtoneOptions(context) }
    var showSoundPicker by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 22.dp).padding(top = 14.dp)) {
                Text("我的", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 2.sp)
                Spacer(Modifier.height(6.dp))
                Text("只在这台手机里", fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink)
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(top = 14.dp)
            ) {
                // 我的方案：点开可以改药名、片数、一天几剂、每剂时间；保存即当天生效
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)
                        .clickable { showRegimen = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("我的方案", modifier = Modifier.weight(1f), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp)
                            Text("改 ›", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Sugar)
                        }
                        Spacer(Modifier.height(9.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .width(30.dp)
                                    .height(15.dp)
                                    .clip(CircleShape)
                                    .background(Brush.verticalGradient(listOf(Color(0xFFC97A49), Sugar, SugarDeep)))
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(plan.name, fontSize = 16.sp, fontWeight = FontWeight.Black, color = Ink)
                                Spacer(Modifier.height(1.dp))
                                Text(plan.summary(), fontSize = 12.sp, color = Mid)
                            }
                        }
                    }
                }

                // 提醒卡：每天按设定时间一次，时间和文字都可改
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("提醒", modifier = Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Ink)
                            // 提醒时间就是方案里的每剂时间：只在方案卡改，这里不重复放时间入口
                            Text("按方案时间", fontSize = 11.sp, color = Mid)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("下次提醒 · $nextText", fontSize = 11.sp, color = Mid)
                        Spacer(Modifier.height(8.dp))
                        // 通知文字：只留一行标题作预览，改文字与试发都在弹层里
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .clickable { showReminder = true }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("通知文字", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Ink)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "「$notifTitle」",
                                modifier = Modifier.weight(1f),
                                fontSize = 11.sp, color = Mid,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.End
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("›", fontSize = 13.sp, color = Mid)
                        }
                        // 一行状态：都放行就不再多解释，没开才用琥珀色提示去处理
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .clickable { showSetup = true }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("准点与后台", modifier = Modifier.weight(1f), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Ink)
                            Text(
                                if (setupIssues == 0) "都放行" else "有 $setupIssues 项没开",
                                fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = if (setupIssues == 0) Green else Sugar
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("›", fontSize = 13.sp, color = Mid)
                        }
                    }
                }

                // 桌面外观：换图标和名字只影响桌面那条快捷方式，原图标默认保留
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)
                        .clickable { showDisguise = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("桌面外观", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Ink)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                remember(disguiseVersion) {
                                    when {
                                        !Disguise.hasIcon(context) -> "换张图、改个名字，桌面上看不出它是什么"
                                        Disguise.hideOriginal(context) -> "「${Disguise.name(context)}」· 原图标已隐藏"
                                        else -> "「${Disguise.name(context)}」"
                                    }
                                },
                                fontSize = 11.sp, color = Mid
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("设置 ›", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid)
                    }
                }

                // 应用锁：常驻只有这一行，点开去改
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)
                        .clickable { showLockSheet = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("应用锁", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Ink)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                if (lockOn) "已开启 · 冷启动和离开 1 分钟后要解锁"
                                else "关 · 打开就锁，挡住借手机的手滑",
                                fontSize = 11.sp, color = Mid
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (lockOn) "已开 ›" else "未开 ›",
                            fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = if (lockOn) Green else Mid
                        )
                    }
                }

                // 备份卡放最后：深底，和上面的浅卡隔开，也压住整页
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Column {
                        Row(Modifier.fillMaxWidth()) {
                            Text("备份", modifier = Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF2F3EC))
                            Text("不含姓名与诊断", fontSize = 9.5.sp, color = Color(0x73F2F3EC))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "密码加密。换机时同一份文件就能恢复。\n密码丢了就解不开，提示帮你回忆。",
                            fontSize = 11.sp, color = Color(0x99F2F3EC), lineHeight = 17.sp
                        )
                        Spacer(Modifier.height(11.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color(0xFFE9C9A8))
                                    .clickable { showExport = true }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("导出备份", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF201A14))
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .border(1.dp, Color(0x4DF2F3EC), RoundedCornerShape(9.dp))
                                    .clickable { openLauncher.launch(arrayOf("*/*")) }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("从备份恢复", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF2F3EC))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("$count 条服药 · $checkupCount 次体检 · 只在本机 · 0 条上传", fontSize = 9.5.sp, color = Color(0x66F2F3EC))
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    "无账号 · 无云端 · 数据加密在这台手机里，卸载即删除。",
                    modifier = Modifier.padding(horizontal = 4.dp),
                    fontSize = 10.5.sp, color = Mid, lineHeight = 17.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "U=U · 病载检测不到，就不会通过性行为传染。按时吃糖，是为了这件事。",
                    modifier = Modifier.padding(horizontal = 4.dp),
                    fontSize = 10.5.sp, color = Mid, lineHeight = 17.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenAbout)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("关于我们", fontSize = 10.5.sp, color = Mid)
                    if (updateAvailable) {
                        Spacer(Modifier.width(5.dp))
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFA6473B)))
                    }
                    Spacer(Modifier.weight(1f))
                    Text("v${BuildConfig.VERSION_NAME} ›", fontSize = 10.5.sp, color = Faint)
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        ToastBar(toast)
    }

    if (showExport) {
        ExportSheet(
            onDismiss = { showExport = false },
            onGenerate = { password, hint ->
                scope.launch {
                    val file = withContext(Dispatchers.IO) {
                        // 体检数值随备份走；照片文件不进备份，photoPath 也不写
                        val valuesByRecord = checkupDao.allValues().groupBy { it.recordId }
                        val checkups = checkupDao.allRecords().map { r ->
                            Backup.CheckupBackup(
                                date = r.date,
                                institution = r.institution,
                                note = r.note,
                                createdAt = r.createdAt,
                                values = valuesByRecord[r.id].orEmpty().map { v ->
                                    Backup.ValueBackup(
                                        metricKey = v.metricKey,
                                        valueNum = v.valueNum,
                                        valueText = v.valueText,
                                        unit = v.unit,
                                        refLow = v.refLow,
                                        refHigh = v.refHigh,
                                        refText = v.refText,
                                        abnormal = v.abnormal,
                                        pending = v.pending,
                                    )
                                }
                            )
                        }
                        Backup.encrypt(
                            startDate = Meta.startDate(context).toString(),
                            exportedAt = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
                            records = dao.getAll(),
                            regimens = regimenDao.all(),
                            checkups = checkups,
                            nextCheckupDate = CheckupMeta.nextDate(context)?.toString(),
                            nextCheckupItems = CheckupMeta.nextItems(context),
                            hint = hint,
                            password = password.toCharArray()
                        )
                    }
                    pendingBytes = file.toByteArray(Charsets.UTF_8)
                    showExport = false
                    createLauncher.launch("tanglaile-$today.tlbak")
                }
            }
        )
    }

    val raw = importRaw
    if (raw != null) {
        ImportSheet(
            raw = raw,
            hint = importHint,
            onDismiss = { importRaw = null },
            onImport = { payload ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        AppDb.get(context).withTransaction {
                            dao.deleteAll()
                            dao.insertAll(payload.records)
                            // 方案一起恢复；旧备份没有方案，本机方案保留原位
                            if (payload.regimens.isNotEmpty()) {
                                regimenDao.deleteAll()
                                regimenDao.insertAll(payload.regimens)
                            }
                        }
                        // 体检：备份里有才整体替换；旧备份没有体检字段，本机体检保持不动
                        if (payload.checkups.isNotEmpty()) {
                            // 被替换的旧记录引用的照片一起删，不在磁盘上留孤儿文件
                            checkupDao.allRecords().forEach { r ->
                                r.photoPath?.let { p -> runCatching { File(p).delete() } }
                            }
                            AppDb.get(context).withTransaction {
                                checkupDao.deleteAllRecords()
                                payload.checkups.forEach { c ->
                                    val id = checkupDao.insertRecord(
                                        CheckupRecord(
                                            date = c.date,
                                            institution = c.institution,
                                            note = c.note,
                                            photoPath = null, // 照片不进备份
                                            createdAt = c.createdAt,
                                        )
                                    )
                                    if (c.values.isNotEmpty()) {
                                        checkupDao.insertValues(c.values.map { v ->
                                            CheckupValue(
                                                recordId = id,
                                                metricKey = v.metricKey,
                                                valueNum = v.valueNum,
                                                valueText = v.valueText,
                                                unit = v.unit,
                                                refLow = v.refLow,
                                                refHigh = v.refHigh,
                                                refText = v.refText,
                                                abnormal = v.abnormal,
                                                pending = v.pending,
                                            )
                                        })
                                    }
                                }
                            }
                        }
                    }
                    val sd = runCatching { LocalDate.parse(payload.startDate) }.getOrNull()
                        ?: payload.records.minOfOrNull { it.date }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                        ?: today
                    Meta.setStartDate(context, sd)
                    if (payload.nextCheckupDate != null) {
                        runCatching { LocalDate.parse(payload.nextCheckupDate) }.getOrNull()?.let { nd ->
                            CheckupMeta.setNext(context, nd, payload.nextCheckupItems)
                        }
                    }
                    importRaw = null
                    toast = "已导入 ${payload.records.size} 条记录" +
                        if (payload.checkups.isNotEmpty()) " · ${payload.checkups.size} 次体检" else ""
                    onImported()
                }
            }
        )
    }

    if (showReminder) {
        ReminderSheet(
            initialTitle = notifTitle,
            initialContent = notifContent,
            soundLabel = Reminder.soundLabel(context),
            onPickSound = { showSoundPicker = true },
            onSave = { t, c ->
                Reminder.setText(context, t, c)
                notifyVersion++
                showReminder = false
                toast = "提醒文字已更新"
            },
            // 定时转到后台再发，并回到桌面：这样测到的才是真提醒那一路
            onTest = { t, c ->
                Reminder.scheduleTest(context, t, c)
                showReminder = false
                (context as? Activity)?.moveTaskToBack(true)
            },
            onDismiss = { showReminder = false }
        )
    }

    // 铃声选择：应用内列表，点一行当场试听并选中；换铃声 = 换渠道（声音锁死在渠道上）
    if (showSoundPicker) {
        SoundPickerSheet(
            options = soundOptions,
            current = Reminder.soundUri(context),
            onPick = { opt ->
                Reminder.previewSound(context, opt.uri)
                Reminder.setSound(context, opt.uri)
                Reminder.ensureChannel(context)
                notifyVersion++
                showSoundPicker = false
                toast = "铃声已换成「${opt.label}」"
            },
            onDismiss = { showSoundPicker = false }
        )
    }

    if (showRegimen) {
        RegimenSheet(
            initial = plan,
            onSave = { key, name, comps, newPills, newTimes ->
                scope.launch {
                    // 保存即当天生效：次数变化也一样，很多人换药当天才设置
                    val countChanged = newTimes.size != plan.doses
                    val reg = Regimen(
                        effectiveFrom = today.toString(),
                        drugName = name.trim().ifBlank { plan.name },
                        pills = newPills.firstOrNull() ?: 1,
                        slotTimes = newTimes.joinToString(","),
                        presetKey = key,
                        components = comps.joinToString(","),
                        slotPills = newPills.joinToString(",")
                    )
                    withContext(Dispatchers.IO) {
                        // 更晚生效的旧草稿先清掉，再写这一版
                        regimenDao.deleteAfter(today.toString())
                        regimenDao.upsert(reg)
                        // 今天与明天各按当天生效的方案排一遍提醒
                        val regs = regimenDao.all()
                        Reminder.schedule(
                            context,
                            listOf(
                                planAt(regs, today, fallbackMinute),
                                planAt(regs, today.plusDays(1), fallbackMinute)
                            )
                        )
                    }
                    notifyVersion++
                    showRegimen = false
                    toast = if (countChanged) {
                        "方案已更新，今天起每天 ${newTimes.size} 次"
                    } else {
                        "方案已更新，从今天起生效"
                    }
                }
            },
            onDismiss = { showRegimen = false }
        )
    }

    if (showSetup) {
        ReminderSetupSheet(onDismiss = { showSetup = false })
    }

    if (showLockSheet) {
        LockSheet(
            onDone = { msg ->
                showLockSheet = false
                lockTick++
                toast = msg
            },
            onDismiss = { showLockSheet = false }
        )
    }

    if (showDisguise) {
        DisguiseSheet(
            initialName = remember { Disguise.name(context) },
            initialHide = remember { Disguise.hideOriginal(context) },
            iconVersion = disguiseVersion,
            onPickIcon = {
                iconLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onOpenPermission = { Disguise.openShortcutPermission(context) },
            onSave = { n, hide ->
                val canPin = Disguise.supported(context)
                // 桌面还没有那条快捷方式时不藏原图标：两个入口都没了就只能去系统设置里找
                val pinned = Disguise.shortcutPinned(context)
                Disguise.save(context, n, hide && canPin && pinned)
                disguiseVersion++
                showDisguise = false
                toast = when {
                    !canPin -> "已保存；这个桌面不支持自定义图标"
                    hide && !pinned -> "已保存；确认桌面上的图标后，再回来打开隐藏"
                    else -> "已保存，桌面上确认「添加」即可"
                }
                // 桌面拒绝时是静默的：过 2.5 秒还是没固定住，就告诉用户差的是哪个权限
                if (canPin && !pinned) {
                    scope.launch {
                        delay(2500)
                        if (!Disguise.shortcutPinned(context)) {
                            toast = "桌面没加上：再打开「桌面外观」可去允许「桌面快捷方式」"
                        }
                    }
                }
            },
            onDismiss = { showDisguise = false }
        )
    }
}

// 方案弹层：替拉依 / 齐拉依 / 自定义。预设绑定次数与成分，时间与每剂片数可改。
// 说明书按成分走，跟「替拉依」这种合并叫法无关。
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RegimenSheet(
    initial: Plan,
    onSave: (presetKey: String, name: String, components: List<String>, pills: List<Int>, times: List<Int>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var presetKey by remember(initial) {
        mutableStateOf(presetFor(initial.presetKey)?.key ?: PRESET_CUSTOM)
    }
    var name by remember(initial) { mutableStateOf(initial.name) }
    var comps by remember(initial) { mutableStateOf(initial.components.toSet()) }
    var times by remember(initial) { mutableStateOf(initial.times.ifEmpty { listOf(22 * 60) }) }
    var pills by remember(initial) {
        mutableStateOf(
            initial.pills.ifEmpty { listOf(3) }.let { p ->
                if (p.size >= times.size) p.take(times.size)
                else p + List(times.size - p.size) { p.last() }
            }
        )
    }
    val preset = presetFor(presetKey)

    fun applyPreset(p: RegimenPreset) {
        presetKey = p.key
        name = p.name
        comps = p.components.toSet()
        times = p.times
        pills = p.pills
    }

    fun setDoses(n: Int) {
        val first = times.firstOrNull() ?: (22 * 60)
        times = if (n <= 1) listOf(first)
        else listOf(first, times.getOrNull(1) ?: ((first + 12 * 60) % 1440))
        pills = List(n) { pills.getOrElse(it) { pills.lastOrNull() ?: 1 } }
    }

    fun orderedComps(): List<String> = MED_COMPONENTS.map { it.key }.filter { it in comps }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 30.dp)
                .imePadding()
        ) {
            Text("我的方案", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text(
                "预设绑定次数和成分。时间、每剂片数可以改；保存后立刻生效。",
                fontSize = 13.sp, color = Mid, lineHeight = 20.sp
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                REGIMEN_PRESETS.forEach { p ->
                    val on = presetKey == p.key
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) Ink else Card)
                            .clickable(enabled = !on) { applyPreset(p) }
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Text(
                            p.name, fontSize = 14.sp, fontWeight = FontWeight.Black,
                            color = if (on) Color(0xFFF4F5F0) else Ink
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            p.note, fontSize = 10.sp, lineHeight = 14.sp,
                            color = if (on) Color(0x99F4F5F0) else Mid
                        )
                    }
                }
                val on = presetKey == PRESET_CUSTOM
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (on) Ink else Card)
                        .clickable(enabled = !on) {
                            presetKey = PRESET_CUSTOM
                            comps = emptySet()
                        }
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Text(
                        "自定义", fontSize = 14.sp, fontWeight = FontWeight.Black,
                        color = if (on) Color(0xFFF4F5F0) else Ink
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "名称、次数、成分自己填", fontSize = 10.sp, lineHeight = 14.sp,
                        color = if (on) Color(0x99F4F5F0) else Mid
                    )
                }
            }

            if (preset == null) {
                Spacer(Modifier.height(14.dp))
                Field(name, "药名 · 可以写简称", { name = it })
                Spacer(Modifier.height(14.dp))
                Text("一天几次", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "一天一次", 2 to "一天两次").forEach { (n, label) ->
                        val on = times.size == n
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (on) Ink else Color(0x0F1D1D1A))
                                .clickable { setDoses(n) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                color = if (on) Color(0xFFF2F3EC) else Ink
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "每剂的安排", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                color = Mid, letterSpacing = 1.2.sp
            )
            Spacer(Modifier.height(8.dp))
            for (i in times.indices) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Card)
                        .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                TimePickerDialog(
                                    context,
                                    { _, h, m ->
                                        times = times.toMutableList().also { it[i] = h * 60 + m }
                                    },
                                    times[i] / 60, times[i] % 60, true
                                ).show()
                            }
                            .padding(vertical = 2.dp)
                    ) {
                        Text(
                            if (times.size == 1) "每天的提醒时间" else "第 ${i + 1} 剂 · ${slotPart(times[i])}",
                            fontSize = 13.sp, color = Ink
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            "${slotTimeText(times[i])} · 点时间可改",
                            fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = SugarDeep
                        )
                    }
                    StepButton("−", enabled = (pills.getOrNull(i) ?: 1) > 1) {
                        pills = pills.toMutableList().also { it[i] = (it.getOrNull(i) ?: 1) - 1 }
                    }
                    Text(
                        "${pills.getOrElse(i) { 1 }} 片",
                        modifier = Modifier.width(40.dp),
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink,
                        textAlign = TextAlign.Center
                    )
                    StepButton("+", enabled = (pills.getOrNull(i) ?: 1) < 10) {
                        pills = pills.toMutableList().also { it[i] = (it.getOrNull(i) ?: 1) + 1 }
                    }
                }
                if (i != times.size - 1) Spacer(Modifier.height(8.dp))
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "成分 · 决定说明书", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                color = Mid, letterSpacing = 1.2.sp
            )
            Spacer(Modifier.height(8.dp))
            if (preset != null) {
                Text(componentsText(preset.components), fontSize = 13.sp, color = Ink)
                Spacer(Modifier.height(2.dp))
                Text("由预设决定，不能单独改。", fontSize = 11.sp, color = Mid)
            } else {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MED_COMPONENTS.forEach { c ->
                        val on = c.key in comps
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (on) SugarDeep else Color(0x0F1D1D1A))
                                .clickable {
                                    comps = if (on) comps - c.key else comps + c.key
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                c.label, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = if (on) Color(0xFFF7F1E6) else Ink
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("可以跳过；不选成分就没有说明书。", fontSize = 11.sp, color = Mid)
            }

            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Card).padding(14.dp)) {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("说明书", modifier = Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink)
                        Text(
                            if (comps.isEmpty()) "未选成分" else "未下载",
                            fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = if (comps.isEmpty()) Mid else SugarDeep
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (comps.isEmpty()) "选了成分后，这里会列出对应的官方说明书。"
                        else componentsText(if (preset != null) preset.components else orderedComps()) + " · 各 1 份",
                        fontSize = 12.sp, color = Mid, lineHeight = 18.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text("下载在下一版提供，下载后可离线看。", fontSize = 11.sp, color = Color(0x991D1D1A))
                }
            }

            Spacer(Modifier.height(20.dp))
            InkButton("保存方案") {
                val pairs = times.zip(pills).sortedBy { it.first }
                val finalComps = if (preset != null) preset.components else orderedComps()
                val finalName = if (preset != null) preset.name else name
                onSave(presetKey, finalName, finalComps, pairs.map { it.second }, pairs.map { it.first })
            }
        }
    }
}

@Composable
private fun StepButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(9.dp))
            .border(1.dp, Color(0x331D1D1A), RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (enabled) Ink else Color(0x331D1D1A))
    }
}

// 通知开了之后，这三项系统设置的常驻入口（门槛页只出现一次）
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderSetupSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 30.dp)) {
            Text("准点与后台", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text(
                "这三项是系统设置，不开也能用；开了，深夜的提醒才更稳。",
                fontSize = 13.sp, color = Mid, lineHeight = 20.sp
            )
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(horizontal = 16.dp, vertical = 4.dp)) {
                Column { SystemGateRows() }
            }
            Spacer(Modifier.height(18.dp))
            InkButton("知道了") { onDismiss() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportSheet(
    onDismiss: () -> Unit,
    onGenerate: (password: String, hint: String) -> Unit,
) {
    var pw1 by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 30.dp)
                .imePadding()
        ) {
            Text("导出备份", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text("密码丢了，这份备份就解不开。", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.height(16.dp))
            Field(pw1, "密码 · 至少 6 位，中文也行", { pw1 = it }, password = true)
            Spacer(Modifier.height(10.dp))
            Field(pw2, "再输一次", { pw2 = it }, password = true)
            Spacer(Modifier.height(10.dp))
            Field(hint, "提示 · 换机时会显示这句", { hint = it })
            Spacer(Modifier.height(6.dp))
            Text(
                "提示明文写在文件里，帮你回忆密码；别写药名或真名。",
                fontSize = 11.sp, color = Mid
            )
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error!!, fontSize = 12.5.sp, color = Miss)
            }
            Spacer(Modifier.height(18.dp))
            InkButton("生成备份") {
                error = when {
                    pw1.length < 6 -> "密码至少 6 位。"
                    pw1 != pw2 -> "两次密码不一样。"
                    hint.isBlank() -> "留一句提示，半年后的你会用得上。"
                    else -> null
                }
                if (error == null) onGenerate(pw1, hint.trim())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportSheet(
    raw: String,
    hint: String,
    onDismiss: () -> Unit,
    onImport: (Backup.Payload) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Backup.Payload?>(null) }
    val payload = confirm

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 30.dp)
                .imePadding()
        ) {
            if (payload == null) {
                Text("从备份恢复", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (hint.isBlank()) "这份备份没有写提示。" else "提示：$hint",
                    fontSize = 13.sp, color = Mid
                )
                Spacer(Modifier.height(16.dp))
                Field(pw, "备份密码", { pw = it }, password = true)
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error!!, fontSize = 12.5.sp, color = Miss)
                }
                Spacer(Modifier.height(18.dp))
                InkButton(if (busy) "解密中…" else "解密并查看", enabled = pw.isNotEmpty() && !busy) {
                    busy = true
                    error = null
                    scope.launch {
                        val p = withContext(Dispatchers.IO) { Backup.decrypt(raw, pw.toCharArray()) }
                        busy = false
                        if (p == null) error = "密码不对，或者文件损坏了。" else confirm = p
                    }
                }
            } else {
                val from = payload.records.minOfOrNull { it.date }
                val to = payload.records.maxOfOrNull { it.date }
                Text("确认导入", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    "这份备份有 ${payload.records.size} 条记录" +
                        (if (from != null && to != null) "（$from 至 $to）" else "") +
                        if (payload.checkups.isNotEmpty())
                            "，${payload.checkups.size} 次体检。导入会覆盖本机现在的记录和体检。" +
                                "备份不含照片，导入后的体检记录没有照片。"
                        else
                            "。导入会覆盖本机现在的记录。备份里没有体检数据，本机体检保持不动。",
                    fontSize = 13.sp, color = Mid, lineHeight = 20.sp
                )
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color(0x331D1D1A), RoundedCornerShape(10.dp))
                            .clickable { onDismiss() }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("取消", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Mid)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Ink)
                            .clickable { onImport(payload) }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("覆盖导入", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderSheet(
    initialTitle: String,
    initialContent: String,
    soundLabel: String,
    onPickSound: () -> Unit,
    onSave: (String, String) -> Unit,
    onTest: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var t by remember { mutableStateOf(initialTitle) }
    var c by remember { mutableStateOf(initialContent) }
    var error by remember { mutableStateOf<String?>(null) }
    var needNotif by remember { mutableStateOf(false) }
    fun check(): String? = when {
        t.isBlank() -> "标题不能空着。"
        c.isBlank() -> "内容不能空着。"
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 30.dp)
                .imePadding()
        ) {
            Text("提醒文字", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text("通知里只出现这两行。", fontSize = 13.sp, color = Mid)
            Spacer(Modifier.height(16.dp))
            Field(t, "标题", { t = it })
            Spacer(Modifier.height(10.dp))
            Field(c, "内容", { c = it })
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error!!, fontSize = 12.5.sp, color = Miss)
            }
            Spacer(Modifier.height(12.dp))
            // 铃声：点开系统铃声列表挑一个，选完当场生效（重建渠道）
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .clickable { onPickSound() }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("铃声", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Ink)
                Spacer(Modifier.weight(1f))
                Text("「$soundLabel」", fontSize = 11.sp, color = Mid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(6.dp))
                Text("›", fontSize = 13.sp, color = Mid)
            }
            Spacer(Modifier.height(4.dp))
            // 试发用弹层里当前的文字，不要求先保存。
            // 通知没开就别假装发出去——当场说清楚并引导去开，否则退到后台静默失败，用户一头雾水
            Box(
                Modifier.fillMaxWidth().clickable {
                    error = check()
                    if (error != null) return@clickable
                    if (!Reminder.notificationsGranted(context)) {
                        needNotif = true
                    } else {
                        needNotif = false
                        onTest(t.trim(), c.trim())
                    }
                }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("先发一条测试", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Sugar)
            }
            if (needNotif) {
                Text(
                    "通知现在是关着的，测试发不出去。去系统里打开「允许通知」再试。",
                    modifier = Modifier.fillMaxWidth(), fontSize = 11.5.sp, color = Miss,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.fillMaxWidth().clickable {
                        startGate(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }.padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("去开通知", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Sugar)
                }
            } else {
                Text(
                    "点完会回到桌面，5 秒后响一条。",
                    modifier = Modifier.fillMaxWidth(), fontSize = 11.5.sp, color = Mid,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(4.dp))
            Spacer(Modifier.height(10.dp))
            InkButton("保存") {
                error = check()
                if (error == null) onSave(t.trim(), c.trim())
            }
        }
    }
}

// 铃声选择：MIUI 上没有系统铃声选择器可用，自己列系统里的通知音，点一行试听并选中
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SoundPickerSheet(
    options: List<Reminder.SoundOption>,
    current: Uri,
    onPick: (Reminder.SoundOption) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
        ) {
            Text("铃声", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text("点一下试听，选好就是它。", fontSize = 13.sp, color = Mid)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().height(420.dp).verticalScroll(rememberScrollState())) {
                options.forEach { opt ->
                    val selected = opt.uri == current
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(opt) }
                            .padding(horizontal = 4.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            opt.label,
                            modifier = Modifier.weight(1f),
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Black else FontWeight.Normal,
                            color = if (selected) Green else Ink,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (selected) Text("✓", fontSize = 14.sp, fontWeight = FontWeight.Black, color = Green)
                    }
                    if (opt != options.last()) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1F1D1D1A)))
                }
            }
        }
    }
}

// 桌面外观：系统不允许运行时改应用名和图标，只能给桌面放一条自定义快捷方式；
// 原图标默认保留，藏起来前必须已经有一条放到桌面的，否则就进不去了
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DisguiseSheet(
    initialName: String,
    initialHide: Boolean,
    iconVersion: Int,
    onPickIcon: () -> Unit,
    onOpenPermission: () -> Unit,
    onSave: (name: String, hideOriginal: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initialName) }
    var hide by remember { mutableStateOf(initialHide) }
    var error by remember { mutableStateOf<String?>(null) }
    val canPin = remember { Disguise.supported(context) }
    val pinned = remember { Disguise.shortcutPinned(context) }
    val preview = remember(iconVersion) {
        BitmapFactory.decodeFile(Disguise.iconFile(context).absolutePath)?.asImageBitmap()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 30.dp)
                .imePadding()
        ) {
            Text("桌面外观", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text(
                "换一张图、改一个名字，桌面上看不出它是什么。\n设置和通知里仍是「糖来了」。",
                fontSize = 13.sp, color = Mid, lineHeight = 20.sp
            )
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(58.dp).clip(CircleShape).background(Card),
                    contentAlignment = Alignment.Center
                ) {
                    if (preview != null) {
                        Image(
                            preview, contentDescription = null,
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Text("没图", fontSize = 11.sp, color = Mid)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Card)
                            .clickable(onClick = onPickIcon)
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            if (preview == null) "选一张图" else "换一张图",
                            fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Ink
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("会自动裁成圆图；不选就用现在这张。", fontSize = 10.5.sp, color = Mid, lineHeight = 15.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Field(name, "桌面名字", { name = it.take(Disguise.MAX_NAME) })
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error!!, fontSize = 12.5.sp, color = Miss)
            }
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Card)
                    .clickable(enabled = canPin) { hide = !hide }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "隐藏原来的图标",
                            fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            color = if (canPin) Ink else Mid
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            when {
                                !canPin -> "这个桌面不支持添加自定义图标，不能隐藏原图标。"
                                hide && !pinned -> "保存后先确认桌面上的图标，再回来打开这项。"
                                hide -> "桌面只剩自定义的那条；设置里仍叫「糖来了」。"
                                else -> "原来的「糖来了」继续留在桌面。"
                            },
                            fontSize = 10.5.sp, color = Mid, lineHeight = 15.sp
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(
                        Modifier.width(42.dp).height(24.dp).clip(CircleShape)
                            .background(if (hide && canPin) Green else Color(0x331D1D1A))
                    ) {
                        val shift by animateDpAsState(if (hide && canPin) 20.dp else 2.dp, label = "knob")
                        Box(
                            Modifier.size(20.dp).offset(x = shift, y = 2.dp).clip(CircleShape)
                                .background(Color(0xFFFBFAF6))
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (canPin) "点完会弹「添加到主屏幕」，确认后才出现；改名字或换图再保存一次，桌面过一会儿会跟上。"
                else "名字与图标会存在这台手机里，等换了支持的桌面再用。",
                fontSize = 10.5.sp, color = Mid, lineHeight = 15.sp
            )
            Spacer(Modifier.height(14.dp))
            InkButton(if (canPin) "保存并放到桌面" else "保存") {
                error = if (name.trim().isEmpty()) "名字不能留空。" else null
                if (error == null) onSave(name.trim(), hide)
            }
            // MIUI 默认关着「桌面快捷方式」这个权限，不打开的话桌面会静默失败
            if (!pinned && canPin) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "桌面没加上？点这里去允许「桌面快捷方式」",
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenPermission)
                        .padding(vertical = 6.dp),
                    fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = SugarDeep,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
internal fun Field(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 13.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (password) {
            {
                Text(
                    if (visible) "隐藏" else "显示",
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { visible = !visible }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Mid
                )
            }
        } else null,
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Ink,
            unfocusedBorderColor = Color(0x331D1D1A),
            focusedLabelColor = Mid,
            unfocusedLabelColor = Mid,
            cursorColor = Ink,
            focusedTextColor = Ink,
            unfocusedTextColor = Ink,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent
        )
    )
}

@Composable
internal fun InkButton(
    text: String,
    enabled: Boolean = true,
    container: Color = Ink,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (enabled) container else container.copy(alpha = 0.35f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0))
    }
}

// 轻提示：淡入并从下往上抬一点；消失时反向。体检页与我的页共用同一个样式
@Composable
internal fun BoxScope.ToastBar(text: String?) {
    var last by remember { mutableStateOf("") }
    LaunchedEffect(text) { if (text != null) last = text }
    AnimatedVisibility(
        visible = text != null,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
        enter = fadeIn(tween(180)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 3 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 3 }
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Ink)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(last, fontSize = 11.5.sp, color = Color(0xFFF2F3EC))
        }
    }
}

@Composable
private fun TabBar(selected: Int, onSelect: (Int) -> Unit) {
    val tabs = listOf("今天", "记录", "体检", "分析", "我的")
    Column(Modifier.fillMaxWidth().background(Bg).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp)) {
            tabs.forEachIndexed { i, label ->
                val active = i == selected
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable { onSelect(i) },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        label,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) Ink else Color(0xAD1D1D1A)
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.width(16.dp).height(2.dp).background(if (active) Sugar else Color.Transparent))
                }
            }
        }
    }
}
