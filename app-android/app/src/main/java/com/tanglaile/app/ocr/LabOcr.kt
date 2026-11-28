package com.tanglaile.app.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.tanglaile.app.data.Metric
import com.tanglaile.app.data.MetricGroup
import com.tanglaile.app.data.MetricKind
import com.tanglaile.app.data.Metrics
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max

data class ParsedValue(
    val key: String,
    val num: Double?,
    val text: String,
    val unit: String,
    val refLow: Double?,
    val refHigh: Double?,
    val refText: String,
    val pending: Boolean
)

data class ParsedReport(
    val date: LocalDate?,
    val institution: String,
    val values: List<ParsedValue>,
    val recognized: Int,
    val pending: Int
)

enum class OcrPhase { Quick, Probing }

// 本机识别：ML Kit 中文模型随包内置，照片不上传。
// 报告常被竖着拍（文字转了 90°/180°/270°）。实测 ML Kit 对四个方向都能把字认出来，
// 靠「认出几个项目」分不出方向；但它返回的行框形状会说：文字躺倒时每行都是竖长框。
// 所以先按 0° 认一遍——横框多就是横着放（再翻 180° 核对是不是倒放，倒放时数值会排到参考范围后面）；
// 竖框多就是躺倒了，另外三个方向各试一次，取分数最高的方向回全图重认，并把照片转正存回原文件。
object LabOcr {
    private const val FULL_MAX = 2400
    private const val PROBE_MAX = 1000
    private val main = Handler(Looper.getMainLooper())

    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private class OcrPick(val report: ParsedReport, val score: Int, val horizontal: Boolean)

    // probe = false：手动转过方向后按当前方向认，不再自动探测——
    // 自动探测定错方向时，重认会把用户刚转的方向又转回去
    fun recognize(
        file: File,
        onPhase: (OcrPhase) -> Unit,
        onDone: (ParsedReport) -> Unit,
        onError: (Throwable) -> Unit,
        probe: Boolean = true
    ) {
        post { onPhase(OcrPhase.Quick) }
        Thread({
            try {
                val upright = decodeUpright(file.absolutePath, FULL_MAX)
                    ?: throw IllegalStateException("decode failed")
                var best = recognizeBitmap(upright)
                var rotation = 0

                if (probe) {
                    // 横着放：只翻 180 核对正反，不算「换方向」，进度文案不动；
                    // 躺倒了：三个方向都试，这时才提示「图有点歪」
                    val candidates = if (best.horizontal) {
                        intArrayOf(180)
                    } else {
                        post { onPhase(OcrPhase.Probing) }
                        intArrayOf(90, 180, 270)
                    }
                    val small = decodeUpright(file.absolutePath, PROBE_MAX) ?: upright
                    for (deg in candidates) {
                        val turned = rotate(small, deg)
                        val pick = recognizeBitmap(turned)
                        turned.recycle()
                        // 平手不换方向：分数相同留在先试的方向，不白转一道
                        if (pick.score > best.score) {
                            best = pick
                            rotation = deg
                        }
                    }
                    if (small !== upright) small.recycle()
                }

                if (rotation != 0) {
                    // 探测用的是缩小图，定下方向后回全图再认一遍；全图反而更差时才用探测结果
                    val turned = rotate(upright, rotation)
                    val full = recognizeBitmap(turned)
                    if (full.score >= best.score) best = full
                    runCatching { writeUpright(file, turned) }
                    turned.recycle()
                }
                upright.recycle()

                if (best.report.values.isEmpty()) throw IllegalStateException("no values")
                val done = best.report
                post { onDone(done) }
            } catch (e: Throwable) {
                post { onError(e) }
            }
        }, "lab-ocr").start()
    }

    /** 核对页「转一下」：照片顺时针转 90° 后落回原文件 */
    fun rotatePhotoClockwise(file: File): Boolean {
        val upright = decodeUpright(file.absolutePath, FULL_MAX) ?: return false
        val turned = rotate(upright, 90)
        if (turned !== upright) upright.recycle()
        val ok = writeUpright(file, turned)
        turned.recycle()
        return ok
    }

