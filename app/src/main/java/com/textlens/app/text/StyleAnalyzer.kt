package com.textlens.app.text

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Estimates how a detected line was drawn: ink colour, background colour, exact ink bounds,
 * and the closest available font (family, weight, italic, size, horizontal scale).
 *
 * Font matching renders the recognised string with every candidate font, fitted to the measured
 * ink box. Weight follows the amount of ink, slant follows the stroke angle, and family follows the
 * glyph-shape overlap, combined over similar lines of the same photo.
 */
object StyleAnalyzer {

    private const val MATCH_HEIGHT = 56
    private const val REF_SIZE = 200f
    private val WEIGHTS = intArrayOf(400, 300, 500, 700, 900)

    private const val MAX_PEERS = 6
    private const val SLANT_WEIGHT = 1.5f
    private const val SIZE_STEPS = 12
    private const val SIZE_STEP = 0.025f
    private const val FIT_TOLERANCE = 0.01f

    /** What one line of the photo looks like, ready to be compared with candidate fonts. */
    private class Measured(
        val text: String,
        val cw: Int,
        val ch: Int,
        val bg: Int,
        val threshold: Float,
        val inkColor: Int,
        val left: Int,
        val right: Int,
        val top: Int,
        val bottom: Int,
        val alpha: FloatArray,
        val target: FloatArray,
        val targetSoft: FloatArray,
        val targetMass: Float,
        val mw: Int,
        val mh: Int,
        val slant: Float,
        val words: List<Pair<Int, Int>>,
        val segments: List<IntRange>?,
    ) {
        val inkW get() = right - left + 1
        val inkH get() = bottom - top + 1
    }

    private data class Key(val fontId: String, val italic: Boolean, val weight: Int)

    private class Cand(val size: Float, val scaleX: Float, val iou: Float, val massErr: Float, val slant: Float)

