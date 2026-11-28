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
