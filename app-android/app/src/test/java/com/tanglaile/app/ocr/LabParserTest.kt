package com.tanglaile.app.ocr

import com.tanglaile.app.data.Metrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 化验单版式各异：这条样例覆盖数值 + 范围、低于检测下限、定性项与「未见异常」写法
class LabParserTest {

    private val sample = """
        XX市传染病医院 检验报告单
        姓名：张三 性别：男 年龄：30
        报告日期：2026-10-03
        采样日期：2026-10-02
        项目名称 结果 单位 参考范围
        HIV-RNA 病毒载量 <20 拷贝/mL <20
        CD4+ T淋巴细胞计数 462 cells/μL 410–1590
        丙氨酸氨基转移酶 ALT 62 U/L 7-40
        天门冬氨酸氨基转移酶 AST 28 U/L 13-35
        总胆红素 TBIL 15.2 μmol/L 3.4-20.5
        肌酐 CREA 88 μmol/L 57-97
        尿素 UREA 5.4 mmol/L 3.1-8.0
        eGFR 102 mL/min ≥90
        白细胞计数 WBC 6.1 ×10⁹/L 3.5-9.5
        血红蛋白 HGB 148 g/L 130-175
        血小板计数 PLT 210 ×10⁹/L 125-350
        尿蛋白 阴性
        尿潜血 阴性
        T-SPOT 阴性
        胸部X线 未见异常
    """.trimIndent()

    @Test
    fun parsesCommonReport() {
        val report = LabParser.parse(sample)
        val byKey = report.values.associateBy { it.key }

        assertEquals(LocalDate.of(2026, 10, 3), report.date)
        assertTrue(report.institution.contains("医院"))
        assertEquals("病载", Metrics.byKey("viral_load")!!.label)

        val viral = byKey["viral_load"]
        assertNotNull(viral)
        assertEquals("<20", viral!!.text)
        assertNull(viral.num)
        assertEquals("拷贝/mL", viral.unit)

        val cd4 = byKey["cd4"]
        assertNotNull(cd4)
        assertEquals(462.0, cd4!!.num!!, 0.001)
        assertEquals(410.0, cd4.refLow!!, 0.001)
        assertEquals(1590.0, cd4.refHigh!!, 0.001)

        val alt = byKey["alt"]
        assertNotNull(alt)
        assertEquals(62.0, alt!!.num!!, 0.001)
        assertEquals(40.0, alt.refHigh!!, 0.001)

        val egfr = byKey["egfr"]
        assertNotNull(egfr)
        assertEquals(102.0, egfr!!.num!!, 0.001)
        assertEquals(90.0, egfr.refLow!!, 0.001)
        assertNull(egfr.refHigh)

        val wbc = byKey["wbc"]
        assertNotNull(wbc)
        assertEquals("×10⁹/L", wbc!!.unit)

        assertEquals("阴性", byKey["urine_protein"]!!.text)
        assertEquals("阴性", byKey["urine_blood"]!!.text)
        assertEquals("阴性", byKey["tb_spot"]!!.text)
        assertEquals("正常", byKey["chest_xray"]!!.text)

        assertEquals(0, report.pending)
    }

    @Test
    fun belowDetectionWithSingleMarkerIsValue() {
        val report = LabParser.parse("病载 < 20 拷贝/mL")
        val viral = report.values.first { it.key == "viral_load" }
        assertEquals("<20", viral.text)
        assertFalse(viral.pending)
        assertEquals("< 20", viral.refText)
    }

    @Test
    fun valueOnlyLineStaysPendingNotGuessedHigh() {
        // 行里只有名字没有数字：不猜，标待确认
        val report = LabParser.parse("CD4+ 淋巴细胞")
        val cd4 = report.values.firstOrNull { it.key == "cd4" }
        assertNotNull(cd4)
        assertTrue(cd4!!.pending)
        assertEquals("", cd4.text)
    }

    @Test
    fun viralLoadNotDetectedIsNormalNotPending() {
        // 真实报告里病载常写「核酸定量 TND」，不是数字但表示正常
        for (raw in listOf(
            "HIV-1 RNA 核酸定量 TND 拷贝/mL <20",
            "人类免疫缺陷病毒1型核酸定量 目标未检出",
            "病毒载量 低于检测下限"
        )) {
            val report = LabParser.parse(raw)
            val viral = report.values.firstOrNull { it.key == "viral_load" }
            assertNotNull("未匹配: $raw", viral)
            assertFalse("不该标待确认: $raw", viral!!.pending)
            assertTrue("文案不符: ${viral.text}", viral.text.isNotEmpty())
        }
    }

