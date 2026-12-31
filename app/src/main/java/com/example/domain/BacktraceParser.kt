package com.example.domain

object BacktraceParser {

    private val BACKTRACE_LINE_REGEX = Regex("""Backtrace:\s*(.+)""", RegexOption.IGNORE_CASE)
    private val FRAME_PAIR_REGEX = Regex("""(0x[0-9a-fA-F]+):0x[0-9a-fA-F]+""")

    /**
     * Extracts PC addresses (the part before `:`) from a serial monitor line containing
     * `Backtrace: 0xPC:0xSP ...`. Returns an empty list if not a backtrace line.
     */
    fun extractProgramCounters(line: String): List<String> {
        val match = BACKTRACE_LINE_REGEX.find(line) ?: return emptyList()
        val tail = match.groupValues[1]
        return FRAME_PAIR_REGEX.findAll(tail)
            .map { it.groupValues[1] }
            .filter { it.length in 3..10 }
            .take(100)
            .toList()
    }
}
