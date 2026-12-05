package com.tanglaile.app

import android.app.DatePickerDialog
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.tanglaile.app.data.AppDb
import com.tanglaile.app.data.CheckupMeta
import com.tanglaile.app.data.CheckupRecord
import com.tanglaile.app.data.CheckupValue
import com.tanglaile.app.data.Metric
import com.tanglaile.app.data.MetricGroup
import com.tanglaile.app.data.MetricKind
import com.tanglaile.app.data.Metrics
import com.tanglaile.app.data.abnormalFor
import com.tanglaile.app.notify.CheckupReminder
import com.tanglaile.app.ocr.LabOcr
import com.tanglaile.app.ocr.OcrPhase
import com.tanglaile.app.ocr.ParsedReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

// 核对页的一行：OCR 结果和手动录入共用同一种草稿
private data class DraftRow(
    val metric: Metric,
    val text: String,
    val unit: String,
    val refLow: Double?,
    val refHigh: Double?,
    val refText: String,
    val pending: Boolean
) {
    val num: Double? get() = text.replace(",", "").trim().toDoubleOrNull()
    val abnormal: Boolean get() = abnormalFor(metric, num, text, refLow, refHigh)
}

private data class Draft(
    val date: LocalDate,
    val institution: String,
    val photoPath: String?,
    val rows: List<DraftRow>
)

private fun emptyRow(metric: Metric): DraftRow {
    val (low, high) = refRange(metric.defaultRef)
    return DraftRow(metric, "", metric.unit, low, high, metric.defaultRef, pending = false)
}

private fun refRange(text: String): Pair<Double?, Double?> {
    Regex("""(\d+(?:\.\d+)?)\s*[-–—~～]\s*(\d+(?:\.\d+)?)""").find(text)?.let {
        return it.groupValues[1].toDoubleOrNull() to it.groupValues[2].toDoubleOrNull()
    }
    Regex("""[≥>]\s*(\d+(?:\.\d+)?)""").find(text)?.let {
        return it.groupValues[1].toDoubleOrNull() to null
    }
    Regex("""[≤<＜]\s*(\d+(?:\.\d+)?)""").find(text)?.let {
        return null to it.groupValues[1].toDoubleOrNull()
    }
    return null to null
}

private fun draftFrom(parsed: ParsedReport, today: LocalDate, photoPath: String?): Draft {
    val byKey = parsed.values.associateBy { it.key }
    val rows = Metrics.all.mapNotNull { m ->
        val p = byKey[m.key] ?: return@mapNotNull null
        DraftRow(
            m, p.text, p.unit.ifEmpty { m.unit }, p.refLow, p.refHigh,
            p.refText.ifEmpty { m.defaultRef }, p.pending
        )
    }
    return Draft(parsed.date ?: today, parsed.institution, photoPath, rows)
}

private fun manualDraft(today: LocalDate): Draft =
    Draft(today, "", null, Metrics.all.map { emptyRow(it) })

private fun seriesOf(
    key: String,
    records: List<CheckupRecord>,
    valuesByRecord: Map<Long, List<CheckupValue>>
): List<Pair<LocalDate, CheckupValue>> =
    records.mapNotNull { r ->
        val v = valuesByRecord[r.id].orEmpty()
            .firstOrNull { it.metricKey == key && it.valueText.isNotBlank() }
            ?: return@mapNotNull null
        runCatching { LocalDate.parse(r.date) }.getOrNull()?.let { it to v }
    }.sortedBy { it.first }

// 病毒学合图的一个病载点：测不到（<20 / 未检出）画在检测线 20 上，用空心点标出
private data class ViralPoint(val date: LocalDate, val value: Double, val undetected: Boolean)

private fun toViralPoints(series: List<Pair<LocalDate, CheckupValue>>): List<ViralPoint> =
    series.mapNotNull { (d, v) ->
        val text = v.valueText.trim()
        val undetected = text.contains("未检出") || text.contains("<") || text.contains("＜") ||
            text.contains("测不到")
        when {
            undetected -> ViralPoint(d, 20.0, true)
            v.valueNum != null -> ViralPoint(d, v.valueNum, false)
            else -> null
        }
    }.sortedBy { it.date }

private fun toCd4Points(series: List<Pair<LocalDate, CheckupValue>>): List<Pair<LocalDate, Double>> =
    series.mapNotNull { (d, v) -> v.valueNum?.let { d to it } }.sortedBy { it.first }

// 平滑曲线：Catmull-Rom 转三次贝塞尔，曲线穿过每个点；接受任意 x 间距（两指标日期可能不齐）
private fun smoothPath(pts: List<Offset>): Path {
    val path = Path()
    if (pts.isEmpty()) return path
    path.moveTo(pts[0].x, pts[0].y)
    if (pts.size == 1) return path
    for (i in 0 until pts.size - 1) {
        val p0 = pts[maxOf(i - 1, 0)]
        val p1 = pts[i]
        val p2 = pts[i + 1]
        val p3 = pts[minOf(i + 2, pts.lastIndex)]
        path.cubicTo(
            p1.x + (p2.x - p1.x) / 3f,
            p1.y + (p2.y - p0.y) / 6f,
            p2.x - (p2.x - p1.x) / 3f,
            p2.y - (p3.y - p1.y) / 6f,
            p2.x, p2.y
        )
    }
    return path
}

private fun md(d: LocalDate): String = "${d.monthValue} 月 ${d.dayOfMonth} 日"

private fun mdShort(d: LocalDate): String = "${d.monthValue}-${"%02d".format(d.dayOfMonth)}"

