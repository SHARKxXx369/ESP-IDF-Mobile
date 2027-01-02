package com.example

import com.example.engine.Engine
import com.example.ui.components.FirstStep
import com.example.ui.components.FirstStepsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstStepsTest {
    @Test
    fun guideAlwaysPointsToTheFirstMissingStep() {
        val start = FirstStepsState(engineReady = false, engineBusy = false, hasProject = true, boardConnected = true)
        assertEquals(FirstStep.ENGINE, start.current)
        assertTrue(start.isDone(FirstStep.BOARD))
        assertEquals(FirstStep.PROJECT, start.copy(engineReady = true, hasProject = false).current)
        assertEquals(FirstStep.BOARD, start.copy(engineReady = true, boardConnected = false).current)
        val ready = start.copy(engineReady = true)
        assertEquals(FirstStep.RUN, ready.current)
        assertFalse(ready.isDone(FirstStep.RUN))
    }

    @Test
    fun chipPacksAreReadFromTheManifest() {
        val text = listOf("riscv", "xtensa").joinToString("\n") {
            "$it.targets=esp32c3,esp32c6\n$it.url=https://example.com/$it\n$it.sha256=ab\n$it.size=10\n$it.unpacked=20"
        }
        val packs = Engine.parsePacks(text)
        assertEquals(listOf("riscv", "xtensa"), packs.map { it.id })
        assertEquals(listOf("esp32c3", "esp32c6"), packs[0].targets)
        assertEquals("https://example.com/xtensa", packs[1].url)
        assertEquals(10L, packs[0].size)
    }

    @Test
    fun aNewVersionOfAPackIsOfferedAsAnUpdate() {
        val pack = Engine.ChipPack("riscv", listOf("esp32c3"), "https://example.com", "new", 1, 1)
        assertEquals(Engine.PackState.MISSING, Engine.packState(null as String?, pack))
        assertEquals(Engine.PackState.OUTDATED, Engine.packState("esp32c3\nold\n", pack))
        assertEquals(Engine.PackState.INSTALLED, Engine.packState("esp32c3\nnew\n", pack))
    }
}
