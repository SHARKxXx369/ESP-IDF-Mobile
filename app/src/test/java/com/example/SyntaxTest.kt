package com.example

import com.example.domain.EditorTools
import com.example.domain.Syntax
import com.example.domain.Syntax.Kind
import com.example.ui.components.EditorShortcut
import com.example.ui.components.editorShortcut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyntaxTest {

    private fun kinds(line: String, language: Syntax.Language = Syntax.Language.C, inComment: Boolean = false) =
        Syntax.tokenize(line, language, inComment).tokens.map { it.start to it.kind }

    @Test
    fun includeAndCommentsAndStrings() {
        assertEquals(listOf(0 to Kind.MACRO, 8 to Kind.PLAIN, 9 to Kind.STRING), kinds("#include <stdio.h>"))
        assertEquals(
            listOf(0 to Kind.TYPE, 3 to Kind.PLAIN, 8 to Kind.NUMBER, 9 to Kind.PLAIN, 11 to Kind.COMMENT),
            kinds("int x = 1; // 2")
        )
        // A "//" inside a string is not a comment.
        assertEquals(listOf(0 to Kind.STRING, 8 to Kind.PLAIN), kinds("\"a // b\";"))
    }

    @Test
    fun blockCommentsCrossLines() {
        assertTrue(Syntax.tokenize("a /* open", Syntax.Language.C).inComment)
        assertEquals(listOf(0 to Kind.COMMENT, 6 to Kind.PLAIN, 7 to Kind.KEYWORD), kinds("end */ return", inComment = true))
        assertTrue(Syntax.tokenize("still", Syntax.Language.C, true).inComment)
    }

    @Test
    fun hashCommentsInProjectFiles() {
        assertEquals(Syntax.Language.HASH, Syntax.languageOf("sdkconfig.defaults"))
        assertEquals(Syntax.Language.HASH, Syntax.languageOf("main/CMakeLists.txt"))
        assertEquals(Syntax.Language.C, Syntax.languageOf("main/main.c"))
        assertEquals(listOf(0 to Kind.COMMENT), kinds("# note", Syntax.Language.HASH))
    }

    @Test
    fun smallestChange() {
        assertNull(EditorTools.change("a", "a"))
        assertEquals(EditorTools.Change(1, 1, "x"), EditorTools.change("ab", "axb"))
        assertEquals(EditorTools.Change(1, 3, ""), EditorTools.change("a\r\nb", "ab"))
        val change = EditorTools.change("\uD83D\uDE00", "\uD83D\uDE01")!!
        assertEquals(0, change.start)
        assertEquals(2, change.end)
    }

    @Test
    fun keyboardShortcuts() {
        assertEquals(EditorShortcut.LEAVE, editorShortcut(android.view.KeyEvent.KEYCODE_ESCAPE, false, false))
        assertEquals(EditorShortcut.REDO, editorShortcut(android.view.KeyEvent.KEYCODE_Z, true, true))
        assertNull(editorShortcut(android.view.KeyEvent.KEYCODE_DPAD_LEFT, false, true))
        assertNull(editorShortcut(android.view.KeyEvent.KEYCODE_S, false, false))
    }

    @Test
    fun undoTakesBackWordsAndNotLetters() {
        var text = ""
        var point: EditorTools.TypingPoint? = null
        var steps = 0
        fun type(next: String) {
            val change = EditorTools.change(text, next)!!
            val removed = text.substring(change.start, change.end)
            if (!EditorTools.continuesTyping(point, change, removed)) steps++
            point = EditorTools.typingPoint(change, removed)
            text = next
        }
        listOf("i", "in", "int", "int ", "int a", "int ab").forEach(::type)
        assertEquals(3, steps) // "int", the space, "ab"
        listOf("int a", "int ").forEach(::type)
        assertEquals(4, steps) // erasing "ab" is one step
        type("xint ")
        assertEquals(5, steps) // typing somewhere else starts over
    }
}
