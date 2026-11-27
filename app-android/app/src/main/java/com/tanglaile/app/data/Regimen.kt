package com.tanglaile.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDate

// 方案不是固定死的：药名、成分、每剂片数、每剂时间都可改。
// 每次改动写一行并带生效日，旧行保留——历史月份的应服数按「那一天当时生效的方案」算，不追溯。
@Entity(tableName = "regimens")
data class Regimen(
    @PrimaryKey val effectiveFrom: String,
    val drugName: String,
    val pills: Int,
    val slotTimes: String,
    // 预设键（tly / qly / custom）与成分编码（如 "TDF,3TC,EFV"）；说明书按成分走
    val presetKey: String = "",
    val components: String = "",
    // 每剂片数（如 "2,2"）；空则回退到 pills
    val slotPills: String = "",
) {
    // 逗号分隔的分钟数，如 "480,1320"
    fun times(): List<Int> =
        slotTimes.split(',').mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 0..1439 }.distinct().sorted()

    fun comps(): List<String> =
        components.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun pillsPerSlot(): List<Int> {
        val parsed = slotPills.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }
        val n = times().size.coerceAtLeast(1)
        return if (parsed.size == n) parsed else List(n) { pills.coerceAtLeast(1) }
    }
}

// 某一天实际生效的方案
data class Plan(
    val name: String,
    val components: List<String>,
    val pills: List<Int>,
    val times: List<Int>,
    val presetKey: String = PRESET_CUSTOM,
) {
    val doses: Int get() = times.size

    fun timeText(index: Int): String = slotTimeText(times[index])

    fun label(index: Int): String = slotLabel(times[index])

    fun pillText(index: Int): String {
        val p = pills.getOrElse(index) { pills.firstOrNull() ?: 0 }
        return "$p 片"
    }

    // 「每天 晚上 22:00 · 3 片」/「每天 2 次（10:00 / 22:00）· 每次 2 片」
    fun summary(): String {
        if (doses <= 1) return "每天 ${label(0)} · ${pillText(0)}"
        val samePills = pills.distinct().size <= 1
        return if (samePills) {
            "每天 $doses 次（${times.indices.joinToString(" / ") { timeText(it) }}）· 每次 ${pillText(0)}"
        } else {
            "每天 $doses 次（${times.indices.joinToString(" / ") { "${timeText(it)} · ${pillText(it)}" }}）"
        }
    }
}

fun slotTimeText(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

fun slotPart(minute: Int): String {
    val h = minute / 60
    return when {
        h < 12 -> "上午"
        h < 18 -> "下午"
        else -> "晚上"
    }
}

fun slotLabel(minute: Int): String = "${slotPart(minute)} ${slotTimeText(minute)}"

fun Regimen.toPlan(fallbackMinute: Int): Plan {
    val t = times().ifEmpty { listOf(fallbackMinute) }
    val preset = presetFor(presetKey) ?: inferPreset(drugName)
    val comps = comps().ifEmpty { preset?.components ?: emptyList() }
    val slotPills = pillsPerSlot()
    return Plan(
        name = drugName,
        components = comps,
        pills = if (slotPills.size == t.size) slotPills else List(t.size) { pills.coerceAtLeast(1) },
        times = t,
        presetKey = preset?.key ?: PRESET_CUSTOM,
    )
}

// 取某一天生效的方案：effectiveFrom <= 日期 的最后一版；早于第一版则用第一版；没有方案回退默认一处时间
fun planAt(regimens: List<Regimen>, date: LocalDate, fallbackMinute: Int): Plan {
    val sorted = regimens.sortedBy { it.effectiveFrom }
    if (sorted.isEmpty()) return Plan("替拉依", listOf("TDF", "3TC", "EFV"), listOf(3), listOf(fallbackMinute), PRESET_TLY)
    val hit = sorted.lastOrNull { it.effectiveFrom <= date.toString() } ?: sorted.first()
    return hit.toPlan(fallbackMinute)
}

// 统计与界面共用：某一天应服几剂
fun dueCounter(regimens: List<Regimen>, fallbackMinute: Int): (LocalDate) -> Int =
    { d -> planAt(regimens, d, fallbackMinute).doses }

// 点今天格该记哪一剂：在没记的剂里取计划时间离现在最近的那一剂（一样近取早的）。
// 返回 null 表示今天都记过了。早于计划 2 小时以上不许记，由界面负责拦下。
fun pickDoseSlot(nowMinute: Int, times: List<Int>, recordedSlots: Set<Int>): Int? =
    times.indices.filter { it !in recordedSlots }
        .minWithOrNull(compareBy({ kotlin.math.abs(times[it] - nowMinute) }, { times[it] }))
