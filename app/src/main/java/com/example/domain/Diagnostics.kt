package com.example.domain

/** Text a user can paste in a bug report. Secrets never belong in it. */
object Diagnostics {
    private val token = Regex("""[A-Za-z0-9_\-]{32,}""")
    private val secretLine = Regex("""(?i)\b(token|bearer|codigo|código|code|password|contraseña)\b(\s*[:=]?\s*)\S+""")
    private val pairingCode = Regex("""(?<![\w.])\d{6}(?![\w.])""")

    fun redact(line: String): String = line
        .replace(secretLine) { "${it.groupValues[1]}${it.groupValues[2]}***" }
        .replace(token, "***")
        .replace(pairingCode, "***")

    fun report(fields: List<Pair<String, String>>, log: String, lines: Int = 60): String = buildString {
        fields.forEach { (name, value) -> appendLine("$name: $value") }
        appendLine()
        log.lineSequence().filter { it.isNotBlank() }.toList().takeLast(lines).forEach { appendLine(redact(it)) }
    }
}
