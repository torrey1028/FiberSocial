package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import com.myhobbyislearning.fibersocial.events.AttendButton
import com.myhobbyislearning.fibersocial.events.EventDetail
import com.myhobbyislearning.fibersocial.events.EventDetailContent
import com.myhobbyislearning.fibersocial.feed.GroupEventsBadge
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import java.io.File
import javax.imageio.ImageIO
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the badge, calendar badge and "Going" button to PNG files at three font scales, for
 * the before/after images in a PR. Does nothing unless FIBERSOCIAL_RENDER_DIR is set. Native
 * graphics hangs when mixed with several SDKs in one JVM, so this runs on one SDK, apart from
 * [FontScaleFitTest]. When you set FIBERSOCIAL_RENDER_DIR, run this class alone
 * (`--tests '*FontScaleRenderTest'`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w320dp-h640dp-xhdpi")
class FontScaleRenderTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun group(name: String) =
        Group(id = GroupId(10), name = name, permalink = "g", forumId = ForumId(42), badgeUrl = null)

    private fun withScale(scale: Float, content: @Composable () -> Unit) {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, scale)) {
                MaterialTheme { content() }
            }
        }
    }

    private fun render(scale: Float) {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        withScale(scale) {
            Column {
                Row {
                    for (n in listOf("Example Fiber", "🧶 Yarn", "🇳🇴 Knit", "👩‍👩‍👧 Mix", "~Tilde")) {
                        GroupBadge(group(n), size = 28.dp)
                        Spacer(Modifier.width(4.dp))
                    }
                }
                GroupEventsBadge(count = 3, groupName = "KAL Hub", onClick = {})
                AttendButton(attending = true, onClick = {})
                Box(Modifier.height(300.dp)) {
                    EventDetailContent(
                        detail = EventDetail(
                            title = "Example Knit Night", eventType = "Meetup",
                            startsAt = null, whenText = "Sat, Jan 10 at 6:00 PM",
                            venue = null, descriptionHtml = "", discussions = emptyList(),
                            attending = true, csrfToken = "t",
                        ),
                        attendees = null,
                        onToggleAttendance = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        // Draw the window directly: captureToImage() waits for a PixelCopy that never
        // completes under Robolectric on this host.
        val view = compose.activity.window.decorView
        val img = android.graphics.Bitmap.createBitmap(
            view.width.coerceAtLeast(1), view.height.coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        view.draw(android.graphics.Canvas(img))
        File(dir).mkdirs()
        val w = img.width
        val h = img.height
        val bi = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val px = IntArray(w * h)
        img.getPixels(px, 0, w, 0, 0, w, h)
        bi.setRGB(0, 0, w, h, px, 0, w)
        ImageIO.write(bi, "png", File(dir, "scale-$scale.png"))
    }

    @Test fun `render at 1_0`() = render(1.0f)
    @Test fun `render at 1_3`() = render(1.3f)
    @Test fun `render at 2_0`() = render(2.0f)
}
