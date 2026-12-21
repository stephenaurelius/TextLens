package com.textlens.app.text

import android.graphics.PointF
import com.google.mlkit.vision.text.Text
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class TextAlignment { LEFT, CENTER, RIGHT }

/** Visual style used to draw a line of text, in image pixel units. */
data class GlyphStyle(
    val fontId: String,
    val weight: Int,
    val italic: Boolean,
    val textSize: Float,
    val scaleX: Float,
    val color: Int,
    val align: TextAlignment = TextAlignment.LEFT,
    /** Extra px added to every space, matching the word spacing measured in the photo. */
    val wordSpacing: Float = 0f,
)

/**
 * Where the original ink sits, in the line's local frame
 * (origin = centre of the rotated line box, x along the text direction).
 */
data class InkAnchor(
    val left: Float,
    val right: Float,
    val baseline: Float,
    val bgColor: Int,
    val threshold: Float,
)

/** One detected line of text. The box is a rotated rectangle centred at (cx, cy). */
data class TextRegion(
    val id: Int,
    val originalText: String,
    val cx: Float,
    val cy: Float,
    val width: Float,
    val height: Float,
    val angle: Float,
    val text: String = originalText,
    val style: GlyphStyle? = null,
    val autoStyle: GlyphStyle? = null,
    val anchor: InkAnchor? = null,
) {
    val edited: Boolean
        get() = style != null && anchor != null && (text != originalText || style != autoStyle)

    fun corners(): List<PointF> {
        val rad = Math.toRadians(angle.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val hw = width / 2f
        val hh = height / 2f
        return listOf(-hw to -hh, hw to -hh, hw to hh, -hw to hh).map { (lx, ly) ->
            PointF(cx + lx * c - ly * s, cy + lx * s + ly * c)
        }
    }

    fun contains(x: Float, y: Float, slop: Float = 0f): Boolean {
        val rad = Math.toRadians(angle.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dx = x - cx
        val dy = y - cy
        val lx = dx * c + dy * s
        val ly = -dx * s + dy * c
        return abs(lx) <= width / 2f + slop && abs(ly) <= height / 2f + slop
    }

    companion object {
        fun fromLine(id: Int, line: Text.Line): TextRegion? {
            val text = line.text.trim()
            if (text.isEmpty()) return null
            val pts = line.cornerPoints
            if (pts != null && pts.size == 4) {
                // ML Kit order: top-left, top-right, bottom-right, bottom-left.
                val (p0, p1, p2, p3) = pts
                val w = (hypot((p1.x - p0.x).toFloat(), (p1.y - p0.y).toFloat()) +
                    hypot((p2.x - p3.x).toFloat(), (p2.y - p3.y).toFloat())) / 2f
                val h = (hypot((p3.x - p0.x).toFloat(), (p3.y - p0.y).toFloat()) +
                    hypot((p2.x - p1.x).toFloat(), (p2.y - p1.y).toFloat())) / 2f
                if (w < 2f || h < 2f) return null
                val angle = Math.toDegrees(atan2((p1.y - p0.y).toDouble(), (p1.x - p0.x).toDouble())).toFloat()
                return TextRegion(
                    id = id,
                    originalText = text,
                    cx = (p0.x + p1.x + p2.x + p3.x) / 4f,
                    cy = (p0.y + p1.y + p2.y + p3.y) / 4f,
                    width = w,
                    height = h,
                    angle = angle,
                )
            }
            val box = line.boundingBox ?: return null
            if (box.width() < 2 || box.height() < 2) return null
            return TextRegion(
                id = id,
                originalText = text,
                cx = box.exactCenterX(),
                cy = box.exactCenterY(),
                width = box.width().toFloat(),
                height = box.height().toFloat(),
                angle = 0f,
            )
        }
    }
}
