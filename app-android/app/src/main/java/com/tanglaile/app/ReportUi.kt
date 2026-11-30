package com.tanglaile.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tanglaile.app.data.DayState
import com.tanglaile.app.data.Regimen
import com.tanglaile.app.data.dueCounter
import com.tanglaile.app.data.planAt
import com.tanglaile.app.data.DoseDao
import com.tanglaile.app.data.ReportData
import com.tanglaile.app.data.buildReport
import com.tanglaile.app.data.formatRate
import com.tanglaile.app.data.spanLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val R_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val R_SHORT_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

// 正式报告页：数字与导出文书来自同一份 ReportData，避免两处各算一套
@Composable
internal fun ReportPage(
    today: LocalDate,
    startDate: LocalDate,
    dao: DoseDao,
    regimens: List<Regimen>,
    fallbackMinute: Int,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var span by remember { mutableStateOf(90) }
    var toast by remember { mutableStateOf<String?>(null) }
    // 365 天一次读够，切 30 / 90 / 365 天不重新查库
    val records by remember(today) {
        dao.observeRange(today.minusDays(364).toString(), today.toString())
    }.collectAsState(initial = emptyList())
    val recMap = remember(records) { records.groupBy { LocalDate.parse(it.date) } }
    val due = remember(regimens, fallbackMinute) { dueCounter(regimens, fallbackMinute) }
    val planText = remember(regimens, fallbackMinute) {
        planAt(regimens, today, fallbackMinute).times.joinToString(" / ") { "%02d:%02d".format(it / 60, it % 60) }
    }
    val data = remember(recMap, span, startDate, planText, due) {
        buildReport(recMap, today, startDate, span, planText, due)
    }
    val doc = remember(data) { ReportDoc.draw(data) }
    val docName = "服药记录-$today"

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(3500)
            toast = null
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { ReportDoc.writePdf(it, doc) } ?: false
                }.getOrDefault(false)
            }
            toast = if (ok) "PDF 已导出" else "没写成功，换个位置再试一次。"
        }
    }
    val pngLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { ReportDoc.writePng(it, doc) } ?: false
                }.getOrDefault(false)
            }
            toast = if (ok) "图片已导出" else "没写成功，换个位置再试一次。"
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "‹ 返回",
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClose)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid
                )
                Text(
                    "正式报告",
                    modifier = Modifier.weight(1f),
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Mid,
                    letterSpacing = 2.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.width(52.dp))
            }

            Row(Modifier.padding(horizontal = 22.dp).padding(top = 8.dp)) {
                listOf(30 to "近 30 天", 90 to "近 90 天", 365 to "近 1 年").forEach { (v, label) ->
                    val on = span == v
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (on) Ink else Color(0x0F1D1D1A))
                            .clickable { span = v }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                            color = if (on) Color(0xFFF4F5F0) else Mid
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
            }

            val rate = data.rate
            Column(Modifier.padding(horizontal = 22.dp).padding(top = 16.dp)) {
                Text(
                    "${spanLabel(data.spanDays)}服药记录",
                    fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (data.stats.due == 0) "${data.from.format(R_DATE_FMT)} 起 · 还没有可算的剂次"
                    else "${data.from.format(R_DATE_FMT)} — ${data.to.format(R_DATE_FMT)} · ${data.stats.due} 剂可算",
                    fontSize = 12.sp, color = Mid
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(formatRate(rate), fontSize = 56.sp, fontWeight = FontWeight.Black, color = Ink)
                    Text(
                        "%", modifier = Modifier.padding(bottom = 10.dp),
                        fontSize = 22.sp, fontWeight = FontWeight.Black, color = Ink
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.padding(bottom = 6.dp)) {
                        Text("按时服药 · 占可算剂次", fontSize = 12.sp, color = Mid)
                        Text(
                            when {
                                rate == null -> "还没有可算的日子"
                                rate >= 95 -> "在 95% 红线之上"
                                else -> "低于 95% 红线"
                            },
                            fontSize = 12.sp, fontWeight = FontWeight.Bold,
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
            Row(
                Modifier.padding(horizontal = 18.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatCell("按时", data.stats.onTime, Green, Modifier.weight(1f))
                StatCell("延迟", data.stats.late, SugarDeep, Modifier.weight(1f))
                StatCell("漏服", data.stats.missed, Miss, Modifier.weight(1f))
                StatCell("应服", data.stats.due, Ink, Modifier.weight(1f))
            }

            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .padding(horizontal = 18.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Card)
                    .padding(16.dp)
            ) {
                Column {
                    Text("最长连续", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            "${data.streak.days}",
                            fontSize = 26.sp, fontWeight = FontWeight.Black, color = Ink
                        )
                        Text(
                            " 天", modifier = Modifier.padding(bottom = 4.dp),
                            fontSize = 12.sp, color = Mid
                        )
                        Spacer(Modifier.width(10.dp))
                        val stStart = data.streak.start
                        val stEnd = data.streak.end
                        Text(
                            if (stStart != null && stEnd != null)
                                "${stStart.format(R_SHORT_FMT)} → ${stEnd.format(R_SHORT_FMT)}"
                            else "还没有连续记录",
                            modifier = Modifier.padding(bottom = 5.dp),
                            fontSize = 11.sp, color = Mid
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("有漏的 ${data.missedDates.size} 天", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        if (data.missedDates.isEmpty()) "这段时间没有漏服记录。"
                        else data.missedDates.joinToString(" · ") { it.format(R_SHORT_FMT) },
                        fontSize = 12.sp,
                        color = if (data.missedDates.isEmpty()) Mid else Ink,
                        lineHeight = 19.sp
                    )
                }
            }

            if (data.days.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .padding(horizontal = 18.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Card)
                        .padding(16.dp)
                ) {
                    Column {
                        Text(
                            "每天一格 · 从 ${data.from.format(R_SHORT_FMT)} 起",
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid
                        )
                        Spacer(Modifier.height(10.dp))
                        val cols = 15
                        val rowCount = (data.days.size + cols - 1) / cols
                        for (r in 0 until rowCount) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                for (c in 0 until cols) {
                                    val idx = r * cols + c
                                    Box(Modifier.weight(1f).height(20.dp)) {
                                        if (idx < data.days.size) {
                                            Box(
                                                Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(stripColor(data.days[idx]))
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            LegendDot(Green, "已服")
                            LegendDot(SugarDeep, "延迟")
                            LegendDot(Miss.copy(alpha = 0.28f), "漏服")
                            LegendDot(Color(0x1A1D1D1A), "无记录")
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Column(Modifier.padding(horizontal = 18.dp)) {
                Text("导出给医生", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color(0x331D1D1A), RoundedCornerShape(10.dp))
                            .clickable { pdfLauncher.launch("$docName.pdf") }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("存为 PDF", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Ink)
                            .clickable { pngLauncher.launch("$docName.png") }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("存为图片", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "A4 单页，打印也清楚。文件在本机生成，不上传。",
                    fontSize = 11.sp, color = Mid, lineHeight = 17.sp
                )
            }
            Spacer(Modifier.height(24.dp))
        }

        if (toast != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Ink)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(toast!!, fontSize = 11.5.sp, color = Color(0xFFF2F3EC))
            }
        }
    }
}

@Composable
private fun StatCell(label: String, value: Int, color: Color, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Card)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$value", fontSize = 20.sp, fontWeight = FontWeight.Black, color = color)
            Spacer(Modifier.height(1.dp))
            Text(label, fontSize = 10.5.sp, color = Mid)
        }
    }
}

private fun stripColor(st: DayState?): Color = when (st) {
    DayState.Taken -> Green
    DayState.Late -> SugarDeep
    DayState.Partial -> Sugar.copy(alpha = 0.30f)
    DayState.Missed -> Miss.copy(alpha = 0.22f)
    null -> Color(0x0F1D1D1A)
}

// A4 单页文书（1240×1754 ≈ 150dpi）。用 Canvas 画，导出 PDF 与图片是同一张位图，
// 预览与打印不会各长一个样；中文用系统字体，不引第三方库。
internal object ReportDoc {
    private const val W = 1240
    private const val H = 1754
    private const val M = 100f

    private val SANS: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val SANS_BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val SANS_BLACK: Typeface = Typeface.create("sans-serif-black", Typeface.BOLD)

    fun draw(data: ReportData): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Paper.toArgb())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val ink = Ink.toArgb()
        val mid = Mid.toArgb()
        val faint = Faint.toArgb()
        val green = Green.toArgb()
        val sugar = SugarDeep.toArgb()
        val miss = Miss.toArgb()

        // 页眉与标题
        drawText(c, p, "服药记录", M, 120f, 26f, mid, SANS_BOLD)
        drawText(c, p, "本机生成 · 未上传", W - M, 120f, 22f, mid, SANS, Paint.Align.RIGHT)
        drawText(c, p, "${spanLabel(data.spanDays)}服药依从报告", M, 205f, 52f, ink, SANS_BLACK)
        drawText(
            c, p,
            if (data.stats.due == 0) "${data.from.format(R_DATE_FMT)} 起 · 还没有可算的剂次"
            else "${data.from.format(R_DATE_FMT)} — ${data.to.format(R_DATE_FMT)} · ${data.stats.due} 剂可算",
            M, 250f, 24f, mid, SANS
        )
        hairline(c, 292f)

        // 依从率
        val rateStr = formatRate(data.rate)
        val rateW = drawText(c, p, rateStr, M, 425f, 130f, ink, SANS_BLACK)
        drawText(c, p, "%", M + rateW + 10f, 425f, 54f, ink, SANS_BLACK)
        drawText(c, p, "按时服药 / 应服剂次", W - M, 350f, 22f, mid, SANS, Paint.Align.RIGHT)
        drawText(
            c, p,
            when {
                data.rate == null -> "还没有可算的日子"
                data.rate >= 95 -> "在 95% 红线之上"
                else -> "低于 95% 红线"
            },
            W - M, 395f, 26f,
            when {
                data.rate == null -> mid
                data.rate >= 95 -> green
                else -> miss
            },
            SANS_BOLD, Paint.Align.RIGHT
        )

        // 四项计数
        val cells = listOf(
            "按时" to data.stats.onTime,
            "延迟" to data.stats.late,
            "漏服" to data.stats.missed,
            "应服" to data.stats.due,
        )
        val colW = (W - 2 * M) / 4f
        cells.forEachIndexed { i, (label, value) ->
            val x = M + i * colW
            drawText(c, p, "$value", x, 525f, 44f, if (i == 2 && value > 0) miss else ink, SANS_BLACK)
            drawText(c, p, label, x, 558f, 22f, mid, SANS)
        }
        hairline(c, 600f)

        // 最长连续
        val stStart = data.streak.start
        val stEnd = data.streak.end
        val streakText = if (stStart != null && stEnd != null)
            "最长连续 ${data.streak.days} 天（${stStart.format(R_SHORT_FMT)} → ${stEnd.format(R_SHORT_FMT)}）"
        else "还没有连续记录"
        drawText(c, p, streakText, M, 650f, 24f, ink, SANS_BOLD)

        // 每日记录
        val n = data.days.size
        val gridY = 745f
        val rows: Int
        val rowH: Float
        if (n > 120) {
            // 一年的窗口：一张纸装不下 365 个带字的格子，按月份成行，一格一天只留颜色和记号
            drawText(c, p, "每月一栏", M, 715f, 24f, mid, SANS_BOLD)
            val cellW = 24f
            val cellH = 18f
            val gapX = 5f
            val gridX = 200f
            rowH = 27f
            var r = 0
            var idx = 0
            var d = data.from
            while (!d.isAfter(data.to)) {
                drawText(c, p, "${d.monthValue}月", M, gridY + r * rowH + 14f, 18f, mid, SANS)
                val month = d.monthValue
                var col = 0
                while (!d.isAfter(data.to) && d.monthValue == month) {
                    val st = data.days[idx]
                    val x = gridX + col * (cellW + gapX)
                    val y = gridY + r * rowH
                    val fill = when (st) {
                        DayState.Taken -> green
                        DayState.Late -> sugar
                        DayState.Partial -> 0x33AD5A22
                        DayState.Missed -> 0x33A6473B
                        null -> 0x0F1D1D1A
                    }
                    val fp = Paint(Paint.ANTI_ALIAS_FLAG)
                    fp.color = fill
                    c.drawRoundRect(RectF(x, y, x + cellW, y + cellH), 5f, 5f, fp)
                    when (st) {
                        DayState.Late -> drawText(
                            c, p, "晚", x + cellW - 3f, y + cellH - 3f, 10f,
                            0xFFF4F5F0.toInt(), SANS_BOLD, Paint.Align.RIGHT
                        )
                        DayState.Partial -> drawText(
                            c, p, "½", x + cellW - 3f, y + cellH - 3f, 10f,
                            sugar, SANS_BOLD, Paint.Align.RIGHT
                        )
                        DayState.Missed -> drawText(
                            c, p, "×", x + cellW - 3f, y + cellH - 3f, 10f,
                            miss, SANS_BOLD, Paint.Align.RIGHT
                        )
                        else -> Unit
                    }
                    idx++
                    col++
                    d = d.plusDays(1)
                }
                r++
            }
            rows = r
        } else {
            drawText(c, p, "每日记录", M, 715f, 24f, mid, SANS_BOLD)
            val cols = 15
            rows = if (n == 0) 0 else (n + cols - 1) / cols
            val cellW = 54f
            val cellH = 44f
            val gap = 7f
            val gridX = 220f
            rowH = 56f
            for (r in 0 until rows) {
                val first = r * cols
                drawText(
                    c, p, data.from.plusDays(first.toLong()).format(R_SHORT_FMT),
                    M, gridY + r * rowH + 30f, 20f, mid, SANS
                )
                for (col in 0 until cols) {
                    val idx = first + col
                    if (idx >= n) break
                    val x = gridX + col * (cellW + gap)
                    val y = gridY + r * rowH
                    val st = data.days[idx]
                    val fill = when (st) {
                        DayState.Taken -> green
                        DayState.Late -> sugar
                        DayState.Partial -> 0x33AD5A22
                        DayState.Missed -> 0x33A6473B
                        null -> 0x0F1D1D1A
                    }
                    val fp = Paint(Paint.ANTI_ALIAS_FLAG)
                    fp.color = fill
                    c.drawRoundRect(RectF(x, y, x + cellW, y + cellH), 8f, 8f, fp)
                    val onDark = st == DayState.Taken || st == DayState.Late
                    drawText(
                        c, p, "${data.from.plusDays(idx.toLong()).dayOfMonth}",
                        x + 7f, y + 20f, 16f, if (onDark) 0xFFF4F5F0.toInt() else ink, SANS
                    )
                    when (st) {
                        DayState.Taken -> checkMark(c, x + cellW - 16f, y + cellH - 16f, 15f, 0xFFF4F5F0.toInt())
                        DayState.Late -> drawText(
                            c, p, "晚", x + cellW - 6f, y + cellH - 9f, 15f,
                            0xFFF4F5F0.toInt(), SANS_BOLD, Paint.Align.RIGHT
                        )
                        DayState.Partial -> drawText(
                            c, p, "½", x + cellW - 6f, y + cellH - 9f, 16f,
                            sugar, SANS_BOLD, Paint.Align.RIGHT
                        )
                        DayState.Missed -> crossMark(c, x + cellW - 16f, y + cellH - 16f, 12f, miss)
                        null -> Unit
                    }
                }
            }
        }

        // 图例
        val legendY = gridY + rows * rowH + 34f
        var lx = M
        lx = legendItem(c, p, lx, legendY, green, "已服", DayState.Taken)
        lx = legendItem(c, p, lx, legendY, sugar, "延迟", DayState.Late)
        lx = legendItem(c, p, lx, legendY, 0x33AD5A22, "部分", DayState.Partial)
        lx = legendItem(c, p, lx, legendY, 0x33A6473B, "漏服", DayState.Missed)
        legendItem(c, p, lx, legendY, 0x0F1D1D1A, "无记录", null)

        // 漏服日期（有部分剂次没吃的那天也算）
        val infoY = legendY + 56f
        drawText(c, p, "有漏的日期", M, infoY, 24f, mid, SANS_BOLD)
        val contentEnd = if (data.missedDates.isEmpty()) {
            drawText(c, p, "这段时间没有漏服记录。", M, infoY + 40f, 24f, ink, SANS)
            infoY + 40f
        } else {
            val shown = data.missedDates.take(21)
            val more = if (data.missedDates.size > shown.size) " 等" else ""
            drawWrapped(
                c, p,
                "共 ${data.missedDates.size} 天：" + shown.joinToString("、") { it.format(R_SHORT_FMT) } + more,
                M, infoY + 40f, W - 2 * M, 24f, ink, SANS, 34f
            )
        }

        // 页脚跟着内容走：30 天不会把一页撑出大片空白，内容再长也不越过页面下沿
        val footerY = minOf(contentEnd + 70f, H - 250f)
        hairline(c, footerY)
        drawText(c, p, "说明", M, footerY + 42f, 22f, mid, SANS_BOLD)
        var fy = footerY + 76f
        fy = drawWrapped(
            c, p,
            "漏服 = 当天应服的剂次没有记录；延迟 = 打卡超出该剂计划时间前后 2 小时，仍计为已服。",
            M, fy, W - 2 * M, 21f, mid, SANS, 30f
        )
        drawWrapped(
            c, p,
            "数据为本机自填记录；计划服药时间 ${data.planText}；生成时未上传、未联网。",
            M, fy, W - 2 * M, 21f, mid, SANS, 30f
        )
        drawText(c, p, "生成于 ${data.generatedOn.format(R_DATE_FMT)} · 糖来了", M, footerY + 170f, 20f, faint, SANS)
        return bmp
    }

    fun writePng(out: OutputStream, bmp: Bitmap): Boolean =
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)

    // A4 单页（595×842 点），位图按页宽铺满
    fun writePdf(out: OutputStream, bmp: Bitmap): Boolean {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        page.canvas.drawBitmap(bmp, null, RectF(0f, 0f, 595f, 842f), Paint(Paint.FILTER_BITMAP_FLAG))
        doc.finishPage(page)
        doc.writeTo(out)
        doc.close()
        return true
    }

    private fun drawText(
        c: Canvas, p: Paint, s: String, x: Float, baseline: Float,
        size: Float, color: Int, face: Typeface, align: Paint.Align = Paint.Align.LEFT,
    ): Float {
        p.reset()
        p.isAntiAlias = true
        p.typeface = face
        p.textSize = size
        p.color = color
        p.textAlign = align
        c.drawText(s, x, baseline, p)
        return p.measureText(s)
    }

    private fun drawWrapped(
        c: Canvas, p: Paint, s: String, x: Float, y: Float,
        maxW: Float, size: Float, color: Int, face: Typeface, lineH: Float,
    ): Float {
        p.reset()
        p.isAntiAlias = true
        p.typeface = face
        p.textSize = size
        p.color = color
        p.textAlign = Paint.Align.LEFT
        var line = StringBuilder()
        var baseline = y
        for (ch in s) {
            val next = line.toString() + ch
            if (p.measureText(next) > maxW && line.isNotEmpty()) {
                c.drawText(line.toString(), x, baseline, p)
                baseline += lineH
                line = StringBuilder().append(ch)
            } else {
                line.append(ch)
            }
        }
        if (line.isNotEmpty()) c.drawText(line.toString(), x, baseline, p)
        return baseline + lineH
    }

    private fun hairline(c: Canvas, y: Float) {
        val p = Paint()
        p.color = 0x1F1D1D1A
        p.strokeWidth = 1.5f
        c.drawLine(M, y, W - M, y, p)
    }

    private fun checkMark(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.strokeCap = Paint.Cap.ROUND
        c.drawLine(cx - size * 0.45f, cy, cx - size * 0.1f, cy + size * 0.35f, p)
        c.drawLine(cx - size * 0.1f, cy + size * 0.35f, cx + size * 0.5f, cy - size * 0.4f, p)
    }

    private fun crossMark(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f
        p.strokeCap = Paint.Cap.ROUND
        c.drawLine(cx - size * 0.4f, cy - size * 0.4f, cx + size * 0.4f, cy + size * 0.4f, p)
        c.drawLine(cx + size * 0.4f, cy - size * 0.4f, cx - size * 0.4f, cy + size * 0.4f, p)
    }

    private fun legendItem(
        c: Canvas, p: Paint, x: Float, y: Float,
        fill: Int, label: String, mark: DayState?,
    ): Float {
        val box = RectF(x, y - 18f, x + 32f, y + 4f)
        val fp = Paint(Paint.ANTI_ALIAS_FLAG)
        fp.color = fill
        c.drawRoundRect(box, 6f, 6f, fp)
        when (mark) {
            DayState.Taken -> checkMark(c, x + 16f, y - 7f, 14f, 0xFFF4F5F0.toInt())
            DayState.Late -> drawText(c, p, "晚", x + 26f, y - 1f, 14f, 0xFFF4F5F0.toInt(), SANS_BOLD, Paint.Align.RIGHT)
            DayState.Partial -> drawText(c, p, "½", x + 26f, y - 1f, 14f, SugarDeep.toArgb(), SANS_BOLD, Paint.Align.RIGHT)
            DayState.Missed -> crossMark(c, x + 16f, y - 7f, 11f, Miss.toArgb())
            null -> Unit
        }
        return x + 40f + drawText(c, p, label, x + 40f, y, 20f, Mid.toArgb(), SANS) + 40f
    }
}
