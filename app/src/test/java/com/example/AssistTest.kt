package com.example

import com.example.domain.Assist
import com.example.domain.CodeAssist
import com.example.engine.Engine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistTest {

    @Test
    fun cursorIsGivenAsLineAndCharacter() {
        assertEquals(0 to 0, Assist.position("abc", 0))
        assertEquals(1 to 2, Assist.position("ab\ncd", 5))
        assertEquals(2 to 0, Assist.position("a\n\nb", 3))
    }

    @Test
    fun completionIsAskedAtTheEndOfAWordOrAfterAMember() {
        assertTrue(Assist.wantsCompletion("vTa", 3))
        assertTrue(Assist.wantsCompletion("cfg.", 4))
        assertTrue(Assist.wantsCompletion("p->", 3))
        assertTrue(Assist.wantsCompletion("std::", 5))
        assertFalse(Assist.wantsCompletion("vTask", 2))
        assertFalse(Assist.wantsCompletion("x = 1.", 6))
        assertFalse(Assist.wantsCompletion("a > ", 4))
        assertFalse(Assist.wantsCompletion("", 0))
    }

    @Test
    fun anAnswerIsNarrowedWhileTheWordGrows() {
        val assist = CodeAssist("main/a.c", wordStart = 2, prefix = "vT", items = listOf("vTaskDelay", "vTaskDelete", "vTimer"))
        assertEquals(listOf("vTaskDelay", "vTaskDelete", "vTimer"), Assist.suggestions(assist, "main/a.c", "  vT", 4))
        assertEquals(listOf("vTaskDelay", "vTaskDelete"), Assist.suggestions(assist, "main/a.c", "  vTas", 6))
        assertTrue(Assist.suggestions(assist, "main/b.c", "  vT", 4).isEmpty())
        assertTrue(Assist.suggestions(assist, "main/a.c", "    vT", 6).isEmpty())
    }

    @Test
    fun readsTheServerAnswers() {
        assertEquals(listOf("vTaskDelay"), Assist.parseItems("""{"items":[{"insert":"vTaskDelay","label":"x"}]}"""))
        val found = Assist.parseDiagnostics(
            """{"diagnostics":[{"line":3,"column":1,"severity":"warning","message":"unused"},
               {"line":7,"column":5,"severity":"error","message":"bad\nmore"}]}"""
        )
        assertEquals(mapOf(3 to false, 7 to true), Assist.marks(found))
        assertEquals("unused", Assist.highlight(found, 3)?.message)
        assertEquals("bad", Assist.highlight(found, 1)?.message)
    }

    @Test
    fun theClangdPackHasNoChips() {
        val pack = Engine.parsePacks(
            "clangd.targets=\nclangd.url=https://x/c.tar.gz\nclangd.sha256=ab\nclangd.size=1\nclangd.unpacked=2\n"
        ).single()
        assertTrue(pack.targets.isEmpty())
    }
}
