package com.textlens.app.text

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle

data class FontOption(
    val id: String,
    val label: String,
    val base: Typeface,
) {
    fun typeface(weight: Int, italic: Boolean): Typeface =
        Typeface.create(base, weight.coerceIn(1, 1000), italic)
}

/** Font families available for matching the text in a photo. */
object FontLibrary {

    @Volatile
    private var cached: List<FontOption>? = null

    fun all(context: Context): List<FontOption> = cached ?: synchronized(this) {
        cached ?: (systemFonts() + bundledFonts(context)).also { cached = it }
    }

    private fun systemFonts() = listOf(
        "sans-serif" to "Sans Serif",
        "sans-serif-condensed" to "Sans Condensed",
        "serif" to "Serif",
        "monospace" to "Monospace",
        "serif-monospace" to "Serif Monospace",
        "casual" to "Casual",
        "cursive" to "Cursive",
    ).map { (family, label) -> FontOption(family, label, Typeface.create(family, Typeface.NORMAL)) }

    /**
     * Slab-serif typewriter face (Courier Prime, SIL Open Font License) with real bold and italic
     * styles, as used on receipts, invoices and typed documents.
     */
    private fun bundledFonts(context: Context): List<FontOption> = runCatching {
        val assets = context.assets
        val faces = listOf(
            Triple("Regular", FontStyle.FONT_WEIGHT_NORMAL, false),
            Triple("Bold", FontStyle.FONT_WEIGHT_BOLD, false),
            Triple("Italic", FontStyle.FONT_WEIGHT_NORMAL, true),
            Triple("BoldItalic", FontStyle.FONT_WEIGHT_BOLD, true),
        ).map { (name, weight, italic) ->
            Font.Builder(assets, "fonts/CourierPrime-$name.ttf")
                .setWeight(weight)
                .setSlant(if (italic) FontStyle.FONT_SLANT_ITALIC else FontStyle.FONT_SLANT_UPRIGHT)
                .build()
        }
        val family = FontFamily.Builder(faces[0]).apply { faces.drop(1).forEach { addFont(it) } }.build()
        listOf(FontOption("typewriter", "Typewriter", Typeface.CustomFallbackBuilder(family).build()))
    }.getOrDefault(emptyList())
}