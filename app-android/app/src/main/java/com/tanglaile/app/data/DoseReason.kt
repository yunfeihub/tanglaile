package com.tanglaile.app.data

// 漏服 / 延迟的原因：只存代码，界面文案从这里取。
// 按时（TAKEN）不存原因；没填就是空，不替用户猜。
enum class DoseReason(val code: String, val label: String) {
    FORGOT("FORGOT", "忘了"),
    SIDE_EFFECT("SIDE_EFFECT", "副作用"),
    NO_PILLS("NO_PILLS", "没带药"),
    OTHER("OTHER", "其他");

    companion object {
        fun of(code: String?): DoseReason? = entries.firstOrNull { it.code == code }
    }
}
