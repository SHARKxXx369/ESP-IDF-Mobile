package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.domain.ProjectZipManager
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ProjectZipLimitTest {

    @Test
    fun `oversized file does not reject the files after it`() = runBlocking {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun add(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            add("p/data.csv", ByteArray(11 * 1024 * 1024) { '0'.code.toByte() })
            add("p/CMakeLists.txt", "project(p)\n".toByteArray())
            add("p/main/main.c", "void app_main(void) {}\n".toByteArray())
            add("p/fake.txt", ByteArray(4096).also { java.util.Random(1).nextBytes(it) })
        }
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        val uri = Uri.parse("content://test/project.zip")
        shadowOf(resolver).registerInputStream(uri, ByteArrayInputStream(out.toByteArray()))

        val project = ProjectZipManager.importProjectFromZip(resolver, uri).getOrThrow()

        assertEquals(setOf("CMakeLists.txt", "main/main.c"), project.files.keys)
        assertEquals(listOf("data.csv", "fake.txt"), project.unsupportedFiles)
    }
}
