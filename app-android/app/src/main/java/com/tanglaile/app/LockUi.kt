package com.tanglaile.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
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
import com.tanglaile.app.data.AppLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 锁屏：冷启动与离开超 1 分钟回来时整屏挡在最前面，只认 4 位密码。
// 不弹系统指纹层：它背后就是这块密码页，多一层只会挡住自己的键盘。
@Composable
internal fun LockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var waitLeft by remember { mutableStateOf(AppLock.waitLeftMillis(context)) }
    var showForgot by remember { mutableStateOf(false) }
    var success by remember { mutableStateOf(false) }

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

    fun submit() {
        if (success) return
        if (AppLock.verify(context, pin)) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            // 章落下来的时候，上一轮的「不对」必须退场，否则自相矛盾
            error = null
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
        Text("输入 4 位数字密码", fontSize = 13.sp, color = Mid)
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
            else -> error ?: " "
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
                if (!success && pin.length < 4) {
                    pin += d
                    if (pin.length == 4) submit()
                }
            },
            onBack = { if (!success && pin.isNotEmpty()) pin = pin.dropLast(1) },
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
            Spacer(Modifier.size(keySize))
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

// 应用锁设置弹层：开 / 改 / 关。所有「关」动作都要先输现在的密码。
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LockSheet(onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val wasOn = remember { AppLock.enabled(context) }
    var stage by remember { mutableStateOf(if (wasOn) "menu" else "new1") }
    var pin by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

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
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                    Spacer(Modifier.height(2.dp))
                    if (stage != "new2") {
                        Text(
                            if (stage == "new1" && !wasOn) "取消" else "返回",
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    pin = ""; error = null
                                    stage = if (wasOn) "menu" else "new1"
                                    if (!wasOn) onDismiss()
                                }
                                .padding(10.dp),
                            fontSize = 12.sp, color = Mid
                        )
                    }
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
