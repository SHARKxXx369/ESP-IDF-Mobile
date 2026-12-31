package com.example

import com.example.domain.EspTarget
import com.example.domain.LedType
import com.example.domain.ProjectPaths
import com.example.domain.ProjectTemplateType
import com.example.domain.ProjectTemplates
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectPathsTest {
    private val main = "idf_component_register(\n    SRCS \"main.c\"\n    INCLUDE_DIRS \".\"\n    REQUIRES log\n)\n"

    @Test
    fun repeatedNamesShowTheirPath() {
        val labels = ProjectPaths.tabLabels(listOf("CMakeLists.txt", "main/CMakeLists.txt", "main/main.c"))
        assertEquals("./CMakeLists.txt", labels["CMakeLists.txt"])
        assertEquals("main/CMakeLists.txt", labels["main/CMakeLists.txt"])
        assertEquals("main.c", labels["main/main.c"])
    }

    @Test
    fun sourceIsAddedAndRemovedOnlyInSrcs() {
        val added = ProjectPaths.updateSrcs(main, "drivers/sensor.c", add = true)!!
        assertEquals(main.replace("\"main.c\"", "\"main.c\" \"drivers/sensor.c\""), added)
        assertNull("already listed", ProjectPaths.updateSrcs(added, "drivers/sensor.c", add = true))
        assertEquals(main, ProjectPaths.updateSrcs(added, "drivers/sensor.c", add = false))
        assertNull("never leaves SRCS empty", ProjectPaths.updateSrcs(main, "main.c", add = false))
    }

    @Test
    fun oneLineAndUnquotedListsWork() {
        assertEquals(
            "idf_component_register(SRCS main.c \"b.c\" INCLUDE_DIRS .)",
            ProjectPaths.updateSrcs("idf_component_register(SRCS main.c INCLUDE_DIRS .)", "b.c", add = true)
        )
        assertEquals(
            "idf_component_register(SRCS \"main.c\" \"b.c\")",
            ProjectPaths.updateSrcs("idf_component_register(SRCS \"main.c\")", "b.c", add = true)
        )
    }

    @Test
    fun globAndVariablesAreLeftAlone() {
        assertNull(ProjectPaths.updateSrcs("idf_component_register(SRC_DIRS \".\")", "b.c", add = true))
        assertNull(ProjectPaths.updateSrcs("idf_component_register(SRCS \${files} INCLUDE_DIRS \".\")", "b.c", add = true))
    }

    @Test
    fun nearestComponentOwnsTheSource() {
        val cmakes = mapOf("CMakeLists.txt" to "project(x)", "main/CMakeLists.txt" to main)
        assertEquals("main/CMakeLists.txt", ProjectPaths.owningCmake("main/drivers/a.c", cmakes))
        assertNull(ProjectPaths.owningCmake("components/x/a.c", cmakes))
        assertNull(ProjectPaths.owningCmake("a.c", cmakes))
        assertTrue(ProjectPaths.isSource("main/a.cpp") && !ProjectPaths.isSource("main/a.h"))
    }

    /** Also writes every ESP32-S3 template when TEMPLATES_DIR is set, so CI can compile them for real. */
    @Test
    fun everyTemplateUsesMinimalBuildBeforeProject() {
        val out = System.getenv("TEMPLATES_DIR")?.let(::File)
        val cases = ProjectTemplates.templatesFor(EspTarget.ESP32_S3).map { it to LedType.GPIO } +
            (ProjectTemplateType.BLINK to LedType.WS2812)
        cases.forEach { (template, led) ->
            val name = "${template.name}_${led.name}".lowercase()
            val files = ProjectTemplates.generateFiles(name, EspTarget.ESP32_S3, template, ledType = led)
            val root = files.getValue("CMakeLists.txt")
            val minimal = root.indexOf("idf_build_set_property(MINIMAL_BUILD ON)")
            assertTrue(minimal in 1 until root.indexOf("project($name)"))
            out?.let { dir ->
                files.forEach { (path, content) ->
                    File(dir, "$name/$path").apply { parentFile!!.mkdirs() }.writeText(content)
                }
            }
        }
    }
}