private fun fmtNum(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString()
    else "%.2f".format(v).trimEnd('0').trimEnd('.')

private fun valueWithUnit(v: CheckupValue): String =
    if (v.unit.isBlank()) v.valueText else "${v.valueText} ${v.unit}"

private fun directionOf(v: CheckupValue): String? = when {
    !v.abnormal -> null
    v.valueNum != null && v.refLow != null && v.valueNum < v.refLow -> "↓"
    v.valueNum != null && v.refHigh != null && v.valueNum > v.refHigh -> "↑"
    else -> "异常"
}

// ── 项目变化卡：每组一个代表指标，展示「上次 → 本次」 ──────────────
// 双轨判定：病载 / CD4 给方向；其余数值项只在本次出参考范围时标红；
// 定性项按 choices 的轻重顺序比。返回 (标记, 是否为警示)。
private fun changeMark(metric: Metric, prev: CheckupValue?, latest: CheckupValue): Pair<String?, Boolean> {
    if (metric.kind == MetricKind.CHOICE) {
        if (prev == null) return null to false
        val a = metric.choices.indexOf(prev.valueText.trim())
        val b = metric.choices.indexOf(latest.valueText.trim())
        if (a < 0 || b < 0) return null to false
        if (latest.valueText.contains("未做") || prev.valueText.contains("未做")) return null to false
        return when {
            b < a -> "✓" to false
            b > a -> "↑" to true
            else -> null to false
        }
    }
    val ln = latest.valueNum
    val pn = prev?.valueNum
    when (metric.key) {
        "viral_load" -> {
            // 低于检测线（<20 / 未检出 / 数值 ≤20）就是 ✓；回升才标红
            val below = latest.valueText.contains("未检出") || latest.valueText.contains("<") ||
                (ln != null && ln <= 20.0)
            if (below) return "✓" to false
            if (ln != null && pn != null) return if (ln > pn) "↑" to true else null to false
            return if (ln != null) "↑" to true else null to false
        }
        "cd4" -> {
            if (ln != null && pn != null) return when {
                ln > pn -> "✓" to false
                ln < pn -> "↓" to true
                else -> null to false
            }
            return null to false
        }
    }
    if (!latest.abnormal) return null to false
    return (directionOf(latest) ?: "↑") to true
}

private data class GroupChange(
    val group: MetricGroup,
    val metric: Metric?,                       // null = 这组完全没有数据
    val prev: Pair<LocalDate, CheckupValue>?,
    val latest: Pair<LocalDate, CheckupValue>?,
    val mark: String?,
    val warn: Boolean,
    val extraAbn: Int                          // 本次那份报告里同组的其他异常项
)

private fun groupChanges(
    records: List<CheckupRecord>,
    valuesByRecord: Map<Long, List<CheckupValue>>
): List<GroupChange> {
    val preferred = mapOf(
        MetricGroup.VIRAL to "viral_load",
        MetricGroup.LIVER to "alt",
        MetricGroup.KIDNEY to "crea",
        MetricGroup.CBC to "wbc",
        MetricGroup.URINE to "urine_protein",
        MetricGroup.TB to "tb_spot"
    )
    return MetricGroup.values().map { g ->
        val withData = Metrics.all.filter { it.group == g }
            .map { m -> m to seriesOf(m.key, records, valuesByRecord) }
            .filter { it.second.isNotEmpty() }
        val chosen = withData.firstOrNull { it.first.key == preferred[g] } ?: withData.firstOrNull()
        if (chosen == null) {
            GroupChange(g, null, null, null, null, false, 0)
        } else {
            val (m, series) = chosen
            val latest = series.last()
            val prev = series.getOrNull(series.lastIndex - 1)
            val (mark, warn) = changeMark(m, prev?.second, latest.second)
            val groupKeys = Metrics.all.filter { it.group == g }.map { it.key }.toSet()
            val extraAbn = valuesByRecord[latest.second.recordId].orEmpty().count {
                it.metricKey in groupKeys && it.metricKey != m.key && it.abnormal && it.valueText.isNotBlank()
            }
            GroupChange(g, m, prev, latest, mark, warn, extraAbn)
        }
    }
}

// 卡片第二行：指标名 + 两个日期与值，日期用小号灰字
private fun changeLine(c: GroupChange): AnnotatedString = buildAnnotatedString {
    val m = c.metric ?: return@buildAnnotatedString
    val latest = c.latest ?: return@buildAnnotatedString
    withStyle(SpanStyle(color = Ink, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)) { append(m.label) }
    append("  ")
    if (c.prev == null) {
        withStyle(SpanStyle(color = Faint, fontSize = 10.5.sp)) { append(mdShort(latest.first)) }
        append(" ")
        withStyle(SpanStyle(color = if (latest.second.abnormal) Miss else Ink, fontSize = 12.5.sp)) {
            append(latest.second.valueText)
        }
        withStyle(SpanStyle(color = Faint, fontSize = 10.5.sp)) { append("  第一次") }
    } else {
        withStyle(SpanStyle(color = Faint, fontSize = 10.5.sp)) { append(mdShort(c.prev.first)) }
        append(" ")
        withStyle(SpanStyle(color = Mid, fontSize = 12.5.sp)) { append(c.prev.second.valueText) }
        withStyle(SpanStyle(color = Faint, fontSize = 11.sp)) { append(" → ") }
        withStyle(SpanStyle(color = Faint, fontSize = 10.5.sp)) { append(mdShort(latest.first)) }
        append(" ")
        withStyle(
            SpanStyle(
                color = if (latest.second.abnormal) Miss else Ink,
                fontSize = 12.5.sp, fontWeight = FontWeight.Bold
            )
        ) { append(latest.second.valueText) }
    }
}

// ── 体检提醒：读最近一次体检，把异常落到器官系统上说话 ──────────────
// 只做规则式提示，不关联 CD4、不做深度分析：五个器官组有异常就点名指标；
// 病载单独一行（测不到不报，回升才报）；CD4 不出现。
private data class OrganLine(val group: String, val detail: String)

private data class CheckupBrief(
    val date: LocalDate,
    val organLines: List<OrganLine>,
    val extraCount: Int,
    val viralLine: String?,
) {
    val normal: Boolean get() = organLines.isEmpty() && viralLine == null && extraCount == 0
}

private fun buildCheckupBrief(
    records: List<CheckupRecord>,
    valuesByRecord: Map<Long, List<CheckupValue>>
): CheckupBrief? {
    val latest = records.firstOrNull() ?: return null
    val date = runCatching { LocalDate.parse(latest.date) }.getOrNull() ?: return null
    val vals = valuesByRecord[latest.id].orEmpty().filter { it.valueText.isNotBlank() }

    val organGroups = listOf(
        MetricGroup.LIVER, MetricGroup.KIDNEY, MetricGroup.CBC, MetricGroup.URINE, MetricGroup.TB
    )
    val allLines = ArrayList<OrganLine>()
    for (g in organGroups) {
        val abn = vals.filter { v -> Metrics.byKey(v.metricKey)?.group == g && v.abnormal }
        if (abn.isEmpty()) continue
        val parts = abn.mapNotNull { v ->
            val m = Metrics.byKey(v.metricKey) ?: return@mapNotNull null
            val dir = when (directionOf(v)) {
                "↑" -> "偏高"
                "↓" -> "偏低"
                else -> "异常"
            }
            "${m.label} ${v.valueText} $dir"
        }
        if (parts.isNotEmpty()) allLines += OrganLine(g.label, parts.joinToString("、"))
    }
    // 最多列三行，其余合并成「另有 N 项」
    val capped = allLines.take(3)
    val extra = allLines.size - capped.size

    val viral = vals.firstOrNull { it.metricKey == "viral_load" }
    val viralLine = if (viral != null && viral.abnormal)
        "病载 ${viral.valueText}，还没压到检测下限" else null

    return CheckupBrief(date, capped, extra, viralLine)
}

// 分析页底部的体检提醒卡：固定读最近一次体检，不随翻月变（依从率才按月）。
// 没有体检记录时整块不出现（早返回，连间距也不留）。
@Composable
fun CheckupReminderCard() {
    val context = LocalContext.current
    val dao = remember { AppDb.get(context).checkupDao() }
    val records by remember { dao.observeRecords() }.collectAsState(initial = emptyList())
    val values by remember { dao.observeValues() }.collectAsState(initial = emptyList())
    val valuesByRecord = remember(values) { values.groupBy { it.recordId } }
    val reminder = remember(records, valuesByRecord) { buildCheckupBrief(records, valuesByRecord) }
        ?: return

    Spacer(Modifier.height(12.dp))
    Box(
        Modifier.padding(horizontal = 18.dp).fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)
    ) {
        Column {
            Text(
                "体检提醒 · ${mdShort(reminder.date)}",
                fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.2.sp
            )
            Spacer(Modifier.height(10.dp))
            if (reminder.normal) {
                Text("✓ 都在参考范围里", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Green)
            } else {
                reminder.viralLine?.let { line ->
                    Text(line, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Miss, lineHeight = 19.sp)
                    Spacer(Modifier.height(6.dp))
                }
                reminder.organLines.forEach { o ->
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Ink, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)) {
                                append(o.group)
                            }
                            withStyle(SpanStyle(color = Faint, fontSize = 12.5.sp)) { append(" · ") }
                            withStyle(SpanStyle(color = Ink, fontSize = 12.5.sp)) { append(o.detail) }
                        },
                        lineHeight = 19.sp
                    )
                    Spacer(Modifier.height(4.dp))
                }
                if (reminder.extraCount > 0) {
                    Text("另有 ${reminder.extraCount} 项超出范围", fontSize = 11.5.sp, color = Faint)
                    Spacer(Modifier.height(4.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "这些超出范围，下次复查问问医生。不要自己停药或调药。",
                    fontSize = 10.5.sp, color = Mid, lineHeight = 15.sp
                )
            }
        }
    }
}

private fun newCheckupPhoto(context: android.content.Context): File {
    val dir = File(context.filesDir, "checkup").apply { mkdirs() }
    return File(dir, "lab_${System.currentTimeMillis()}.jpg")
}

private fun copyIntoCheckupDir(context: android.content.Context, uri: android.net.Uri): File {
    val file = newCheckupPhoto(context)
    context.contentResolver.openInputStream(uri)?.use { input ->
        file.outputStream().use { out -> input.copyTo(out) }
    } ?: error("no stream")
    return file
}