    /**
     * Matches the style of [region]. Other lines of the same photo ([others]) with a similar height
     * are scored too, and font, weight, slant and size are chosen by their combined evidence: a single
     * small or blurry line is too noisy on its own, and printed documents rarely mix styles per line.
     */
    fun analyze(
        source: Bitmap,
        region: TextRegion,
        fonts: List<FontOption>,
        others: List<TextRegion> = emptyList(),
    ): Pair<GlyphStyle, InkAnchor> {
        val (self, bg, threshold) = measure(source, region)
        if (self == null) return fallback(region, fonts, bg, threshold)

        val peers = others.asSequence()
            .filter { it.id != region.id && it.originalText.isNotBlank() }
            .filter { abs(ln(it.height / region.height)) < 0.25f && abs(it.angle - region.angle) < 8f }
            .sortedBy { (it.cx - region.cx) * (it.cx - region.cx) + (it.cy - region.cy) * (it.cy - region.cy) }
            .take(MAX_PEERS)
            .mapNotNull { r -> measure(source, r).first?.let { r.height to it } }
            .toList()
        val lines = listOf(self) + peers.map { it.second }
        val boxHeights = listOf(region.height) + peers.map { it.first }
        val scored = lines.map { score(it, fonts) }

        var bestScore = Float.NEGATIVE_INFINITY
        var bestKey: Key? = null
        for (font in fonts) for (italic in booleanArrayOf(false, true)) {
            // Weight: closest total amount of ink over all lines (ties prefer 400).
            var weight = -1
            var weightErr = Float.POSITIVE_INFINITY
            for (w in WEIGHTS) {
                val key = Key(font.id, italic, w)
                if (scored[0][key] == null) continue
                val err = scored.sumOf { (it[key]?.massErr ?: 1f).toDouble() }.toFloat()
                if (err < weightErr) {
                    weightErr = err
                    weight = w
                }
            }
            if (weight < 0) continue
            val key = Key(font.id, italic, weight)
            // Family and slant: glyph-shape overlap, discouraging heavy stretching and a slant
            // that differs from the strokes in the photo.
            var sum = 0f
            var n = 0
            scored.forEachIndexed { i, map ->
                val c = map[key] ?: return@forEachIndexed
                sum += c.iou - 0.2f * abs(ln(c.scaleX)) - SLANT_WEIGHT * abs(c.slant - lines[i].slant)
                n++
            }
            val score = sum / n
            if (score > bestScore) {
                bestScore = score
                bestKey = key
            }
        }
        val key = bestKey ?: return fallback(region, fonts, bg, threshold)
        // Size and width: median of the largest group of lines that agree with each other, so
        // measuring noise on small text (or ink touching from a neighbouring line) does not change
        // the size from line to line. Another group is only adopted when its detected boxes have
        // the same height as this line's box; a genuinely larger line keeps its own group.
        val cands = scored.map { it[key] }
        fun agree(a: Cand, b: Cand) = abs(ln(a.size / b.size)) < 0.2f && abs(ln(a.scaleX / b.scaleX)) < 0.15f
        fun group(center: Cand) = cands.indices.filter { cands[it]?.let { c -> agree(c, center) } == true }
        val ownGroup = group(cands[0]!!)
        // Ink touching from a neighbouring line only ever makes a line look taller, so equal
        // groups are resolved towards the smaller size.
        val biggest = cands.filterNotNull().map { group(it) }
            .minWithOrNull(compareBy<List<Int>> { -it.size }.thenBy { g -> median(g.map { cands[it]!!.size }) })
            ?: ownGroup
        val sameBox = abs(ln(median(biggest.map { boxHeights[it] }) / region.height)) < 0.12f
        val group = if (biggest.size > ownGroup.size && sameBox) biggest else ownGroup
        val agreeing = group.map { cands[it]!! }
        var style = GlyphStyle(
            fontId = key.fontId,
            weight = key.weight,
            italic = key.italic,
            textSize = median(agreeing.map { it.size }),
            scaleX = median(agreeing.map { it.scaleX }),
            color = self.inkColor,
        )
        // The width per character is measured reliably, the height much less so (ink touching
        // from a neighbouring line, accents, curved paper). Keep the width and pick the height
        // whose glyphs overlap the photo's ink best over the agreeing lines.
        val width = median(agreeing.map { it.size * it.scaleX })
        // The overlap is nearly flat close to the right size, so among near-equal fits the one
        // closest to the measured height wins.
        val trials = (-SIZE_STEPS..SIZE_STEPS).mapNotNull { k ->
            val size = style.textSize * exp(k * SIZE_STEP)
            val trial = style.copy(textSize = size, scaleX = width / size)
            if (trial.scaleX !in 0.4f..2.5f) return@mapNotNull null
            val fit = group.sumOf { fitVertical(lines[it], spaced(trial, lines[it], fonts), fonts).second.toDouble() }
            Triple(abs(k), fit.toFloat(), trial)
        }
        val bestFit = trials.maxOfOrNull { it.second } ?: 0f
        val fitted = trials.filter { it.second >= bestFit * (1f - FIT_TOLERANCE) }.minByOrNull { it.first }?.third ?: style
        style = spaced(fitted, self, fonts)
        val anchor = InkAnchor(
            left = self.left - self.cw / 2f,
            right = self.right + 1 - self.cw / 2f,
            baseline = fitVertical(self, style, fonts).first - self.ch / 2f,
            bgColor = bg,
            threshold = threshold,
        )
        return style to anchor
    }

