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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tanglaile.app.data.AppDb
import com.tanglaile.app.data.CheckupMeta
import com.tanglaile.app.data.CheckupRecord
import com.tanglaile.app.data.CheckupValue
import com.tanglaile.app.data.DayState
import com.tanglaile.app.data.Metrics
import com.tanglaile.app.data.Regimen
import com.tanglaile.app.data.dueCounter
import com.tanglaile.app.data.planAt
import com.tanglaile.app.data.DoseDao
import com.tanglaile.app.data.ReportData
import com.tanglaile.app.data.ReportExtras
import com.tanglaile.app.data.buildReport
import com.tanglaile.app.data.formatRate
import com.tanglaile.app.data.reportNote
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

// 体检摘要与下次复查只在这里拼一次，页面和导出文书拿同一份
private fun buildExtras(
    records: List<CheckupRecord>,
    values: List<CheckupValue>,
    nextDate: LocalDate?,
    nextItems: String,
): ReportExtras {
    val line = records.firstOrNull()?.let { last ->
        val vals = values.filter { it.recordId == last.id }
        val parts = listOf("viral_load", "cd4", "alt", "crea").mapNotNull { key ->
            val v = vals.firstOrNull { it.metricKey == key } ?: return@mapNotNull null
            val num = v.valueNum
            val text = when {
                v.valueText.isNotBlank() -> v.valueText
                num == null -> return@mapNotNull null
                num == num.toLong().toDouble() -> num.toLong().toString()
                else -> "%.1f".format(num)
            }
            (Metrics.byKey(key)?.label ?: key) + " " + text + if (v.abnormal) "↑" else ""
        }
        val dateText = runCatching { LocalDate.parse(last.date).format(R_SHORT_FMT) }.getOrElse { last.date }
        val tail = when {
            vals.isEmpty() -> " · 没有录入指标"
            vals.any { it.abnormal } -> " · 有 ${vals.count { it.abnormal }} 项异常"
            else -> " · 未见异常"
        }
        "最近一次 $dateText" + (if (parts.isEmpty()) "" else " · " + parts.joinToString(" · ")) + tail
    } ?: ""
    val next = when {
        nextDate != null && nextItems.isNotBlank() -> "${nextDate.format(R_DATE_FMT)} · $nextItems"
        nextDate != null -> nextDate.format(R_DATE_FMT)
        else -> ""
    }
    return ReportExtras(line, next)
}

