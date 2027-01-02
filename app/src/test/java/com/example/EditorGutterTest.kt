package com.example

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.ui.screens.CodeEditorPane
import com.example.ui.viewmodel.EditorState
import io.github.rosemoe.sora.widget.CodeEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The native editor and the draft of the screen must stay the same text. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w800dp-h1200dp-port-mdpi")
class EditorGutterTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(
        EditorState(selectedFileId = 1L, selectedFilePath = "main/main.c", draftContent = "void f(void) {}", isPreviewMode = false)
    )
    private var undone = 0

    private fun show() = compose.setContent {
        MaterialTheme {
            CodeEditorPane(
                files = emptyList(),
                editorState = state,
                onOpenFile = {},
                onDraftChange = { state = state.copy(draftContent = it) },
                onInsertSnippet = {},
                onUndo = { undone++ },
                onRedo = {},
                onTogglePreview = {},
                onSaveFile = {},
                onAddFile = {},
                onDeleteFile = {}
            )
        }
    }

    private fun find(view: View): CodeEditor? = view as? CodeEditor
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }

    private fun editor(): CodeEditor = compose.runOnIdle { find(compose.activity.window.decorView)!! }

    @Test
    fun typingReachesTheDraftAndBracesIndent() {
        show()
        val editor = editor()
        compose.runOnIdle {
            assertEquals("void f(void) {}", editor.text.toString())
            editor.setSelection(0, 14) // between the braces
            editor.commitText("\n")
        }
        compose.runOnIdle {
            assertEquals("void f(void) {\n    \n}", state.draftContent)
            assertEquals(state.draftContent, editor.text.toString())
            assertEquals(1, editor.cursor.leftLine)
            assertEquals(4, editor.cursor.leftColumn)
        }
    }

    @Test
    fun outsideChangesReplaceTheTextAndReadOnlyBlocksEditing() {
        show()
        val editor = editor()
        compose.runOnIdle { state = state.copy(draftContent = "int a;\nint b;\n", isPreviewMode = true) }
        compose.runOnIdle {
            assertEquals("int a;\nint b;\n", editor.text.toString())
            assertFalse(editor.isEditable)
        }
        compose.runOnIdle { state = state.copy(selectedFileId = 2L, draftContent = "# other") }
        compose.runOnIdle { assertEquals("# other", editor.text.toString()) }
    }

    @Test
    fun arrowsStayInTheCodeAndCtrlZUndoes() {
        show()
        val editor = editor()
        compose.runOnIdle {
            editor.isFocusableInTouchMode = true
            editor.requestFocus()
            editor.setSelection(0, 0)
            editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        }
        compose.runOnIdle {
            editor.dispatchKeyEvent(
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
            )
        }
        compose.runOnIdle {
            assertEquals(true, editor.isFocused)
            assertEquals(1, undone)
            editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE))
        }
        // Esc hands the keyboard to the toolbar, where the arrows move between controls.
        compose.onNodeWithTag("editor_search_button").assertIsFocused()
        compose.runOnIdle { assertFalse(editor.isFocused) }
    }

    @Test
    fun aTypedNulNeverReachesTheFileAndReadOnlyIgnoresCtrlZ() {
        show()
        val editor = editor()
        compose.runOnIdle {
            editor.setSelection(0, 4)
            editor.commitText("\u0000")
        }
        compose.runOnIdle {
            assertEquals("void f(void) {}", state.draftContent)
            assertEquals(state.draftContent, editor.text.toString())
            state = state.copy(isPreviewMode = true)
        }
        compose.runOnIdle {
            editor.dispatchKeyEvent(
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
            )
        }
        compose.runOnIdle { assertEquals(0, undone) }
    }
}