// 体检：主页 → 拍照/相册/手动 → 核对 → 归档；记录详情与趋势在同一块里切换
@Composable
fun CheckupPage(today: LocalDate) {
    val context = LocalContext.current
    val dao = remember { AppDb.get(context).checkupDao() }
    val scope = rememberCoroutineScope()
    val records by remember { dao.observeRecords() }.collectAsState(initial = emptyList())
    val values by remember { dao.observeValues() }.collectAsState(initial = emptyList())
    val valuesByRecord = remember(values) { values.groupBy { it.recordId } }

    var tick by remember { mutableIntStateOf(0) }
    val nextDate = remember(tick) { CheckupMeta.nextDate(context) }
    val nextItems = remember(tick) { CheckupMeta.nextItems(context) }

    var detailId by remember { mutableStateOf<Long?>(null) }
    var trendKey by remember { mutableStateOf<String?>(null) }
    var allRecords by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<Draft?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var showNext by remember { mutableStateOf(false) }
    var pendingPhoto by remember { mutableStateOf<File?>(null) }
    var recognizing by remember { mutableStateOf(false) }
    var ocrPhase by remember { mutableStateOf(OcrPhase.Quick) }
    var draftEdited by remember { mutableStateOf(false) }
    var askRotate by remember { mutableStateOf(false) }
    var photoTick by remember { mutableIntStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(3000)
            toast = null
        }
    }

    fun discardDraft() {
        draft?.photoPath?.let { runCatching { File(it).delete() } }
        draft = null
        editing = null
        draftEdited = false
        photoTick = 0
    }

    // keepOnFail：转方向后的重认失败时，照片和刚才认出的数字都留着
    fun startRecognize(file: File, keepOnFail: Boolean = false, probe: Boolean = true) {
        recognizing = true
        ocrPhase = OcrPhase.Quick
        LabOcr.recognize(
            file,
            probe = probe,
            onPhase = { ocrPhase = it },
            onDone = { parsed ->
                recognizing = false
                draftEdited = false
                draft = draftFrom(parsed, today, file.absolutePath)
            },
            onError = {
                recognizing = false
                if (keepOnFail) {
                    toast = "转过了，这次没认出来，先按原来的数字留着。"
                } else {
                    runCatching { file.delete() }
                    toast = "没认出来，换张清楚点的，或手动录入。"
                }
            }
        )
    }

    fun rotateDraftPhoto() {
        val path = draft?.photoPath ?: return
        val file = File(path)
        recognizing = true
        ocrPhase = OcrPhase.Quick
        scope.launch {
            val ok = withContext(Dispatchers.IO) { LabOcr.rotatePhotoClockwise(file) }
            if (!ok) {
                recognizing = false
                toast = "这张图转不动，换一张试试。"
                return@launch
            }
            photoTick++
            startRecognize(file, keepOnFail = true, probe = false)
        }
    }

    val takeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingPhoto
        pendingPhoto = null
        if (ok && f != null) startRecognize(f) else f?.let { runCatching { it.delete() } }
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { copyIntoCheckupDir(context, uri) }.getOrNull()
            }
            if (file == null) toast = "读不到这张图。" else startRecognize(file)
        }
    }

    fun launchCamera() {
        val file = newCheckupPhoto(context)
        pendingPhoto = file
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        takeLauncher.launch(uri)
    }

    fun saveDraft() {
        val d = draft ?: return
        val rows = d.rows.filter { it.text.isNotBlank() }
        if (rows.isEmpty()) {
            toast = "还一项都没填。"
            return
        }
        // 病载检测下限是 20：低于 20 的精确值不存在（报告只会写 <20 / 未检出）。
        // 手动录入已在编辑框拦一次，这里兜底拦 OCR 识别出的 19 之类直接存。
        val badViral = rows.firstOrNull { it.metric.key == "viral_load" && (it.num ?: 100.0) < 20.0 }
        if (badViral != null) {
            toast = "病载 ${badViral.text} 低于检测下限，请改成 <20 或 未检出。"
            return
        }
        scope.launch {
            withContext(Dispatchers.IO) {
                dao.save(
                    CheckupRecord(
                        date = d.date.toString(),
                        institution = d.institution.trim(),
                        photoPath = d.photoPath
                    ),
                    rows.map {
                        CheckupValue(
                            recordId = 0,
                            metricKey = it.metric.key,
                            valueNum = it.num,
                            valueText = it.text.trim(),
                            unit = it.unit,
                            refLow = it.refLow,
                            refHigh = it.refHigh,
                            refText = it.refText,
                            abnormal = it.abnormal,
                            pending = it.pending
                        )
                    }
                )
            }
            draft = null
            draftEdited = false
            toast = "已存好，可以在趋势里回看。"
        }
    }

    fun pickDate(initial: LocalDate, onPick: (LocalDate) -> Unit) {
        DatePickerDialog(
            context,
            { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) },
            initial.year, initial.monthValue - 1, initial.dayOfMonth
        ).show()
    }

    fun setNext(date: LocalDate, items: String) {
        CheckupMeta.setNext(context, date, items)
        CheckupReminder.schedule(context)
        tick++
        showNext = false
        toast = "复查日已定，到那天早上 9 点提醒。"
    }

    BackHandler(enabled = draft != null || trendKey != null || detailId != null || allRecords) {
        when {
            draft != null -> discardDraft()
            trendKey != null -> trendKey = null
            detailId != null -> detailId = null
            else -> allRecords = false
        }
    }

    val trendMetric = trendKey?.let { Metrics.byKey(it) }
    val detailRecord = detailId?.let { id -> records.firstOrNull { it.id == id } }

    Box(Modifier.fillMaxSize()) {
        when {
            draft != null -> CheckupReview(
                draft = draft!!,
                photoTick = photoTick,
                onChange = {
                    draft = it
                    draftEdited = true
                },
                onBack = { discardDraft() },
                onSave = { saveDraft() },
                onPickDate = {
                    pickDate(draft!!.date) { picked ->
                        val d = draft
                        if (d != null) {
                            draft = d.copy(date = picked)
                            draftEdited = true
                        }
                    }
                },
                onEdit = { editing = it },
                onAddMissing = {
                    val d = draft
                    if (d != null) {
                        val byKey = d.rows.associateBy { it.metric.key }
                        draft = d.copy(rows = Metrics.all.map { m -> byKey[m.key] ?: emptyRow(m) })
                        draftEdited = true
                    }
                },
                onRotate = { if (draftEdited) askRotate = true else rotateDraftPhoto() }
            )

            trendMetric != null -> {
                if (trendMetric.group == MetricGroup.VIRAL) {
                    // 病毒学：病载 + CD4 合成一页，从病载或 CD4 进来都是这页
                    ViralTrend(
                        viral = seriesOf("viral_load", records, valuesByRecord),
                        cd4 = seriesOf("cd4", records, valuesByRecord),
                        nextDate = nextDate,
                        onBack = { trendKey = null }
                    )
                } else {
                    CheckupTrend(
                        metric = trendMetric,
                        series = seriesOf(trendMetric.key, records, valuesByRecord),
                        nextDate = nextDate,
                        onBack = { trendKey = null }
                    )
                }
            }

            allRecords && detailRecord == null -> CheckupAllRecords(
                records = records,
                valuesByRecord = valuesByRecord,
                onBack = { allRecords = false },
                onDetail = { detailId = it }
            )

            detailRecord != null -> CheckupDetail(
                record = detailRecord,
                values = valuesByRecord[detailRecord.id].orEmpty(),
                nextDate = nextDate,
                onBack = { detailId = null },
                onTrend = { trendKey = it },
                onDelete = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            detailRecord.photoPath?.let { p -> runCatching { File(p).delete() } }
                            dao.delete(detailRecord)
                        }
                        detailId = null
                        toast = "这次记录已删除。"
                    }
                }
            )

            else -> CheckupHome(
                today = today,
                records = records,
                valuesByRecord = valuesByRecord,
                nextDate = nextDate,
                nextItems = nextItems,
                onDetail = { detailId = it },
                onCamera = { launchCamera() },
                onGallery = { galleryLauncher.launch("image/*") },
                onManual = { draft = manualDraft(today) },
                onTrend = { trendKey = it },
                onAll = { allRecords = true },
                onSetNext = { showNext = true }
            )
        }

        if (recognizing) {
            Box(
                Modifier.fillMaxSize().background(Ink.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Paper)
                        .padding(horizontal = 26.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        if (ocrPhase == OcrPhase.Probing) "图有点歪，换个方向再看一次"
                        else "正在看照片",
                        fontSize = 16.sp, fontWeight = FontWeight.Black, color = Ink
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("照片不会离开这台手机。", fontSize = 12.sp, color = Mid)
                }
            }
        }

        ToastBar(toast)
    }

    if (showNext) {
        NextCheckupSheet(
            today = today,
            initialDate = nextDate,
            initialItems = nextItems,
            onDismiss = { showNext = false },
            onSave = { date, items -> setNext(date, items) },
            onClear = {
                CheckupMeta.setNext(context, null, "")
                CheckupReminder.schedule(context)
                tick++
                showNext = false
                toast = "复查提醒已取消。"
            }
        )
    }

    if (askRotate) {
        RotateConfirmSheet(
            onDismiss = { askRotate = false },
            onRotate = {
                askRotate = false
                rotateDraftPhoto()
            }
        )
    }

    editing?.let { idx ->
        val row = draft?.rows?.getOrNull(idx)
        if (row != null) {
            EditValueSheet(
                row = row,
                onDismiss = { editing = null },
                onApply = { text ->
                    val d = draft
                    if (d != null) {
                        draft = d.copy(
                            rows = d.rows.toMutableList().also { it[idx] = row.copy(text = text, pending = false) }
                        )
                        draftEdited = true
                    }
                    editing = null
                }
            )
        }
    }
}