    // 真机日志里的版式：正放时医院抬头在第一行，倒放时抬头落到最后几行
    private val uprightRaw =
        "枣庄市肿瘤医院检验报告单\n姓名:张三\nCD3+CD4+ 24.35 27%-51% 484 414-1123\n声明:结果供医生参考"
    private val flippedRaw =
        "声明:结果供医生参考\nCD3+CD4+ 24.35 27%-51% 484 414-1123\n姓名:张三\n枣庄市肿瘤医院检验报告单"
    // 没有抬头的单子退回数值顺序：正放「数值 参考范围」，倒放参考范围被念到前面
    private val noTitleRaw = "CD3+ 63.31 50%-84% 1259 770-2041\nCD3+CD4+ 24.35 27%-51% 484 414-1123"
    private val noTitleFlipped = "238-874 602 15%-44% 30.27 CD3+CD8+\n414-1123 484 27%-51% 24.35 CD3+CD4+"

    @Test
    fun orientationScorePrefersHorizontalRows() {
        // 躺倒时 ML Kit 把字认出来但每行都是竖长框：正放的比分必须高得多
        val upright = LabParser.orientationScore(uprightRaw, 55, 1)
        val sideways = LabParser.orientationScore(uprightRaw, 1, 56)
        assertTrue("$upright 应高于 $sideways", upright > sideways)
        assertTrue("形状分要压过顺序分", upright - sideways >= 400)
    }

    @Test
    fun orientationScorePrefersTitleAtTopWhenBothHorizontal() {
        // 正放和倒放都是横框，靠医院抬头在页首还是页尾分正反
        val upright = LabParser.orientationScore(uprightRaw, 55, 2)
        val flipped = LabParser.orientationScore(flippedRaw, 55, 2)
        assertTrue("$upright 应高于 $flipped", upright > flipped)
        assertTrue("抬头分要能压过行数与顺序噪声", upright - flipped >= 300)
    }

    @Test
    fun orientationScoreFallsBackToValueOrderWithoutTitle() {
        val upright = LabParser.orientationScore(noTitleRaw, 55, 2)
        val flipped = LabParser.orientationScore(noTitleFlipped, 55, 2)
        assertTrue("$upright 应高于 $flipped", upright > flipped)
    }

    @Test
    fun orientationScoreTiesKeepEarlierDirection() {
        // 完全平手时分数相等，调用方用严格大于比较，保留先试的方向（0° 优先）
        assertEquals(
            LabParser.orientationScore(uprightRaw, 30, 3),
            LabParser.orientationScore(uprightRaw, 30, 3)
        )
    }

    // 真机日志里的血常规版式：小数点后被断开、双短横范围、右栏与左栏被拼进同一行
    @Test
    fun decimalGapAndDoubleDashRange() {
        val report = LabParser.parse(
            """
            WBC 白细胞数 6. 81 4. 0-10. 0 10 9/L
            HGB 血红蛋白浓度 165 ↑ 120--160
            PLT 血小板数 229 100-300 10 9/L
            """.trimIndent()
        )
        val byKey = report.values.associateBy { it.key }
        assertEquals(6.81, byKey["wbc"]!!.num!!, 0.001)
        assertEquals(4.0, byKey["wbc"]!!.refLow!!, 0.001)
        assertEquals(10.0, byKey["wbc"]!!.refHigh!!, 0.001)
        assertEquals("×10⁹/L", byKey["wbc"]!!.unit)
        assertEquals(165.0, byKey["hgb"]!!.num!!, 0.001)
        assertEquals(120.0, byKey["hgb"]!!.refLow!!, 0.001)
        assertEquals(160.0, byKey["hgb"]!!.refHigh!!, 0.001)
        assertEquals(229.0, byKey["plt"]!!.num!!, 0.001)
        assertEquals(100.0, byKey["plt"]!!.refLow!!, 0.001)
        assertEquals(300.0, byKey["plt"]!!.refHigh!!, 0.001)
    }

