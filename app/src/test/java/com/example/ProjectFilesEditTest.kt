package com.example

import com.example.domain.Diagnostics
import com.example.domain.ProjectFilesEdit
import com.example.domain.UpdateCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectFilesEditTest {

    @Test
    fun pathsThatTheServerWouldRefuseAreRejected() {
        assertEquals("main/a.c", ProjectFilesEdit.cleanPath(" /main\\a.c "))
        listOf("", "../a.c", "main//a.c", "main/./a.c", "build/a.c", "managed_components/x.c", "a:b").forEach {
            assertNull(it, ProjectFilesEdit.cleanPath(it))
        }
    }

    @Test
    fun aComponentHasItsSourceHeaderAndCmake() {
        val files = ProjectFilesEdit.componentFiles("sensor")
        assertEquals(
            setOf("components/sensor/CMakeLists.txt", "components/sensor/sensor.c", "components/sensor/include/sensor.h"),
            files.keys
        )
        assertFalse(ProjectFilesEdit.isComponentName("main"))
        assertFalse(ProjectFilesEdit.isComponentName("My Sensor"))
    }

    @Test
    fun dependenciesAreAddedOrUpdatedWithoutBreakingTheYaml() {
        assertEquals("dependencies:\n  espressif/button: \"*\"\n", ProjectFilesEdit.addDependency("", "espressif/button", "*"))
        val yaml = "# libs\ndependencies:\n  espressif/led_strip: \"^3.1.1\"\n  idf: \">=5.2\"\n"
        assertEquals(
            yaml + "  espressif/button: \"^4.0\"\n",
            ProjectFilesEdit.addDependency(yaml, "espressif/button", "^4.0")
        )
        assertEquals(
            yaml.replace("^3.1.1", "2.0"),
            ProjectFilesEdit.addDependency(yaml, "espressif/led_strip", "2.0")
        )
        // A block form is left to the user.
        val block = "dependencies:\n  espressif/button:\n    version: \"1\"\n"
        assertNull(ProjectFilesEdit.addDependency(block, "espressif/button", "2"))
        assertFalse(ProjectFilesEdit.isDependency("a\": x", "*"))
    }

    @Test
    fun diagnosticsHideSecrets() {
        val text = Diagnostics.report(listOf("App" to "1"), "token: abc123\ncodigo 482913\nkey Zm9vYmFyZm9vYmFyZm9vYmFyZm9vYmFyZm9v\n[12/557] ok")
        assertFalse(text, "abc123" in text || "482913" in text || "Zm9vYmFy" in text)
        assertTrue(text, "[12/557] ok" in text)
    }

    @Test
    fun theVersionFileIsRead() {
        assertEquals(UpdateCheck.Version(32, "7.12.0"), UpdateCheck.parse("{\"versionCode\": 32, \"versionName\": \"7.12.0\"}"))
        assertNull(UpdateCheck.parse("<html>Not Found</html>"))
    }
}