@Composable
private fun CheckupHome(
    today: LocalDate,
    records: List<CheckupRecord>,
    valuesByRecord: Map<Long, List<CheckupValue>>,
    nextDate: LocalDate?,
    nextItems: String,
    onDetail: (Long) -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onManual: () -> Unit,
    onTrend: (String) -> Unit,
    onAll: () -> Unit,
    onSetNext: () -> Unit,
) {
    val latest = records.firstOrNull()
    val latestValues = latest?.let { valuesByRecord[it.id].orEmpty() } ?: emptyList()
    val latestDate = latest?.let { runCatching { LocalDate.parse(it.date) }.getOrNull() }

    val changes = remember(records, valuesByRecord) { groupChanges(records, valuesByRecord) }

    Column(Modifier.fillMaxSize()) {
        // 下次复查只在这里显示一次：标题即入口，点整块去改，不再单独占一张卡
        Column(
            Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { onSetNext() }
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "体检 · 随访", modifier = Modifier.weight(1f),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 2.sp
                )
                Text(
                    if (nextDate == null) "去定" else "改",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Sugar
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (nextDate != null) "下一站，${md(nextDate)}" else "下一站，还没定",
                fontSize = 26.sp, fontWeight = FontWeight.Black, color = Ink
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    nextDate == null -> "拍一张化验单，自动认指标；先把下次复查日定下来也行。"
                    else -> {
                        val days = ChronoUnit.DAYS.between(today, nextDate).toInt()
                        val head = when {
                            days > 0 -> "还有 $days 天。"
                            days == 0 -> "就是今天。"
                            else -> "日子过了，记得改一个。"
                        }
                        head + if (nextItems.isNotBlank()) "要查：$nextItems" else "到那天早上 9 点提醒一次。"
                    }
                },
                fontSize = 13.sp, color = Mid, lineHeight = 20.sp
            )
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 14.dp)
        ) {
            if (latestDate == null) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)
                        .padding(16.dp)
                ) {
                    Column {
                        Text("还没有归档过报告", fontSize = 16.sp, fontWeight = FontWeight.Black, color = Ink)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "拍一张化验单，本机识别，核对后保存。照片不会离开这台手机。",
                            fontSize = 12.sp, color = Mid, lineHeight = 19.sp
                        )
                    }
                }
            } else {
                val abn = latestValues.count { it.abnormal }
                Box(
                    // 最近一次报告是提示性卡片，和记录页「漏服之后」同一套浅暖底
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Sugar.copy(alpha = 0.07f))
                        .clickable { onDetail(latest!!.id) }
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "最近一次 · ${latest!!.institution.ifBlank { "体检" }}",
                                modifier = Modifier.weight(1f),
                                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SugarDeep
                            )
                            Text("看记录", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SugarDeep)
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            "${md(latestDate)} · ${latestValues.count { it.valueText.isNotBlank() }} 项",
                            fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            when {
                                abn > 0 -> "$abn 项在参考范围外，记录里标了红"
                                else -> "都在参考范围里"
                            },
                            fontSize = 11.5.sp, color = if (abn > 0) SugarDeep else Mid
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                ChangeCard(changes, onTrend)
            }

            Spacer(Modifier.height(12.dp))
            InkButton("拍报告，自动填写", container = Navy) { onCamera() }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp)
            ) {
                LinkText("从相册选一张") { onGallery() }
                LinkText("手动录入") { onManual() }
            }

            if (records.size > 1) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            "更早的记录", modifier = Modifier.padding(top = 8.dp),
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                        )
                        // 主页只留最近一条更早记录，其余进「全部记录」
                        val r = records[1]
                        val vals = valuesByRecord[r.id].orEmpty()
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { onDetail(r.id) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                runCatching { mdShort(LocalDate.parse(r.date)) }.getOrDefault(r.date),
                                fontSize = 12.5.sp, color = Mid, modifier = Modifier.width(52.dp)
                            )
                            Text(
                                r.institution.ifBlank { "体检" },
                                fontSize = 13.sp, color = Ink, modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${vals.count { it.valueText.isNotBlank() }} 项",
                                fontSize = 11.5.sp, color = Mid
                            )
                            Text("›", fontSize = 14.sp, color = Faint, modifier = Modifier.padding(start = 8.dp))
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x141D1D1A)))
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { onAll() }
                                .padding(vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "全部 ${records.size} 次", modifier = Modifier.weight(1f),
                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink
                            )
                            Text("›", fontSize = 14.sp, color = Faint)
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "照片只留在本机，不进备份；数值和复查日期会随加密备份一起走。",
                modifier = Modifier.padding(horizontal = 4.dp),
                fontSize = 10.5.sp, color = Mid, lineHeight = 17.sp
            )
            Spacer(Modifier.height(18.dp))
        }
    }
}

// 项目 · 上次 → 这次：每组一行（上行组名 + 标记，下行日期与值），点行进趋势
@Composable
private fun ChangeCard(changes: List<GroupChange>, onTrend: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text(
                "项目 · 上次 → 这次", modifier = Modifier.padding(top = 8.dp),
                fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
            )
            changes.forEachIndexed { idx, c ->
                if (idx > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x0D1D1D1A)))
                val clickable = c.metric != null
                Column(
                    Modifier.fillMaxWidth()
                        .then(
                            if (clickable) Modifier.clickable { onTrend(c.metric!!.key) }
                            else Modifier
                        )
                        .padding(vertical = 10.dp)
                ) {
                    // 上行：组名（+ 同组其他异常提示），行尾标记与箭头
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            c.group.label,
                            fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink
                        )
                        if (c.extraAbn > 0) {
                            Spacer(Modifier.width(6.dp))
                            Box(Modifier.size(5.dp).clip(CircleShape).background(Miss))
                            Spacer(Modifier.width(4.dp))
                            Text("另 ${c.extraAbn} 项", fontSize = 10.sp, color = SugarDeep)
                        }
                        Spacer(Modifier.weight(1f))
                        if (c.mark != null) {
                            Text(
                                c.mark,
                                fontSize = 14.sp, fontWeight = FontWeight.Black,
                                color = if (c.warn) Miss else Green
                            )
                            if (clickable) Spacer(Modifier.width(4.dp))
                        }
                        if (clickable) Text("›", fontSize = 14.sp, color = Faint)
                    }
                    Spacer(Modifier.height(3.dp))
                    // 下行：指标名 + 两个日期与值
                    if (c.metric == null) {
                        Text("还没记录", fontSize = 11.5.sp, color = Faint)
                    } else {
                        Text(changeLine(c), lineHeight = 18.sp)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

// 全部记录：完整时间线目录，点进详情
@Composable
private fun CheckupAllRecords(
    records: List<CheckupRecord>,
    valuesByRecord: Map<Long, List<CheckupValue>>,
    onBack: () -> Unit,
    onDetail: (Long) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        SubHeader("全部记录", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 4.dp)
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "${records.size} 次体检",
                    fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink
                )
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    records.forEach { r ->
                        val vals = valuesByRecord[r.id].orEmpty()
                        val abn = vals.count { it.abnormal }
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { onDetail(r.id) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                runCatching { mdShort(LocalDate.parse(r.date)) }.getOrDefault(r.date),
                                fontSize = 13.sp, color = Ink, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(56.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(r.institution.ifBlank { "体检" }, fontSize = 13.sp, color = Ink)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    buildString {
                                        append("${vals.count { it.valueText.isNotBlank() }} 项")
                                        if (abn > 0) append(" · $abn 项异常")
                                    },
                                    fontSize = 11.sp,
                                    color = if (abn > 0) SugarDeep else Mid
                                )
                            }
                            Text("›", fontSize = 15.sp, color = Faint)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LinkText(text: String, onClick: () -> Unit) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink
    )
}

