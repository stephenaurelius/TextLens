package com.textlens.app.text

import android.graphics.Bitmap
import android.graphics.Color
import java.util.Random
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Removes the original text of a line by reconstructing the background underneath it:
 * the ink pixels (plus a small halo) are filled inwards from the surrounding background,
 * smoothed, and given grain matching the photo's noise level.
 */
object Inpainter {

    fun erase(target: Bitmap, source: Bitmap, region: TextRegion, anchor: InkAnchor) {
        val margin = max(2f, region.height * 0.15f)
        val halfW = region.width / 2f + margin
        val halfH = region.height / 2f + margin
        val rad = Math.toRadians(region.angle.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val ex = abs(halfW * c) + abs(halfH * s)
        val ey = abs(halfW * s) + abs(halfH * c)

        val left = floor(region.cx - ex).toInt().coerceIn(0, target.width)
        val right = ceil(region.cx + ex).toInt().coerceIn(0, target.width)
        val top = floor(region.cy - ey).toInt().coerceIn(0, target.height)
        val bottom = ceil(region.cy + ey).toInt().coerceIn(0, target.height)
        val w = right - left
        val h = bottom - top
        if (w <= 0 || h <= 0) return
        val n = w * h

        val src = IntArray(n).also { source.getPixels(it, 0, w, left, top, w, h) }
        val dst = IntArray(n).also { target.getPixels(it, 0, w, left, top, w, h) }

        val inside = BooleanArray(n)
        val ink = BooleanArray(n)
        var insideCount = 0
        var inkCount = 0
        val lowThreshold = anchor.threshold * 0.6f
        for (y in 0 until h) for (x in 0 until w) {
            val dx = left + x + 0.5f - region.cx
            val dy = top + y + 0.5f - region.cy
            val lx = dx * c + dy * s
            val ly = -dx * s + dy * c
            if (abs(lx) <= halfW && abs(ly) <= halfH) {
                val i = y * w + x
                inside[i] = true
                insideCount++
                if (ColorMath.distance(src[i], anchor.bgColor) > lowThreshold) {
                    ink[i] = true
                    inkCount++
                }
            }
        }

        val radius = max(1, (region.height * 0.08f).roundToInt())
        var mask = dilate(ink, w, h, radius)
        for (i in 0 until n) mask[i] = mask[i] && inside[i]
        // Busy/gradient background: the ink mask is unreliable, so rebuild the whole box.
        // Judged on the raw ink, since dilation alone covers most of a box of small dense text.
        if (inkCount > insideCount * 0.6f) mask = inside.copyOf()

        fill(dst, mask, w, h, anchor.bgColor)
        target.setPixels(dst, 0, w, left, top, w, h)
    }

    private fun dilate(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        val horiz = BooleanArray(m.size)
        val prefix = IntArray(max(w, h) + 1)
        for (y in 0 until h) {
            for (x in 0 until w) prefix[x + 1] = prefix[x] + if (m[y * w + x]) 1 else 0
            for (x in 0 until w) {
                horiz[y * w + x] = prefix[min(w, x + r + 1)] - prefix[max(0, x - r)] > 0
            }
        }
        val out = BooleanArray(m.size)
        for (x in 0 until w) {
            for (y in 0 until h) prefix[y + 1] = prefix[y] + if (horiz[y * w + x]) 1 else 0
            for (y in 0 until h) {
                out[y * w + x] = prefix[min(h, y + r + 1)] - prefix[max(0, y - r)] > 0
            }
        }
        return out
    }

    private fun fill(px: IntArray, mask: BooleanArray, w: Int, h: Int, fallback: Int) {
        val n = w * h
        val r = FloatArray(n) { Color.red(px[it]).toFloat() }
        val g = FloatArray(n) { Color.green(px[it]).toFloat() }
        val b = FloatArray(n) { Color.blue(px[it]).toFloat() }
        val known = BooleanArray(n) { !mask[it] }
        val maskedIdx = (0 until n).filter { mask[it] }.toIntArray()
        if (maskedIdx.isEmpty()) return

        val noise = estimateNoise(r, g, b, known, w, h)

        // Onion-peel: fill masked pixels layer by layer from known neighbours.
        var pending = maskedIdx
        val nr = FloatArray(maskedIdx.size)
        val ng = FloatArray(maskedIdx.size)
        val nb = FloatArray(maskedIdx.size)
        val ready = IntArray(maskedIdx.size)
        while (pending.isNotEmpty()) {
            var count = 0
            for (i in pending) {
                val x = i % w
                val y = i / w
                var sr = 0f
                var sg = 0f
                var sb = 0f
                var sw = 0f
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val xx = x + dx
                    val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val j = yy * w + xx
                    if (!known[j]) continue
                    val wt = if (dx == 0 || dy == 0) 1f else 0.7f
                    sr += r[j] * wt
                    sg += g[j] * wt
                    sb += b[j] * wt
                    sw += wt
                }
                if (sw > 0f) {
                    ready[count] = i
                    nr[count] = sr / sw
                    ng[count] = sg / sw
                    nb[count] = sb / sw
                    count++
                }
            }
            if (count == 0) break
            for (k in 0 until count) {
                val i = ready[k]
                r[i] = nr[k]
                g[i] = ng[k]
                b[i] = nb[k]
                known[i] = true
            }
            pending = pending.filter { !known[it] }.toIntArray()
        }
        for (i in pending) {
            r[i] = Color.red(fallback).toFloat()
            g[i] = Color.green(fallback).toFloat()
            b[i] = Color.blue(fallback).toFloat()
        }

        // Gauss-Seidel relaxation removes the streaks left by onion-peeling.
        repeat(20) {
            for (i in maskedIdx) {
                val x = i % w
                val y = i / w
                var sr = 0f
                var sg = 0f
                var sb = 0f
                var cnt = 0
                if (x > 0) { sr += r[i - 1]; sg += g[i - 1]; sb += b[i - 1]; cnt++ }
                if (x < w - 1) { sr += r[i + 1]; sg += g[i + 1]; sb += b[i + 1]; cnt++ }
                if (y > 0) { sr += r[i - w]; sg += g[i - w]; sb += b[i - w]; cnt++ }
                if (y < h - 1) { sr += r[i + w]; sg += g[i + w]; sb += b[i + w]; cnt++ }
                if (cnt > 0) {
                    r[i] = sr / cnt
                    g[i] = sg / cnt
                    b[i] = sb / cnt
                }
            }
        }

        val rnd = Random(7)
        for (i in maskedIdx) {
            val d = if (noise > 0f) (rnd.nextGaussian() * noise).toFloat() else 0f
            px[i] = Color.rgb(
                (r[i] + d).roundToInt().coerceIn(0, 255),
                (g[i] + d).roundToInt().coerceIn(0, 255),
                (b[i] + d).roundToInt().coerceIn(0, 255),
            )
        }
    }

    /** High-frequency noise level from differences between neighbouring background pixels. */
    private fun estimateNoise(r: FloatArray, g: FloatArray, b: FloatArray, known: BooleanArray, w: Int, h: Int): Float {
        var sum = 0.0
        var count = 0
        for (y in 0 until h) for (x in 0 until w - 1) {
            val i = y * w + x
            if (!known[i] || !known[i + 1]) continue
            val l1 = 0.299f * r[i] + 0.587f * g[i] + 0.114f * b[i]
            val l2 = 0.299f * r[i + 1] + 0.587f * g[i + 1] + 0.114f * b[i + 1]
            val d = l1 - l2
            sum += d * d
            count++
        }
        if (count == 0) return 0f
        return min(10f, sqrt(sum / count / 2.0).toFloat())
    }
}
