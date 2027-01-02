package com.example.domain

import com.squareup.moshi.Moshi

/** An error or warning clangd sees in the text of the editor; line and column start at 1. */
data class Diagnostic(val line: Int, val column: Int, val severity: String, val message: String)

/** What clangd has answered: completions for one word and the problems of one file. */
data class CodeAssist(
    val path: String = "",
    val wordStart: Int = -1,
    val prefix: String = "",
    val items: List<String> = emptyList(),
    val diagnosticsPath: String = "",
    val diagnostics: List<Diagnostic> = emptyList(),
    /** Why there is no answer, for example that the project was never compiled. */
    val notice: String = ""
)

object Assist {
    private val adapter = Moshi.Builder().build().adapter(Any::class.java)
    private val sources = listOf(".c", ".h", ".cpp", ".cc", ".cxx", ".hpp")

    fun isSource(path: String) = sources.any { path.endsWith(it) }

    /** Line and character, both from 0, as language servers count them. */
    fun position(text: String, cursor: Int): Pair<Int, Int> {
        val before = text.substring(0, cursor.coerceIn(0, text.length))
        return before.count { it == '\n' } to before.length - (before.lastIndexOf('\n') + 1)
    }

    private fun isWordEnd(text: String, cursor: Int) =
        cursor >= text.length || !(text[cursor].isLetterOrDigit() || text[cursor] == '_')

    /** At the end of a word being typed, or right after `.`, `->` or `::`. */
    fun wantsCompletion(text: String, cursor: Int): Boolean {
        if (cursor !in 1..text.length || !isWordEnd(text, cursor)) return false
        val word = EditorTools.wordBefore(text, cursor)
        if (word.isNotEmpty()) return !word.first().isDigit()
        val before = text.substring(0, cursor)
        return (before.endsWith(".") && before.getOrNull(before.length - 2)?.isDigit() != true) ||
            before.endsWith("->") || before.endsWith("::")
    }

    /** The answer still valid for what is typed now: more letters narrow it down. */
    fun suggestions(assist: CodeAssist, path: String, text: String, cursor: Int, limit: Int = 12): List<String> {
        if (assist.path != path || !wantsCompletion(text, cursor)) return emptyList()
        val word = EditorTools.wordBefore(text, cursor)
        if (cursor - word.length != assist.wordStart || !word.startsWith(assist.prefix)) return emptyList()
        val found = if (word == assist.prefix) assist.items
        else assist.items.filter { it.startsWith(word, ignoreCase = true) }
        return found.filter { it != word }.take(limit)
    }

    private fun list(json: String, key: String): List<Map<*, *>> =
        ((adapter.fromJson(json) as? Map<*, *>)?.get(key) as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()

    fun parseItems(json: String): List<String> = list(json, "items").mapNotNull { it["insert"] as? String }

    fun parseDiagnostics(json: String): List<Diagnostic> = list(json, "diagnostics").mapNotNull {
        Diagnostic(
            line = (it["line"] as? Double)?.toInt() ?: return@mapNotNull null,
            column = (it["column"] as? Double)?.toInt() ?: 1,
            severity = it["severity"] as? String ?: "error",
            message = (it["message"] as? String).orEmpty().substringBefore('\n')
        )
    }

    /** Line number to "is an error", like the compiler marks of the editor. */
    fun marks(diagnostics: List<Diagnostic>): Map<Int, Boolean> =
        diagnostics.groupBy { it.line }.mapValues { (_, found) -> found.any { it.severity == "error" } }

    /** The problem to spell out: the one on the cursor's line, else the first error. */
    fun highlight(diagnostics: List<Diagnostic>, line: Int): Diagnostic? =
        diagnostics.firstOrNull { it.line == line } ?: diagnostics.firstOrNull { it.severity == "error" }
}
