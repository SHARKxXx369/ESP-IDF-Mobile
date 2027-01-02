package com.example.domain

/** Small lexer behind the editor colours: C and C++, and the '#' comment files of a project. */
object Syntax {
    enum class Kind { PLAIN, KEYWORD, TYPE, STRING, COMMENT, MACRO, NUMBER }

    /** A run of one colour, from [start] to the start of the next run. */
    data class Token(val start: Int, val kind: Kind)

    /** [inComment] says whether a block comment stays open on the next line. */
    data class Line(val tokens: List<Token>, val inComment: Boolean)

    enum class Language { C, HASH, PLAIN }

    fun languageOf(path: String): Language {
        val name = path.substringAfterLast('/').lowercase()
        return when {
            name.substringAfterLast('.') in setOf("c", "h", "cpp", "hpp", "cc", "ino") -> Language.C
            name.startsWith("sdkconfig") || name.startsWith("kconfig") -> Language.HASH
            name.substringAfterLast('.') in setOf("txt", "cmake", "csv", "yml", "yaml", "py", "projbuild") -> Language.HASH
            else -> Language.PLAIN
        }
    }

    private val KEYWORDS = setOf(
        "if", "else", "for", "while", "do", "switch", "case", "default", "break", "continue", "goto",
        "return", "static", "const", "typedef", "struct", "union", "enum", "sizeof", "volatile",
        "extern", "inline", "NULL", "true", "false", "class", "public", "private", "protected",
        "namespace", "new", "delete", "nullptr", "template", "virtual"
    )

    private val TYPES = setOf(
        "void", "int", "char", "short", "long", "float", "double", "unsigned", "signed", "bool",
        "uint8_t", "uint16_t", "uint32_t", "uint64_t", "int8_t", "int16_t", "int32_t", "int64_t",
        "size_t", "esp_err_t", "esp_event_base_t", "QueueHandle_t", "TaskHandle_t", "SemaphoreHandle_t",
        "wifi_init_config_t", "wifi_config_t", "gpio_config_t", "esp_chip_info_t"
    )

    private fun isWordStart(c: Char) = c.isLetter() || c == '_'
    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'

    fun tokenize(line: String, language: Language, inComment: Boolean = false): Line {
        val tokens = ArrayList<Token>()
        fun mark(start: Int, kind: Kind) {
            if (tokens.lastOrNull()?.kind != kind) tokens.add(Token(start, kind))
        }
        if (language == Language.PLAIN) return Line(listOf(Token(0, Kind.PLAIN)), false)
        val c = language == Language.C
        var i = 0
        var include = false

        /** Colours a comment up to its end; true if it does not close on this line. */
        fun blockComment(from: Int, searchFrom: Int): Boolean {
            mark(from, Kind.COMMENT)
            val end = line.indexOf("*/", searchFrom)
            i = if (end < 0) line.length else end + 2
            return end < 0
        }

        if (inComment && blockComment(0, 0)) return Line(tokens, true)

        // Preprocessor directive: "#define", "# include"...
        val first = line.indexOfFirst { !it.isWhitespace() }
        if (c && i == 0 && first >= 0 && line[first] == '#') {
            var end = first + 1
            while (end < line.length && line[end].isWhitespace()) end++
            val nameStart = end
            while (end < line.length && isWordChar(line[end])) end++
            mark(0, Kind.MACRO)
            include = line.substring(nameStart, end) == "include"
            i = end
        }

        while (i < line.length) {
            val ch = line[i]
            val next = line.getOrNull(i + 1)
            when {
                c && ch == '/' && next == '/' -> {
                    mark(i, Kind.COMMENT)
                    i = line.length
                }
                c && ch == '/' && next == '*' -> if (blockComment(i, i + 2)) return Line(tokens, true)
                !c && ch == '#' -> {
                    mark(i, Kind.COMMENT)
                    i = line.length
                }
                ch == '"' || (c && ch == '\'') -> {
                    mark(i, Kind.STRING)
                    var end = i + 1
                    while (end < line.length && line[end] != ch) end += if (line[end] == '\\') 2 else 1
                    i = (end + 1).coerceAtMost(line.length)
                }
                include && ch == '<' -> {
                    mark(i, Kind.STRING)
                    val end = line.indexOf('>', i)
                    i = if (end < 0) line.length else end + 1
                }
                ch.isDigit() -> {
                    mark(i, Kind.NUMBER)
                    while (i < line.length && (isWordChar(line[i]) || line[i] == '.')) i++
                }
                isWordStart(ch) -> {
                    var end = i
                    while (end < line.length && isWordChar(line[end])) end++
                    val word = line.substring(i, end)
                    val kind = when {
                        word in KEYWORDS -> Kind.KEYWORD
                        word in TYPES -> Kind.TYPE
                        word.startsWith("ESP_") || word.startsWith("CONFIG_") || word.startsWith("GPIO_") -> Kind.MACRO
                        else -> Kind.PLAIN
                    }
                    mark(i, kind)
                    i = end
                }
                else -> {
                    mark(i, Kind.PLAIN)
                    i++
                }
            }
        }
        if (tokens.isEmpty()) tokens.add(Token(0, Kind.PLAIN))
        return Line(tokens, false)
    }
}
