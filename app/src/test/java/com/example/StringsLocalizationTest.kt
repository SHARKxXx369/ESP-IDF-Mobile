package com.example

import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StringsLocalizationTest {

    private fun resolveResFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/res/$relativePath"),
            File("app/src/main/res/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    private fun parseStrings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i)
            val name = el.attributes.getNamedItem("name").nodeValue
            map[name] = el.textContent
        }
        return map
    }

    private fun parsePlurals(file: File): Map<String, Map<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("plurals")
        val result = LinkedHashMap<String, Map<String, String>>()
        for (i in 0 until nodes.length) {
            val pluralNode = nodes.item(i)
            val name = pluralNode.attributes.getNamedItem("name").nodeValue
            val items = LinkedHashMap<String, String>()
            val children = pluralNode.childNodes
            for (j in 0 until children.length) {
                val child = children.item(j)
                if (child.nodeName == "item") {
                    val qty = child.attributes.getNamedItem("quantity").nodeValue
                    items[qty] = child.textContent
                }
            }
            result[name] = items
        }
        return result
    }

    private fun formatPlaceholders(value: String): List<String> {
        val regex = Regex("%(?:\\d+\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[bBhHsScCdoxXeEfgGaAtT%]")
        return regex.findAll(value).map { it.value }.sorted().toList()
    }

    @Test
    fun appNameLivesOnlyInDefaultValuesAsPlainSingleLine() {
        val enFile = resolveResFile("values/strings.xml")
        val esFile = resolveResFile("values-es/strings.xml")

        val appNameLines = enFile.readLines().filter { it.contains("name=\"app_name\"") }
        assertEquals("Expected exactly one app_name line in values/strings.xml", 1, appNameLines.size)
        val line = appNameLines.single().trim()
        assertTrue(
            "app_name must be <string name=\"app_name\">...</string> with no extra attributes, got: $line",
            Regex("""^<string name="app_name">[^<]+</string>$""").matches(line)
        )

        val esStrings = parseStrings(esFile)
        assertFalse("values-es/strings.xml must not define app_name", esStrings.containsKey("app_name"))
    }

    @Test
    fun stringAndPluralKeysAndPlaceholdersMatchBetweenEnAndEs() {
        val enFile = resolveResFile("values/strings.xml")
        val esFile = resolveResFile("values-es/strings.xml")

        val enStrings = parseStrings(enFile).filterKeys { it != "app_name" }
        val esStrings = parseStrings(esFile)

        val missingInEs = enStrings.keys - esStrings.keys
        val extraInEs = esStrings.keys - enStrings.keys
        assertTrue("Missing strings in values-es: $missingInEs", missingInEs.isEmpty())
        assertTrue("Extra strings in values-es: $extraInEs", extraInEs.isEmpty())

        for ((key, enValue) in enStrings) {
            val esValue = esStrings.getValue(key)
            assertTrue("Blank Spanish string for $key", esValue.isNotBlank())
            assertEquals(
                "Format placeholders differ for string '$key'",
                formatPlaceholders(enValue),
                formatPlaceholders(esValue)
            )
        }

        val enPlurals = parsePlurals(enFile)
        val esPlurals = parsePlurals(esFile)
        assertEquals("Plurals keys mismatch", enPlurals.keys, esPlurals.keys)
        for ((key, enItems) in enPlurals) {
            val esItems = esPlurals.getValue(key)
            assertEquals("Plural quantities mismatch for '$key'", enItems.keys, esItems.keys)
            for ((qty, enValue) in enItems) {
                assertEquals(
                    "Format placeholders differ for plural '$key'[$qty]",
                    formatPlaceholders(enValue),
                    formatPlaceholders(esItems.getValue(qty))
                )
            }
        }
    }

    @Test
    fun resolvesStringsAndPluralsInEnglishAndSpanish() {
        val base = ApplicationProvider.getApplicationContext<IdfStudioApp>()

        val enConfig = Configuration(base.resources.configuration).apply { setLocale(Locale.ENGLISH) }
        val enRes = base.createConfigurationContext(enConfig).resources
        assertEquals("Projects", enRes.getString(R.string.nav_projects))
        assertEquals("Tools", enRes.getString(R.string.nav_tools))
        assertEquals("1 project", enRes.getQuantityString(R.plurals.projects_count, 1, 1))
        assertEquals("3 projects", enRes.getQuantityString(R.plurals.projects_count, 3, 3))

        val esConfig = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag("es")) }
        val esRes = base.createConfigurationContext(esConfig).resources
        assertEquals("Proyectos", esRes.getString(R.string.nav_projects))
        assertEquals("Herram.", esRes.getString(R.string.nav_tools))
        assertEquals("IDF Studio", esRes.getString(R.string.app_name))
        assertEquals("1 proyecto", esRes.getQuantityString(R.plurals.projects_count, 1, 1))
        assertEquals("3 proyectos", esRes.getQuantityString(R.plurals.projects_count, 3, 3))
    }
}
