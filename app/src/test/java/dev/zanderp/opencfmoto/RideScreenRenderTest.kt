package dev.zanderp.opencfmoto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws every ride screen layout (phone-preview sample values) to PNGs under
 * build/ride-renders, so layouts can be checked without a phone. Fails only if drawing throws or
 * produces an empty image.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class RideScreenRenderTest {
    @Test
    fun rendersEveryPreset() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val out = File(System.getProperty("user.dir"), "build/ride-renders").apply { mkdirs() }
        for (p in RideScreen.Preset.entries) {
            val v = RideScreenView(ctx).apply { demo = true; demoSpeed = 62; presetOverride = p }
            v.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(425, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 1024, 425)
            val bmp = Bitmap.createBitmap(1024, 425, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bmp))
            File(out, "${p.key}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            var lit = 0
            for (y in 0 until 425 step 8) for (x in 0 until 1024 step 8) if (bmp.getPixel(x, y) != 0) lit++
            assertTrue("${p.key} drew nothing", lit > 100)
        }
    }
}
