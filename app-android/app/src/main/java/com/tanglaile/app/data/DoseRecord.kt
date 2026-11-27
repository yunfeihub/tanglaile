package com.tanglaile.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

// 一天一条服药记录。status: TAKEN / LATE / MISSED（补记时可选）
// reason: 漏服 / 延迟的原因代码（DoseReason），按时不存；可为空 = 没填
@Entity(tableName = "dose_records")
data class DoseRecord(
    @PrimaryKey val date: String,
    val status: String,
    val takenMinuteOfDay: Int?,
    val reason: String? = null
)
