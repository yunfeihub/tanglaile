package com.tanglaile.app

import android.util.Log
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.tanglaile.app.data.AppLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun biometricAvailable(context: android.content.Context): Boolean =
    BiometricManager.from(context)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
        BiometricManager.BIOMETRIC_SUCCESS

// 指纹弹层：成功回调 onOk；失败要说人话，不能黑了屏一样什么都不显示
private fun promptBiometric(
    activity: FragmentActivity,
    onOk: () -> Unit,
    onError: (String) -> Unit,
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity, executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                Log.w("TangLaileLock", "biometric error $errorCode: $errString")
                // 用户自己按了「用密码」或划掉弹层：静悄悄退回数字键盘
                if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                ) return
                onError(
                    when (errorCode) {
                        BiometricPrompt.ERROR_LOCKOUT,
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> "指纹试错太多次，先输密码。"
                        BiometricPrompt.ERROR_HW_UNAVAILABLE,
                        BiometricPrompt.ERROR_HW_NOT_PRESENT -> "指纹暂时用不了，用密码吧。"
                        BiometricPrompt.ERROR_NO_BIOMETRICS -> "这台手机还没录指纹。"
                        else -> "指纹没响应，用密码吧。"
                    }
                )
            }
        }
    )
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            // 弹层只留指纹图形与「取消」：标题用空格隐去、不要副标题；
            // 取消 = 关掉弹层回到背后的密码页（系统卡片加不了右上角的关闭键）
            .setTitle(" ")
            .setNegativeButtonText("取消")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build()
    )
}

