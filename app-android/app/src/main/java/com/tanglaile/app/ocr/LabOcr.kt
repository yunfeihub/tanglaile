package com.tanglaile.app.ocr

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.tanglaile.app.data.Metric
import com.tanglaile.app.data.MetricKind
import com.tanglaile.app.data.Metrics
import java.io.File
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

// 本机识别：ML Kit 中文模型随包内置，照片不上传
object LabOcr {
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    fun recognize(
        context: Context,
        file: File,
        onDone: (ParsedReport) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val image = try {
            InputImage.fromFilePath(context, Uri.fromFile(file))
        } catch (e: Exception) {
            onError(e)
            return
        }
        recognizer.process(image)
            .addOnSuccessListener { text -> onDone(LabParser.parse(text.asTableRows())) }
            .addOnFailureListener { e -> onError(e) }
    }
}

// 化验单常是表格：ML Kit 会按列返回（先所有项目名，再所有结果）。
// 用每行的外接框把同一水平线上的格子拼回一行，再交给逐行解析。
private data class OcrCell(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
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
    return rows.joinToString("\n") { row ->
        row.sortedBy { it.left }.joinToString(" ") { it.text }
    }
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
        val values = Metrics.all.mapNotNull { parseMetric(it, lines) }
        return ParsedReport(date, institution, values, values.size, values.count { it.pending })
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

    private fun findInstitution(lines: List<String>): String {
        val marks = listOf("医院", "疾控", "疾病预防控制", "CDC", "门诊部", "检验中心", "卫生院", "医学检验")
        val line = lines.firstOrNull { l -> marks.any { l.contains(it) } } ?: return ""
        return line.trim().trim('：', ':', ' ', '\t').take(40)
    }

    private fun parseMetric(metric: Metric, lines: List<String>): ParsedValue? {
        // 同一指标可能命中多行（CD4 亚群表同时有百分比行与绝对值行），全部解析后挑最可信的一条
        val candidates = lines.mapIndexedNotNull { idx, rawLine ->
            // 项目名在窄栏里会折行：「天门冬氨酸氨」+「基转移酶」，拼起来才完整
            val nameLine = rawLine + continuationOf(lines, idx)
            if (!matchesAlias(nameLine, metric)) return@mapIndexedNotNull null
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
                    metric.defaultRef, pending = choice == null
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

    private fun parseNumeric(metric: Metric, stripped: String): ParsedValue {
        var rest = stripped
        var refLow: Double? = null
        var refHigh: Double? = null
        var refText = ""
        val unit = detectUnit(stripped) ?: metric.unit

        // CD4 亚群表一行两列：「24.35 27%-51% 484 414-1123」
        // = 百分比值 / 百分比参考 / 绝对值 / 绝对值参考。百分比值本身不带 %，
        // 所以连同它后面的百分比参考范围一起整段剥掉，剩下的才是绝对值。
        val percentColumn = Regex(
            """\d+(?:\.\d+)?\s+\d+(?:\.\d+)?\s*%\s*[-~～–—]\s*\d+(?:\.\d+)?\s*%"""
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

        // 参考范围：7–40 / ≥ 90 / ≤ 40
        val range = Regex("""(\d+(?:\.\d+)?)\s*[-~～–—]\s*(\d+(?:\.\d+)?)""").find(rest)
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
     * 拉丁短别名（CD4 / CREA / ALT / PLT）必须精确出现，模糊匹配会把试剂名「ACEA」
     * 认成 CREA；汉字名与长拉丁名（HIV-1 RNA、HIVRNA）允许 OCR 容错。
     */
    private fun canFuzzy(alias: String): Boolean =
        alias.any { it.code in 0x4E00..0x9FFF } || alias.filterNot { it.isDigit() }.length >= 5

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
        Regex("""[×xX]?\s*10\s*[\^⁹9]\s*/\s*L""").find(line)?.let { return "×10⁹/L" }
        return null
    }

    private fun fmt(v: Double?): String {
        if (v == null) return ""
        return if (v == v.toLong().toDouble()) v.toLong().toString()
        else "%.2f".format(v).trimEnd('0').trimEnd('.')
    }
}