    /** 按最长边采样解码，并按 EXIF 转正：相机把方向写在 EXIF 里，不转就永远认横向 */
    fun decodeUpright(path: String, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
        val src = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val orientation = runCatching {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val turned = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> rotate(src, 90)
            ExifInterface.ORIENTATION_ROTATE_180 -> rotate(src, 180)
            ExifInterface.ORIENTATION_ROTATE_270 -> rotate(src, 270)
            else -> src
        }
        if (turned !== src) src.recycle()
        return turned
    }

    private fun post(block: () -> Unit) = main.post(block)

    private fun recognizeBitmap(bitmap: Bitmap): OcrPick {
        val text = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
        val lines = text.textBlocks.flatMap { it.lines }
        val h = lines.count { l -> l.boundingBox?.let { it.width() > it.height() } == true }
        val v = lines.count { l -> l.boundingBox?.let { it.height() > it.width() } == true }
        val raw = text.asTableRows()
        val report = LabParser.parse(raw)
        return OcrPick(report, LabParser.orientationScore(raw, h, v), h > v)
    }

    private fun rotate(src: Bitmap, degrees: Int): Bitmap {
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    // 先写临时文件再换名，写到一半失败也不会毁掉原照片
    private fun writeUpright(file: File, src: Bitmap): Boolean {
        val tmp = File(file.absolutePath + ".tmp")
        val ok = runCatching {
            FileOutputStream(tmp).use { src.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }.getOrDefault(false) && tmp.length() > 0
        if (!ok) {
            tmp.delete()
            return false
        }
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) {
                tmp.delete()
                return false
            }
        }
        return true
    }
}

// 化验单常是表格：ML Kit 会按列返回（先所有项目名，再所有结果）。
// 用每行的外接框把同一水平线上的格子拼回一行，再交给逐行解析。
// 结果格整个没认出来时的占位：只剩项目 + 参考值两格，不能拿参考值当结果
private const val MISSING = "□"

internal data class OcrCell(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val cy: Int get() = (top + bottom) / 2
    val h: Int get() = bottom - top
}

private fun Text.asTableRows(): String {
    val cells = textBlocks.flatMap { block ->
        block.lines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            val t = line.text.trim()
            if (t.isEmpty()) null else OcrCell(t, box.left, box.top, box.right, box.bottom)
        }
    }
    // 一页里一个外接框都拿不到时不能整页丢空，退回块文本
    if (cells.isEmpty()) return textBlocks.joinToString("\n") { it.text }
    val rows = mutableListOf<MutableList<OcrCell>>()
    for (cell in cells.sortedBy { it.cy }) {
        val row = rows.lastOrNull { r ->
            val anchor = r.first()
            abs(anchor.cy - cell.cy) <= max(anchor.h, cell.h) / 2
        }
        if (row != null) row.add(cell) else rows.add(mutableListOf(cell))
    }
    val sorted = rows.map { it.sortedBy { c -> c.left } }
    val splitX = panelSplitX(sorted)
    val pageWidth = cells.maxOf { it.right } - cells.minOf { it.left }
    // 结果格常被漏认（尿检的「−」整个格子拿不到），只剩项目和参考值两格。
    // 第二格落在参考值列时补一个 □，让解析层知道「结果没认出来」，别把参考值当结果。
    val refXs = sorted.firstOrNull { row ->
        row.any { it.text.contains("检验结果") } &&
            row.any { it.text.contains("参考值") || it.text.contains("参考范围") }
    }?.filter { it.text.contains("参考值") || it.text.contains("参考范围") }?.map { it.left }.orEmpty()
    val out = mutableListOf<String>()
    fun emit(seg: List<OcrCell>): String {
        if (refXs.isNotEmpty() && seg.size == 2 &&
            refXs.any { abs(seg[1].left - it) <= pageWidth * 8 / 100 }
        ) {
            return "${seg[0].text} $MISSING ${seg[1].text}"
        }
        return seg.joinToString(" ") { it.text }
    }
    for (row in sorted) {
        if (splitX == null) {
            out += emit(row)
            continue
        }
        val left = row.filter { it.left < splitX }
        val right = row.filter { it.left >= splitX }
        if (left.isNotEmpty()) out += emit(left)
        if (right.isNotEmpty()) out += emit(right)
    }
    return out.joinToString("\n")
}