// 正式报告：一张纸的样子。数字与导出文书来自同一份 ReportData，体检摘要同一份 ReportExtras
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
    val plan = remember(regimens, fallbackMinute) { planAt(regimens, today, fallbackMinute) }
    val planText = remember(plan) { plan.times.joinToString(" / ") { "%02d:%02d".format(it / 60, it % 60) } }
    val data = remember(recMap, span, startDate, planText, plan, regimens, fallbackMinute) {
        buildReport(
            recMap, today, startDate, span, planText, due,
            planName = plan.name,
            // 失败事件按每天当时生效的方案核对，不拿今天的方案套过去
            planTimes = { d -> planAt(regimens, d, fallbackMinute).times },
        )
    }
    val checkupDao = remember { AppDb.get(context).checkupDao() }
    val checkups by checkupDao.observeRecords().collectAsState(initial = emptyList())
    val checkupValues by checkupDao.observeValues().collectAsState(initial = emptyList())
    val extras = remember(checkups, checkupValues) {
        buildExtras(
            checkups, checkupValues,
            CheckupMeta.nextDate(context), CheckupMeta.nextItems(context)
        )
    }
    val doc = remember(data, extras) { ReportDoc.draw(data, extras) }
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

            Text(
                "复查时带上这一张",
                modifier = Modifier.padding(horizontal = 22.dp).padding(top = 8.dp),
                fontSize = 23.sp, fontWeight = FontWeight.Black, color = Ink
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.padding(horizontal = 22.dp)) {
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

            // 纸张本身：和导出的 A4 同序同内容
            Spacer(Modifier.height(14.dp))
            Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .shadow(6.dp, RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .background(Paper)
                        .border(1.dp, Color(0x141D1D1A), RoundedCornerShape(8.dp))
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    // 抬头
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            "服药依从性报告",
                            modifier = Modifier.weight(1f),
                            fontSize = 16.sp, fontWeight = FontWeight.Black, color = Ink, letterSpacing = 0.5.sp
                        )
                        Text("糖来了 · 本机生成", fontSize = 9.sp, color = Mid)
                    }
                    Spacer(Modifier.height(7.dp))
                    Box(Modifier.fillMaxWidth().height(1.5.dp).background(Ink.copy(alpha = 0.85f)))
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            "周期 ${data.from.format(R_SHORT_FMT)} 至 ${data.to.format(R_SHORT_FMT)}",
                            modifier = Modifier.weight(1f),
                            fontSize = 10.sp, color = Mid
                        )
                        Text("${data.stats.due} 剂可算", fontSize = 10.sp, color = Mid)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "方案 " + (if (data.planName.isNotBlank()) data.planName + " · " else "") + data.planText,
                        fontSize = 10.sp, color = Mid
                    )

                    Spacer(Modifier.height(14.dp))
                    SectionLabel("依从性")
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            formatRate(data.rate),
                            fontSize = 40.sp, fontWeight = FontWeight.Black, color = Ink
                        )
                        Text(
                            "%", modifier = Modifier.padding(bottom = 6.dp),
                            fontSize = 17.sp, fontWeight = FontWeight.Black, color = Ink
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.padding(bottom = 3.dp).weight(1f)) {
                            Text(
                                "按时 ${data.stats.onTime} · 延迟 ${data.stats.late} · 漏服 ${data.stats.missed}",
                                fontSize = 10.sp, color = Ink
                            )
                            Text(
                                when {
                                    data.rate == null -> "还没有可算的日子"
                                    data.rate >= 95 -> "在 95% 红线之上"
                                    else -> "低于 95% 红线"
                                },
                                fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
                                color = when {
                                    data.rate == null -> Mid
                                    data.rate >= 95 -> Green
                                    else -> Miss
                                }
                            )
                            val stStart = data.streak.start
                            val stEnd = data.streak.end
                            Text(
                                if (stStart != null && stEnd != null)
                                    "最长连续 ${data.streak.days} 天 · ${stStart.format(R_SHORT_FMT)} → ${stEnd.format(R_SHORT_FMT)}"
                                else "还没有连续记录",
                                fontSize = 9.5.sp, color = Mid
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    PaperRule()
                    Spacer(Modifier.height(10.dp))
                    SectionLabel("失败事件")
                    Spacer(Modifier.height(5.dp))
                    FailureTable(data)
                    if (data.failures.size > FAIL_ROWS) {
                        Text(
                            "另有 ${data.failures.size - FAIL_ROWS} 次，见下方每日记录。",
                            fontSize = 9.5.sp, color = Faint
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    PaperRule()
                    Spacer(Modifier.height(10.dp))
                    SectionLabel("体检摘要")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        extras.checkupLine.ifBlank { "还没有体检记录。" },
                        fontSize = 10.5.sp,
                        color = if (extras.checkupLine.isBlank()) Mid else Ink,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    SectionLabel("建议复查")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        extras.nextLine.ifBlank { "还没有设定下次复查。" },
                        fontSize = 10.5.sp,
                        color = if (extras.nextLine.isBlank()) Mid else Ink
                    )
                    Spacer(Modifier.height(8.dp))
                    SectionLabel("备注")
                    Spacer(Modifier.height(4.dp))
                    Text(reportNote(data), fontSize = 10.5.sp, color = Mid, lineHeight = 16.sp)

                    if (data.days.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        PaperRule()
                        Spacer(Modifier.height(10.dp))
                        SectionLabel("每日记录")
                        Spacer(Modifier.height(6.dp))
                        val cols = 15
                        val rowCount = (data.days.size + cols - 1) / cols
                        for (r in 0 until rowCount) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    data.from.plusDays((r * cols).toLong()).format(R_SHORT_FMT),
                                    modifier = Modifier.width(36.dp),
                                    fontSize = 8.sp, color = Mid
                                )
                                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    for (c in 0 until cols) {
                                        val idx = r * cols + c
                                        Box(Modifier.weight(1f).height(20.dp)) {
                                            if (idx < data.days.size) {
                                                val st = data.days[idx]
                                                val onDark = st == DayState.Taken || st == DayState.Late
                                                Box(
                                                    Modifier
                                                        .fillMaxSize()
                                                        .clip(RoundedCornerShape(3.dp))
                                                        .background(stripColor(st)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        data.from.plusDays(idx.toLong()).dayOfMonth.toString(),
                                                        fontSize = 7.5.sp,
                                                        color = if (onDark) Color(0xFFF4F5F0) else Ink
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LegendDot(Green, "已服")
                            LegendDot(SugarDeep, "延迟")
                            LegendDot(Miss.copy(alpha = 0.28f), "漏服")
                            LegendDot(Color(0x1A1D1D1A), "无记录")
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text("记录人：本人（本地生成）", fontSize = 9.sp, color = Faint)
                        Spacer(Modifier.weight(1f))
                        Text("日期：${data.generatedOn.format(R_DATE_FMT)}", fontSize = 9.sp, color = Faint)
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                        SignatureLine("本人签名", Modifier.weight(1f))
                        SignatureLine("医生签收 / 日期", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "第 1 页 / 共 1 页",
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 9.sp, color = Faint, textAlign = TextAlign.End
                    )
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

// 失败事件的表格：页面与导出文书用同一个上限
private const val FAIL_ROWS = 7

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Ink, letterSpacing = 1.4.sp)
}

@Composable
private fun PaperRule() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1F1D1D1A)))
}

@Composable
private fun SignatureLine(caption: String, modifier: Modifier) {
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x591D1D1A)))
        Spacer(Modifier.height(4.dp))
        Text(caption, fontSize = 8.5.sp, color = Faint)
    }
}

