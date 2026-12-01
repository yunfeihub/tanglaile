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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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

    BackHandler(enabled = draft != null || trendKey != null || detailId != null) {
        when {
            draft != null -> discardDraft()
            trendKey != null -> trendKey = null
            else -> detailId = null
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

            trendMetric != null -> CheckupTrend(
                metric = trendMetric,
                series = seriesOf(trendMetric.key, records, valuesByRecord),
                nextDate = nextDate,
                onBack = { trendKey = null }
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
    onSetNext: () -> Unit,
) {
    val latest = records.firstOrNull()
    val latestValues = latest?.let { valuesByRecord[it.id].orEmpty() } ?: emptyList()
    val latestDate = latest?.let { runCatching { LocalDate.parse(it.date) }.getOrNull() }
    val preview = listOf("viral_load", "cd4", "alt").mapNotNull { key ->
        val v = latestValues.firstOrNull { it.metricKey == key && it.valueText.isNotBlank() } ?: return@mapNotNull null
        val m = Metrics.byKey(key) ?: return@mapNotNull null
        "${m.label} ${v.valueText}"
    }

    val groupInfo = remember(records, valuesByRecord) {
        MetricGroup.values().map { g ->
            val keys = Metrics.all.filter { it.group == g }.map { it.key }.toSet()
            val rec = records.firstOrNull { r ->
                valuesByRecord[r.id].orEmpty().any { it.metricKey in keys && it.valueText.isNotBlank() }
            }
            g to rec?.let { runCatching { LocalDate.parse(it.date) }.getOrNull() }
        }
    }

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
                        if (preview.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                preview.joinToString(" · "),
                                fontSize = 12.sp, color = Mid
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            InkButton("拍报告，自动填写", container = Navy) { onCamera() }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LinkText("从相册选一张") { onGallery() }
                LinkText("手动录入") { onManual() }
                LinkText("病载趋势") { onTrend("viral_load") }
            }

            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(
                        "项目 · 上次", modifier = Modifier.padding(top = 8.dp),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                    )
                    groupInfo.forEach { (g, last) ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                g.label, modifier = Modifier.weight(1f),
                                fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink
                            )
                            Text(
                                if (last == null) "还没记录" else "上次 ${mdShort(last)}",
                                fontSize = 11.5.sp, color = Mid
                            )
                        }
                    }
                }
            }

            if (records.size > 1) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            "更早的记录", modifier = Modifier.padding(top = 8.dp),
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid, letterSpacing = 1.5.sp
                        )
                        records.drop(1).forEach { r ->
                            val vals = valuesByRecord[r.id].orEmpty()
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { onDetail(r.id) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    r.date.replace("-", "-").let { iso ->
                                        runCatching { mdShort(LocalDate.parse(iso)) }.getOrDefault(iso)
                                    },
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
                                    .clickable(enabled = metric.kind == MetricKind.NUMBER) { onTrend(metric.key) }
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
                                if (metric.kind == MetricKind.NUMBER) {
                                    Text("›", fontSize = 15.sp, color = Faint, modifier = Modifier.padding(start = 8.dp))
                                }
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
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(top = 5.dp)) {
                    Text(mdShort(points.first().first), fontSize = 10.5.sp, color = Faint)
                    Spacer(Modifier.weight(1f))
                    Text(mdShort(points.last().first), fontSize = 10.5.sp, color = Faint)
                }
            } else if (metric.kind == MetricKind.NUMBER) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(16.dp)) {
                    Text(
                        if (points.isEmpty()) "还没有数值，等下次报告。" else "现在只有一次，连线要等下一次报告。",
                        fontSize = 12.5.sp, color = Mid
                    )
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
    val hi = maxV + span * 0.15

    Box(
        Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp)).background(Card)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val left = 4.dp.toPx()
            val right = size.width - 4.dp.toPx()
            val top = 6.dp.toPx()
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

            val path = Path()
            points.forEachIndexed { i, p ->
                if (i == 0) path.moveTo(x(i), y(p.second)) else path.lineTo(x(i), y(p.second))
            }
            drawPath(path, Sugar, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            points.forEachIndexed { i, p ->
                drawCircle(Sugar, 3.5.dp.toPx(), Offset(x(i), y(p.second)))
                if (i == points.lastIndex) drawCircle(SugarDeep, 5.dp.toPx(), Offset(x(i), y(p.second)))
            }
            drawLine(Color(0x1A1D1D1A), Offset(left, bottom), Offset(right, bottom), 1.dp.toPx())
        }
    }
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
                Field(text, "结果", { text = it }, keyboardType = KeyboardType.Decimal)
                Spacer(Modifier.height(6.dp))
                Text("低于检测下限可以写 <20；留空表示这次没查。", fontSize = 10.5.sp, color = Faint)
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
                            onApply(
                                if (row.metric.kind == MetricKind.NUMBER) text.trim() else choice
                            )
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
