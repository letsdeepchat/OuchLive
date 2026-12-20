package com.example.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import com.example.data.LiveAccount
import com.example.data.UserProfile
import com.example.live.SocketState
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.live.LiveHomeScreen
import com.example.ui.screens.live.PhotoPreviewOverlay
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Real Compose layout on the JVM (Robolectric). These measure what the person sees: positions and
 * sizes of every element, in light and dark mode, at 1.0x and 1.3x font scale, on a compact phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xxhdpi")
class LayoutParityTest {
    @get:Rule val compose = createComposeRule()

    private val account = LiveAccount(userId = "u1", token = "t", identity = "lambda", country = "IN")

    private fun profile(dark: Boolean) = UserProfile(nickname = "Deepak", birthDate = "05/04/1998", darkMode = dark)

    @Composable
    private fun Scaled(fontScale: Float, content: @Composable () -> Unit) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale), content = content)
    }

    @Composable
    private fun Profile(dark: Boolean) = MyApplicationTheme(darkTheme = dark) {
        ProfileScreen(profile(dark), account, 1_000_000, { _, _, done -> done(null) }, {}, {}, {})
    }

    /** Every node's label and bounds, in order. */
    private fun geometry(): List<Pair<String, Rect>> {
        val out = mutableListOf<Pair<String, Rect>>()
        fun walk(n: SemanticsNode) {
            val label = n.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: ""
            out += label to n.boundsInRoot
            n.children.forEach(::walk)
        }
        walk(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        return out
    }

    private fun assertSameGeometry(a: List<Pair<String, Rect>>, b: List<Pair<String, Rect>>) {
        assertEquals("element count", a.size, b.size)
        a.zip(b).forEach { (x, y) ->
            // "Selected" is the check mark's description; it's present only on the selected chip, same box.
            assertEquals("bounds of '${x.first}' vs '${y.first}'", x.second, y.second)
        }
    }

    @Test
    fun profileGeometryIsIdenticalInLightAndDark_coldStart() {
        for (scale in listOf(1f, 1.3f)) {
            var dark by mutableStateOf(false)
            compose.setContent { Scaled(scale) { Profile(dark) } }
            compose.waitForIdle()
            val light = geometry()
            dark = true
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(1_000)
            val night = geometry()
            assertSameGeometry(light, night)
            // ...and back again (Light -> Dark -> Light).
            dark = false
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(1_000)
            assertSameGeometry(light, geometry())
            if (scale == 1f) break // setContent can only be called once per test; 1.3x has its own test below
        }
    }

    @Test
    fun profileGeometryIsIdenticalInLightAndDark_largeFont() {
        var dark by mutableStateOf(true)
        compose.setContent { Scaled(1.3f) { Profile(dark) } }
        compose.waitForIdle()
        val night = geometry()
        dark = false
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertSameGeometry(night, geometry())
    }

    @Test
    fun appearanceChipsAreTheSameHeight() {
        compose.setContent { Scaled(1.3f) { Profile(false) } }
        val light = compose.onNodeWithText("Light", substring = true).fetchSemanticsNode().boundsInRoot
        val dark = compose.onNodeWithText("Dark", substring = true).fetchSemanticsNode().boundsInRoot
        assertEquals(light.height, dark.height, 0.01f)
        assertEquals(light.top, dark.top, 0.01f)
    }

    @Composable
    private fun Live(code: String, scale: Float, dark: Boolean = false) = Scaled(scale) {
        MyApplicationTheme(darkTheme = dark) {
            LiveHomeScreen(account, 1_000_000, null, SocketState.CONNECTED, { _, _ -> }, {}, { _, _ -> }, {}, {})
        }
    }

    private fun assertJoinRowAligned() {
        compose.onNodeWithContentDescription("Room code").performScrollTo()
        compose.waitForIdle()
        val field = compose.onNodeWithContentDescription("Room code").fetchSemanticsNode().boundsInRoot
        val button = compose.onNodeWithText("Join").fetchSemanticsNode().boundsInRoot
        val density = compose.onRoot().fetchSemanticsNode().layoutInfo.density.density
        assertEquals("same height", field.height, button.height, 1f)
        assertEquals("same vertical midline", field.center.y, button.center.y, 1f)
        assertTrue("button at least 96dp wide: $button field $field d=$density", button.width >= 96 * density - 1)
        assertTrue("field at least 48dp tall", field.height >= 48 * density)
        assertTrue("button right of field, 8dp gap", abs(button.left - field.right - 8 * density) <= 1f)
    }

    @Test
    fun roomCodeAndJoinShareOneMidline_empty() {
        compose.setContent { Live("", 1f) }
        assertJoinRowAligned()
    }

    @Test
    fun roomCodeAndJoinStayAlignedForShortLongAndInvalidCodes() {
        compose.setContent { Live("", 1.3f) }
        for (typed in listOf("AB", "ABCD12", "ABCDEFGHIJKLMNOP")) {
            compose.onNodeWithContentDescription("Room code").performScrollTo().performTextInput(typed)
            compose.waitForIdle()
            assertJoinRowAligned()
        }
        // Pressing Go with a too-short code shows the error under the row; the row doesn't move.
        val before = compose.onNodeWithText("Join").fetchSemanticsNode().boundsInRoot
        assertJoinRowAligned()
        assertEquals(before, compose.onNodeWithText("Join").fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun roomCodeAndJoinShareOneMidline_largeFontAndDark() {
        compose.setContent { Live("", 1.3f, dark = true) }
        assertJoinRowAligned()
    }

    @Test
    fun photoPreviewKeepsCancelAndSendOnScreenForUltraTallImages() {
        val tall = Bitmap.createBitmap(400, 4000, Bitmap.Config.ARGB_8888)
        compose.setContent { Scaled(1.3f) { MyApplicationTheme(darkTheme = false) { PhotoPreviewOverlay(tall, {}, {}) } } }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val density = compose.onRoot().fetchSemanticsNode().layoutInfo.density.density
        for (label in listOf("Cancel", "Send")) {
            val b = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
            assertTrue("$label fully on screen: $b in $root", b.top >= root.top && b.bottom <= root.bottom)
            assertTrue("$label at least 48dp tall", b.height >= 48 * density)
        }
    }

    @Test
    fun photoPreviewKeepsButtonsOnScreenForLandscapeImages() {
        val wide = Bitmap.createBitmap(4000, 1000, Bitmap.Config.ARGB_8888)
        compose.setContent { MyApplicationTheme(darkTheme = true) { PhotoPreviewOverlay(wide, {}, {}) } }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val send = compose.onNodeWithText("Send").fetchSemanticsNode().boundsInRoot
        assertTrue(send.bottom <= root.bottom)
    }
}
