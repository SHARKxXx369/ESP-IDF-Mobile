package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.ui.screens.CodeEditorPane
import com.example.ui.viewmodel.EditorState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w800dp-h1200dp-port-mdpi")
class EditorSearchUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun findAndReplaceAll() {
        var draft = ""
        compose.setContent {
            var state by remember {
                mutableStateOf(EditorState(selectedFilePath = "main/main.c", draftContent = "led = led + 1;", isPreviewMode = false))
            }
            draft = state.draftContent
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
        compose.onNodeWithTag("editor_search_button").performClick()
        compose.onNodeWithTag("editor_search_field").performTextInput("led")
        compose.onNodeWithTag("editor_search_status").assertTextEquals("1/2")
        // Showing the match must not hand the keyboard to the code, or the next letters edit it.
        compose.onNodeWithTag("editor_search_field").assertIsFocused()
        compose.onNodeWithContentDescription("Replace").performClick()
        compose.onNodeWithTag("editor_replace_field").performTextInput("pin")
        compose.onNodeWithTag("editor_replace_all").performClick()
        compose.waitForIdle()
        assertEquals("pin = pin + 1;", draft)
    }
}
