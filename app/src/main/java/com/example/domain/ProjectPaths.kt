package com.example.domain

/** Pure helpers for file tabs and for keeping a component's SRCS list in sync with its files. */
object ProjectPaths {
    private val sourceExtensions = setOf("c", "cc", "cpp", "cxx", "s")
    private val srcsBlock = Regex("""\bSRCS\b((?:\s+(?:"[^"\n]*"|[\w./-]+(?=[\s)])))*)""")
    private val keyword = Regex("""\s+[A-Z][A-Z_]+(?=[\s)])""")

    /** Files that share a name (e.g. both CMakeLists.txt) show their path; the rest only the name. */
    fun tabLabels(paths: List<String>): Map<String, String> {
        val repeated = paths.groupingBy { it.substringAfterLast('/') }.eachCount().filterValues { it > 1 }.keys
        return paths.associateWith { path ->
            val name = path.substringAfterLast('/')
            when {
                name !in repeated -> name
                '/' in path -> path
                else -> "./$name"
            }
        }
    }

    fun isSource(path: String): Boolean = path.substringAfterLast('.', "").lowercase() in sourceExtensions

    /** Nearest component CMakeLists.txt that would compile [sourcePath], or null. */
    fun owningCmake(sourcePath: String, cmakeContents: Map<String, String>): String? {
        var dir = sourcePath.substringBeforeLast('/', "")
        while (dir.isNotEmpty()) {
            val cmake = "$dir/CMakeLists.txt"
            if (cmakeContents[cmake]?.contains("idf_component_register") == true) return cmake
            dir = dir.substringBeforeLast('/', "")
        }
        return null
    }

    /**
     * Returns [cmake] with [source] added to or removed from SRCS, or null when nothing should change:
     * already in sync, no literal SRCS list (SRC_DIRS, GLOB, variables), or it would empty the list.
     */
    fun updateSrcs(cmake: String, source: String, add: Boolean): String? {
        val match = srcsBlock.find(cmake) ?: return null
        val group = match.groups[1] ?: return null
        // Unquoted ALL_CAPS words are the next CMake keyword (INCLUDE_DIRS...), not a file.
        val end = keyword.find(group.value)?.range?.first ?: group.value.length
        val list = group.value.substring(0, end)
        val entry = Regex("""\s+(?:"${Regex.escape(source)}"|${Regex.escape(source)}(?=\s|$))""")
        val present = entry.containsMatchIn(list)
        if (list.isBlank() || present == add) return null
        val updated = if (add) "$list \"$source\"" else list.replace(entry, "")
        if (updated.isBlank()) return null
        val start = group.range.first
        return cmake.replaceRange(start, start + end, updated)
    }
}