/**
 * 双栏版式的分栏线（血常规左右两栏、尿检干化学 / 镜检两张表并排）。
 * 两栏的数字会落到同一行，不切开会串——白细胞会取到右栏 MCV 的参考范围。
 * 靠表头行定位：表头里有「检验结果 + 参考值」，右栏的「代号 / 项目」列起点就是分栏线。
 * 单栏表头只有一个「项目名称」且靠左，取不到右栏锚点，就不切。
 */
internal fun panelSplitX(rows: List<List<OcrCell>>): Int? {
    val header = rows.firstOrNull { row ->
        val texts = row.map { it.text }
        texts.any { it.contains("检验结果") } &&
            texts.any { it.contains("参考值") || it.contains("参考范围") }
    } ?: return null
    val all = rows.flatten()
    val minLeft = all.minOf { it.left }
    val maxRight = all.maxOf { it.right }
    val mid = minLeft + (maxRight - minLeft) * 45 / 100
    val anchors = header.filter { it.text.contains("代号") || it.text.contains("项目") }
    return anchors.filter { it.left > mid }.minOfOrNull { it.left }
}

// 版式启发式：按指标别名找行，再抽结果 / 单位 / 参考范围；拿不准的标「待确认」，必须人工核对
object LabParser {
    private val DATE_RE = Regex("""(20\d{2})\s*[-/.年]\s*(\d{1,2})\s*[-/.月]\s*(\d{1,2})\s*日?""")
    private val FULL_DATE_RE = Regex("""20\d{2}\s*[-/.年]\s*\d{1,2}\s*[-/.月]\s*\d{1,2}\s*日?""")
    // 单位里的斜杠（mmol/L、U/L、cells/μL、mL/min）与分隔符
    private val UNIT_SLASH_RE = Regex("""[A-Za-zΑ-Ωα-ωμ]{1,6}/[A-Za-zμ]{1,4}\b""")

    fun parse(raw: String): ParsedReport {
        val lines = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val date = findDate(lines)
        val institution = findInstitution(lines)
        // 尿检报告里也有「白细胞 / 红细胞」，那是镜检计数（个/μL），不是血常规
        val urineDoc = lines.any { it.contains("尿") }
        val values = Metrics.all.mapNotNull { parseMetric(it, lines, urineDoc) }
        return ParsedReport(date, institution, values, values.size, values.count { it.pending })
    }

    private val TITLE_MARKS = listOf("医院", "报告单", "检验中心", "疾病预防控制", "门诊部", "卫生院")

    /**
     * 方向打分。ML Kit 对四个方向都能把字认出来，光看「认出几个项目」分不出方向：
     * 横框多就是横着放，竖框多就是躺倒。同样横着的两个候选（正放 / 倒放）里看抬头——
     * 每行按图片上的上下顺序排，医院的抬头行在页首才是正放，倒放时它会落到最后几行。
     * 少数单子没有抬头，退回「数值在参考范围之前」判断（倒放时参考范围会被念到前面）。
     * 顺序分权重小：抬头分 ±150 足以压过行数噪声，没有抬头时顺序分才起作用。
     */
    internal fun orientationScore(raw: String, horizontal: Int, vertical: Int): Int {
        val rows = raw.split('\n').filter { it.isNotBlank() }
        val titleRow = rows.indexOfFirst { r -> TITLE_MARKS.any { r.contains(it) } }
        val uprightBonus = when {
            titleRow < 0 -> 0
            titleRow * 3 < rows.size -> 150
            titleRow >= rows.size * 2 / 3 -> -150
            else -> 0
        }
        val sidewaysPenalty = if (horizontal > vertical) 0 else -400
        val valueFirst = Regex(
            """\d+(?:\.\d+)?\s*%?\s+\d+(?:\.\d+)?\s*%?\s*[-~～–—]\s*\d+(?:\.\d+)?"""
        ).findAll(raw).count()
        val refFirst = Regex(
            """\d+(?:\.\d+)?\s*[-~～–—]\s*\d+(?:\.\d+)?\s+\d+(?:\.\d+)?"""
        ).findAll(raw).count()
        return sidewaysPenalty + uprightBonus + valueFirst - refFirst
    }

    private fun findDate(lines: List<String>): LocalDate? {
        val preferred = lines.firstOrNull { l ->
            DATE_RE.containsMatchIn(l) && listOf("日期", "报告", "检验", "采样", "采集").any { l.contains(it) }
        }
        val line = preferred ?: lines.firstOrNull { DATE_RE.containsMatchIn(it) } ?: return null
        val m = DATE_RE.find(line) ?: return null
        return runCatching {
            LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }.getOrNull()
    }

