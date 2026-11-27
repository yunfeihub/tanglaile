package com.tanglaile.app.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 真机 ML Kit 对南宁市四院生化单的实际输出（按外接框重排成行后，原样保留错字）。
// 覆盖三种真实失效：项目名折行、OCR 字形错读（気/氨、索/素、顶/项）、比值行同时命中两个指标。
class RealLabReportTest {

    private val raw = """
        检验报振告
        检查顶目 |结果 |单位 参考值
        天门冬氨酸氨 37 U/L 15-40
        基转移酶
        丙気酸氨基转 65 UIL 9-50
        移酶
        谷草酶:谷丙酶 0.57
        总胆汁酸 2.8 umol/L <10
        总蛋白 80.1 g/L 65-85
        白蛋白 47.9 g/L 40-55
        球蛋白 32.2 g/L
        白球比 1.49 1.2-2.4
        总胆红素 37.93 G umol/L <21.0
        直接胆红素 8.3 0 umol/L <6.8
        |间接胆红素 29.63 umol/L
        碱性磷酸酶 88 UIL 45-125
        Y-谷氨酰基转 24 UIL 10-60
        移酶
        葡萄糖 5.59 mmol/L 3.9-6.1
        尿素/肌酐 0.05 mmol/L
        尿索 4.77 mmol/L 3.1-8.0
        肌酐 95 umol/L 57-97
        尿酸 365 umol/L 210-430
        总胆固醇 4.6 mmol/L <5.18
        甘油三脂 1.67 mmol/L <1.7
        高密度脂蛋白 0.99 四mmol/L >1.04
        胆固醇
        非高密度脂蛋 3.61 mmol/L <4.1
        白胆固醇
        低密虔脂蛋白 2.79 mmol/L <3.37
        胆固醇
        小而密低密度 0.83 mmol/L 0.25-1.4
        脂蛋白胆固醇
        脂蛋白 (o) 3.8 mg/dL <30
        胱抑素C 0.99 mg/L 0.51-1.09
        肾小球滤过率 87.24 ml/min
    """.trimIndent()

    @Test
    fun parsesRealBiochemReport() {
        val report = LabParser.parse(raw)
        val v = report.values.associateBy { it.key }

        // 这张图上属于 15 项指标的只有 6 项（其余是碱性磷酸酶/血糖/血脂等不在采集范围）
        assertTrue(
            "至少认出 6 项，实际 ${v.size}: " + v.entries.joinToString {
                "${it.key}='${it.value.text}'/${it.value.unit}/${it.value.refText}/pending=${it.value.pending}"
            },
            v.size >= 6
        )

        // 项目名折行：「天门冬氨酸氨」+「基转移酶」、「丙気酸氨基转」+「移酶」
        assertEquals(37.0, v.getValue("ast").num!!, 0.001)
        assertEquals(65.0, v.getValue("alt").num!!, 0.001)

        // 「尿索」是「尿素」的错读；「尿素/肌酐 0.05」比值行不能把两边一起读成 0.05
        assertEquals(4.77, v.getValue("urea").num!!, 0.001)
        assertEquals(3.1, v.getValue("urea").refLow!!, 0.001)
        assertEquals(95.0, v.getValue("crea").num!!, 0.001)
        assertEquals(57.0, v.getValue("crea").refLow!!, 0.001)

        // 参考范围独占一格（「37.93 G umol/L」）也能取对
        assertEquals(37.93, v.getValue("tbil").num!!, 0.001)
        assertEquals(87.24, v.getValue("egfr").num!!, 0.001)
    }

    // 同一台手机拍的 CD4+T 淋巴细胞报告（枣庄市王开传染病医院，2018-04-27），原样保留错字。
    // 这张单没有病载、没有肌酐；CD4 在亚群表里一行两列，绝对值 484 才是要的结果。
    private val cd4Raw = """
        枣庄市王开传染病医院 CD4+T淋巴细胞检测结果根告单
        编号:2018C139
        区县 台儿庄区 迭检日期 2018/4/27
        姓名 刘贤东 |性别 年龄 29
        ACEA
        检测试剂 试剂批号 BO00187
        CD3/8/45/4
        试剂效期 2019/09/19 溶血素批号 SSO00290
        流式细胞仪型号 NOVOCYTE 检测日期 2018/4/27
        测结 果
        检测项目 百分舍量(%) 正常参考值(%) |绝对数(1
        E常参考值(个何)
        CD3+ 63.31 50%-84% 1259 770-2041
        CD3+CD4+ 24.35 27%-51% 484 414-1123
        CD3+CD8+ 30.27 15%-44% 602 238-874
        CD3+CD4+/ CD3+CD8+ 0.804 正常参考值:0.68-247
        签发者
        报告日期 2018/4/27
    """.trimIndent()

    @Test
    fun parsesRealCd4Report() {
        val report = LabParser.parse(cd4Raw)
        val v = report.values.associateBy { it.key }

        // 只该认出 CD4 一项：不能把比值行 0.804 当结果，也不能把试剂名 ACEA 当肌酐
        assertEquals(
            "只该有 cd4，实际: " + v.entries.joinToString { "${it.key}='${it.value.text}'/${it.value.refText}" },
            listOf("cd4"), v.keys.toList()
        )
        assertEquals(484.0, v.getValue("cd4").num!!, 0.001)
        assertEquals(414.0, v.getValue("cd4").refLow!!, 0.001)
        assertEquals(1123.0, v.getValue("cd4").refHigh!!, 0.001)
        assertEquals(java.time.LocalDate.of(2018, 4, 27), report.date)
    }
}