// 共用的子页抬头：‹ 返回 + 居中标识
@Composable
private fun SubHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 22.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "‹",
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onBack)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink
        )
        Text(
            title, modifier = Modifier.weight(1f),
            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid,
            letterSpacing = 2.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.width(30.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckupDetail(
    record: CheckupRecord,
    values: List<CheckupValue>,
    nextDate: LocalDate?,
    onBack: () -> Unit,
    onTrend: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val date = runCatching { LocalDate.parse(record.date) }.getOrNull()
    val abn = values.count { it.abnormal }
    var confirm by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(false) }
    val photoPath = record.photoPath
    val bitmap = rememberBitmap(photoPath)
    val groups = remember(values) {
        MetricGroup.values().map { g -> g to values.filter { v -> Metrics.byKey(v.metricKey)?.group == g } }
            .filter { it.second.isNotEmpty() }
    }

    Column(Modifier.fillMaxSize()) {
        SubHeader("体检记录", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 4.dp)
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (date != null) "${md(date)} · ${values.count { it.valueText.isNotBlank() }} 项" else record.date,
                    fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        append(record.institution.ifBlank { "没写机构" })
                        if (abn > 0) append(" · $abn 项在参考范围外") else append(" · 都在参考范围里")
                    },
                    fontSize = 12.5.sp, color = if (abn > 0) Miss else Mid
                )
            }
            Spacer(Modifier.height(12.dp))

            groups.forEach { (g, vals) ->
                Text(
                    g.label,
                    modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 5.dp),
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                )
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
                    Column {
                        vals.forEach { v ->
                            val metric = Metrics.byKey(v.metricKey) ?: return@forEach
                            val dir = directionOf(v)
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { onTrend(metric.key) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(metric.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                                        if (v.pending) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                "待确认",
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(Color(0x1AAD5A22))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                                fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = Sugar
                                            )
                                        }
                                    }
                                    if (v.refText.isNotBlank()) {
                                        Spacer(Modifier.height(1.dp))
                                        Text("参考 ${v.refText}", fontSize = 10.5.sp, color = Faint)
                                    }
                                }
                                Text(
                                    valueWithUnit(v),
                                    fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                    color = if (v.abnormal) Miss else Ink
                                )
                                if (dir != null) {
                                    Spacer(Modifier.width(5.dp))
                                    Text(dir, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Miss)
                                }
                                Text("›", fontSize = 15.sp, color = Faint, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                }
            }

            if (bitmap != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "原始报告 · 点开看大图",
                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                )
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { zoom = true },
                    contentScale = ContentScale.Crop
                )
            } else {
                // 手动录入没有照片；从备份恢复的也没有（照片不进备份）
                Spacer(Modifier.height(12.dp))
                Text(
                    "没有照片 · 手动录入或从备份恢复",
                    modifier = Modifier.padding(start = 4.dp),
                    fontSize = 11.sp, color = Faint
                )
            }

            if (nextDate != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "下次复查 · ${md(nextDate)}",
                    modifier = Modifier.padding(start = 4.dp),
                    fontSize = 11.5.sp, color = Mid
                )
            }

            Spacer(Modifier.height(18.dp))
            Text(
                "删除这次记录",
                modifier = Modifier
                    .padding(start = 4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { confirm = true }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Miss
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirm) {
        ModalBottomSheet(
            onDismissRequest = { confirm = false },
            containerColor = Paper,
            contentColor = Ink,
            dragHandle = { SheetHandle() }
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 30.dp)) {
                Text("删除这次体检记录？", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
                Spacer(Modifier.height(8.dp))
                Text(
                    "数值和照片会一起删掉，删了找不回。服药记录不受影响。",
                    fontSize = 13.sp, color = Mid, lineHeight = 20.sp
                )
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color(0x331D1D1A), RoundedCornerShape(10.dp))
                            .clickable { confirm = false }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("留着", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Miss)
                            .clickable {
                                confirm = false
                                onDelete()
                            }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("删除", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0))
                    }
                }
            }
        }
    }

    if (zoom) {
        Dialog(
            onDismissRequest = { zoom = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xF21D1D1A))
                    .clickable { zoom = false },
                contentAlignment = Alignment.Center
            ) {
                bitmap?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth(),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckupTrend(
    metric: Metric,
    series: List<Pair<LocalDate, CheckupValue>>,
    nextDate: LocalDate?,
    onBack: () -> Unit,
) {
    val points = series.mapNotNull { (d, v) -> v.valueNum?.let { d to it } }
    val latest = series.lastOrNull()
    val refText = series.lastOrNull { it.second.refText.isNotBlank() }?.second?.refText ?: metric.defaultRef

    Column(Modifier.fillMaxSize()) {
        SubHeader("${metric.label} · 趋势", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 4.dp)
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Spacer(Modifier.height(8.dp))
                Text(metric.label, fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "参考 $refText · ${series.size} 次记录",
                    fontSize = 12.5.sp, color = Mid
                )
            }
            Spacer(Modifier.height(12.dp))

            if (metric.kind == MetricKind.NUMBER && points.size >= 2) {
                TrendChart(points, series.firstNotNullOfOrNull { it.second.refLow }, series.firstNotNullOfOrNull { it.second.refHigh })
            } else if (metric.kind == MetricKind.NUMBER) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)) {
                    Text(
                        if (points.isEmpty()) "还没有数值，等下次报告。" else "现在只有一次，连线要等下一次报告。",
                        fontSize = 12.5.sp, color = Mid
                    )
                }
            } else {
                // 定性项（尿蛋白 / T-SPOT / 胸片）：不画折线，列历次文字值
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            "历次记录", modifier = Modifier.padding(top = 8.dp),
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                        )
                        series.reversed().forEach { (d, v) ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(md(d), fontSize = 12.5.sp, color = Mid, modifier = Modifier.weight(1f))
                                Text(
                                    v.valueText,
                                    fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
                                    color = if (v.abnormal) Miss else Ink
                                )
                            }
                        }
                    }
                }
            }

            if (latest != null) {
                Spacer(Modifier.height(12.dp))
                val prev = series.getOrNull(series.lastIndex - 1)
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)) {
                    Column {
                        Text("这次", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp)
                        Spacer(Modifier.height(5.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                latest.second.valueText,
                                fontSize = 28.sp, fontWeight = FontWeight.Black,
                                color = if (latest.second.abnormal) Miss else Ink
                            )
                            if (latest.second.unit.isNotBlank()) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    latest.second.unit, modifier = Modifier.padding(bottom = 4.dp),
                                    fontSize = 12.sp, color = Mid
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(md(latest.first), fontSize = 11.5.sp, color = Mid, modifier = Modifier.padding(bottom = 4.dp))
                        }
                        if (prev != null) {
                            Spacer(Modifier.height(6.dp))
                            val delta = if (latest.second.valueNum != null && prev.second.valueNum != null) {
                                latest.second.valueNum!! - prev.second.valueNum!!
                            } else null
                            Text(
                                buildString {
                                    append("上次 ${mdShort(prev.first)} 是 ${prev.second.valueText}")
                                    if (prev.second.unit.isNotBlank()) append(" ${prev.second.unit}")
                                    if (delta != null) {
                                        append(
                                            when {
                                                delta > 0 -> "，这次高 ${fmtNum(abs(delta))}"
                                                delta < 0 -> "，这次低 ${fmtNum(abs(delta))}"
                                                else -> "，和上次一样"
                                            }
                                        )
                                    }
                                },
                                fontSize = 12.sp, color = Mid, lineHeight = 19.sp
                            )
                        }
                    }
                }
            }

            // 定性项的历次值已在上面列过，这里只给数值项补「每次的记录」
            if (metric.kind == MetricKind.NUMBER) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            "每次的记录", modifier = Modifier.padding(top = 8.dp),
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                        )
                        if (series.isEmpty()) {
                            Text("还没有记录。", modifier = Modifier.padding(vertical = 10.dp), fontSize = 12.sp, color = Mid)
                        }
                        series.reversed().forEach { (d, v) ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(md(d), fontSize = 12.5.sp, color = Mid, modifier = Modifier.weight(1f))
                                if (v.pending) {
                                    Text(
                                        "待确认",
                                        modifier = Modifier.padding(end = 8.dp),
                                        fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Sugar
                                    )
                                }
                                Text(
                                    valueWithUnit(v),
                                    fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
                                    color = if (v.abnormal) Miss else Ink
                                )
                            }
                        }
                    }
                }
            }

            if (nextDate != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "下次复查 · ${md(nextDate)}",
                    modifier = Modifier.padding(horizontal = 4.dp),
                    fontSize = 11.5.sp, color = Mid
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TrendChart(
    points: List<Pair<LocalDate, Double>>,
    refLow: Double?,
    refHigh: Double?
) {
    val minV = points.minOf { it.second }
    val maxV = points.maxOf { it.second }
    val span = (maxV - minV).let { if (it < 1e-6) maxOf(1.0, maxV * 0.2) else it }
    val lo = minV - span * 0.15
    // 顶部留出数值标签的空间
    val hi = maxV + span * 0.42
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Ink)

    // 自适应：记录少时铺满宽度；记录多了按每条最小间距把图撑宽、横向滑动，
    // 不硬挤（同一项指标随访几年下来也会有十几二十次）。
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        val edge = 8.dp
        val minSlot = 56.dp
        val gaps = (points.size - 1).coerceAtLeast(1)
        val needed = edge * 2 + minSlot * gaps
        val chartWidth = if (needed > maxWidth) needed else maxWidth
        // 初始停在最右：打开先看最近一次，早期的往左滑
        val scrollState = rememberScrollState(initial = Int.MAX_VALUE)

        // 图 + X 轴一起横向滑动，保持对齐
        Column(Modifier.fillMaxWidth().horizontalScroll(scrollState)) {
            Canvas(Modifier.width(chartWidth).height(160.dp)) {
                val left = edge.toPx()
                val right = size.width - edge.toPx()
                val top = 4.dp.toPx()
                val bottom = size.height - 6.dp.toPx()
                fun y(v: Double): Float = bottom - ((v - lo) / (hi - lo)).toFloat() * (bottom - top)
                fun x(i: Int): Float =
                    if (points.size == 1) (left + right) / 2
                    else left + (right - left) * i / (points.size - 1)

                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                refHigh?.let {
                    if (it in lo..hi) drawLine(
                        Color(0x555E7A57), Offset(left, y(it)), Offset(right, y(it)),
                        1.dp.toPx(), pathEffect = dash
                    )
                }
                refLow?.let {
                    if (it in lo..hi) drawLine(
                        Color(0x555E7A57), Offset(left, y(it)), Offset(right, y(it)),
                        1.dp.toPx(), pathEffect = dash
                    )
                }

                // 平滑曲线：Catmull-Rom 转三次贝塞尔，曲线穿过每个数据点
                if (points.size >= 2) {
                    val path = Path()
                    path.moveTo(x(0), y(points[0].second))
                    for (i in 0 until points.size - 1) {
                        val p0 = points[maxOf(i - 1, 0)].second
                        val p1 = points[i].second
                        val p2 = points[i + 1].second
                        val p3 = points[minOf(i + 2, points.lastIndex)].second
                        val c1x = x(i) + (x(i + 1) - x(i)) / 3f
                        val c1y = y(p1) + (y(p2) - y(p0)) / 6f
                        val c2x = x(i + 1) - (x(i + 1) - x(i)) / 3f
                        val c2y = y(p2) - (y(p3) - y(p1)) / 6f
                        path.cubicTo(c1x, c1y, c2x, c2y, x(i + 1), y(p2))
                    }
                    drawPath(path, Sugar, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                }

                points.forEachIndexed { i, p ->
                    val cx = x(i)
                    val cy = y(p.second)
                    if (i == points.lastIndex) drawCircle(SugarDeep, 5.dp.toPx(), Offset(cx, cy))
                    else drawCircle(Sugar, 3.5.dp.toPx(), Offset(cx, cy))
                    // 数值标签压在点上方
                    val layout = measurer.measure(AnnotatedString(fmtNum(p.second)), labelStyle)
                    val lx = (cx - layout.size.width / 2f)
                        .coerceIn(0f, size.width - layout.size.width)
                    val ly = (cy - layout.size.height - 6.dp.toPx()).coerceAtLeast(0f)
                    drawText(layout, topLeft = Offset(lx, ly))
                }
                drawLine(Color(0x1A1D1D1A), Offset(left, bottom), Offset(right, bottom), 1.dp.toPx())
            }
            // 共用 X 轴：首尾日期
            Row(Modifier.width(chartWidth).padding(horizontal = edge).padding(top = 5.dp)) {
                Text(mdShort(points.first().first), fontSize = 10.5.sp, color = Faint)
                Spacer(Modifier.weight(1f))
                Text(mdShort(points.last().first), fontSize = 10.5.sp, color = Faint)
            }
        }
    }
}

