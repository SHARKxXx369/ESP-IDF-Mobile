package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Opens the real app at the common screen ratios and visits every screen.
 * With SCREENSHOTS_DIR set, it also saves a PNG of each one to review by eye.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ScreenRatiosTest(private val label: String, private val w: Int, private val h: Int) {

    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun everyScreenRenders() {
        RuntimeEnvironment.setQualifiers("w${w}dp-h${h}dp-${if (w > h) "land" else "port"}-mdpi")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitForIdle()
            shot(scenario, "projects")
            val nav = if (compose.onAllNodes(hasTestTag("rail_monitor")).fetchSemanticsNodes().isNotEmpty()) "rail" else "nav"
            for (screen in listOf("editor", "monitor", "flasher", "tools")) {
                compose.onNode(hasTestTag("${nav}_$screen")).performClick()
                if (screen == "monitor") scenario.onActivity { feedLogs(it) }
                compose.waitForIdle()
                shot(scenario, screen)
            }
        }
    }

    private fun feedLogs(activity: MainActivity) {
        val usb = (activity.application as IdfStudioApp).container.usbSerialManager
        val feed = usb.javaClass.getDeclaredMethod("handleIncomingChunk", String::class.java).apply { isAccessible = true }
        for (i in 1..40) feed.invoke(usb, "I (${i * 1000}) esp32s3_blink: LED state: ${if (i % 2 == 0) "ON" else "OFF"}\n")
    }

    private fun shot(scenario: ActivityScenario<MainActivity>, name: String) {
        val dir = System.getenv("SCREENSHOTS_DIR") ?: return
        scenario.onActivity { activity ->
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val view: View = activity.window.decorView
            view.draw(Canvas(bitmap))
            File(dir).mkdirs()
            File(dir, "${label}_$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun sizes(): List<Array<Any>> = listOf(
            arrayOf("19.5x9-v", 360, 780), arrayOf("19.5x9-h", 780, 360),
            arrayOf("21x9-v", 384, 896), arrayOf("21x9-h", 896, 384),
            arrayOf("16x9-v", 360, 640), arrayOf("16x9-h", 1280, 720),
            arrayOf("16x10-v", 800, 1280), arrayOf("16x10-h", 1280, 800),
            arrayOf("4x3-v", 768, 1024), arrayOf("4x3-h", 1024, 768),
            arrayOf("10x9-v", 750, 832), arrayOf("10x9-h", 832, 750),
            arrayOf("dividida", 360, 380)
        )
    }
}
