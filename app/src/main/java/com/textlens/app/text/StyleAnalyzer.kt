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

    private const val MATCH_HEIGHT = 56
    private const val REF_SIZE = 200f
    private val WEIGHTS = intArrayOf(400, 300, 500, 700, 900)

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

        // Ink mask inside the detected box plus half the padding, split into connected blobs.
        // Blobs that never reach the middle band of the line (e.g. descenders of the line
        // above, specks of noise) are dropped so they cannot inflate the measured size.
        val sx0 = (pad * 0.5f).toInt()
        val sx1 = cw - sx0
        val sy0 = (pad * 0.5f).toInt()
        val sy1 = ch - sy0
        val keep = keptInk(dist, threshold, cw, sx0, sx1, sy0, sy1, pad, region.height)

        val rowCount = IntArray(ch)
        val colCount = IntArray(cw)
        val inkPixels = ArrayList<Int>()
        for (y in sy0 until sy1) for (x in sx0 until sx1) {
            val i = y * cw + x
            if (keep[i]) {
                rowCount[y]++
                colCount[x]++
                inkPixels.add(i)
            }
        }
        val top = (sy0 until sy1).firstOrNull { rowCount[it] >= 1 }
        val bottom = (sy0 until sy1).lastOrNull { rowCount[it] >= 1 }
        val left = (sx0 until sx1).firstOrNull { colCount[it] >= 1 }
        val right = (sx0 until sx1).lastOrNull { colCount[it] >= 1 }

        val text = region.originalText
        if (top == null || bottom == null || left == null || right == null || bottom <= top || right <= left) {
            return fallback(region, fonts, bg, threshold)
        }

        // Ink colour = mean of the most "certain" ink pixels (ignores anti-aliased edges).
        val sortedInk = inkPixels.sortedByDescending { dist[it] }
        val inkColor = ColorMath.average(sortedInk.take(max(1, sortedInk.size / 2)).map { px[it] })

        // Soft ink coverage (0..1) per pixel, like an alpha channel. Comparing coverage instead of a
        // hard threshold keeps stroke thickness, so weight is not biased by blur or anti-aliasing.
        val inkDist = max(threshold + 1f, ColorMath.distance(inkColor, bg))
        val near = dilate(keep, cw, ch)
        // Floor = typical background noise (median, so other text nearby does not count),
        // letting blurred stroke edges still count as ink.
        val bgDist = px.indices.filter { !near[it] }.map { dist[it] }.sorted()
        val floor = if (bgDist.isNotEmpty()) min(threshold * 0.4f, bgDist[bgDist.size / 2]) else threshold * 0.4f
        val alpha = FloatArray(px.size) { i ->
            if (!near[i]) 0f else ((dist[i] - floor) / (inkDist - floor)).coerceIn(0f, 1f)
        }

        val inkW = right - left + 1
        val inkH = bottom - top + 1
        val k = min(1f, MATCH_HEIGHT.toFloat() / inkH)
        val mw = max(1, (inkW * k).roundToInt())
        val mh = max(1, (inkH * k).roundToInt())
        val target = gridMean(alpha, cw, left, top, inkW, inkH, mw, mh)
        val targetMass = target.sum()
        val targetSoft = soften(target, mw, mh)
        // Candidates are drawn at the photo's real ink size and reduced with the same grid as the
        // photo, so both go through identical sampling.
        val canvasBmp = Bitmap.createBitmap(inkW, inkH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        val buf = IntArray(inkW * inkH)
        val full = FloatArray(inkW * inkH)
        val paint = TextRenderer.textPaint().apply { color = Color.BLACK }
        val bounds = Rect()
        val wordBounds = Rect()
        val words = Regex("\\S+").findAll(text).map { it.range.first to it.range.last + 1 }.toList()
        val segments = wordSegments(colCount, left, right, words.size, inkH)

        var bestScore = Float.NEGATIVE_INFINITY
        var best: GlyphStyle? = null
        var bestTop = 0

        for (font in fonts) for (italic in booleanArrayOf(false, true)) {
            // Weight: the candidate whose total ink best matches the photo. Ink amount is robust to
            // small spacing differences, which otherwise make thin strokes miss and favour bold.
            var pick: GlyphStyle? = null
            var pickTop = 0
            var pickMassErr = Float.POSITIVE_INFINITY
            var pickIou = 0f
            for (weight in WEIGHTS) {
                paint.typeface = font.typeface(weight, italic)
                paint.textScaleX = 1f
                paint.textSize = REF_SIZE
                paint.getTextBounds(text, 0, text.length, bounds)
                if (bounds.width() <= 0 || bounds.height() <= 0) continue
                val size = REF_SIZE * inkH / bounds.height()
                // Width is fitted on the words only, so word spacing that differs from the
                // font's own space does not distort the glyph width.
                val glyphW = if (segments != null) {
                    words.sumOf { (a, b) -> paint.getTextBounds(text, a, b, wordBounds); wordBounds.width() }
                } else bounds.width()
                val inkGlyphW = segments?.sumOf { it.last - it.first + 1 } ?: inkW
                if (glyphW <= 0) continue
                val scaleX = inkGlyphW / (glyphW * size / REF_SIZE)
                if (scaleX < 0.4f || scaleX > 2.5f) continue

                paint.textSize = size
                paint.textScaleX = scaleX
                paint.getTextBounds(text, 0, text.length, bounds)
                canvasBmp.eraseColor(Color.TRANSPARENT)
                if (segments != null) {
                    words.forEachIndexed { i, (a, b) ->
                        paint.getTextBounds(text, a, b, wordBounds)
                        val x = segments[i].first - left - wordBounds.left
                        canvas.drawText(text, a, b, x.toFloat(), -bounds.top.toFloat(), paint)
                    }
                } else {
                    canvas.drawText(text, -bounds.left.toFloat(), -bounds.top.toFloat(), paint)
                }
                canvasBmp.getPixels(buf, 0, inkW, 0, 0, inkW, inkH)
                for (i in buf.indices) full[i] = Color.alpha(buf[i]) / 255f
                val cand = gridMean(full, inkW, 0, 0, inkW, inkH, mw, mh)
                val candMass = cand.sum()
                if (candMass <= 0f || targetMass <= 0f) continue
                val massErr = abs(ln(candMass / targetMass))
                if (massErr >= pickMassErr) continue

                val iou = shiftTolerantIou(soften(cand, mw, mh), targetSoft, mw, mh)
                if (iou <= 0f) continue
                pickMassErr = massErr
                pickIou = iou
                pick = GlyphStyle(font.id, weight, italic, size, scaleX, inkColor)
                pickTop = bounds.top
            }
            val p = pick ?: continue
            // Family and slant: shape overlap, discouraging fonts that need heavy stretching.
            val score = pickIou - 0.2f * abs(ln(p.scaleX))
            if (score > bestScore) {
                bestScore = score
                best = p
                bestTop = pickTop
            }
        }
        canvasBmp.recycle()

        val matched = best ?: return fallback(region, fonts, bg, threshold)
        val style = if (segments != null) {
            matched.copy(wordSpacing = extraWordSpacing(matched, fonts, text, words, segments))
        } else matched
        val anchor = InkAnchor(
            left = left - cw / 2f,
            right = right + 1 - cw / 2f,
            baseline = top - bestTop - ch / 2f,
            bgColor = bg,
            threshold = threshold,
        )
        return style to anchor
    }

    /**
     * Overlap of two masks, compared in vertical strips that may each shift a few pixels
     * sideways, so letter spacing that differs slightly from the font does not dominate.
     */
    private fun shiftTolerantIou(a: FloatArray, b: FloatArray, w: Int, h: Int): Float {
        val strip = max(4, h / 3)
        val maxShift = max(1, h / 16)
        var inter = 0f
        var union = 0f
        var x0 = 0
        while (x0 < w) {
            val x1 = min(w, x0 + strip)
            var bestI = 0f
            var bestU = 0f
            var bestR = -1f
            for (d in -maxShift..maxShift) {
                var i = 0f
                var u = 0f
                for (y in 0 until h) for (x in x0 until x1) {
                    val sx = x + d
                    val av = if (sx in 0 until w) a[y * w + sx] else 0f
                    val bv = b[y * w + x]
                    i += min(av, bv)
                    u += max(av, bv)
                }
                val r = if (u > 0f) i / u else 0f
                if (r > bestR) {
                    bestR = r
                    bestI = i
                    bestU = u
                }
            }
            inter += bestI
            union += bestU
            x0 = x1
        }
        return if (union > 0f) inter / union else 0f
    }

    /**
     * Splits the ink columns into one segment per word by taking the widest blank gaps.
     * Returns null when the line cannot be split cleanly (single word, touching words, etc.).
     */
    private fun wordSegments(colCount: IntArray, left: Int, right: Int, wordCount: Int, inkH: Int): List<IntRange>? {
        if (wordCount < 2) return null
        val gaps = ArrayList<IntRange>()
        var x = left
        while (x <= right) {
            if (colCount[x] == 0) {
                val start = x
                while (x <= right && colCount[x] == 0) x++
                gaps.add(start until x)
            } else x++
        }
        if (gaps.size < wordCount - 1) return null
        val chosen = gaps.sortedByDescending { it.last - it.first }.take(wordCount - 1)
        // A word gap must be clearly wider than the gaps between letters.
        val narrowestChosen = chosen.minOf { it.last - it.first + 1 }
        val widestOther = gaps.filter { it !in chosen }.maxOfOrNull { it.last - it.first + 1 } ?: 0
        if (narrowestChosen < max(2, inkH / 12) || narrowestChosen <= widestOther) return null
        val cuts = chosen.sortedBy { it.first }
        val segments = ArrayList<IntRange>(wordCount)
        var start = left
        for (g in cuts) {
            segments.add(start until g.first)
            start = g.last + 1
        }
        segments.add(start..right)
        return segments
    }

    /** Extra space (px) to add per space character so redrawn words sit where the photo has them. */
    private fun extraWordSpacing(
        style: GlyphStyle, fonts: List<FontOption>, text: String,
        words: List<Pair<Int, Int>>, segments: List<IntRange>,
    ): Float {
        val paint = TextRenderer.paint(style, fonts)
        var extra = 0f
        var spaces = 0
        for (i in 0 until words.size - 1) {
            val (a0, b0) = words[i]
            val (a1, b1) = words[i + 1]
            val r0 = Rect().also { paint.getTextBounds(text, a0, b0, it) }
            val r1 = Rect().also { paint.getTextBounds(text, a1, b1, it) }
            val end0 = paint.measureText(text, 0, a0) + r0.right
            val start1 = paint.measureText(text, 0, a1) + r1.left
            val photoGap = segments[i + 1].first - segments[i].last - 1
            extra += photoGap - (start1 - end0)
            spaces += a1 - b0
        }
        return if (spaces > 0) extra / spaces else 0f
    }

    /** Averages the inkW x inkH area starting at (x0, y0) of [src] down to an mw x mh grid. */
    private fun gridMean(src: FloatArray, srcW: Int, x0: Int, y0: Int, inkW: Int, inkH: Int, mw: Int, mh: Int): FloatArray {
        val out = FloatArray(mw * mh)
        for (ty in 0 until mh) {
            val ya = y0 + ty * inkH / mh
            val yb = max(ya + 1, y0 + (ty + 1) * inkH / mh)
            for (tx in 0 until mw) {
                val xa = x0 + tx * inkW / mw
                val xb = max(xa + 1, x0 + (tx + 1) * inkW / mw)
                var sum = 0f
                for (y in ya until yb) for (x in xa until xb) sum += src[y * srcW + x]
                out[ty * mw + tx] = sum / ((yb - ya) * (xb - xa))
            }
        }
        return out
    }

    /** Two passes of a 3x3 box blur. */
    private fun soften(src: FloatArray, w: Int, h: Int): FloatArray {
        var a = src
        repeat(2) {
            val tmp = FloatArray(a.size)
            for (y in 0 until h) for (x in 0 until w) {
                var s = 0f
                for (dx in -1..1) s += a[y * w + (x + dx).coerceIn(0, w - 1)]
                tmp[y * w + x] = s / 3f
            }
            val out = FloatArray(a.size)
            for (y in 0 until h) for (x in 0 until w) {
                var s = 0f
                for (dy in -1..1) s += tmp[(y + dy).coerceIn(0, h - 1) * w + x]
                out[y * w + x] = s / 3f
            }
            a = out
        }
        return a
    }

    /** Ink pixels belonging to blobs that touch the middle band of the detected line. */
    private fun keptInk(
        dist: FloatArray, threshold: Float, cw: Int,
        sx0: Int, sx1: Int, sy0: Int, sy1: Int, pad: Float, lineH: Float,
    ): BooleanArray {
        val keep = BooleanArray(dist.size)
        val seen = BooleanArray(dist.size)
        val bandTop = (pad + lineH * 0.3f).toInt()
        val bandBottom = (pad + lineH * 0.7f).toInt()
        val stack = IntArray(dist.size)
        val blob = ArrayList<Int>()
        for (y0 in sy0 until sy1) for (x0 in sx0 until sx1) {
            val start = y0 * cw + x0
            if (seen[start] || dist[start] <= threshold) continue
            blob.clear()
            var sp = 0
            stack[sp++] = start
            seen[start] = true
            var hitsBand = false
            var minY = y0
            var maxY = y0
            while (sp > 0) {
                val i = stack[--sp]
                blob.add(i)
                val x = i % cw
                val y = i / cw
                if (y in bandTop..bandBottom) hitsBand = true
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx < sx0 || nx >= sx1 || ny < sy0 || ny >= sy1) continue
                    val j = ny * cw + nx
                    if (!seen[j] && dist[j] > threshold) {
                        seen[j] = true
                        stack[sp++] = j
                    }
                }
            }
            // Keep blobs crossing the middle band, plus small marks (i/j dots, accents)
            // that sit inside the detected box rather than in the padding.
            val insideBox = minY >= pad.toInt() && maxY < (pad + lineH).toInt()
            if (hitsBand || (insideBox && blob.size >= 3)) for (i in blob) keep[i] = true
        }
        return keep
    }

    private fun dilate(mask: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(mask.size)
        for (y in 0 until h) for (x in 0 until w) {
            if (!mask[y * w + x]) continue
            for (dy in -1..1) for (dx in -1..1) {
                val nx = x + dx
                val ny = y + dy
                if (nx in 0 until w && ny in 0 until h) out[ny * w + nx] = true
            }
        }
        return out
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