    // 抬头行里常混着采样时间和「检验报告单」，只取机构名本身
    private val HOSPITAL_RE = Regex("""[一-龥]{2,14}医院(?:[(（][一-龥]{2,14}医院[)）])?""")
    private val CLINIC_RE = Regex(
        """[一-龥]{2,14}(?:疾病预防控制中心|疾控中心|卫生院|门诊部|检验中心|医学检验实验室)"""
    )

    private fun findInstitution(lines: List<String>): String {
        for (line in lines) {
            HOSPITAL_RE.find(line)?.let { return it.value }
            CLINIC_RE.find(line)?.let { return it.value }
        }
        val marks = listOf("医院", "疾控", "疾病预防控制", "CDC", "门诊部", "检验中心", "卫生院", "医学检验")
        val line = lines.firstOrNull { l -> marks.any { l.contains(it) } } ?: return ""
        return line.trim().trim('：', ':', ' ', '\t').take(40)
    }

    // 血常规里这些代号不是我们跟踪的指标：行首是它们就不是本行项目
    private val BLOCKED_CODES = setOf(
        "NEUT%", "NEUT", "LYMPH%", "LYMPH", "LMPH%", "LMPH", "MONO%", "MONO", "EO%", "EO",
        "BASO%", "BASO", "RBC", "MCV", "MCH", "MCHC", "RDW", "RDW-CV", "RDW-SD",
        "MPV", "PDW", "PCT", "P-LCR", "P-LCC", "HCT"
    )
    private val CODE_HEAD_RE = Regex("""^([A-Za-z][A-Za-z0-9%#+\-]*)""")
    private val CBC_UNIT_RE = Regex("""10\s*[\^⁹9°]\s*/\s*L|g/L""")

    private fun parseMetric(metric: Metric, lines: List<String>, urineDoc: Boolean): ParsedValue? {
        // 同一指标可能命中多行（CD4 亚群表同时有百分比行与绝对值行），全部解析后挑最可信的一条
        val candidates = lines.mapIndexedNotNull { idx, rawLine ->
            // 项目名在窄栏里会折行：「天门冬氨酸氨」+「基转移酶」，拼起来才完整
            val nameLine = rawLine + continuationOf(lines, idx)
            if (!matchesAlias(nameLine, metric)) return@mapIndexedNotNull null
            // 「平均血小板体积」里含「血小板」、「红细胞数」里能被错配到 CD4：行首代号是别的项目就不算
            val code = CODE_HEAD_RE.find(rawLine.trim())?.groupValues?.get(1)
            if (code != null && code in BLOCKED_CODES) return@mapIndexedNotNull null
            // 尿检报告的「白细胞 / 红细胞」是镜检计数，不是血常规
            if (metric.group == MetricGroup.CBC && urineDoc && !CBC_UNIT_RE.containsMatchIn(rawLine)) {
                return@mapIndexedNotNull null
            }
            val line = FULL_DATE_RE.replace(rawLine, " ")
            // 「尿素/肌酐 0.05」「CD3+CD4+/CD3+CD8+ 0.804」读出来的是比值，不是两侧任何一项
            if (isHeaderLine(line) || isRatioLine(line)) return@mapIndexedNotNull null
            val stripped = stripAliases(line, metric.aliases)
                // 淋巴细胞亚群行里的 CD3/CD4/CD8 编号会被当成结果数字，先抹掉
                .replace(Regex("""(?i)CD\s*\d+"""), " ")
            val percentRow = rawLine.contains("%") || rawLine.contains("百分比")
            val value = if (metric.kind == MetricKind.CHOICE) {
                val choice = matchChoice(stripped, metric.choices)
                ParsedValue(
                    metric.key, null, choice ?: "", "", null, null,
                    metric.defaultRef, pending = choice == null || rawLine.contains(MISSING)
                )
            } else {
                parseNumeric(metric, stripped)
            }
            // 代价越大越不可信：待确认 > 空值 > 百分比行 > 无数字
            val cost = (if (value.pending) 4 else 0) +
                (if (value.text.isEmpty()) 2 else 0) +
                (if (percentRow) 3 else 0) +
                (if (metric.kind == MetricKind.NUMBER && value.num == null && value.text.isEmpty()) 1 else 0)
            value to cost
        }
        return candidates.minByOrNull { it.second }?.first
    }

