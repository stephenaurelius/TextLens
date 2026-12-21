package com.textlens.app.text

import android.graphics.Typeface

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

    private val systemFonts by lazy {
        listOf(
            "sans-serif" to "Sans Serif",
            "sans-serif-condensed" to "Sans Condensed",
            "serif" to "Serif",
            "monospace" to "Monospace",
            "serif-monospace" to "Serif Monospace",
            "casual" to "Casual",
            "cursive" to "Cursive",
        ).map { (family, label) -> FontOption(family, label, Typeface.create(family, Typeface.NORMAL)) }
    }

    fun all(): List<FontOption> = systemFonts
}