package com.tanglaile.app.data

import androidx.room.Entity

// 一天可以有多剂：主键 = 日期 + 剂次下标（0 起，按当天方案的用时先后）。
// status: TAKEN / LATE / MISSED（补记时可选）；reason: 漏服 / 延迟的原因代码，按时不存
@Entity(tableName = "dose_records", primaryKeys = ["date", "slot"])
data class DoseRecord(
    val date: String,
    val slot: Int = 0,
    val status: String,
    val takenMinuteOfDay: Int?,
    val reason: String? = null
)
