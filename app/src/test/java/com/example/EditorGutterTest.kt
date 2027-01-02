package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.example.ui.screens.CodeEditorPane
import com.example.ui.viewmodel.EditorState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Touching or typing in a short line must not push the line numbers off screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w800dp-h1200dp-port-mdpi")
class EditorGutterTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun numbersStayVisibleWhileEditing() {
        val code = "int a;\n" + "// " + "x".repeat(300) + "\nint b;\n"
        compose.setContent {
            var state by remember {
                mutableStateOf(EditorState(selectedFilePath = "main/main.c", draftContent = code, isPreviewMode = false))
            }
            MaterialTheme {
                CodeEditorPane(
                    files = emptyList(),
                    editorState = state,
                    onOpenFile = {},
                    onDraftChange = { state = state.copy(draftContent = it) },
                    onInsertSnippet = {},
                    onUndo = {},
                    onRedo = {},
                    onTogglePreview = {},
                    onSaveFile = {},
                    onAddFile = {},
                    onDeleteFile = {}
                )
            }
        }
        val before = compose.onNodeWithTag("line_numbers").getUnclippedBoundsInRoot().left
        val field = compose.onNodeWithTag("code_editor_textfield")
        field.performTouchInput { click(androidx.compose.ui.geometry.Offset(30f, 9f)) }
        compose.waitForIdle()
        field.performTextInput("y")
        compose.waitForIdle()
        val after = compose.onNodeWithTag("line_numbers").getUnclippedBoundsInRoot().left
        assertEquals(before.value, after.value, 1f)
        assert(after >= 0.dp)
    }
}
