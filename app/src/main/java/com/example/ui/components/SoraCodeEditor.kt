package com.example.ui.components

import android.content.Context
import android.os.Bundle
import android.content.res.Configuration
import android.text.InputType
import android.view.KeyEvent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.doOnLayout
import com.example.R
import com.example.domain.EditorTools
import com.example.domain.Syntax
import com.example.ui.theme.LocalCodeColors
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.format.Formatter
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.lang.styling.color.ConstColor
import io.github.rosemoe.sora.lang.styling.line.LineBackground
import io.github.rosemoe.sora.lang.styling.line.LineGutterBackground
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.SymbolPairMatch
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula

/** What a hardware keyboard asks of the screen while the code has the focus. */
enum class EditorShortcut { LEAVE, UNDO, REDO, SAVE, SEARCH }

/**
 * Arrows and Tab belong to the code; Esc (or F6, as in VS Code) hands the keyboard back
 * to the rest of the screen.
 */
fun editorShortcut(keyCode: Int, ctrl: Boolean, shift: Boolean): EditorShortcut? = when {
    keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_F6 -> EditorShortcut.LEAVE
    !ctrl -> null
    keyCode == KeyEvent.KEYCODE_Z -> if (shift) EditorShortcut.REDO else EditorShortcut.UNDO
    keyCode == KeyEvent.KEYCODE_Y -> EditorShortcut.REDO
    keyCode == KeyEvent.KEYCODE_S -> EditorShortcut.SAVE
    keyCode == KeyEvent.KEYCODE_F -> EditorShortcut.SEARCH
    else -> null
}

/** Background colour (ARGB) of the lines that carry a compiler problem or a jump target, 1-based. */
data class LineMarks(val colors: Map<Int, Int> = emptyMap())

/**
 * Bridge between the screen and the native editor. The draft of the screen is the source of
 * truth (it owns undo and redo); what is typed here is reported back once per input step.
 */
class CodeEditorController {
    internal var editor: CodeEditor? = null

    /** Text both sides agree on: a different draft comes from outside (undo, snippet, reload). */
    internal var known = ""
    internal var fileKey: Any? = null
    internal var pendingCursor: Int? = null
    internal var applying = false
    internal var flushScheduled = false
    internal val language = IdfLanguage()
    internal var onText: (String) -> Unit = {}

    /** Where the cursor goes when [text], not yet shown here, arrives as the new draft. */
    fun expect(text: String, cursor: Int) {
        if (text != known) pendingCursor = cursor
    }

    /** Shows a match or a line. Whoever has the keyboard (the search field) keeps it. */
    fun select(start: Int, end: Int) {
        val view = editor ?: return
        val from = position(view, start)
        val to = position(view, end)
        val hadFocus = view.isFocused
        // The editor asks for the focus inside setSelectionRegion; it must not get it here.
        if (!hadFocus) view.isFocusable = false
        try {
            view.setSelectionRegion(
                from.line, from.column, to.line, to.column, true, SelectionChangeEvent.CAUSE_SEARCH
            )
        } finally {
            if (!hadFocus) {
                view.isFocusable = true
                view.isFocusableInTouchMode = true
            }
        }
    }

    fun focus() {
        editor?.requestFocus()
    }

    fun search(query: String) {
        val searcher = editor?.searcher ?: return
        if (query.isEmpty()) searcher.stopSearch()
        else searcher.search(query, EditorSearcher.SearchOptions(EditorSearcher.SearchOptions.TYPE_NORMAL, true))
    }

    fun jumpToLine(line: Int) {
        val view = editor ?: return
        view.doOnLayout {
            view.post {
                val target = (line - 1).coerceIn(0, view.text.lineCount - 1)
                view.setSelection(target, 0)
                view.ensurePositionVisible(target, 0)
            }
        }
    }

    internal fun position(view: CodeEditor, offset: Int): CharPosition =
        view.text.indexer.getCharPosition(offset.coerceIn(0, view.text.length))

    internal fun moveCursor(view: CodeEditor, offset: Int) {
        val target = position(view, offset)
        view.setSelection(target.line, target.column)
    }

    /** Edits only what differs, so the scroll position and the rest of the text stay put. */
    internal fun replaceText(view: CodeEditor, text: String): EditorTools.Change? {
        val change = EditorTools.change(view.text.toString(), text) ?: return null
        applying = true
        try {
            view.text.replace(change.start, change.end, change.insert)
        } finally {
            applying = false
        }
        view.notifyIMEExternalCursorChange()
        return change
    }

