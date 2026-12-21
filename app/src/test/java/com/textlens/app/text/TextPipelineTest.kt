package com.textlens.app.text

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class TextPipelineTest {

    private val bg = Color.rgb(238, 228, 206)
    private val ink = Color.rgb(20, 40, 110)

    private fun sample(family: String, weight: Int, italic: Boolean, text: String, angle: Float = 0f): Pair<Bitmap, TextRegion> {
        val bmp = Bitmap.createBitmap(900, 300, Bitmap.Config.ARGB_8888)
        val rnd = Random(1)
        val px = IntArray(bmp.width * bmp.height) {
            val n = (rnd.nextGaussian() * 3).toInt()
            Color.rgb(Color.red(bg) + n, Color.green(bg) + n, Color.blue(bg) + n)
        }
        bmp.setPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.create(family, Typeface.NORMAL), weight, italic)
            textSize = 80f
            color = ink
        }
        val b = Rect()
        paint.getTextBounds(text, 0, text.length, b)
        val cx = 450f
        val cy = 150f
        Canvas(bmp).apply {
            translate(cx, cy)
            rotate(angle)
            drawText(text, -b.exactCenterX(), -b.exactCenterY(), paint)
        }
        // Simulates the slightly loose line box returned by OCR.
        return bmp to TextRegion(0, text, cx, cy, b.width() + 10f, b.height() + 12f, angle)
    }

    private fun fonts() = FontLibrary.all(org.robolectric.RuntimeEnvironment.getApplication())

    @Test
    fun matchesFontWeightSizeAndColor() {
        val (bmp, region) = sample("serif", 700, false, "Grand Opening Sale")
        val (style, anchor) = StyleAnalyzer.analyze(bmp, region, fonts())
        assertEquals("serif", style.fontId)
        assertTrue("weight ${style.weight}", style.weight >= 600)
        assertTrue("size ${style.textSize}", abs(style.textSize - 80f) < 8f)
        assertTrue("color ${Integer.toHexString(style.color)}", ColorMath.distance(style.color, ink) < 40f)
        assertTrue("bg ${Integer.toHexString(anchor.bgColor)}", ColorMath.distance(anchor.bgColor, bg) < 15f)
    }

    @Test
    fun distinguishesMonospaceAndItalic() {
        val (monoBmp, monoRegion) = sample("monospace", 400, false, "Invoice 2026-0042")
        assertEquals("monospace", StyleAnalyzer.analyze(monoBmp, monoRegion, fonts()).first.fontId)

        val (itBmp, itRegion) = sample("sans-serif", 400, true, "Limited Edition")
        val style = StyleAnalyzer.analyze(itBmp, itRegion, fonts()).first
        assertTrue("italic not detected: $style", style.italic)
    }

    @Test
    fun replacingWithShorterTextErasesOldInk() {
        val angle = 8f
        val (bmp, region) = sample("sans-serif", 400, false, "Hello wonderful world", angle)
        val fonts = fonts()
        val (style, anchor) = StyleAnalyzer.analyze(bmp, region, fonts)
        val edited = region.copy(text = "Hi", style = style, autoStyle = style, anchor = anchor)
        val out = TextRenderer.render(bmp, listOf(edited), fonts)

        val rad = Math.toRadians(angle.toDouble())
        fun at(lx: Float, ly: Float): Int {
            val x = (region.cx + lx * cos(rad) - ly * sin(rad)).toInt()
            val y = (region.cy + lx * sin(rad) + ly * cos(rad)).toInt()
            return out.getPixel(x, y)
        }

        // Right half of the old line must now be plain background.
        var leftover = 0
        for (t in 0 until 200) for (v in -25..25 step 5) {
            val lx = region.width * 0.1f + t * (region.width * 0.38f / 200f)
            if (ColorMath.distance(at(lx, v.toFloat()), bg) > 60f) leftover++
        }
        assertEquals("leftover ink pixels", 0, leftover)

        // New text drawn at the original start position.
        var drawn = 0
        for (t in 0 until 120) for (v in -30..30 step 3) {
            if (ColorMath.distance(at(anchor.left + t, v.toFloat()), ink) < 60f) drawn++
        }
        assertTrue("new text not drawn ($drawn)", drawn > 50)
    }

    /**
     * Regular weights must not be read as bold, and a noisy, slightly blurred photo with another
     * line just above must not inflate the size: these made redrawn text look bigger or heavier.
     */
    @Test
    fun keepsOriginalSizeAndWeight() {
        val cases = listOf("serif" to 400, "monospace" to 400, "sans-serif" to 300, "sans-serif" to 700)
        for ((family, weight) in cases) for (hard in listOf(false, true)) {
            val text = "Chapter two: the river 42"
            val bmp = Bitmap.createBitmap(1100, 300, Bitmap.Config.ARGB_8888)
            val rnd = Random(3)
            val sigma = if (hard) 7.0 else 2.0
            val px = IntArray(bmp.width * bmp.height) {
                val n = (rnd.nextGaussian() * sigma).toInt()
                Color.rgb((Color.red(bg) + n).coerceIn(0, 255), (Color.green(bg) + n).coerceIn(0, 255), (Color.blue(bg) + n).coerceIn(0, 255))
            }
            bmp.setPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(Typeface.create(family, Typeface.NORMAL), weight, false)
                textSize = 64f
                color = ink
                if (hard) maskFilter = BlurMaskFilter(1.2f, BlurMaskFilter.Blur.NORMAL)
            }
            val b = Rect()
            paint.getTextBounds(text, 0, text.length, b)
            val canvas = Canvas(bmp)
            canvas.drawText(text, 60f, 180f, paint)
            if (hard) canvas.drawText("Neighbour line above gjpq", 60f, 180f + b.top - 18f, paint)
            b.offset(60, 180)
            val region = TextRegion(0, text, b.exactCenterX(), b.exactCenterY(), b.width() + 16f, b.height() + 14f, 0f)

            val style = StyleAnalyzer.analyze(bmp, region, fonts()).first
            val case = "$family w$weight hard=$hard -> $style"
            assertEquals(case, family, style.fontId)
            assertEquals(case, weight, style.weight)
            assertEquals(case, 64f, style.textSize, 3f)
            assertEquals(case, 1f, style.scaleX, 0.08f)
        }
    }

    /**
     * Small, tightly spaced printed lines (like a receipt) with text printed sideways right next
     * to them: every line must get the same font, weight, slant and size as the print.
     */
    @Test
    fun smallPrintedLinesShareOneStyle() {
        val fonts = fonts()
        val typewriter = fonts.first { it.id == "typewriter" }
        val lines = listOf("RHOMUZ 2MG FCT 30 S", "Procode: 0108714", "Qty: 60", "Price: 2.625", "PANADOL CAPLET X 10", "Total: 157.500")
        val bmp = Bitmap.createBitmap(500, 220, Bitmap.Config.ARGB_8888)
        val rnd = Random(5)
        val px = IntArray(bmp.width * bmp.height) {
            val n = (rnd.nextGaussian() * 4).toInt()
            Color.rgb((Color.red(bg) + n).coerceIn(0, 255), (Color.green(bg) + n).coerceIn(0, 255), (Color.blue(bg) + n).coerceIn(0, 255))
        }
        bmp.setPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = typewriter.typeface(400, false)
            textSize = 20f
            color = ink
        }
        val regions = lines.mapIndexed { i, text ->
            val b = Rect()
            paint.getTextBounds(text, 0, text.length, b)
            val y = 40f + i * 21f
            canvas.drawText(text, 40f, y, paint)
            b.offset(40, y.toInt())
            TextRegion(i, text, b.exactCenterX(), b.exactCenterY(), b.width() + 6f, b.height() + 6f, 0f)
        }
        canvas.save()
        canvas.rotate(90f, 18f, 40f)
        canvas.drawText("Customer Care 0811 1911 3338", 18f, 40f, paint)
        canvas.restore()

        val styles = regions.map { StyleAnalyzer.analyze(bmp, it, fonts, regions).first }
        val first = styles.first()
        for (s in styles) {
            val case = "$s vs $first"
            assertEquals(case, "typewriter", s.fontId)
            assertEquals(case, 400, s.weight)
            assertEquals(case, false, s.italic)
            assertEquals(case, first.textSize, s.textSize, 0.01f)
            assertEquals(case, 20f, s.textSize, 2f)
            assertEquals(case, 1f, s.scaleX, 0.1f)
        }
    }
}