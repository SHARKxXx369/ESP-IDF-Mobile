package com.example

import com.example.domain.Menuconfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuconfigTest {

    private val json = """
        {"menus": [
          {"id": "SOC", "type": "bool", "name": "SOC", "title": null, "help": null, "children": []},
          {"id": "log", "type": "menu", "title": "Log", "children": [
            {"id": "level", "type": "choice", "name": "LEVEL", "title": "Default log level", "children": [
              {"id": "LOG_INFO", "type": "bool", "name": "LOG_INFO", "title": "Info", "children": []},
              {"id": "LOG_DEBUG", "type": "bool", "name": "LOG_DEBUG", "title": "Debug", "children": []}
            ]},
            {"id": "HZ", "type": "int", "name": "HZ", "title": "Tick rate (Hz)", "help": " ticks ", "children": []},
            {"id": "ADDR", "type": "hex", "name": "ADDR", "title": "Address", "children": []},
            {"id": "SECRET", "type": "bool", "name": "SECRET", "title": "Hidden by a dependency", "children": []}
          ]}
        ],
        "values": {"LOG_INFO": true, "LOG_DEBUG": false, "HZ": 100, "ADDR": 65536, "SECRET": false},
        "visible": {"log": true, "SECRET": false},
        "ranges": {"HZ": [1, 1000]},
        "errors": ["x"]}
    """

    private val menus = Menuconfig.parseMenus(json)
    private val values = Menuconfig.parseValues(json)

    @Test
    fun showsOnlyVisibleEntriesWithAPrompt() {
        assertEquals(listOf("Log"), Menuconfig.shown(menus, values).map { it.title })
        val log = Menuconfig.find(menus, "log")!!
        assertEquals(listOf("level", "HZ", "ADDR"), Menuconfig.shown(log.children, values).map { it.id })
        assertTrue(Menuconfig.opens(log, values))
    }

    @Test
    fun formatsValuesLikeMenuconfig() {
        assertEquals("100", values.text(Menuconfig.find(menus, "HZ")!!))
        assertEquals("0x10000", values.text(Menuconfig.find(menus, "ADDR")!!))
        assertEquals("Info", values.selected(Menuconfig.find(menus, "level")!!)?.title)
        assertEquals(1.0 to 1000.0, values.ranges["HZ"])
        assertEquals(listOf("x"), values.errors)
        assertEquals("ticks", Menuconfig.find(menus, "HZ")!!.help)
    }

    @Test
    fun searchesByTitleOrConfigName() {
        assertEquals(listOf("HZ"), Menuconfig.search(menus, values, "CONFIG_HZ").map { it.node.id })
        val debug = Menuconfig.search(menus, values, "debug").single()
        assertEquals("Log › Default log level", debug.place)
        assertEquals("level", debug.choice?.id)
        assertTrue(Menuconfig.search(menus, values, "hidden by").isEmpty())
        assertFalse(Menuconfig.search(menus, values, "log").isEmpty())
    }

    /** The real answer of the build server for a new ESP32-S3 project. */
    @Test
    fun readsWhatEspIdfReallySends() {
        val real = menuconfigFixture()
        val tree = Menuconfig.parseMenus(real)
        val state = Menuconfig.parseValues(real)
        val top = Menuconfig.shown(tree, state)
        assertTrue(top.map { it.title }.containsAll(listOf("Serial flasher config", "Component config")))
        assertTrue(top.all { Menuconfig.opens(it, state) || it.type != "menu" || it.name != null })

        val hz = Menuconfig.search(tree, state, "CONFIG_FREERTOS_HZ").single()
        assertEquals("100", state.text(hz.node))
        assertTrue(hz.place.startsWith("Component config"))
        val flash = Menuconfig.search(tree, state, "Flash size").first { it.node.type == "choice" }
        assertEquals("2 MB", state.selected(flash.node)?.title)
        assertEquals("2MB", state.values["ESPTOOLPY_FLASHSIZE"])
    }
}

internal fun menuconfigFixture(): String =
    java.util.zip.GZIPInputStream(
        MenuconfigTest::class.java.getResourceAsStream("/menuconfig_open.json.gz")!!
    ).bufferedReader().use { it.readText() }