    internal fun flush() {
        flushScheduled = false
        val view = editor ?: return
        var now = view.text.toString()
        if (now == known) return
        // Some key combinations type a NUL, which no source file wants.
        if (now.indexOf('\u0000') >= 0 && known.indexOf('\u0000') < 0) {
            now = now.replace("\u0000", "")
            replaceText(view, now)
            if (now == known) return
        }
        val indented = EditorTools.autoIndent(known, now, view.cursor.left)
        if (indented != null) {
            replaceText(view, indented.text)
            moveCursor(view, indented.cursor)
            now = indented.text
        }
        known = now
        onText(now)
    }
}

/** Colours the code; the editor runs [analyze] on its own thread after every change. */
internal class IdfLanguage : Language {
    @Volatile var syntax = Syntax.Language.PLAIN
    @Volatile var marks = LineMarks()

    private val analyzer = object : SimpleAnalyzeManager<Any>() {
        override fun analyze(text: StringBuilder, delegate: Delegate<Any>): Styles {
            val spans = MappedSpans.Builder()
            var inComment = false
            val lines = text.split('\n')
            for ((number, raw) in lines.withIndex()) {
                if (delegate.isCancelled) break
                val line = Syntax.tokenize(raw.removeSuffix("\r"), syntax, inComment)
                inComment = line.inComment
                line.tokens.forEach { spans.addIfNeeded(number, it.start, style(it.kind)) }
            }
            spans.determine(lines.lastIndex)
            spans.addNormalIfNull()
            val styles = Styles(spans.build())
            marks.colors.forEach { (line, color) ->
                if (line in 1..lines.size) {
                    styles.addLineStyle(LineBackground(line - 1, ConstColor(color)))
                    styles.addLineStyle(LineGutterBackground(line - 1, ConstColor(color)))
                }
            }
            styles.finishBuilding()
            return styles
        }
    }

    private fun style(kind: Syntax.Kind): Long = TextStyle.makeStyle(
        when (kind) {
            Syntax.Kind.PLAIN -> EditorColorScheme.TEXT_NORMAL
            Syntax.Kind.KEYWORD -> EditorColorScheme.KEYWORD
            Syntax.Kind.TYPE -> EditorColorScheme.ATTRIBUTE_NAME
            Syntax.Kind.STRING -> EditorColorScheme.LITERAL
            Syntax.Kind.COMMENT -> EditorColorScheme.COMMENT
            Syntax.Kind.MACRO -> EditorColorScheme.ANNOTATION
            Syntax.Kind.NUMBER -> EditorColorScheme.ATTRIBUTE_VALUE
        }
    )

    override fun getAnalyzeManager() = analyzer
    override fun getInterruptionLevel() = Language.INTERRUPTION_LEVEL_STRONG
    override fun requireAutoComplete(
        content: ContentReference,
        position: CharPosition,
        publisher: CompletionPublisher,
        extraArguments: Bundle
    ) = Unit // The screen has its own suggestion strip.

    override fun getIndentAdvance(content: ContentReference, line: Int, column: Int) = 0
    override fun useTab() = false
    override fun getFormatter(): Formatter = EmptyLanguage.EmptyFormatter.INSTANCE
    override fun getSymbolPairs(): SymbolPairMatch = EmptyLanguage.EMPTY_SYMBOL_PAIRS
    override fun getNewlineHandlers(): Array<NewlineHandler>? = null
    override fun destroy() = Unit
}

private fun createEditor(context: Context, controller: CodeEditorController): CodeEditor {
    val view = CodeEditor(context)
    val font = ResourcesCompat.getFont(context, R.font.jetbrains_mono)
    if (font != null) {
        view.typefaceText = font
        view.typefaceLineNumber = font
    }
    view.setTextSize(12f)
    view.setWordwrap(false)
    view.setPinLineNumber(true)
    val dp = context.resources.displayMetrics.density
    view.setLineNumberMarginLeft(8 * dp)
    view.setDividerMargin(6 * dp)
    view.setUndoEnabled(false)
    view.setLigatureEnabled(false)
    view.tabWidth = 4
    view.setInputType(
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    )
    view.props.autoIndent = false
    view.getComponent(EditorAutoCompletion::class.java).isEnabled = false
    view.setEditorLanguage(controller.language)
    return view
}

