package com.tanglaile.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

// 一次体检/化验归档；照片只存本机 filesDir/checkup
@Entity(tableName = "checkup_records")
data class CheckupRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,
    val institution: String = "",
    val note: String = "",
    val photoPath: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

// 每个指标一行；参考范围随报告保存（各医院不同），异常由保存时按指标规则计算
@Entity(
    tableName = "checkup_values",
    foreignKeys = [
        ForeignKey(
            entity = CheckupRecord::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("recordId"), Index("metricKey")]
)
data class CheckupValue(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordId: Long,
    val metricKey: String,
    val valueNum: Double? = null,
    val valueText: String = "",
    val unit: String = "",
    val refLow: Double? = null,
    val refHigh: Double? = null,
    val refText: String = "",
    val abnormal: Boolean = false,
    val pending: Boolean = false
)

@Dao
interface CheckupDao {
    @Query("SELECT * FROM checkup_records ORDER BY date DESC, id DESC")
    fun observeRecords(): Flow<List<CheckupRecord>>

    @Query("SELECT * FROM checkup_values")
    fun observeValues(): Flow<List<CheckupValue>>

    @Query("SELECT COUNT(*) FROM checkup_records")
    fun observeRecordCount(): Flow<Int>

    @Query("SELECT * FROM checkup_records ORDER BY date DESC, id DESC")
    suspend fun allRecords(): List<CheckupRecord>

    @Query("SELECT * FROM checkup_values ORDER BY id")
    suspend fun allValues(): List<CheckupValue>

    @Query("DELETE FROM checkup_records")
    suspend fun deleteAllRecords()

    @Query("SELECT * FROM checkup_values WHERE recordId = :recordId ORDER BY id")
    suspend fun valuesOf(recordId: Long): List<CheckupValue>

    @Insert
    suspend fun insertRecord(record: CheckupRecord): Long

    @Insert
    suspend fun insertValues(values: List<CheckupValue>)

    @Query("DELETE FROM checkup_values WHERE recordId = :recordId")
    suspend fun deleteValuesOf(recordId: Long)

    @Delete
    suspend fun deleteRecord(record: CheckupRecord)

    @Transaction
    suspend fun save(record: CheckupRecord, values: List<CheckupValue>): Long {
        val id = insertRecord(record)
        if (values.isNotEmpty()) insertValues(values.map { it.copy(recordId = id) })
        return id
    }

    @Transaction
    suspend fun delete(record: CheckupRecord) {
        deleteValuesOf(record.id)
        deleteRecord(record)
    }
}

// 指标目录：分组、单位、类型、别名（OCR 用）与默认参考
enum class MetricGroup(val label: String, val cycleLabel: String, val cycleMonths: Int) {
    VIRAL("病毒学 / 免疫", "3 个月", 3),
    LIVER("肝功能", "3 个月", 3),
    KIDNEY("肾功能", "3 个月", 3),
    CBC("血常规", "3 个月", 3),
    URINE("尿常规", "6 个月", 6),
    TB("结核筛查", "每年", 12)
}

enum class MetricKind { NUMBER, CHOICE }

data class Metric(
    val key: String,
    val label: String,
    val group: MetricGroup,
    val unit: String,
    val kind: MetricKind,
    val aliases: List<String>,
    val defaultRef: String,
    val choices: List<String> = emptyList()
)

object Metrics {
    val all = listOf(
        Metric(
            "viral_load", "病载", MetricGroup.VIRAL, "拷贝/mL", MetricKind.NUMBER,
            listOf(
                "病载", "病毒载量", "血浆病毒载量", "HIV-RNA", "HIVRNA", "HIV1RNA",
                "核酸定量", "HIV-1核酸", "人类免疫缺陷病毒1型核酸", "HIV-1 RNA"
            ), "< 20"
        ),
        Metric(
            "cd4", "CD4", MetricGroup.VIRAL, "cells/μL", MetricKind.NUMBER,
            listOf("CD4", "CD4+", "CD4淋巴细胞", "CD4+T淋巴细胞", "CD4细胞"), "410–1590"
        ),
        Metric(
            "alt", "ALT", MetricGroup.LIVER, "U/L", MetricKind.NUMBER,
            listOf("ALT", "谷丙转氨酶", "丙氨酸氨基转移酶"), "7–40"
        ),
        Metric(
            "ast", "AST", MetricGroup.LIVER, "U/L", MetricKind.NUMBER,
            listOf("AST", "谷草转氨酶", "天门冬氨酸氨基转移酶"), "13–35"
        ),
        Metric(
            "tbil", "总胆红素", MetricGroup.LIVER, "μmol/L", MetricKind.NUMBER,
            listOf("总胆红素", "TBIL", "T-BIL"), "3.4–20.5"
        ),
        Metric(
            "crea", "肌酐", MetricGroup.KIDNEY, "μmol/L", MetricKind.NUMBER,
            listOf("肌酐", "CREA"), "57–97"
        ),
        Metric(
            "urea", "尿素", MetricGroup.KIDNEY, "mmol/L", MetricKind.NUMBER,
            listOf("尿素", "UREA"), "3.1–8.0"
        ),
        Metric(
            "egfr", "eGFR", MetricGroup.KIDNEY, "mL/min", MetricKind.NUMBER,
            listOf("eGFR", "EGFR", "肾小球滤过率"), "≥ 90"
        ),
        Metric(
            "wbc", "白细胞", MetricGroup.CBC, "×10⁹/L", MetricKind.NUMBER,
            listOf("白细胞", "WBC", "白细胞计数"), "3.5–9.5"
        ),
        Metric(
            "hgb", "血红蛋白", MetricGroup.CBC, "g/L", MetricKind.NUMBER,
            listOf("血红蛋白", "HGB"), "130–175"
        ),
        Metric(
            "plt", "血小板", MetricGroup.CBC, "×10⁹/L", MetricKind.NUMBER,
            listOf("血小板", "PLT", "血小板计数", "血小板計數"), "125–350"
        ),
        Metric(
            "urine_protein", "尿蛋白", MetricGroup.URINE, "", MetricKind.CHOICE,
            listOf("尿蛋白", "蛋白质"), "阴性", listOf("阴性", "弱阳性(±)", "1+", "2+", "3+", "4+")
        ),
        Metric(
            "urine_blood", "尿潜血", MetricGroup.URINE, "", MetricKind.CHOICE,
            listOf("尿潜血", "尿隐血", "潜血", "隐血", "BLD"), "阴性",
            listOf("阴性", "弱阳性(±)", "1+", "2+", "3+", "4+")
        ),
        Metric(
            "tb_spot", "T-SPOT / PPD", MetricGroup.TB, "", MetricKind.CHOICE,
            listOf("T-SPOT", "TSPOT", "PPD", "结核感染T细胞"), "阴性",
            listOf("阴性", "阳性", "未做")
        ),
        Metric(
            "chest_xray", "胸片", MetricGroup.TB, "", MetricKind.CHOICE,
            listOf("胸片", "胸部X线", "胸部正位片"), "正常", listOf("正常", "异常", "未做")
        )
    )

    fun byKey(key: String): Metric? = all.firstOrNull { it.key == key }
}

// 异常判定：病载看检测下限 20；尿检/结核看文字；数值看随报告保存的参考范围
fun abnormalFor(metric: Metric, num: Double?, text: String, refLow: Double?, refHigh: Double?): Boolean =
    when (metric.key) {
        "viral_load" -> num != null && num > 20.0
        "urine_protein", "urine_blood" -> text.contains("阳") || text.contains("+") || text.contains("±")
        "tb_spot" -> text.contains("阳")
        "chest_xray" -> text.contains("异常")
        else -> num != null && ((refLow != null && num < refLow) || (refHigh != null && num > refHigh))
    }

// 下次复查：与服药计划一样只存一处（meta 偏好），页面与提醒共用
object CheckupMeta {
    private const val PREFS = "meta"
    private const val KEY_NEXT = "next_checkup_date"
    private const val KEY_ITEMS = "next_checkup_items"

    fun nextDate(context: Context): LocalDate? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_NEXT, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    fun nextItems(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ITEMS, "") ?: ""

    fun setNext(context: Context, date: LocalDate?, items: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (date == null) remove(KEY_NEXT) else putString(KEY_NEXT, date.toString())
            putString(KEY_ITEMS, items.trim())
        }.apply()
    }
}