// 锁屏：冷启动与离开超 1 分钟回来时整屏挡在最前面。指纹只在开来的时候自动弹一次，失败回退到密码。
@Composable
internal fun LockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var waitLeft by remember { mutableStateOf(AppLock.waitLeftMillis(context)) }
    var showForgot by remember { mutableStateOf(false) }
    var bioMsg by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf(false) }
    val bioOn = remember { AppLock.biometric(context) }

    // 输错的阻尼抖动：幅度逐次收小
    val shake = remember { Animatable(0f) }
    // 解开的盖章：进度驱动缩放、旋转与透明
    val stamp = remember { Animatable(0f) }

    // 输错次数带来的等待：每半秒刷新一次倒计时（进入等待时重新起一个循环）
    LaunchedEffect(waitLeft > 0) {
        while (waitLeft > 0) {
            delay(500)
            waitLeft = AppLock.waitLeftMillis(context)
        }
    }

    // 章落定、停一拍再进今天页，别让解锁像瞬移
    LaunchedEffect(success) {
        if (success) {
            stamp.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
            delay(320)
            onUnlocked()
        }
    }

    fun tryBio() {
        if (success) return
        if (waitLeft > 0L) return
        val act = activity ?: return
        if (!biometricAvailable(context)) {
            bioMsg = "这台手机现在用不了指纹，用密码吧。"
            return
        }
        bioMsg = null
        promptBiometric(
            act,
            onOk = {
                error = null
                bioMsg = null
                success = true
            },
            onError = { bioMsg = it }
        )
    }

    // 进来自动弹一次；刚从系统锁屏放出来时传感器可能还忙，稍等一下再弹，失败也只用密码兜底
    LaunchedEffect(Unit) {
        if (bioOn) {
            delay(500)
            tryBio()
        }
    }

    fun submit() {
        if (success) return
        if (AppLock.verify(context, pin)) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            // 章落下来的时候，上一轮的「不对」必须退场，否则自相矛盾
            error = null
            bioMsg = null
            success = true
        } else {
            AppLock.noteFail(context)
            waitLeft = AppLock.waitLeftMillis(context)
            error = if (waitLeft > 0) "试错太多次，等一会儿再试。" else "不对，再想一下。"
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                // 先带着满格的圆点抖完，再清空——别对着空点抖
                shake.animateTo(
                    0f,
                    keyframes {
                        durationMillis = 420
                        -10f at 60
                        8f at 130
                        -5f at 200
                        3f at 270
                        -1f at 340
                    }
                )
                pin = ""
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(1f))
        Text("锁着你的记录", fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink)
        Spacer(Modifier.height(6.dp))
        Text(
            if (bioOn) "按指纹，或输 4 位密码" else "输入 4 位数字密码",
            fontSize = 13.sp, color = Mid
        )
        Spacer(Modifier.height(28.dp))
        // 圆点和章占同一格：解开时点隐、章落下，版面不跳
        Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
            PinDots(
                filled = pin.length,
                modifier = Modifier.graphicsLayer {
                    translationX = shake.value
                    // 盖章时点退得比章快，不在章里留一排灰点
                    alpha = if (success) (1f - stamp.value * 1.6f).coerceAtLeast(0f) else 1f
                }
            )
            if (success) StampMark(stamp.value, Modifier.size(56.dp))
        }
        Spacer(Modifier.height(18.dp))
        val message = when {
            waitLeft > 0 -> "再过 ${(waitLeft + 999) / 1000} 秒可以再试"
            else -> error ?: bioMsg ?: " "
        }
        val msgIn by animateFloatAsState(
            if (message == " ") 0f else 1f, tween(160), label = "message"
        )
        Text(
            message,
            modifier = Modifier.graphicsLayer {
                alpha = msgIn
                translationY = (1f - msgIn) * 4f
            },
            fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
            color = if (waitLeft > 0 || error != null) Miss else Mid
        )
        Spacer(Modifier.height(24.dp))
        val keyAlpha by animateFloatAsState(
            when {
                success -> 0.35f
                waitLeft > 0L -> 0.45f
                else -> 1f
            },
            tween(200), label = "keys"
        )
        PinPad(
            enabled = waitLeft == 0L,
            onDigit = { d ->
                bioMsg = null
                if (!success && pin.length < 4) {
                    pin += d
                    if (pin.length == 4) submit()
                }
            },
            onBack = { if (!success && pin.isNotEmpty()) pin = pin.dropLast(1) },
            // 开关开着就一直给指纹键：能不能用交给弹层的错误提示去说
            center = if (bioOn) ({
                FingerprintGlyph(
                    enabled = waitLeft == 0L,
                    breathing = !success && waitLeft == 0L
                )
            }) else null,
            onCenter = if (bioOn) ({ tryBio() }) else null,
            modifier = Modifier.graphicsLayer { alpha = keyAlpha }
        )
        Spacer(Modifier.weight(1f))
        Text(
            "忘了密码？",
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { showForgot = true }
                .padding(12.dp),
            fontSize = 12.sp, color = Mid
        )
        Spacer(Modifier.height(12.dp))
    }

    if (showForgot) {
        AlertDialog(
            onDismissRequest = { showForgot = false },
            containerColor = Paper,
            title = { Text("忘了密码", fontSize = 17.sp, fontWeight = FontWeight.Black, color = Ink) },
            text = {
                Text(
                    "没有找回入口，这是故意的。数据只在这台手机里，忘了密码只能卸载重装，记录会一起没。\n\n" +
                        "别急着重装：先想想是不是记在本子或备忘录里。",
                    fontSize = 13.sp, color = Mid, lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showForgot = false }) {
                    Text("再试试", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                }
            }
        )
    }
}

@Composable
private fun PinDots(filled: Int, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(4) { i -> PinDot(on = i < filled) }
    }
}

// 圆点：填色淡入，尺寸先缩再弹回——按下去的那下要有手感
@Composable
private fun PinDot(on: Boolean) {
    val fill by animateFloatAsState(if (on) 1f else 0f, tween(110), label = "dotFill")
    val pop = remember { Animatable(1f) }
    LaunchedEffect(on) {
        if (on) {
            pop.snapTo(0.5f)
            pop.animateTo(1f, spring(dampingRatio = 0.38f, stiffness = 950f))
        } else {
            pop.animateTo(1f, tween(120))
        }
    }
    Box(
        Modifier
            .size(14.dp)
            .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .clip(CircleShape)
            .background(lerp(Color(0x1F1D1D1A), Ink, fill))
    )
}

