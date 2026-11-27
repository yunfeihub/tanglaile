package com.tanglaile.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDate

// 方案不是固定死的：药名、每次片数、每天几剂、每剂时间都可改。
// 每次改动写一行并带生效日，旧行保留——历史月份的应服数按「那一天当时生效的方案」算，不追溯。
@Entity(tableName = "regimens")
data class Regimen(
    @PrimaryKey val effectiveFrom: String,
    val drugName: String,
    val pills: Int,
    val slotTimes: String,
) {
    // 逗号分隔的分钟数，如 "480,1320"
    fun times(): List<Int> =
        slotTimes.split(',').mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 0..1439 }.distinct().sorted()
}

// 某一天实际生效的方案
data class Plan(val name: String, val pills: Int, val times: List<Int>) {
    val doses: Int get() = times.size
    fun timeText(index: Int): String = slotTimeText(times[index])
    fun label(index: Int): String = slotLabel(times[index])

    // 「昨晚 22:00 · 3 片」/「每天 2 次（上午 08:00 / 晚上 22:00）· 每次 3 片」
    fun summary(): String = if (doses <= 1) {
        "每天 ${label(0)} · $pills 片"
    } else {
        "每天 $doses 次（${times.indices.joinToString(" / ") { label(it) }}）· 每次 $pills 片"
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

// 取某一天生效的方案：effectiveFrom <= 日期 的最后一版；早于第一版则用第一版；没有方案回退默认一处时间
fun planAt(regimens: List<Regimen>, date: LocalDate, fallbackMinute: Int): Plan {
    val sorted = regimens.sortedBy { it.effectiveFrom }
    if (sorted.isEmpty()) return Plan("替拉依", 3, listOf(fallbackMinute))
    val hit = sorted.lastOrNull { it.effectiveFrom <= date.toString() } ?: sorted.first()
    val times = hit.times().ifEmpty { listOf(fallbackMinute) }
    return Plan(hit.drugName, hit.pills, times)
}

// 统计与界面共用：某一天应服几剂
fun dueCounter(regimens: List<Regimen>, fallbackMinute: Int): (LocalDate) -> Int =
    { d -> planAt(regimens, d, fallbackMinute).doses }
