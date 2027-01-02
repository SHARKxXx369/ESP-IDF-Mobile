package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.usb.UsbDevice
import android.view.View
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import com.example.domain.BuildProgress
import com.example.domain.BuildRunState
import com.example.domain.BuildSize
import com.example.domain.Menuconfig
import com.example.ui.viewmodel.MenuPhase
import com.example.ui.viewmodel.MenuconfigState
import com.example.hardware.AttachedUsbDevice
import com.example.hardware.UsbDriverType
import com.example.ui.viewmodel.BuildPanelUiState
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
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
            open("flasher")
            shot(scenario, "flasher-sin-placa")

            scenario.onActivity { connectFakeBoard(it) }
            open("flasher")
            shot(scenario, "flasher")
            open("tools")
            shot(scenario, "tools")
            open("editor")
            shot(scenario, "editor")
            assertUsable("code_area")

            open("monitor")
            scenario.onActivity { feedLogs(it) }
            compose.waitForIdle()
            shot(scenario, "monitor")
            assertUsable("monitor_log_area")
            compose.onNode(hasTestTag("monitor_log_area")).performTouchInput { swipeDown() }
            compose.waitForIdle()
            shot(scenario, "monitor-arriba")
            // Whole button inside the window: it used to be cut off next to the filters.
            val jump = compose.onNode(hasTestTag("jump_to_latest_button")).fetchSemanticsNode()
            assertTrue("Jump to latest cut off", jump.boundsInRoot.width >= jump.size.width)

            scenario.onActivity { showBuildPanel(it) }
            compose.waitForIdle()
            shot(scenario, "panel")
            assertUsable("build_log_area")

            scenario.onActivity { showMenuconfig(it) }
            compose.waitForIdle()
            shot(scenario, "menuconfig")
            compose.onNode(hasTestTag("menuconfig_search")).assertExists()
        }
    }

    private fun open(screen: String) {
        val rail = compose.onAllNodes(hasTestTag("rail_$screen")).fetchSemanticsNodes().isNotEmpty()
        compose.onNode(hasTestTag("${if (rail) "rail" else "nav"}_$screen")).performClick()
        compose.waitForIdle()
    }

    /** At least five or six lines of text must fit. */
    private fun assertUsable(tag: String) {
        val height = compose.onNode(hasTestTag(tag)).fetchSemanticsNode().boundsInRoot.height
        assertTrue("$tag is only $height dp high at $label", height >= 90f)
    }

    private fun usb(activity: MainActivity) = (activity.application as IdfStudioApp).container.usbSerialManager

    @Suppress("UNCHECKED_CAST")
    private fun <T> flow(owner: Any, name: String): MutableStateFlow<T> =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner) as MutableStateFlow<T>

    private fun connectFakeBoard(activity: MainActivity) {
        val board = AttachedUsbDevice(
            "/dev/bus/usb/001/002", 0x303A, 0x1001, "ESP32-S3/C3/C6/H2 USB-Serial/JTAG",
            UsbDriverType.CDC_ACM, true, Shadow.newInstanceOf(UsbDevice::class.java)
        )
        flow<List<AttachedUsbDevice>>(usb(activity), "_devices").value = listOf(board)
        flow<AttachedUsbDevice?>(usb(activity), "_connectedDevice").value = board
    }

    private fun feedLogs(activity: MainActivity) {
        val usb = usb(activity)
        val feed = usb.javaClass.getDeclaredMethod("handleIncomingChunk", String::class.java).apply { isAccessible = true }
        for (i in 1..60) feed.invoke(usb, "I (${i * 1000}) esp32s3_blink: LED state: ${if (i % 2 == 0) "ON" else "OFF"}\n")
    }

    private fun showBuildPanel(activity: MainActivity) {
        val vm = ViewModelProvider(activity)[MainViewModel::class.java]
        val state = flow<BuildPanelUiState>(vm.buildController, "_state")
        state.value = state.value.copy(
            runState = BuildRunState.Building("job", "running", BuildProgress(300, 573)),
            size = BuildSize(190_000, 1_572_864),
            logLines = (1..80).map { "[$it/573] Building C object esp-idf/main/CMakeFiles/__idf_main.dir/file$it.c.obj" },
            elapsedS = 60.0
        )
        vm.setShowBuildPanel(true)
    }

    private fun showMenuconfig(activity: MainActivity) {
        val vm = ViewModelProvider(activity)[MainViewModel::class.java]
        vm.setShowBuildPanel(false)
        val json = menuconfigFixture()
        flow<MenuconfigState>(vm.menuconfig, "_state").value = MenuconfigState(
            phase = MenuPhase.READY,
            projectName = "Blink_LED",
            menus = Menuconfig.parseMenus(json),
            values = Menuconfig.parseValues(json),
            dirty = true
        )
    }

    /** Draws every window of the app: sheets live in their own one. */
    private fun shot(scenario: ActivityScenario<MainActivity>, name: String) {
        val dir = System.getenv("SCREENSHOTS_DIR") ?: return
        scenario.onActivity {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val wm = Class.forName("android.view.WindowManagerGlobal")
            val global = wm.getMethod("getInstance").invoke(null)
            val views = wm.getDeclaredField("mViews").apply { isAccessible = true }.get(global) as List<*>
            views.forEach { (it as View).draw(canvas) }
            File(dir).mkdirs()
            File(dir, "${label}_$name.png").outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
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