    /** 下一行是纯文字且很短，视为上一行项目名的折行续写（只用于匹配别名，不参与取值） */
    private fun continuationOf(lines: List<String>, idx: Int): String {
        val next = lines.getOrNull(idx + 1)?.trim().orEmpty()
        if (next.isEmpty() || next.length > 12 || next.any { it.isDigit() }) return ""
        return next
    }

    /**
     * 比值行（尿素/肌酐、CD3+CD4+/CD3+CD8+、谷草酶:谷丙酶）读出来的是比值，不是两侧任何一项。
     * 斜杠：左边是「+」（CD 标记）或斜杠两侧都是汉字，才是比值；「拷贝/mL」「×10⁹/L」「ml/min」
     * 左边汉字右边拉丁，是单位，不算比值。冒号：后面是数字（正常参考值:0.68）不算，是文字才算。
     */
    private fun isRatioLine(line: String): Boolean {
        for (i in line.indices) {
            val ch = line[i]
            if (ch == ':' || ch == '：') {
                val right = line.substring(i + 1).trimStart().firstOrNull() ?: continue
                if (!right.isDigit()) return true
                continue
            }
            if (ch != '/' && ch != '／') continue
            val left = line.getOrNull(i - 1) ?: continue
            if (left == '+') return true // CD3+CD4+/CD3+CD8+
            val right = line.substring(i + 1).trimStart().firstOrNull() ?: continue
            if (left.code in 0x4E00..0x9FFF && right.code in 0x4E00..0x9FFF) return true // 尿素/肌酐
        }
        return false
    }

    // ML Kit 会把小数点后断开：「6. 81」「4. 0-10. 0」。不合并的话 6.81 会读成 6
    private val DECIMAL_GAP_RE = Regex("""(?<=\d)\s*\.\s*(?=\d)""")

    private fun tighten(s: String): String = s.replace(DECIMAL_GAP_RE, ".")

