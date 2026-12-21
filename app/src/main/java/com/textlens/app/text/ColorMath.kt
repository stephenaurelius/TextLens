package com.textlens.app.text

import android.graphics.Color
import kotlin.math.sqrt

internal object ColorMath {
    private const val MAX_DIST = 441.68f

    fun distance(a: Int, b: Int): Float {
        val dr = (Color.red(a) - Color.red(b)).toFloat()
        val dg = (Color.green(a) - Color.green(b)).toFloat()
        val db = (Color.blue(a) - Color.blue(b)).toFloat()
        return sqrt(dr * dr + dg * dg + db * db)
    }

    fun luminance(c: Int): Float = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)

    fun median(colors: List<Int>): Int {
        val r = IntArray(256)
        val g = IntArray(256)
        val b = IntArray(256)
        colors.forEach {
            r[Color.red(it)]++
            g[Color.green(it)]++
            b[Color.blue(it)]++
        }
        val half = colors.size / 2
        return Color.rgb(histMedian(r, half), histMedian(g, half), histMedian(b, half))
    }

    private fun histMedian(hist: IntArray, half: Int): Int {
        var acc = 0
        for (i in hist.indices) {
            acc += hist[i]
            if (acc > half) return i
        }
        return 255
    }

    fun average(colors: List<Int>): Int {
        if (colors.isEmpty()) return Color.BLACK
        var r = 0L
        var g = 0L
        var b = 0L
        colors.forEach {
            r += Color.red(it)
            g += Color.green(it)
            b += Color.blue(it)
        }
        val n = colors.size
        return Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }

    /** Otsu threshold over colour distances; negative values are ignored. */
    fun otsu(values: FloatArray): Float {
        val hist = IntArray(256)
        var n = 0
        for (v in values) {
            if (v < 0f) continue
            hist[(v / MAX_DIST * 255f).toInt().coerceIn(0, 255)]++
            n++
        }
        if (n == 0) return 0f
        var sum = 0.0
        for (i in 0 until 256) sum += i.toDouble() * hist[i]
        var sumB = 0.0
        var wB = 0
        var best = -1.0
        var threshold = 0
        for (i in 0 until 256) {
            wB += hist[i]
            if (wB == 0) continue
            val wF = n - wB
            if (wF == 0) break
            sumB += i.toDouble() * hist[i]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) {
                best = between
                threshold = i
            }
        }
        return (threshold + 0.5f) * MAX_DIST / 255f
    }
}
