package com.textlens.app.text

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Estimates how a detected line was drawn: ink colour, background colour, exact ink bounds,
 * and the closest available font (family, weight, italic, size, horizontal scale).
 *
 * Font matching renders the recognised string with every candidate font, fitted to the measured
 * ink box, and keeps the candidate whose glyph mask overlaps the photo's ink mask the most (IoU).
 */
object StyleAnalyzer {

    private const val MATCH_HEIGHT = 40
    private const val REF_SIZE = 200f
    private val WEIGHTS = intArrayOf(300, 400, 500, 700, 900)

    fun analyze(source: Bitmap, region: TextRegion, fonts: List<FontOption>): Pair<GlyphStyle, InkAnchor> {
        val pad = max(3f, region.height * 0.2f)
        val cw = ceil(region.width + 2 * pad).toInt().coerceAtLeast(4)
        val ch = ceil(region.height + 2 * pad).toInt().coerceAtLeast(4)

        // Deskewed crop of the line, so the text runs horizontally.
        val crop = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        Canvas(crop).apply {
            translate(cw / 2f, ch / 2f)
            rotate(-region.angle)
            translate(-region.cx, -region.cy)
            drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val px = IntArray(cw * ch)
        crop.getPixels(px, 0, cw, 0, 0, cw, ch)
        crop.recycle()

        // Background = median colour of the outer ring of the crop.
        val ring = max(1, (pad / 2f).toInt())
        val ringPixels = ArrayList<Int>()
        for (y in 0 until ch) for (x in 0 until cw) {
            if (x < ring || x >= cw - ring || y < ring || y >= ch - ring) {
                val p = px[y * cw + x]
                if (Color.alpha(p) == 255) ringPixels.add(p)
            }
        }
        if (ringPixels.isEmpty()) px.filterTo(ringPixels) { Color.alpha(it) == 255 }
        val bg = if (ringPixels.isEmpty()) Color.WHITE else ColorMath.median(ringPixels)

        val dist = FloatArray(px.size) { if (Color.alpha(px[it]) == 255) ColorMath.distance(px[it], bg) else -1f }
        val threshold = max(30f, ColorMath.otsu(dist))

        // Ink bounds, searched inside the detected box plus half the padding.
        val sx0 = (pad * 0.5f).toInt()
        val sx1 = cw - sx0
        val sy0 = (pad * 0.5f).toInt()
        val sy1 = ch - sy0
        val rowCount = IntArray(ch)
        val colCount = IntArray(cw)
        val inkPixels = ArrayList<Int>()
        for (y in sy0 until sy1) for (x in sx0 until sx1) {
            val i = y * cw + x
            if (dist[i] > threshold) {
                rowCount[y]++
                colCount[x]++
                inkPixels.add(i)
            }
        }
        val top = (sy0 until sy1).firstOrNull { rowCount[it] >= 2 }
        val bottom = (sy0 until sy1).lastOrNull { rowCount[it] >= 2 }
        val left = (sx0 until sx1).firstOrNull { colCount[it] >= 1 }
        val right = (sx0 until sx1).lastOrNull { colCount[it] >= 1 }

        val text = region.originalText
        if (top == null || bottom == null || left == null || right == null || bottom <= top || right <= left) {
            return fallback(region, fonts, bg, threshold)
        }

        // Ink colour = mean of the most "certain" ink pixels (ignores anti-aliased edges).
        val sortedInk = inkPixels.sortedByDescending { dist[it] }
        val inkColor = ColorMath.average(sortedInk.take(max(1, sortedInk.size / 2)).map { px[it] })

        val inkW = right - left + 1
        val inkH = bottom - top + 1
        val k = min(1f, MATCH_HEIGHT.toFloat() / inkH)
        val mw = max(1, (inkW * k).roundToInt())
        val mh = max(1, (inkH * k).roundToInt())
        val target = BooleanArray(mw * mh)
        for (ty in 0 until mh) {
            val ya = top + ty * inkH / mh
            val yb = max(ya + 1, top + (ty + 1) * inkH / mh)
            for (tx in 0 until mw) {
                val xa = left + tx * inkW / mw
                val xb = max(xa + 1, left + (tx + 1) * inkW / mw)
                var hit = 0
                for (y in ya until yb) for (x in xa until xb) if (dist[y * cw + x] > threshold) hit++
                target[ty * mw + tx] = hit * 3 > (yb - ya) * (xb - xa)
            }
        }

        val canvasBmp = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        val buf = IntArray(mw * mh)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val bounds = Rect()

        var bestScore = Float.NEGATIVE_INFINITY
        var best: GlyphStyle? = null
        var bestTop = 0

        for (font in fonts) for (weight in WEIGHTS) for (italic in booleanArrayOf(false, true)) {
            paint.typeface = font.typeface(weight, italic)
            paint.textScaleX = 1f
            paint.textSize = REF_SIZE
            paint.getTextBounds(text, 0, text.length, bounds)
            if (bounds.width() <= 0 || bounds.height() <= 0) continue
            val size = REF_SIZE * inkH / bounds.height()
            val scaleX = inkW / (bounds.width() * size / REF_SIZE)
            if (scaleX < 0.4f || scaleX > 2.5f) continue

            paint.textSize = size
            paint.textScaleX = scaleX
            paint.getTextBounds(text, 0, text.length, bounds)
            canvasBmp.eraseColor(Color.TRANSPARENT)
            canvas.save()
            canvas.scale(mw.toFloat() / inkW, mh.toFloat() / inkH)
            canvas.drawText(text, -bounds.left.toFloat(), -bounds.top.toFloat(), paint)
            canvas.restore()
            canvasBmp.getPixels(buf, 0, mw, 0, 0, mw, mh)

            var inter = 0
            var union = 0
            for (i in buf.indices) {
                val a = Color.alpha(buf[i]) > 110
                val b = target[i]
                if (a && b) inter++
                if (a || b) union++
            }
            if (union == 0) continue
            // Prefer fonts that fit naturally over ones that need heavy horizontal stretching.
            val score = inter.toFloat() / union - 0.2f * abs(ln(scaleX))
            if (score > bestScore) {
                bestScore = score
                best = GlyphStyle(font.id, weight, italic, size, scaleX, inkColor)
                bestTop = bounds.top
            }
        }
        canvasBmp.recycle()

        val style = best ?: return fallback(region, fonts, bg, threshold)
        val anchor = InkAnchor(
            left = left - cw / 2f,
            right = right + 1 - cw / 2f,
            baseline = top - bestTop - ch / 2f,
            bgColor = bg,
            threshold = threshold,
        )
        return style to anchor
    }

    private fun fallback(region: TextRegion, fonts: List<FontOption>, bg: Int, threshold: Float): Pair<GlyphStyle, InkAnchor> {
        val color = if (ColorMath.luminance(bg) > 128f) Color.BLACK else Color.WHITE
        val style = GlyphStyle(fonts.first().id, 400, false, region.height * 0.8f, 1f, color)
        val anchor = InkAnchor(
            left = -region.width / 2f,
            right = region.width / 2f,
            baseline = region.height * 0.3f,
            bgColor = bg,
            threshold = threshold,
        )
        return style to anchor
    }
}