    private fun parseNumeric(metric: Metric, stripped: String): ParsedValue {
        var rest = tighten(stripped)
        var refLow: Double? = null
        var refHigh: Double? = null
        var refText = ""
        val unit = detectUnit(stripped) ?: metric.unit

        // CD4 亚群表一行两列：「24.35 27%-51% 484 414-1123」
        // = 百分比值 / 百分比参考 / 绝对值 / 绝对值参考。百分比值本身不带 %，
        // 所以连同它后面的百分比参考范围一起整段剥掉，剩下的才是绝对值。
        val percentColumn = Regex(
            """\d+(?:\.\d+)?\s+\d+(?:\.\d+)?\s*%\s*[-~～–—一]{1,3}\s*\d+(?:\.\d+)?\s*%"""
        ).find(rest)
        if (percentColumn != null) rest = rest.replaceRange(percentColumn.range, " ")

        // 病载常写 TND / 目标未检出 / 低于检测下限：不是数字，但表示正常，不该标待确认
        if (metric.key == "viral_load") {
            val n = normalize(stripped)
            if (listOf("TND", "目标未检出", "未检出", "低于检测下限", "检测不到", "UNDETECTED")
                    .any { n.contains(it) }
            ) {
                return ParsedValue(metric.key, null, "未检出", unit, null, null, metric.defaultRef, false)
            }
        }

        // 参考范围：7–40 / ≥ 90 / ≤ 40。打印体常用双短横「4. 0--10. 0」，OCR 也会把破折号认成「一」
        val range = Regex("""(\d+(?:\.\d+)?)\s*[-~～–—一]{1,3}\s*(\d+(?:\.\d+)?)""").find(rest)
        if (range != null) {
            val low = range.groupValues[1].toDoubleOrNull()
            val high = range.groupValues[2].toDoubleOrNull()
            if (low != null && high != null && low < high && high < 100000) {
                refLow = low
                refHigh = high
                refText = "${fmt(low)}–${fmt(high)}"
                rest = rest.replaceRange(range.range, " ")
            }
        }
        if (refLow == null && refHigh == null) {
            Regex("""[≥>]\s*(\d+(?:\.\d+)?)""").find(rest)?.let {
                refLow = it.groupValues[1].toDoubleOrNull()
                refText = "≥ ${fmt(refLow)}"
                rest = rest.replaceRange(it.range, " ")
            }
        }

        // < 20 可能是结果（低于检测下限），也可能是参考上限：
        // 两个 <（结果和参考各一个）时前一个是结果；只有一个时看同一行还有没有别的数值
        val belows = Regex("""[<＜]\s*(\d+(?:\.\d+)?)""").findAll(rest).toList()
        var belowAsValue = false
        var belowValue: String? = null
        if (belows.size >= 2) {
            val valueMatch = belows.first()
            val refMatch = belows.last()
            refHigh = refMatch.groupValues[1].toDoubleOrNull()
            refText = "≤ ${fmt(refHigh)}"
            belowValue = valueMatch.groupValues[1]
            belowAsValue = true
            rest = rest
                .removeRange(refMatch.range.first, refMatch.range.last + 1)
                .removeRange(valueMatch.range.first, valueMatch.range.last + 1)
        } else if (belows.size == 1) {
            val below = belows.first()
            val restAfter = rest.replaceRange(below.range, " ")
            val others = Regex("""\d+(?:\.\d+)?""").findAll(restAfter).toList()
            if (others.isEmpty() && refLow == null && refHigh == null) {
                belowAsValue = true
                belowValue = below.groupValues[1]
            } else {
                refHigh = below.groupValues[1].toDoubleOrNull()
                refText = "≤ ${fmt(refHigh)}"
            }
            rest = restAfter
        }

        val numbers = Regex("""\d+(?:\.\d+)?""").findAll(rest).mapNotNull { it.value.toDoubleOrNull() }.toList()

        if (belowAsValue) {
            val n = belowValue
            return ParsedValue(
                metric.key, null, if (n != null) "<$n" else "", unit,
                null, null, if (refText.isEmpty()) metric.defaultRef else refText,
                pending = false
            )
        }

        val first = numbers.firstOrNull()
        if (first == null) {
            return ParsedValue(
                metric.key, null, "", unit,
                null, null, if (refText.isEmpty()) metric.defaultRef else refText,
                pending = true
            )
        }

        if (refText.isEmpty()) {
            // OCR 没读到参考范围时，用目录里的默认范围做提示
            val def = defaultRange(metric)
            refLow = def.first
            refHigh = def.second
            refText = metric.defaultRef
        }

        return ParsedValue(
            metric.key, first, fmt(first), unit, refLow, refHigh, refText, pending = false
        )
    }

    private fun defaultRange(metric: Metric): Pair<Double?, Double?> {
        val t = metric.defaultRef
        Regex("""(\d+(?:\.\d+)?)\s*[-–—]\s*(\d+(?:\.\d+)?)""").find(t)?.let {
            return it.groupValues[1].toDoubleOrNull() to it.groupValues[2].toDoubleOrNull()
        }
        Regex("""[≥>]\s*(\d+(?:\.\d+)?)""").find(t)?.let {
            return it.groupValues[1].toDoubleOrNull() to null
        }
        return null to null
    }

    private fun isHeaderLine(line: String): Boolean {
        val n = line.replace(" ", "")
        return n.contains("项目名称") || n.contains("参考范围") || n.contains("检验项目")
    }

    /**
     * 项目名匹配。名字里混着结果数字、单位与参考范围，所以先比精确出现，
     * 再用「按比例覆盖」兜底（容忍 OCR 错字与折行断字）。
     */
    private fun matchesAlias(nameLine: String, metric: Metric): Boolean {
        val n = normalize(nameLine)
        if (metric.aliases.any { n.contains(normalize(it)) }) return true
        // 名字里的数字全部忽略后再比一次（HIV-1 RNA → HIVRNA、病毒1型 → 病毒型）
        val nNoDigit = n.filterNot { it.isDigit() }
        if (metric.aliases.any { alias ->
                val a = normalize(alias).filterNot { it.isDigit() }
                canFuzzy(alias) && a.length >= 3 && nNoDigit.contains(a)
            }
        ) return true
        // 项目名被 OCR 认错时用参考范围反查：范围里的数字比汉字稳定得多
        if (refEcho(n, metric.defaultRef)) return true
        if (nNoDigit.length > 16) return false
        return metric.aliases.any { alias ->
            if (!canFuzzy(alias)) return@any false
            val a = normalize(alias).filterNot { it.isDigit() }
            // 首尾字必须对上，否则「直接胆红素」会被当成「总胆红素」
            a.isNotEmpty() && nNoDigit.contains(a.first()) && nNoDigit.contains(a.last()) &&
                aliasScore(nNoDigit, a) >= 0.75
        }
    }

