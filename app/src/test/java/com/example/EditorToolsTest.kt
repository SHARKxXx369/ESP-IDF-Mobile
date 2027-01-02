package com.example

import com.example.domain.EditorTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorToolsTest {
    @Test
    fun searchGoToLineAndReplace() {
        val text = "int LED = 2;\ngpio_set_level(led, 1);\n"
        assertEquals(listOf(4..6, 28..30), EditorTools.findMatches(text, "led"))
        assertEquals(2, EditorTools.gotoLine(":2"))
        assertNull(EditorTools.gotoLine("2"))
        assertEquals(13, EditorTools.lineStart(text, 2))
        assertEquals("int pin = 2;\ngpio_set_level(pin, 1);\n", EditorTools.replaceAll(text, "led", "pin"))
        assertEquals("a \$1 b", EditorTools.replaceAll("a x b", "x", "\$1"))
    }

    @Test
    fun enterKeepsIndentationAndOpensBlocks() {
        assertEquals("    a;\n    ", EditorTools.autoIndent("    a;", "    a;\n", 7)!!.text)
        val block = EditorTools.autoIndent("if (x) {}", "if (x) {\n}", 9)!!
        assertEquals("if (x) {\n    \n}", block.text)
        assertEquals(13, block.cursor)
        assertEquals("{\n}", EditorTools.autoIndent("{\n    ", "{\n    }", 7)!!.text)
        assertNull(EditorTools.autoIndent("a", "a\n", 2))
        // A paste is left alone.
        assertNull(EditorTools.autoIndent("  a", "  a\nb\n", 6))
    }

    @Test
    fun completionsUseTheFileAndTheEspList() {
        val words = EditorTools.completions("vTa", 3, cmake = false)
        assertTrue("vTaskDelay" in words)
        assertEquals("sensor_read", EditorTools.completions("void sensor_read();\nsen", 23, cmake = false).first())
        assertTrue(EditorTools.completions("vT", 2, cmake = false).isEmpty())
        assertTrue("idf_component_register" in EditorTools.completions("idf", 3, cmake = true))
        assertEquals("x = vTaskDelay;", EditorTools.complete("x = vTa;", 7, "vTaskDelay").text)
    }
}