    // 平均血小板体积 / 红细胞数 不是我们跟踪的血小板、CD4：行首代号属于别的项目就不该命中
    @Test
    fun otherBloodCodesDoNotHijackTrackedMetrics() {
        val report = LabParser.parse(
            """
            MPV 平均血小板体休积 9.50 6.5-12.0 fL
            RBC 红细胞数 4. 99 4. 00-5. 50
            MCH 平均红细胞血红蛋白含量 33. 10 27.0-34.0 pg
            """.trimIndent()
        )
        val keys = report.values.map { it.key }
        assertFalse("不该把 MPV 当血小板", keys.contains("plt"))
        assertFalse("不该把红细胞数当 CD4", keys.contains("cd4"))
        assertFalse("不该把 MCH 当血红蛋白", keys.contains("hgb"))
    }

    // 尿检报告里的白细胞 / 红细胞是镜检计数，不能进血常规
    @Test
    fun urineDocDoesNotFeedBloodCbc() {
        val report = LabParser.parse(
            """
            尿常规检查
            白细胞 阴性 异形红细胞率 %
            白细胞 1 个/uL 0-12
            """.trimIndent()
        )
        assertFalse(report.values.any { it.key == "wbc" })
    }

    // 尿常规用符号写结果：− 阴性、+− 弱阳性、++ 两级阳性
    @Test
    fun urineSymbolsMapToChoices() {
        assertEquals("阴性", LabParser.parse("隐血 -").values.first { it.key == "urine_blood" }.text)
        assertEquals("弱阳性(±)", LabParser.parse("蛋白质 +-").values.first { it.key == "urine_protein" }.text)
        assertEquals("2+", LabParser.parse("尿蛋白 ++").values.first { it.key == "urine_protein" }.text)
    }

    // 结果格整个没认出来（尿检的「−」格子）时只剩项目和参考值，不能把参考值当结果
    @Test
    fun missingResultCellStaysPending() {
        val v = LabParser.parse("隐血 □ 阴性").values.first { it.key == "urine_blood" }
        assertEquals("阴性", v.text)
        assertTrue(v.pending)
    }

    @Test
    fun institutionTakesHospitalNameOnly() {
        val report = LabParser.parse("采样: 2022-06-17 09:23 枣庄市肿瘤医院(枣庄市胸科医院)尿检验报告单")
        assertEquals("枣庄市肿瘤医院(枣庄市胸科医院)", report.institution)
    }

    // 双栏表头里第二处「代号 / 项目」列就是分栏线；单栏表头不切
    @Test
    fun panelSplitFindsRightPanelFromHeader() {
        fun cell(t: String, l: Int, r: Int) = OcrCell(t, l, 0, r, 20)
        val header = listOf(
            cell("代号", 0, 40), cell("项目名称", 60, 140), cell("检验结果", 160, 240), cell("参考值", 260, 320),
            cell("代号", 600, 640), cell("项目名称", 660, 740), cell("检验结果", 760, 840), cell("参考值", 860, 920)
        )
        val data = listOf(
            cell("WBC", 0, 40), cell("白细胞数", 60, 140), cell("6.81", 160, 240), cell("4.0-10.0", 260, 320),
            cell("MCV", 600, 640), cell("平均红细胞体积", 660, 740), cell("101.00", 760, 840), cell("80.0-100.0", 860, 920)
        )
        assertEquals(600, panelSplitX(listOf(header, data)))

        val single = listOf(
            cell("项目名称", 60, 140), cell("检验结果", 160, 240), cell("参考值", 260, 320),
            cell("ALT", 0, 40), cell("62", 160, 240), cell("7-40", 260, 320)
        )
        assertNull(panelSplitX(listOf(single)))
    }

    @Test
    fun cd4PrefersAbsoluteCountOverPercentage() {
        // 淋巴细胞亚群表里 CD4 有「%」行和绝对值行，必须取绝对值
        val raw = """
            CD4+CD3+T淋巴细胞百分比 28.5 % 25-48
            CD4+CD3+T淋巴细胞绝对值 462 cells/μL 410-1590
        """.trimIndent()
        val cd4 = LabParser.parse(raw).values.first { it.key == "cd4" }
        assertEquals(462.0, cd4.num!!, 0.001)
        assertEquals("cells/μL", cd4.unit)
    }
}
