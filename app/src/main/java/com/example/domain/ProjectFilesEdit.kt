package com.example.domain

/** Pure rules to rename files, create components and add registry dependencies. */
object ProjectFilesEdit {
    private val generated = setOf("build", "managed_components")
    private val badChar = Regex("""[\\:*?"<>|\u0000-\u001f]""")
    private val componentName = Regex("[a-z][a-z0-9_]{0,39}")
    private val dependencyName = Regex("([a-z0-9][a-z0-9_-]*/)?[a-z0-9][a-z0-9_-]*")
    private val dependencyVersion = Regex("""[0-9A-Za-z.*^~<>=!, +-]{1,40}""")

    /** A clean relative path inside the project, or null if the build server would refuse it. */
    fun cleanPath(raw: String): String? {
        val path = raw.trim().replace('\\', '/').trim('/')
        val parts = path.split('/')
        if (path.isEmpty() || parts.first() in generated) return null
        if (parts.any { it.isBlank() || it == "." || it == ".." || badChar.containsMatchIn(it) }) return null
        return path
    }

    fun isComponentName(name: String) = componentName.matches(name) && name != "main"

    /** A component with one source and its public header. `main` sees it without more changes. */
    fun componentFiles(name: String): Map<String, String> {
        val base = "components/$name"
        return mapOf(
            "$base/CMakeLists.txt" to
                "idf_component_register(SRCS \"$name.c\"\n                    INCLUDE_DIRS \"include\")\n",
            "$base/include/$name.h" to "#pragma once\n\nvoid ${name}_init(void);\n",
            "$base/$name.c" to "#include \"$name.h\"\n\nvoid ${name}_init(void)\n{\n}\n"
        )
    }

    fun isDependency(name: String, version: String) =
        dependencyName.matches(name) && dependencyVersion.matches(version)

    /**
     * Returns `idf_component.yml` with [name] at [version], or null when the file uses a form this
     * cannot edit safely (a dependency written as a block, or dependencies written inline).
     */
    fun addDependency(yaml: String, name: String, version: String): String? {
        val entry = "$name: \"$version\""
        val lines = yaml.trimEnd('\n').split('\n').toMutableList()
        if (yaml.isBlank()) lines.clear()
        val head = lines.indexOfFirst { it.startsWith("dependencies:") }
        if (head < 0) {
            lines += "dependencies:"
            lines += "  $entry"
        } else {
            val rest = lines[head].removePrefix("dependencies:").substringBefore('#').trim()
            if (rest.isNotEmpty() && rest != "{}") return null
            lines[head] = "dependencies:"
            var end = head + 1
            while (end < lines.size && (lines[end].isBlank() || lines[end].first().isWhitespace() || lines[end].startsWith("#"))) end++
            val block = (head + 1 until end).filter { lines[it].isNotBlank() && !lines[it].trimStart().startsWith("#") }
            val indent = block.firstOrNull()?.let { lines[it].takeWhile(Char::isWhitespace) } ?: "  "
            val existing = block.firstOrNull {
                val line = lines[it]
                line.takeWhile(Char::isWhitespace) == indent && line.trim().substringBefore(':').trim('"', '\'') == name
            }
            when {
                existing == null -> lines.add((block.lastOrNull() ?: head) + 1, indent + entry)
                lines[existing].substringAfter(':').isBlank() -> return null
                else -> lines[existing] = indent + entry
            }
        }
        return lines.joinToString("\n") + "\n"
    }
}
