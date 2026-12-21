package com.textlens.app.text

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect

object TextRenderer {

    /** Returns a new bitmap: original image with every edited line erased and redrawn. */
    fun render(original: Bitmap, regions: List<TextRegion>, fonts: List<FontOption>): Bitmap {
        val out = original.copy(Bitmap.Config.ARGB_8888, true)
        val edited = regions.filter { it.edited }
        if (edited.isEmpty()) return out
        edited.forEach { Inpainter.erase(out, original, it, it.anchor!!) }
        val canvas = Canvas(out)
        edited.forEach { draw(canvas, it, fonts) }
        return out
    }

    /** Shared by the analyzer and the renderer so measured and drawn glyphs are identical. */
    fun textPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun paint(style: GlyphStyle, fonts: List<FontOption>): Paint =
        textPaint().apply {
            val font = fonts.firstOrNull { it.id == style.fontId } ?: fonts.first()
            typeface = font.typeface(style.weight, style.italic)
            textSize = style.textSize
            textScaleX = style.scaleX
            wordSpacing = style.wordSpacing
            color = style.color
        }

    private fun draw(canvas: Canvas, region: TextRegion, fonts: List<FontOption>) {
        val style = region.style ?: return
        val anchor = region.anchor ?: return
        val text = region.text
        if (text.isBlank()) return
        val paint = paint(style, fonts)
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        val inkLeft = when (style.align) {
            TextAlignment.LEFT -> anchor.left
            TextAlignment.CENTER -> (anchor.left + anchor.right) / 2f - bounds.width() / 2f
            TextAlignment.RIGHT -> anchor.right - bounds.width()
        }
        canvas.save()
        canvas.translate(region.cx, region.cy)
        canvas.rotate(region.angle)
        canvas.drawText(text, inkLeft - bounds.left, anchor.baseline, paint)
        canvas.restore()
    }
}
