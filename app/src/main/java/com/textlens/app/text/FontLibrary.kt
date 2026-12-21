package com.textlens.app.text

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

data class FontOption(
    val id: String,
    val label: String,
    val base: Typeface,
    val custom: Boolean = false,
) {
    fun typeface(weight: Int, italic: Boolean): Typeface =
        Typeface.create(base, weight.coerceIn(1, 1000), italic)
}

/** System font families plus any font files the user imported (stored in app storage). */
class FontLibrary(private val context: Context) {

    private val dir = File(context.filesDir, "fonts").apply { mkdirs() }

    private val systemFonts = listOf(
        "sans-serif" to "Sans Serif",
        "sans-serif-condensed" to "Sans Condensed",
        "serif" to "Serif",
        "monospace" to "Monospace",
        "serif-monospace" to "Serif Monospace",
        "casual" to "Casual",
        "cursive" to "Cursive",
    ).map { (family, label) -> FontOption(family, label, Typeface.create(family, Typeface.NORMAL)) }

    fun all(): List<FontOption> = systemFonts + customFonts()

    private fun customFonts(): List<FontOption> =
        dir.listFiles()?.sortedBy { it.name }?.mapNotNull(::load) ?: emptyList()

    private fun load(file: File): FontOption? {
        if (!isFontFile(file)) return null
        return runCatching {
            FontOption("file:${file.name}", file.nameWithoutExtension, Typeface.createFromFile(file), custom = true)
        }.getOrNull()
    }

    /** Copies a .ttf/.otf/.ttc chosen by the user into app storage. */
    fun import(uri: Uri): FontOption {
        val rawName = displayName(uri) ?: "font_${System.currentTimeMillis()}.ttf"
        val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { input.copyTo(it) }
        } ?: throw IllegalArgumentException("Cannot read the selected file")
        val font = load(target)
        if (font == null) {
            target.delete()
            throw IllegalArgumentException("Not a TrueType/OpenType font file")
        }
        return font
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun isFontFile(file: File): Boolean {
        if (file.length() < 12) return false
        val header = ByteArray(4)
        file.inputStream().use { if (it.read(header) != 4) return false }
        val tag = String(header, Charsets.ISO_8859_1)
        return tag == "OTTO" || tag == "true" || tag == "ttcf" ||
            (header[0] == 0.toByte() && header[1] == 1.toByte() && header[2] == 0.toByte() && header[3] == 0.toByte())
    }
}
