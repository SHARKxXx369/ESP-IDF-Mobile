package com.example.domain

import com.squareup.moshi.Moshi

/** One entry of ESP-IDF's kconfig_menus.json. */
data class MenuNode(
    val id: String,
    /** menu, choice, bool, int, hex, string or float. */
    val type: String,
    val name: String?,
    val title: String,
    val help: String?,
    val children: List<MenuNode>
)

/** What kconfserver reports for the open project; visibility is keyed by node id, the rest by name. */
data class MenuValues(
    val values: Map<String, Any?> = emptyMap(),
    val visible: Map<String, Boolean> = emptyMap(),
    val ranges: Map<String, Pair<Double, Double>> = emptyMap(),
    val errors: List<String> = emptyList()
) {
    fun isVisible(node: MenuNode) = visible[node.id] != false

    fun isOn(node: MenuNode) = values[node.name] == true

    /** The value as menuconfig shows it: hex with 0x, whole numbers without decimals. */
    fun text(node: MenuNode): String {
        val v = values[node.name] ?: return ""
        if (v !is Double || node.type == "float") return v.toString()
        val n = v.toLong()
        return if (node.type == "hex") "0x" + java.lang.Long.toHexString(n) else n.toString()
    }

    fun selected(choice: MenuNode): MenuNode? = choice.children.firstOrNull { isOn(it) }
}

/** A row of the list: the node and, in search results, where it lives. */
data class MenuRow(val node: MenuNode, val place: String = "", val choice: MenuNode? = null)

object Menuconfig {
    private val adapter = Moshi.Builder().build().adapter(Any::class.java)

    private fun obj(json: String): Map<*, *> =
        adapter.fromJson(json) as? Map<*, *> ?: throw IllegalArgumentException("Invalid menuconfig data")

    fun parseMenus(json: String): List<MenuNode> = nodes(obj(json)["menus"])

    fun parseValues(json: String): MenuValues {
        val root = obj(json)
        fun map(key: String) = (root[key] as? Map<*, *>).orEmpty().entries.associate { it.key.toString() to it.value }
        return MenuValues(
            values = map("values"),
            visible = map("visible").mapValues { it.value == true },
            ranges = map("ranges").mapNotNull { (key, value) ->
                val list = value as? List<*> ?: return@mapNotNull null
                val low = list.getOrNull(0) as? Double ?: return@mapNotNull null
                val high = list.getOrNull(1) as? Double ?: return@mapNotNull null
                key to (low to high)
            }.toMap(),
            errors = (root["errors"] as? List<*>).orEmpty().map { it.toString() }
        )
    }

    private fun nodes(raw: Any?): List<MenuNode> = (raw as? List<*>).orEmpty().mapNotNull { item ->
        val map = item as? Map<*, *> ?: return@mapNotNull null
        val name = map["name"] as? String
        MenuNode(
            id = map["id"] as? String ?: name ?: return@mapNotNull null,
            type = map["type"] as? String ?: "menu",
            name = name,
            title = (map["title"] as? String).orEmpty(),
            help = (map["help"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            children = nodes(map["children"])
        )
    }

    /** The children of a node that have a prompt; the ones without one pass their own children up. */
    fun shown(nodes: List<MenuNode>, state: MenuValues): List<MenuNode> = nodes.flatMap { node ->
        when {
            node.title.isEmpty() -> shown(node.children, state)
            !state.isVisible(node) -> emptyList()
            else -> listOf(node)
        }
    }

    fun find(menus: List<MenuNode>, id: String): MenuNode? {
        menus.forEach { node ->
            if (node.id == id) return node
            find(node.children, id)?.let { return it }
        }
        return null
    }

    /** Whether tapping the row opens another list. */
    fun opens(node: MenuNode, state: MenuValues): Boolean =
        node.type != "choice" && shown(node.children, state).isNotEmpty()

    fun search(menus: List<MenuNode>, state: MenuValues, query: String, limit: Int = 100): List<MenuRow> {
        val text = query.trim().removePrefix("CONFIG_")
        if (text.isEmpty()) return emptyList()
        val found = mutableListOf<MenuRow>()
        fun walk(nodes: List<MenuNode>, place: String, choice: MenuNode?) {
            for (node in shown(nodes, state)) {
                if (found.size >= limit) return
                if (node.title.contains(text, true) || node.name?.contains(text, true) == true) {
                    found += MenuRow(node, place, choice)
                }
                // The options of a choice are found through the choice itself.
                walk(node.children, if (place.isEmpty()) node.title else "$place › ${node.title}",
                    node.takeIf { it.type == "choice" })
            }
        }
        walk(menus, "", null)
        return found
    }
}