@Composable
private fun rememberEditorColors(): EditorColorScheme {
    val colors = MaterialTheme.colorScheme
    val code = LocalCodeColors.current
    return remember(colors, code) {
        val scheme = if (code.isDark) SchemeDarcula() else EditorColorScheme()
        val background = colors.surfaceContainerLowest.toArgb()
        val muted = colors.onSurfaceVariant.copy(alpha = 0.65f).toArgb()
        mapOf(
            EditorColorScheme.WHOLE_BACKGROUND to background,
            EditorColorScheme.LINE_NUMBER_BACKGROUND to background,
            EditorColorScheme.LINE_NUMBER to muted,
            EditorColorScheme.LINE_NUMBER_CURRENT to colors.onBackground.toArgb(),
            EditorColorScheme.LINE_DIVIDER to colors.outlineVariant.toArgb(),
            EditorColorScheme.CURRENT_LINE to colors.surfaceContainerHighest.copy(alpha = 0.35f).toArgb(),
            EditorColorScheme.TEXT_NORMAL to colors.onSurface.toArgb(),
            EditorColorScheme.KEYWORD to code.keyword.toArgb(),
            EditorColorScheme.ATTRIBUTE_NAME to code.type.toArgb(),
            EditorColorScheme.LITERAL to code.string.toArgb(),
            EditorColorScheme.COMMENT to code.comment.toArgb(),
            EditorColorScheme.ANNOTATION to code.macro.toArgb(),
            EditorColorScheme.ATTRIBUTE_VALUE to code.number.toArgb(),
            EditorColorScheme.SELECTION_INSERT to colors.primary.toArgb(),
            EditorColorScheme.SELECTION_HANDLE to colors.primary.toArgb(),
            EditorColorScheme.SELECTED_TEXT_BACKGROUND to colors.primary.copy(alpha = 0.45f).toArgb(),
            EditorColorScheme.MATCHED_TEXT_BACKGROUND to colors.primary.copy(alpha = 0.22f).toArgb()
        ).forEach { (id, color) -> scheme.setColor(id, color) }
        scheme
    }
}

@Composable
fun SoraCodeEditor(
    controller: CodeEditorController,
    fileKey: Any?,
    text: String,
    filePath: String,
    readOnly: Boolean,
    marks: LineMarks,
    onTextChange: (String) -> Unit,
    onCursorChange: (cursor: Int, selecting: Boolean) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onShortcut: (EditorShortcut) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = rememberEditorColors()
    val latestCursor by rememberUpdatedState(onCursorChange)
    val latestFocus by rememberUpdatedState(onFocusChange)
    val latestShortcut by rememberUpdatedState(onShortcut)
    controller.onText = onTextChange

    AndroidView(
        modifier = modifier,
        factory = { context ->
            createEditor(context, controller).also { view ->
                controller.editor = view
                controller.fileKey = Unit
                view.subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
                    if (!controller.applying && !controller.flushScheduled) {
                        controller.flushScheduled = true
                        view.post { controller.flush() }
                    }
                }
                view.subscribeEvent(SelectionChangeEvent::class.java) { _, _ ->
                    latestCursor(view.cursor.left, view.cursor.isSelected)
                }
                view.setOnFocusChangeListener { _, focused -> latestFocus(focused) }
                view.setOnKeyListener { _, keyCode, event ->
                    val shortcut = editorShortcut(keyCode, event.isCtrlPressed, event.isShiftPressed)
                    // Both halves are consumed: an Esc left alone turns into "back".
                    if (shortcut != null && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        controller.flush()
                        latestShortcut(shortcut)
                    }
                    shortcut != null
                }
                // With a physical keyboard the code takes the arrows without a tap first.
                if (context.resources.configuration.keyboard == Configuration.KEYBOARD_QWERTY) {
                    view.post { view.requestFocus() }
                }
            }
        },
        update = { view ->
            if (view.colorScheme !== scheme) view.colorScheme = scheme
            val syntax = Syntax.languageOf(filePath)
            val restyle = controller.language.syntax != syntax || controller.language.marks != marks
            controller.language.syntax = syntax
            controller.language.marks = marks
            if (controller.fileKey != fileKey) {
                controller.fileKey = fileKey
                controller.pendingCursor = null
                controller.applying = true
                try {
                    view.setText(text)
                } finally {
                    controller.applying = false
                }
                controller.known = text
            } else {
                if (controller.known != text) {
                    val change = controller.replaceText(view, text)
                    val cursor = controller.pendingCursor ?: change?.let { it.start + it.insert.length }
                    controller.pendingCursor = null
                    controller.known = text
                    if (cursor != null) controller.moveCursor(view, cursor)
                }
                if (restyle) controller.language.analyzeManager.rerun()
            }
            if (view.isEditable == readOnly) view.isEditable = !readOnly
        },
        onRelease = { view ->
            controller.flush()
            controller.editor = null
            view.release()
        }
    )
}
