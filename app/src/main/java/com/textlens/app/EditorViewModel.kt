package com.textlens.app

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.textlens.app.io.ImageLoader
import com.textlens.app.io.ImageSaver
import com.textlens.app.text.FontLibrary
import com.textlens.app.text.FontOption
import com.textlens.app.text.StyleAnalyzer
import com.textlens.app.text.TextRegion
import com.textlens.app.text.TextRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val fontLibrary = FontLibrary(app)

    var fonts by mutableStateOf(fontLibrary.all()); private set
    var original by mutableStateOf<Bitmap?>(null); private set
    var rendered by mutableStateOf<Bitmap?>(null); private set
    var regions by mutableStateOf<List<TextRegion>>(emptyList()); private set
    /** The line currently open in the editor sheet (uncommitted changes). */
    var draft by mutableStateOf<TextRegion?>(null); private set
    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null); private set

    private var renderJob: Job? = null

    val hasEdits: Boolean get() = regions.any { it.edited }

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            busy = "Loading image…"
            try {
                val bitmap = withContext(Dispatchers.IO) { ImageLoader.load(getApplication(), uri) }
                renderJob?.cancel()
                original = bitmap
                rendered = bitmap
                regions = emptyList()
                draft = null
                busy = "Detecting text…"
                val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
                regions = result.textBlocks
                    .flatMap { it.lines }
                    .mapIndexedNotNull { index, line -> TextRegion.fromLine(index, line) }
                message = if (regions.isEmpty()) "No text found in this image" else "Tap a highlighted line to edit it"
            } catch (e: Exception) {
                message = "Could not process image: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                busy = null
            }
        }
    }

    fun select(region: TextRegion) {
        val bitmap = original ?: return
        if (busy != null || draft != null) return
        viewModelScope.launch {
            var current = regions.firstOrNull { it.id == region.id } ?: return@launch
            if (current.style == null) {
                busy = "Matching font…"
                try {
                    val fontsNow = fonts
                    val (style, anchor) = withContext(Dispatchers.Default) {
                        StyleAnalyzer.analyze(bitmap, current, fontsNow)
                    }
                    current = current.copy(style = style, autoStyle = style, anchor = anchor)
                    replace(current)
                } catch (e: Exception) {
                    message = "Could not analyse this line: ${e.message ?: e.javaClass.simpleName}"
                    return@launch
                } finally {
                    busy = null
                }
            }
            draft = current
        }
    }

    fun updateDraft(updated: TextRegion) {
        draft = updated
        scheduleRender()
    }

    fun applyDraft() {
        draft?.let(::replace)
        draft = null
        scheduleRender()
    }

    fun cancelDraft() {
        draft = null
        scheduleRender()
    }

    fun resetDraft() {
        val d = draft ?: return
        updateDraft(d.copy(text = d.originalText, style = d.autoStyle))
    }

    fun revertAll() {
        regions = regions.map { it.copy(text = it.originalText, style = it.autoStyle) }
        draft = null
        scheduleRender()
    }

    fun save() {
        val bitmap = rendered ?: return
        viewModelScope.launch {
            busy = "Saving…"
            try {
                withContext(Dispatchers.IO) { ImageSaver.save(getApplication(), bitmap) }
                message = "Saved to Pictures/${ImageSaver.ALBUM}"
            } catch (e: Exception) {
                message = "Save failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                busy = null
            }
        }
    }

    fun importFont(uri: Uri) {
        viewModelScope.launch {
            try {
                val font: FontOption = withContext(Dispatchers.IO) { fontLibrary.import(uri) }
                fonts = fontLibrary.all()
                draft?.let { d -> d.style?.let { updateDraft(d.copy(style = it.copy(fontId = font.id))) } }
                message = "Font \"${font.label}\" added"
            } catch (e: Exception) {
                message = "Could not import font: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun consumeMessage() {
        message = null
    }

    private fun replace(region: TextRegion) {
        regions = regions.map { if (it.id == region.id) region else it }
    }

    private fun scheduleRender() {
        val bitmap = original ?: return
        renderJob?.cancel()
        renderJob = viewModelScope.launch {
            delay(120)
            val d = draft
            val list = if (d == null) regions else regions.map { if (it.id == d.id) d else it }
            val fontsNow = fonts
            val out = withContext(Dispatchers.Default) { TextRenderer.render(bitmap, list, fontsNow) }
            if (original === bitmap) rendered = out
        }
    }

    override fun onCleared() {
        recognizer.close()
    }
}