// 解开的章：先放大盖下来、带一点旋转落定，和图标、日历里的 ✓ 是同一枚
@Composable
private fun StampMark(progress: Float, modifier: Modifier = Modifier) {
    Canvas(
        modifier.graphicsLayer {
            alpha = progress
            // 只收不放：起手 1.45 倍刚好不压到上下两行字
            val s = 1.45f - 0.45f * progress
            scaleX = s
            scaleY = s
            rotationZ = -22f + 14f * progress
        }
    ) {
        val stroke = 2.4.dp.toPx()
        val r = size.minDimension / 2f - stroke
        drawArc(
            color = Green,
            startAngle = 225f, sweepAngle = 335f, useCenter = false,
            topLeft = Offset(center.x - r, center.y - r), size = Size(r * 2, r * 2),
            style = Stroke(stroke, cap = StrokeCap.Round)
        )
        val check = Path().apply {
            moveTo(size.width * 0.32f, size.height * 0.54f)
            lineTo(size.width * 0.45f, size.height * 0.68f)
            lineTo(size.width * 0.70f, size.height * 0.36f)
        }
        drawPath(check, Green, style = Stroke(2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun PinPad(
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onBack: () -> Unit,
    center: (@Composable () -> Unit)? = null,
    onCenter: (() -> Unit)? = null,
    keySize: Dp = 70.dp,
    modifier: Modifier = Modifier,
) {
    val gap = if (keySize < 64.dp) 8.dp else 10.dp
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
        listOf("123", "456", "789").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { c -> DigitKey(c, enabled, keySize) { onDigit(c) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            if (center != null && onCenter != null) {
                KeyBox(enabled, keySize, onCenter) { center() }
            } else {
                Spacer(Modifier.size(keySize))
            }
            DigitKey('0', enabled, keySize) { onDigit('0') }
            KeyBox(enabled, keySize, onBack) {
                Text("⌫", fontSize = if (keySize < 64.dp) 17.sp else 20.sp, color = if (enabled) Ink else Faint)
            }
        }
    }
}

@Composable
private fun DigitKey(c: Char, enabled: Boolean, keySize: Dp, onClick: () -> Unit) {
    KeyBox(enabled, keySize, onClick) {
        Text(
            "$c",
            fontSize = if (keySize < 64.dp) 20.sp else 24.sp,
            fontWeight = FontWeight.Bold, color = if (enabled) Ink else Faint
        )
    }
}

@Composable
private fun KeyBox(
    enabled: Boolean, keySize: Dp, onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    // 按下微微压扁、松手弹回：挤压与伸展，比波纹更像「按到了」
    val scale by animateFloatAsState(
        if (pressed && enabled) 0.88f else 1f,
        spring(dampingRatio = 0.42f, stiffness = 900f),
        label = "keyPress"
    )
    Box(
        Modifier
            .size(keySize)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(Card)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun FingerprintGlyph(enabled: Boolean, breathing: Boolean = false) {
    // 指纹键用豆绿：和图标的章、日历里的 ✓ 是同一件事——按下去等于盖个章
    val color = if (enabled) Green else Faint
    // 等指纹时轻轻呼吸：告诉人「可以按了」，也给自动弹层一个前奏
    val breathe = rememberInfiniteTransition(label = "fingerprint")
    val breathAlpha by breathe.animateFloat(
        initialValue = 0.72f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse
        ),
        label = "glyphAlpha"
    )
    val breathScale by breathe.animateFloat(
        initialValue = 1f, targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse
        ),
        label = "glyphScale"
    )
    Canvas(
        Modifier
            .size(27.dp)
            .graphicsLayer {
                if (breathing) {
                    alpha = breathAlpha
                    scaleX = breathScale
                    scaleY = breathScale
                }
            }
    ) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val stroke = 2.0.dp.toPx()
        for (i in 0..2) {
            val r = size.minDimension * (0.22f + i * 0.16f)
            drawArc(
                color = color,
                startAngle = -140f, sweepAngle = 280f, useCenter = false,
                topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2, r * 2),
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
    }
}

// 应用锁设置弹层：开 / 改 / 关 / 指纹。所有「关」与「指纹」动作都要先输现在的密码。
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LockSheet(onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val wasOn = remember { AppLock.enabled(context) }
    var stage by remember { mutableStateOf(if (wasOn) "menu" else "new1") }
    var pin by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var bio by remember { mutableStateOf(AppLock.biometric(context)) }
    val bioOk = remember { biometricAvailable(context) }

    fun deliver(p: String) {
        when (stage) {
            "new1" -> {
                first = p
                pin = ""
                error = null
                stage = "new2"
            }
            "new2" -> {
                if (p == first) {
                    AppLock.setPin(context, p)
                    onDone(if (wasOn) "密码已改" else "应用锁已开启")
                } else {
                    pin = ""
                    error = "两次不一样，重来"
                    stage = "new1"
                }
            }
            "off" -> {
                if (AppLock.verify(context, p)) {
                    AppLock.disable(context)
                    onDone("应用锁已关闭")
                } else {
                    pin = ""
                    error = "不对，再试一次。"
                }
            }
            "bio" -> {
                if (AppLock.verify(context, p)) {
                    AppLock.setBiometric(context, !bio)
                    bio = !bio
                    pin = ""
                    error = null
                    stage = "menu"
                } else {
                    pin = ""
                    error = "不对，再试一次。"
                }
            }
        }
    }

    // 直接整层打开：输入密码的键盘与返回都要一进来就看得到
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (stage) {
                "menu" -> {
                    Text(
                        "应用锁 · 已开启",
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "冷启动和离开 1 分钟后要解锁。",
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 13.sp, color = Mid, lineHeight = 20.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    MenuRow("修改密码", "4 位数字") { pin = ""; error = null; stage = "new1" }
                    if (bioOk) {
                        MenuRow("指纹解锁", if (bio) "开" else "关") {
                            pin = ""; error = null; stage = "bio"
                        }
                    }
                    if (error != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(error!!, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Miss)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "关闭应用锁",
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { pin = ""; error = null; stage = "off" }
                            .padding(vertical = 10.dp),
                        fontSize = 13.sp, color = Miss, textAlign = TextAlign.Center
                    )
                }
                else -> {
                    val title = when (stage) {
                        "new1" -> "设置 4 位密码"
                        "new2" -> "再输一遍"
                        else -> "输入现在的密码"
                    }
                    val note = when (stage) {
                        "new1" -> "忘了只能卸载重装，记录会一起没。建议先在「我的」里导出备份。"
                        "new2" -> "和刚才一样才生效。"
                        else -> "确认是你本人在改。"
                    }
                    // 返回放在标题上方：不再贴着屏幕最底部，手指够得到
                    if (stage != "new2") {
                        Text(
                            if (stage == "new1" && !wasOn) "取消" else "‹ 返回",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    pin = ""; error = null
                                    stage = if (wasOn) "menu" else "new1"
                                    if (!wasOn) onDismiss()
                                }
                                .padding(vertical = 8.dp),
                            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        if (wasOn) "应用锁 · 已开启" else "应用锁 · 关",
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        title, modifier = Modifier.fillMaxWidth(),
                        fontSize = 20.sp, fontWeight = FontWeight.Black, color = Ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        note, modifier = Modifier.fillMaxWidth(),
                        fontSize = 12.5.sp, color = Mid, lineHeight = 19.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    PinDots(pin.length)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        error ?: " ",
                        fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        color = if (error != null) Miss else Mid
                    )
                    Spacer(Modifier.height(12.dp))
                    PinPad(
                        enabled = true,
                        onDigit = { d ->
                            if (pin.length < 4) {
                                pin += d
                                if (pin.length == 4) deliver(pin)
                            }
                        },
                        onBack = { if (pin.isNotEmpty()) pin = pin.dropLast(1) },
                        keySize = 52.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(value, fontSize = 12.5.sp, color = Mid)
        Spacer(Modifier.width(6.dp))
        Text("›", fontSize = 16.sp, color = Faint)
    }
}
