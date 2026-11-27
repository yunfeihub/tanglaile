package com.tanglaile.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 方案预设与成分：名称只做显示，说明书按成分；次数变化次日生效
class RegimenTest {

    private val today = LocalDate.of(2026, 11, 27)

    @Test
    fun qlyPresetBindsFrequencyComponentsAndPerDosePills() {
        val p = presetFor(PRESET_QLY)!!
        assertEquals("齐拉依", p.name)
        assertEquals(listOf("AZT", "3TC", "EFV"), p.components)
        assertEquals(listOf(10 * 60, 22 * 60), p.times)
        assertEquals(listOf(2, 2), p.pills)

        val plan = Regimen(
            effectiveFrom = "2026-11-01",
            drugName = "齐拉依",
            pills = 2,
            slotTimes = "600,1320",
            presetKey = PRESET_QLY,
            components = "AZT,3TC,EFV",
            slotPills = "2,3",
        ).toPlan(22 * 60)
        assertEquals(2, plan.doses)
        assertEquals(listOf(2, 3), plan.pills)
        assertEquals("齐拉依", plan.name)
        assertEquals(PRESET_QLY, plan.presetKey)
        assertTrue(plan.summary().contains("10:00 · 2 片"))
        assertTrue(plan.summary().contains("22:00 · 3 片"))
    }

    @Test
    fun legacyRowsInferComponentsFromExactPresetName() {
        val tly = Regimen("2026-11-01", "替拉依", 3, "1320").toPlan(22 * 60)
        assertEquals(PRESET_TLY, tly.presetKey)
        assertEquals(listOf("TDF", "3TC", "EFV"), tly.components)
        assertEquals(listOf(3), tly.pills)

        // 认不出的名字不猜成分，当自定义
        val custom = Regimen("2026-11-01", "我的方案", 2, "1320").toPlan(22 * 60)
        assertEquals(PRESET_CUSTOM, custom.presetKey)
        assertTrue(custom.components.isEmpty())
        assertEquals(listOf(2), custom.pills)
    }

    @Test
    fun slotPillsFallsBackWhenMalformed() {
        val plan = Regimen(
            effectiveFrom = "2026-11-01", drugName = "齐拉依", pills = 2,
            slotTimes = "600,1320", presetKey = PRESET_QLY, slotPills = "2"
        ).toPlan(22 * 60)
        assertEquals(listOf(2, 2), plan.pills)
    }

    @Test
    fun changeOfDoseCountTakesEffectTomorrow() {
        assertEquals(today, effectiveFromFor(today, currentDoses = 1, newDoses = 1))
        assertEquals(today, effectiveFromFor(today, currentDoses = 2, newDoses = 2))
        assertEquals(today.plusDays(1), effectiveFromFor(today, currentDoses = 1, newDoses = 2))
        assertEquals(today.plusDays(1), effectiveFromFor(today, currentDoses = 2, newDoses = 1))
    }
}