// 病毒学趋势：一页看完病载 + CD4。上半病载折线（琥珀），下半 CD4 柱状（深蓝），
// 共用时间 X 轴、都不画 Y 轴；每点每柱顶标数值，下方三列表兜底。两指标日期可能不齐，
// X 轴取并集，上下严格对齐，各画各的日子。
@Composable
private fun ViralTrend(
    viral: List<Pair<LocalDate, CheckupValue>>,
    cd4: List<Pair<LocalDate, CheckupValue>>,
    nextDate: LocalDate?,
    onBack: () -> Unit,
) {
    val viralPts = toViralPoints(viral)
    val cd4Pts = toCd4Points(cd4)
    val hasChart = viralPts.size >= 2 || cd4Pts.size >= 2

    // 表格行：日期并集，最新在上
    val allDates = (viral.map { it.first } + cd4.map { it.first }).distinct().sortedDescending()
    val viralByDate = viral.associate { it.first to it.second }
    val cd4ByDate = cd4.associate { it.first to it.second }

    Column(Modifier.fillMaxSize()) {
        SubHeader("病毒学 · 趋势", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 4.dp)
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Spacer(Modifier.height(8.dp))
                Text("病毒学", fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink)
                Spacer(Modifier.height(4.dp))
                Text("病载越低越好，CD4 越高越好 · ${allDates.size} 次记录", fontSize = 12.5.sp, color = Mid)
            }
            Spacer(Modifier.height(12.dp))

            if (hasChart) {
                ViralChart(viralPts, cd4Pts)
            } else {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)) {
                    Text(
                        if (viralPts.isEmpty() && cd4Pts.isEmpty()) "还没有数值，等下次报告。"
                        else "现在只有一次，连线要等下一次报告。",
                        fontSize = 12.5.sp, color = Mid
                    )
                }
            }

            // 记录表：时间 / 病载 / CD4
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(
                        "每次的记录", modifier = Modifier.padding(top = 8.dp),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text("时间", modifier = Modifier.weight(1.1f), fontSize = 10.5.sp, color = Faint)
                        Text("病载", modifier = Modifier.weight(1f), fontSize = 10.5.sp, color = Faint, textAlign = TextAlign.End)
                        Text("CD4", modifier = Modifier.weight(1f), fontSize = 10.5.sp, color = Faint, textAlign = TextAlign.End)
                    }
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(1.dp).background(Color(0x0D1D1D1A)))
                    allDates.forEach { d ->
                        val v = viralByDate[d]
                        val c = cd4ByDate[d]
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(md(d), modifier = Modifier.weight(1.1f), fontSize = 12.5.sp, color = Mid)
                            Text(
                                v?.valueText ?: "—",
                                modifier = Modifier.weight(1f),
                                fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                color = when {
                                    v == null -> Faint
                                    v.abnormal -> Miss
                                    else -> Ink
                                },
                                textAlign = TextAlign.End
                            )
                            Text(
                                c?.valueText ?: "—",
                                modifier = Modifier.weight(1f),
                                fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                color = when {
                                    c == null -> Faint
                                    c.abnormal -> Miss
                                    else -> Ink
                                },
                                textAlign = TextAlign.End
                            )
                        }
                    }
                    Text(
                        "病载 拷贝/mL · CD4 cells/μL",
                        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                        fontSize = 10.sp, color = Faint
                    )
                }
            }

            if (nextDate != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "下次复查 · ${md(nextDate)}",
                    modifier = Modifier.padding(horizontal = 4.dp),
                    fontSize = 11.5.sp, color = Mid
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// 上折线（病载）下柱状（CD4），共用 X 轴，不画 Y 轴
@Composable
private fun ViralChart(
    viral: List<ViralPoint>,
    cd4: List<Pair<LocalDate, Double>>
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Bold)

    // 按「第几次记录」等距排，不按真实日期间隔：化验间隔本就不均匀，
    // 挨得近的两次（如 5 天）按真实日期会重叠成一坨。上下两图共用这套索引，仍严格对齐。
    val allDates = (viral.map { it.date } + cd4.map { it.first }).distinct().sorted()
    val dateIndex = allDates.withIndex().associate { (i, d) -> d to i }
    val lastIndex = (allDates.size - 1).coerceAtLeast(1)

    // 病载：以 0 打底到最大值上方留白，保证「降下去」看得见
    val viralMax = (viral.maxOfOrNull { it.value } ?: 20.0).coerceAtLeast(20.0)
    val viralHi = viralMax * 1.3
    // CD4 柱：0 打底到最大值上方留白
    val cd4Max = (cd4.maxOfOrNull { it.second } ?: 1.0).coerceAtLeast(1.0)
    val cd4Hi = cd4Max * 1.18

    // 自适应：记录少时铺满宽度；记录多了按每条最小间距把图撑宽、横向滑动，
    // 不硬挤（化验随访几年下来会有十几二十次，固定宽度会挤成一坨）。
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)
    ) {
        val edge = 8.dp
        val minSlot = 56.dp
        val gaps = (allDates.size - 1).coerceAtLeast(1)
        val needed = edge * 2 + minSlot * gaps
        val chartWidth = if (needed > maxWidth) needed else maxWidth
        // 初始停在最右：打开先看最近一次化验，早期的往左滑。
        // Int.MAX_VALUE 会在测量出 maxValue 后被夹到最右端。
        val scrollState = rememberScrollState(initial = Int.MAX_VALUE)

        Column(Modifier.fillMaxWidth()) {
            // 图例（不随图横向滚动）
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (viral.isNotEmpty()) {
                    LegendDot(Sugar); Text(" 病载", fontSize = 10.5.sp, color = Mid)
                }
                if (viral.isNotEmpty() && cd4.isNotEmpty()) Spacer(Modifier.width(14.dp))
                if (cd4.isNotEmpty()) {
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(1.5.dp)).background(Navy))
                    Text(" CD4", fontSize = 10.5.sp, color = Mid)
                }
            }
            Spacer(Modifier.height(8.dp))

            // 图 + X 轴一起横向滑动，保持上下对齐
            Column(Modifier.fillMaxWidth().horizontalScroll(scrollState)) {
                Canvas(Modifier.width(chartWidth).height(248.dp)) {
                    val left = edge.toPx()
                    val right = size.width - edge.toPx()
                    // 上半（病载折线）与下半（CD4 柱）各占一块，中间留缝
                    val lineTop = 16.dp.toPx()
                    val lineBottom = size.height * 0.44f
                    val barTop = size.height * 0.54f
                    val barBottom = size.height - 16.dp.toPx()

                    fun xOf(date: LocalDate): Float {
                        val idx = dateIndex[date] ?: 0
                        return left + (idx.toFloat() / lastIndex) * (right - left)
                    }
                    fun yViral(v: Double): Float =
                        lineBottom - (v / viralHi).toFloat() * (lineBottom - lineTop)

                    // 病载检测线 20
                    if (viral.isNotEmpty()) {
                        val detY = yViral(20.0)
                        drawLine(
                            Color(0x55AD5A22), Offset(left, detY), Offset(right, detY),
                            1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 7f))
                        )
                        val t = measurer.measure(AnnotatedString("20"), labelStyle.copy(fontSize = 9.sp, color = Sugar))
                        drawText(t, topLeft = Offset(left, detY - t.size.height / 2f))
                    }

                    // 病载曲线
                    if (viral.size >= 2) {
                        drawPath(
                            smoothPath(viral.map { Offset(xOf(it.date), yViral(it.value)) }),
                            Sugar, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    viral.forEachIndexed { i, p ->
                        val cx = xOf(p.date)
                        val cy = yViral(p.value)
                        if (p.undetected) {
                            drawCircle(Sugar, 4.dp.toPx(), Offset(cx, cy), style = Stroke(width = 1.6.dp.toPx()))
                            val t = measurer.measure(AnnotatedString("测不到"), labelStyle.copy(fontSize = 9.sp, color = SugarDeep))
                            val lx = (cx - t.size.width / 2f).coerceIn(0f, size.width - t.size.width)
                            drawText(t, topLeft = Offset(lx, (cy + 6.dp.toPx())))
                        } else {
                            val last = i == viral.lastIndex
                            drawCircle(if (last) SugarDeep else Sugar, if (last) 5.dp.toPx() else 3.5.dp.toPx(), Offset(cx, cy))
                            val t = measurer.measure(AnnotatedString(fmtNum(p.value)), labelStyle.copy(color = Ink))
                            val lx = (cx - t.size.width / 2f).coerceIn(0f, size.width - t.size.width)
                            drawText(t, topLeft = Offset(lx, (cy - t.size.height - 5.dp.toPx()).coerceAtLeast(0f)))
                        }
                    }

                    // CD4 柱状
                    if (cd4.isNotEmpty()) {
                        // 柱宽按等距格子的一半留白，两根挨近的记录也不会贴住
                        val slot = (right - left) / lastIndex
                        val barW = minOf(26.dp.toPx(), slot * 0.5f)
                        cd4.forEach { (d, v) ->
                            val cx = xOf(d)
                            val h = (v / cd4Hi).toFloat() * (barBottom - barTop)
                            val topY = barBottom - h
                            drawRoundRect(
                                color = Navy,
                                topLeft = Offset(cx - barW / 2f, topY),
                                size = androidx.compose.ui.geometry.Size(barW, h),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
                            )
                            val t = measurer.measure(AnnotatedString(fmtNum(v)), labelStyle.copy(color = Navy))
                            val lx = (cx - t.size.width / 2f).coerceIn(0f, size.width - t.size.width)
                            drawText(t, topLeft = Offset(lx, (topY - t.size.height - 4.dp.toPx()).coerceAtLeast(0f)))
                        }
                    }

                    // 下基线
                    drawLine(Color(0x1A1D1D1A), Offset(left, barBottom), Offset(right, barBottom), 1.dp.toPx())
                }
                // 共用 X 轴：首尾日期
                Row(Modifier.width(chartWidth).padding(horizontal = edge)) {
                    Text(mdShort(allDates.first()), fontSize = 10.sp, color = Faint)
                    Spacer(Modifier.weight(1f))
                    Text(mdShort(allDates.last()), fontSize = 10.sp, color = Faint)
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color) {
    Box(Modifier.size(7.dp).clip(CircleShape).background(color))
}

@Composable
private fun CheckupReview(
    draft: Draft,
    photoTick: Int,
    onChange: (Draft) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onPickDate: () -> Unit,
    onEdit: (Int) -> Unit,
    onAddMissing: () -> Unit,
    onRotate: () -> Unit,
) {
    val groups = MetricGroup.values()
        .map { g -> g to draft.rows.filter { it.metric.group == g } }
        .filter { it.second.isNotEmpty() }

    Column(Modifier.fillMaxSize()) {
        SubHeader(if (draft.photoPath != null) "核对识别结果" else "手动录入", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (draft.photoPath != null) "数字看一遍" else "把这次的结果填上",
                    fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "拿不准的项目点了再改；没认出的可以补填。",
                    fontSize = 12.5.sp, color = Mid
                )
            }
            Spacer(Modifier.height(12.dp))

            if (draft.photoPath != null) {
                val thumb = rememberBitmap(draft.photoPath, photoTick)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(Paper),
                        contentAlignment = Alignment.Center
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Text("图", fontSize = 12.sp, color = Faint)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "拍的原图",
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink
                    )
                    Text(
                        "转一下",
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, Color(0x331D1D1A), RoundedCornerShape(6.dp))
                            .clickable(onClick = onRotate)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)) {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("日期", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid)
                            Spacer(Modifier.height(3.dp))
                            Text(draft.date.toString(), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Ink)
                        }
                        Text(
                            "改",
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onPickDate)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Sugar
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Field(draft.institution, "医院 / 机构", { onChange(draft.copy(institution = it)) })
                }
            }

            groups.forEach { (g, rows) ->
                Text(
                    g.label,
                    modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 5.dp),
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                )
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
                    Column {
                        rows.forEach { row ->
                            val idx = draft.rows.indexOfFirst { it.metric.key == row.metric.key }
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { onEdit(idx) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(row.metric.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                                        if (row.pending) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                "待确认",
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(Color(0x1AAD5A22))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                                fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = Sugar
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(1.dp))
                                    Text(
                                        "参考 ${row.refText}" + if (row.unit.isNotBlank()) " · ${row.unit}" else "",
                                        fontSize = 10.5.sp, color = Faint
                                    )
                                }
                                Text(
                                    if (row.text.isBlank()) "填入" else row.text,
                                    fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                    color = when {
                                        row.text.isBlank() -> Faint
                                        row.abnormal -> Miss
                                        else -> Ink
                                    }
                                )
                                if (row.abnormal) {
                                    Spacer(Modifier.width(4.dp))
                                    val num = row.num
                                    val low = row.refLow
                                    val high = row.refHigh
                                    Text(
                                        if (row.metric.kind == MetricKind.NUMBER) {
                                            when {
                                                num != null && low != null && num < low -> "↓"
                                                num != null && high != null && num > high -> "↑"
                                                else -> "!"
                                            }
                                        } else "!",
                                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Miss
                                    )
                                }
                                Text("›", fontSize = 15.sp, color = Faint, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                }
            }

            if (draft.rows.size < Metrics.all.size) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "补填没认出的项目",
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onAddMissing)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Sugar
                )
            }

            Spacer(Modifier.height(14.dp))
            InkButton(
                "保存这次记录",
                enabled = draft.rows.any { it.text.isNotBlank() },
                onClick = onSave
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "保存后照片和数字只留在这台手机里。",
                modifier = Modifier.padding(horizontal = 4.dp),
                fontSize = 10.5.sp, color = Faint
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RotateConfirmSheet(
    onDismiss: () -> Unit,
    onRotate: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 30.dp)) {
            Text("转了会重新识别", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(8.dp))
            Text(
                "已经改过的数字会按新方向再认一遍，改过的就不算数了。",
                fontSize = 13.sp, color = Mid, lineHeight = 20.sp
            )
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, Color(0x331D1D1A), RoundedCornerShape(10.dp))
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("算了", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Ink)
                        .clickable(onClick = onRotate)
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("转一下", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditValueSheet(
    row: DraftRow,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    var text by remember { mutableStateOf(row.text) }
    var choice by remember { mutableStateOf(if (row.metric.kind == MetricKind.CHOICE) row.text else "") }
    var error by remember { mutableStateOf<String?>(null) }

    // 病载检测下限 20：纯数字 1–19 不存在这种精确结果，报告只会写 <20 / 未检出。
    // 空着、写 <20 / 未检出、或 ≥20 都放行。
    fun viralTooLow(v: String): Boolean {
        val n = v.replace(",", "").trim().toDoubleOrNull() ?: return false
        return n in 0.0..19.999
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 30.dp)) {
            Text(row.metric.label, fontSize = 19.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(3.dp))
            Text(
                "参考 ${row.refText}" + if (row.unit.isNotBlank()) " · 单位 ${row.unit}" else "",
                fontSize = 12.sp, color = Mid
            )
            Spacer(Modifier.height(14.dp))

            if (row.metric.kind == MetricKind.NUMBER) {
                Field(text, "结果", { text = it; error = null }, keyboardType = KeyboardType.Decimal)
                Spacer(Modifier.height(6.dp))
                if (error != null) {
                    Text(error!!, fontSize = 10.5.sp, color = Miss)
                } else {
                    Text(
                        if (row.metric.key == "viral_load") "检测下限是 20；低于 20 请写 <20 或 未检出。"
                        else "留空表示这次没查。",
                        fontSize = 10.5.sp, color = Faint
                    )
                }
            } else {
                row.metric.choices.forEach { c ->
                    val active = choice == c
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) TodayFill else Color.Transparent)
                            .clickable { choice = if (active) "" else c }
                            .padding(horizontal = 10.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            c,
                            fontSize = 15.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) Green else Ink
                        )
                        Spacer(Modifier.weight(1f))
                        if (active) Text("✓", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Green)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, Color(0x331D1D1A), RoundedCornerShape(10.dp))
                        .clickable { onApply("") }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("清空", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Mid)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Ink)
                        .clickable {
                            if (row.metric.kind == MetricKind.NUMBER) {
                                if (row.metric.key == "viral_load" && viralTooLow(text)) {
                                    error = "病载不会低于 20，请写 <20 或 未检出。"
                                    return@clickable
                                }
                                onApply(text.trim())
                            } else {
                                onApply(choice)
                            }
                        }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("好", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NextCheckupSheet(
    today: LocalDate,
    initialDate: LocalDate?,
    initialItems: String,
    onDismiss: () -> Unit,
    onSave: (LocalDate, String) -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    var date by remember { mutableStateOf(initialDate ?: today.plusMonths(3)) }
    var items by remember { mutableStateOf(initialItems) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        contentColor = Ink,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 30.dp)) {
            Text("下次复查", fontSize = 19.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(4.dp))
            Text("到那天早上 9 点提醒一次，通知里不写病名。", fontSize = 12.sp, color = Mid)
            Spacer(Modifier.height(14.dp))

            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0x331D1D1A), RoundedCornerShape(10.dp))
                    .clickable {
                        val dialog = DatePickerDialog(
                            context,
                            { _, y, m, d -> date = LocalDate.of(y, m + 1, d) },
                            date.year, date.monthValue - 1, date.dayOfMonth
                        )
                        // 复查日只往后选：过去的日期排不出提醒
                        dialog.datePicker.minDate =
                            today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        dialog.show()
                    }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("复查日", fontSize = 13.sp, color = Mid, modifier = Modifier.weight(1f))
                Text(date.toString(), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("改", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Sugar, modifier = Modifier.padding(start = 10.dp))
            }
            Spacer(Modifier.height(10.dp))
            Field(items, "要查的项目（可不填）", { items = it })
            Spacer(Modifier.height(16.dp))
            InkButton("定下来") { onSave(date, items) }
            if (initialDate != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "取消复查提醒",
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onClear)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Miss
                )
            }
        }
    }
}

@Composable
private fun rememberBitmap(path: String?, version: Int = 0): Bitmap? {
    val bmp by produceState<Bitmap?>(initialValue = null, path, version) {
        value = if (path == null) null else withContext(Dispatchers.IO) {
            runCatching { decodeSampled(path) }.getOrNull()
        }
    }
    return bmp
}

// 手机原图动辄 12MP，按最长边 1800 采样，详情与放大都不糊也不占内存；
// 顺便按 EXIF 转正，「转一下」把像素转正后文件路径不变，靠 version 重新取样
private fun decodeSampled(path: String): Bitmap? = LabOcr.decodeUpright(path, 1800)