    /**
     * 只有纯汉字别名允许模糊匹配。带拉丁字母的（CD4 / CREA / ALT / PLT / CD4细胞）
     * 必须精确出现——逐字模糊会把「RBC 红细胞数」配成 CD4细胞，把试剂名「ACEA」认成 CREA。
     */
    private fun canFuzzy(alias: String): Boolean = alias.all { it.code in 0x4E00..0x9FFF }

    /** 行里出现的参考范围是否就是该指标的默认参考范围（分隔符归一后整段比对） */
    private fun refEcho(text: String, defaultRef: String): Boolean {
        val ref = normalize(defaultRef).replace(Regex("""[–—~～]"""), "-")
        if (ref.none { it.isDigit() }) return false
        return text.replace(Regex("""[–—~～]"""), "-").contains(ref)
    }

    /** 别名里的字符按顺序出现在文本中的比例，容忍中间插字与个别错字 */
    private fun aliasScore(text: String, alias: String): Double {
        if (alias.isEmpty()) return 0.0
        var matched = 0
        var from = 0
        for (ch in alias) {
            val at = text.indexOf(ch, from)
            if (at >= 0) {
                matched++
                from = at + 1
            }
        }
        return matched.toDouble() / alias.length
    }

    private fun stripAliases(line: String, aliases: List<String>): String {
        var out = line
        for (a in aliases.sortedByDescending { it.length }) {
            val pattern = a.toCharArray().joinToString("""\s*""") { Regex.escape(it.toString()) }
            out = out.replace(Regex(pattern, RegexOption.IGNORE_CASE), " ")
        }
        return out
    }

    private fun normalize(s: String): String =
        s.replace(" ", "").replace("　", "").uppercase()

    private fun matchChoice(text: String, choices: List<String>): String? {
        val n = text.replace(" ", "")
        if (n.contains("未见异常") || n.contains("无异常")) return "正常"
        // 尿常规常用符号写结果：± / +− 弱阳性，+ ~ ++++ 阳性等级，− 阴性
        val weak = if (n.contains("弱阳") || n.contains("±") || n.contains("+-") || n.contains("+−")) "弱阳性(±)" else null
        if (weak != null && choices.contains(weak)) return weak
        val plus = Regex("""[1-4]\+""").find(n)?.value
            ?: Regex("""(?<![\d.])[+＋]{1,4}(?![\d.])""").find(n)?.let { "${it.value.length.coerceAtMost(4)}+" }
        if (plus != null && choices.contains(plus)) return plus
        if (choices.contains("阴性") && Regex("""(^|[^\d])[-−–—]($|[^\d])""").containsMatchIn(n)) return "阴性"
        for (c in choices.sortedByDescending { it.length }) {
            val hit = when (c) {
                "弱阳性(±)" -> n.contains("弱阳性") || n.contains("±")
                "阳性" -> n.contains("阳性")
                "阴性" -> n.contains("阴性")
                "异常" -> n.contains("异常")
                "正常" -> n.contains("正常")
                "未做" -> n.contains("未做") || n.contains("未查")
                else -> n.contains(c)
            }
            if (hit) return c
        }
        return null
    }

    private fun detectUnit(line: String): String? {
        val known = listOf(
            "拷贝/mL", "copies/mL", "cells/μL", "cells/ul", "U/L", "μmol/L", "umol/L",
            "mmol/L", "mL/min", "g/L"
        )
        known.firstOrNull { line.contains(it, ignoreCase = true) }?.let { return it }
        Regex("""[×xX]?\s*10\s*[\^⁹9°]\s*/\s*L""").find(line)?.let { return "×10⁹/L" }
        return null
    }

    private fun fmt(v: Double?): String {
        if (v == null) return ""
        return if (v == v.toLong().toDouble()) v.toLong().toString()
        else "%.2f".format(v).trimEnd('0').trimEnd('.')
    }
}
