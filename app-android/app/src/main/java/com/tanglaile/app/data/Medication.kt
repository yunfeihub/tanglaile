package com.tanglaile.app.data

// 成分表：说明书的身份是单药通用名，不是「替拉依」这种合并叫法。
// key 存进方案，label 给人看，generic 用于以后按通用名取官方说明书。
data class MedComponent(val key: String, val label: String, val generic: String)

val MED_COMPONENTS = listOf(
    MedComponent("TDF", "替诺福韦", "富马酸替诺福韦二吡呋酯"),
    MedComponent("3TC", "拉米夫定", "拉米夫定"),
    MedComponent("EFV", "依非韦伦", "依非韦伦"),
    MedComponent("AZT", "齐多夫定", "齐多夫定"),
    MedComponent("DTG", "多替拉韦", "多替拉韦钠"),
    // 克力芝是复方单片，说明书按这个产品本身走
    MedComponent("LPVR", "克力芝", "洛匹那韦/利托那韦"),
    MedComponent("RPV", "利匹韦林", "盐酸利匹韦林"),
)

fun componentLabel(key: String): String =
    MED_COMPONENTS.firstOrNull { it.key == key }?.label ?: key

fun componentsText(keys: List<String>): String =
    keys.joinToString(" + ") { componentLabel(it) }

const val PRESET_TLY = "tly"
const val PRESET_QLY = "qly"
const val PRESET_CUSTOM = "custom"

// 预设把名称、次数、成分绑死：替拉依一天一次，齐拉依一天两次（齐多夫定每 12 小时一次）。
// 时间与每剂片数只是默认值，用户可以改；次数不跟随名称自由改，避免配出不存在的组合。
data class RegimenPreset(
    val key: String,
    val name: String,
    val components: List<String>,
    val times: List<Int>,
    val pills: List<Int>,
    val note: String,
)

val REGIMEN_PRESETS = listOf(
    RegimenPreset(
        PRESET_TLY, "替拉依", listOf("TDF", "3TC", "EFV"),
        times = listOf(22 * 60), pills = listOf(3),
        note = "一天一次 · 三颗同服"
    ),
    RegimenPreset(
        PRESET_QLY, "齐拉依", listOf("AZT", "3TC", "EFV"),
        times = listOf(10 * 60, 22 * 60), pills = listOf(2, 2),
        note = "一天两次 · 12 小时"
    ),
)

fun presetFor(key: String): RegimenPreset? = REGIMEN_PRESETS.firstOrNull { it.key == key }

// 旧方案没有存预设：只认精确名字，认不出就当自定义，不替用户猜成分
fun inferPreset(name: String): RegimenPreset? = when (name.trim()) {
    "替拉依" -> presetFor(PRESET_TLY)
    "齐拉依" -> presetFor(PRESET_QLY)
    else -> null
}