@Composable
private fun FailureTable(data: ReportData) {
    if (data.failures.isEmpty()) {
        Text("这段时间没有漏服或延迟。", fontSize = 10.5.sp, color = Mid)
        return
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 3.dp)) {
        Text("日期", modifier = Modifier.width(44.dp), fontSize = 9.sp, color = Mid)
        Text("情况", modifier = Modifier.weight(1.15f), fontSize = 9.sp, color = Mid)
        Text("原因", modifier = Modifier.weight(0.85f), fontSize = 9.sp, color = Mid)
        Text("处理", modifier = Modifier.weight(1f), fontSize = 9.sp, color = Mid, textAlign = TextAlign.End)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x251D1D1A)))
    data.failures.take(FAIL_ROWS).forEach { f ->
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
            Text(f.date.format(R_SHORT_FMT), modifier = Modifier.width(44.dp), fontSize = 10.5.sp, color = Ink)
            Text(
                f.kind, modifier = Modifier.weight(1.15f), fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (f.kind == "漏服") Miss else SugarDeep
            )
            Text(
                f.reason.ifBlank { "—" }, modifier = Modifier.weight(0.85f),
                fontSize = 10.5.sp, color = Mid
            )
            Text(
                f.action, modifier = Modifier.weight(1f),
                fontSize = 10.5.sp, color = Mid, textAlign = TextAlign.End
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x141D1D1A)))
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

    fun draw(data: ReportData, extras: ReportExtras): Bitmap {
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
        drawText(c, p, "服药记录", M, 112f, 24f, mid, SANS_BOLD)
        drawText(c, p, "糖来了 · 本机生成", W - M, 112f, 20f, mid, SANS, Paint.Align.RIGHT)
        drawText(c, p, "${spanLabel(data.spanDays)}服药依从报告", M, 190f, 46f, ink, SANS_BLACK)
        val meta = "周期 ${data.from.format(R_DATE_FMT)} 至 ${data.to.format(R_DATE_FMT)} · ${data.stats.due} 剂可算" +
            (if (data.planName.isNotBlank()) " · 方案 ${data.planName}" else "")
        drawText(c, p, meta, M, 230f, 21f, mid, SANS)
        solidRule(c, 262f, ink)

        // 依从性
        drawText(c, p, "依从性", M, 306f, 21f, ink, SANS_BOLD)
        val rateStr = formatRate(data.rate)
        val rateSize = 108f
        val rateW = drawText(c, p, rateStr, M, 424f, rateSize, ink, SANS_BLACK)
        drawText(c, p, "%", M + rateW + 8f, 424f, 44f, ink, SANS_BLACK)
        drawText(
            c, p,
            "按时 ${data.stats.onTime} · 延迟 ${data.stats.late} · 漏服 ${data.stats.missed}",
            W - M, 346f, 21f, ink, SANS, Paint.Align.RIGHT
        )
        drawText(
            c, p,
            when {
                data.rate == null -> "还没有可算的日子"
                data.rate >= 95 -> "在 95% 红线之上"
                else -> "低于 95% 红线"
            },
            W - M, 386f, 23f,
            when {
                data.rate == null -> mid
                data.rate >= 95 -> green
                else -> miss
            },
            SANS_BOLD, Paint.Align.RIGHT
        )
        val stStart = data.streak.start
        val stEnd = data.streak.end
        drawText(
            c, p,
            if (stStart != null && stEnd != null)
                "最长连续 ${data.streak.days} 天 · ${stStart.format(R_SHORT_FMT)} → ${stEnd.format(R_SHORT_FMT)}"
            else "还没有连续记录",
            W - M, 416f, 18f, mid, SANS, Paint.Align.RIGHT
        )
        hairline(c, 458f)

        // 失败事件
        drawText(c, p, "失败事件", M, 502f, 21f, ink, SANS_BOLD)
        var y: Float
        if (data.failures.isEmpty()) {
            drawText(c, p, "这段时间没有漏服或延迟。", M, 542f, 19f, mid, SANS)
            y = 572f
        } else {
            drawText(c, p, "日期", M, 536f, 16f, mid, SANS)
            drawText(c, p, "情况", M + 140f, 536f, 16f, mid, SANS)
            drawText(c, p, "原因", M + 400f, 536f, 16f, mid, SANS)
            drawText(c, p, "处理", W - M, 536f, 16f, mid, SANS, Paint.Align.RIGHT)
            var rowY = 572f
            data.failures.take(FAIL_ROWS).forEach { f ->
                drawText(c, p, f.date.format(R_SHORT_FMT), M, rowY, 18f, ink, SANS)
                drawText(
                    c, p, f.kind, M + 140f, rowY, 18f,
                    if (f.kind == "漏服") miss else sugar, SANS_BOLD
                )
                drawText(c, p, f.reason.ifBlank { "—" }, M + 400f, rowY, 18f, mid, SANS)
                drawText(c, p, f.action, W - M, rowY, 18f, mid, SANS, Paint.Align.RIGHT)
                c.drawLine(M, rowY + 12f, W - M, rowY + 12f, thinPaint())
                rowY += 36f
            }
            y = rowY
            if (data.failures.size > FAIL_ROWS) {
                drawText(c, p, "另有 ${data.failures.size - FAIL_ROWS} 次，见下方每日记录。", M, y, 16f, faint, SANS)
                y += 26f
            }
        }
        hairline(c, y + 14f)
        y += 50f

        // 体检摘要
        drawText(c, p, "体检摘要", M, y, 21f, ink, SANS_BOLD)
        y = drawWrapped(
            c, p, extras.checkupLine.ifBlank { "还没有体检记录。" },
            M, y + 32f, W - 2 * M, 19f, if (extras.checkupLine.isBlank()) mid else ink, SANS, 30f
        )

        // 建议复查
        drawText(c, p, "建议复查", M, y + 12f, 21f, ink, SANS_BOLD)
        y = drawWrapped(
            c, p, extras.nextLine.ifBlank { "还没有设定下次复查。" },
            M, y + 44f, W - 2 * M, 19f, if (extras.nextLine.isBlank()) mid else ink, SANS, 30f
        )

        // 备注
        drawText(c, p, "备注", M, y + 12f, 21f, ink, SANS_BOLD)
        y = drawWrapped(c, p, reportNote(data), M, y + 44f, W - 2 * M, 19f, mid, SANS, 30f)

        // 每日记录
        val n = data.days.size
        if (n > 0) {
            drawText(c, p, "每日记录", M, y + 14f, 21f, ink, SANS_BOLD)
            val gridY = y + 34f
            val rows: Int
            val rowH: Float
            if (n > 120) {
                // 一年的窗口：一张纸装不下 365 个带字的格子，按月份成行，一格一天只留颜色和记号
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
                        val gy = gridY + r * rowH
                        val fill = docFill(st)
                        val fp = Paint(Paint.ANTI_ALIAS_FLAG)
                        fp.color = fill
                        c.drawRoundRect(RectF(x, gy, x + cellW, gy + cellH), 5f, 5f, fp)
                        when (st) {
                            DayState.Late -> drawText(
                                c, p, "晚", x + cellW - 3f, gy + cellH - 3f, 10f,
                                0xFFF4F5F0.toInt(), SANS_BOLD, Paint.Align.RIGHT
                            )
                            DayState.Partial -> drawText(
                                c, p, "½", x + cellW - 3f, gy + cellH - 3f, 10f,
                                sugar, SANS_BOLD, Paint.Align.RIGHT
                            )
                            DayState.Missed -> drawText(
                                c, p, "×", x + cellW - 3f, gy + cellH - 3f, 10f,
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
                val cols = 15
                rows = (n + cols - 1) / cols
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
                        val gy = gridY + r * rowH
                        val st = data.days[idx]
                        val fill = docFill(st)
                        val fp = Paint(Paint.ANTI_ALIAS_FLAG)
                        fp.color = fill
                        c.drawRoundRect(RectF(x, gy, x + cellW, gy + cellH), 8f, 8f, fp)
                        val onDark = st == DayState.Taken || st == DayState.Late
                        drawText(
                            c, p, "${data.from.plusDays(idx.toLong()).dayOfMonth}",
                            x + 7f, gy + 20f, 16f, if (onDark) 0xFFF4F5F0.toInt() else ink, SANS
                        )
                        when (st) {
                            DayState.Taken -> checkMark(c, x + cellW - 16f, gy + cellH - 16f, 15f, 0xFFF4F5F0.toInt())
                            DayState.Late -> drawText(
                                c, p, "晚", x + cellW - 6f, gy + cellH - 9f, 15f,
                                0xFFF4F5F0.toInt(), SANS_BOLD, Paint.Align.RIGHT
                            )
                            DayState.Partial -> drawText(
                                c, p, "½", x + cellW - 6f, gy + cellH - 9f, 16f,
                                sugar, SANS_BOLD, Paint.Align.RIGHT
                            )
                            DayState.Missed -> crossMark(c, x + cellW - 16f, gy + cellH - 16f, 12f, miss)
                            null -> Unit
                        }
                    }
                }
            }

            // 图例与口径说明
            val legendY = gridY + rows * rowH + 30f
            var lx = M
            lx = legendItem(c, p, lx, legendY, green, "已服", DayState.Taken)
            lx = legendItem(c, p, lx, legendY, sugar, "延迟", DayState.Late)
            lx = legendItem(c, p, lx, legendY, 0x33AD5A22, "部分", DayState.Partial)
            lx = legendItem(c, p, lx, legendY, 0x33A6473B, "漏服", DayState.Missed)
            legendItem(c, p, lx, legendY, 0x0F1D1D1A, "无记录", null)
            drawText(
                c, p,
                "漏服 = 当天应服的剂次没有记录；延迟 = 超出该剂计划时间前后 2 小时，仍计为已服；数据为本机自填。",
                M, legendY + 44f, 16f, faint, SANS
            )
        }

        // 页脚：固定压在纸底，不随内容上浮
        drawText(c, p, "记录人：本人（本地生成）", M, H - 126f, 18f, faint, SANS)
        drawText(c, p, "日期：${data.generatedOn.format(R_DATE_FMT)}", W - M, H - 126f, 18f, faint, SANS, Paint.Align.RIGHT)
        val sigY = H - 92f
        val lp = Paint().apply { color = 0x591D1D1A; strokeWidth = 1.5f }
        c.drawLine(M, sigY, M + 360f, sigY, lp)
        c.drawLine(W - M - 360f, sigY, W - M, sigY, lp)
        drawText(c, p, "本人签名", M, sigY + 26f, 16f, faint, SANS)
        drawText(c, p, "医生签收 / 日期", W - M - 360f, sigY + 26f, 16f, faint, SANS)
        drawText(c, p, "第 1 页 / 共 1 页", W - M, H - 36f, 16f, faint, SANS, Paint.Align.RIGHT)
        return bmp
    }

    private fun docFill(st: DayState?): Int = when (st) {
        DayState.Taken -> Green.toArgb()
        DayState.Late -> SugarDeep.toArgb()
        DayState.Partial -> 0x33AD5A22
        DayState.Missed -> 0x33A6473B
        null -> 0x0F1D1D1A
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

    private fun solidRule(c: Canvas, y: Float, color: Int) {
        val p = Paint()
        p.color = color
        p.strokeWidth = 2.5f
        c.drawLine(M, y, W - M, y, p)
    }

    private fun thinPaint(): Paint = Paint().apply {
        color = 0x141D1D1A
        strokeWidth = 1f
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