    private fun measure(source: Bitmap, region: TextRegion): Triple<Measured?, Int, Float> {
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
        var bg = if (ringPixels.isEmpty()) Color.WHITE else ColorMath.median(ringPixels)
        var dist = FloatArray(px.size) { if (Color.alpha(px[it]) == 255) ColorMath.distance(px[it], bg) else -1f }
        var threshold = max(30f, ColorMath.otsu(dist))
        // On tightly spaced text the ring also crosses neighbouring lines, which pulls the colour
        // towards the ink. Re-estimate it from the pixels classified as background.
        val paper = px.indices.filter { dist[it] in 0f..threshold }.map { px[it] }
        if (paper.isNotEmpty()) {
            bg = ColorMath.median(paper)
            dist = FloatArray(px.size) { if (Color.alpha(px[it]) == 255) ColorMath.distance(px[it], bg) else -1f }
            threshold = max(30f, ColorMath.otsu(dist))
        }

        // Ink mask inside the detected box plus half the padding, split into connected blobs.
        // Blobs that never reach the middle band of the line (e.g. descenders of the line
        // above, specks of noise) are dropped so they cannot inflate the measured size.
        val sx0 = (pad * 0.5f).toInt()
        val sx1 = cw - sx0
        val sy0 = (pad * 0.5f).toInt()
        val sy1 = ch - sy0
        val keep = keptInk(dist, threshold, cw, sx0, sx1, sy0, sy1, pad, region.width, region.height)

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
        if (top == null || bottom == null || left == null || right == null || bottom <= top || right <= left) {
            return Triple(null, bg, threshold)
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
        val text = region.originalText
        val words = Regex("\\S+").findAll(text).map { it.range.first to it.range.last + 1 }.toList()
        val m = Measured(
            text = text, cw = cw, ch = ch, bg = bg, threshold = threshold, inkColor = inkColor,
            left = left, right = right, top = top, bottom = bottom, alpha = alpha,
            target = target, targetSoft = soften(target, mw, mh), targetMass = target.sum(), mw = mw, mh = mh,
            slant = slant(gridMean(alpha, cw, left, top, inkW, inkH, inkW, inkH), inkW, inkH),
            words = words, segments = wordSegments(colCount, left, right, words.size, inkH),
        )
        return Triple(m, bg, threshold)
    }

    /** Draws the line's text with every font, weight and slant, fitted to the measured ink box. */
    private fun score(m: Measured, fonts: List<FontOption>): Map<Key, Cand> {
        val out = HashMap<Key, Cand>()
        val text = m.text
        val inkW = m.inkW
        val inkH = m.inkH
        if (m.targetMass <= 0f) return out
        // Candidates are drawn at the photo's real ink size and reduced with the same grid as the
        // photo, so both go through identical sampling.
        val canvasBmp = Bitmap.createBitmap(inkW, inkH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        val buf = IntArray(inkW * inkH)
        val full = FloatArray(inkW * inkH)
        val paint = TextRenderer.textPaint().apply { color = Color.BLACK }
        val bounds = Rect()
        val wordBounds = Rect()
        val segments = m.segments
        for (font in fonts) for (italic in booleanArrayOf(false, true)) for (weight in WEIGHTS) {
            paint.typeface = font.typeface(weight, italic)
            paint.textScaleX = 1f
            paint.textSize = REF_SIZE
            paint.getTextBounds(text, 0, text.length, bounds)
            if (bounds.width() <= 0 || bounds.height() <= 0) continue
            val size = REF_SIZE * inkH / bounds.height()
            // Width is fitted on the words only, so word spacing that differs from the
            // font's own space does not distort the glyph width.
            val glyphW = if (segments != null) {
                m.words.sumOf { (a, b) -> paint.getTextBounds(text, a, b, wordBounds); wordBounds.width() }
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
                m.words.forEachIndexed { i, (a, b) ->
                    paint.getTextBounds(text, a, b, wordBounds)
                    val x = segments[i].first - m.left - wordBounds.left
                    canvas.drawText(text, a, b, x.toFloat(), -bounds.top.toFloat(), paint)
                }
            } else {
                canvas.drawText(text, -bounds.left.toFloat(), -bounds.top.toFloat(), paint)
            }
            canvasBmp.getPixels(buf, 0, inkW, 0, 0, inkW, inkH)
            for (i in buf.indices) full[i] = Color.alpha(buf[i]) / 255f
            val cand = gridMean(full, inkW, 0, 0, inkW, inkH, m.mw, m.mh)
            val candMass = cand.sum()
            if (candMass <= 0f) continue
            val iou = shiftTolerantIou(soften(cand, m.mw, m.mh), m.targetSoft, m.mw, m.mh)
            out[Key(font.id, italic, weight)] = Cand(size, scaleX, iou, abs(ln(candMass / m.targetMass)), slant(full, inkW, inkH))
        }
        canvasBmp.recycle()
        return out
    }

    private fun spaced(style: GlyphStyle, m: Measured, fonts: List<FontOption>): GlyphStyle =
        if (m.segments == null) style
        else style.copy(wordSpacing = extraWordSpacing(style, fonts, m.text, m.words, m.segments))

    /**
     * Baseline (crop y) where the style overlaps the photo's ink best, and that overlap. Searching
     * instead of using the outermost ink row keeps a stray mark above or below the line from
     * moving the text.
     */
    private fun fitVertical(m: Measured, style: GlyphStyle, fonts: List<FontOption>): Pair<Float, Float> {
        val paint = TextRenderer.paint(style, fonts).apply { color = Color.BLACK }
        val bounds = Rect()
        paint.getTextBounds(m.text, 0, m.text.length, bounds)
        val guess = (m.top + m.bottom + 1) / 2f - (bounds.top + bounds.bottom) / 2f
        val range = max(2, m.inkH / 3)
        val h = m.ch + 2 * range
        val bmp = Bitmap.createBitmap(m.cw, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawText(m.text, m.left - bounds.left.toFloat(), guess + range, paint)
        val buf = IntArray(m.cw * h)
        bmp.getPixels(buf, 0, m.cw, 0, 0, m.cw, h)
        bmp.recycle()
        var best = 0
        var bestR = -1f
        for (dy in -range..range) {
            var inter = 0f
            var union = 0f
            for (y in 0 until m.ch) {
                val sy = y + range - dy
                if (sy !in 0 until h) continue
                for (x in m.left..m.right) {
                    val c = Color.alpha(buf[sy * m.cw + x]) / 255f
                    val t = m.alpha[y * m.cw + x]
                    inter += min(c, t)
                    union += max(c, t)
                }
            }
            val r = if (union > 0f) inter / union else 0f
            if (r > bestR + 1e-4f || (abs(r - bestR) <= 1e-4f && abs(dy) < abs(best))) {
                bestR = r
                best = dy
            }
        }
        return (guess + best) to bestR
    }

    /** Dominant stroke slant (horizontal shift per pixel of height; positive leans right). */
    private fun slant(a: FloatArray, w: Int, h: Int): Float {
        val bins = FloatArray(w + h + 2)
        var best = 0f
        var bestEnergy = -1f
        for (step in listOf(0, 1, -1, 2, -2, 3, -3, 4, -4, 5, -5, 6, -6, 7, -7, 8, -8)) {
            val s = step * 0.05f
            bins.fill(0f)
            for (y in 0 until h) {
                val shift = -s * (h - 1 - y) + if (s > 0) s * (h - 1) else 0f
                for (x in 0 until w) {
                    val v = a[y * w + x]
                    if (v <= 0f) continue
                    val fx = x + shift
                    val i = fx.toInt().coerceIn(0, bins.size - 2)
                    val f = (fx - i).coerceIn(0f, 1f)
                    bins[i] += v * (1 - f)
                    bins[i + 1] += v * f
                }
            }
            var e = 0f
            for (b in bins) e += b * b
            if (e > bestEnergy * 1.0001f) {
                bestEnergy = e
                best = s
            }
        }
        return best
    }

    private fun median(values: List<Float>): Float {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2f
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
        sx0: Int, sx1: Int, sy0: Int, sy1: Int, pad: Float, lineW: Float, lineH: Float,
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
            // that sit inside the detected box rather than in the padding. Blobs cut by the
            // left/right edge of the scan and lying mostly outside the detected box belong to
            // something next to the line (other text, a border, a finger), not to the line.
            val insideBox = minY >= pad.toInt() && maxY < (pad + lineH).toInt()
            val cutBySide = blob.any { val x = it % cw; x == sx0 || x == sx1 - 1 } &&
                blob.count { val x = it % cw; x >= pad && x < pad + lineW } * 2 < blob.size
            if (!cutBySide && (hitsBand || (insideBox && blob.size >= 3))) for (i in blob) keep[i] = true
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
