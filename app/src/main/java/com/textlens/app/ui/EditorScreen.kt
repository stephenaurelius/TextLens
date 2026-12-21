package com.textlens.app.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.textlens.app.EditorViewModel
import com.textlens.app.io.ImageSaver

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: EditorViewModel) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var cameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var showBoxes by rememberSaveable { mutableStateOf(true) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(vm::loadImage)
    }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let(vm::loadImage)
    }
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importFont)
    }

    LaunchedEffect(vm.message) {
        vm.message?.let {
            vm.consumeMessage()
            snackbar.showSnackbar(it)
        }
    }

    val openGallery = {
        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val openCamera = {
        val uri = ImageSaver.newCameraUri(context)
        cameraUri = uri
        try {
            takePicture.launch(uri)
        } catch (e: ActivityNotFoundException) {
            cameraUri = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("TextLens") },
                actions = {
                    if (vm.original != null) {
                        TextButton(onClick = { showBoxes = !showBoxes }) {
                            Text(if (showBoxes) "Hide boxes" else "Show boxes")
                        }
                        TextButton(onClick = vm::save, enabled = vm.busy == null && vm.hasEdits) {
                            Text("Save")
                        }
                    }
                },
            )
        },
        bottomBar = {
            BottomAppBar {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(onClick = openGallery, enabled = vm.busy == null) { Text("Gallery") }
                    FilledTonalButton(onClick = openCamera, enabled = vm.busy == null) { Text("Camera") }
                    if (vm.hasEdits) {
                        TextButton(onClick = vm::revertAll, enabled = vm.busy == null) { Text("Revert all") }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            val shown = vm.rendered
            val original = vm.original
            if (shown == null || original == null) {
                EmptyState(onGallery = openGallery, onCamera = openCamera)
            } else {
                ZoomableImage(
                    bitmap = shown,
                    resetKey = original,
                    regions = vm.regions,
                    showBoxes = showBoxes && vm.draft == null,
                    selectedId = vm.draft?.id,
                    onTapRegion = vm::select,
                )
            }

            vm.busy?.let { label ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(label, color = Color.White)
                    }
                }
            }
        }
    }

    vm.draft?.let { draft ->
        EditSheet(
            draft = draft,
            fonts = vm.fonts,
            onChange = vm::updateDraft,
            onApply = vm::applyDraft,
            onCancel = vm::cancelDraft,
            onReset = vm::resetDraft,
            onImportFont = { pickFont.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream")) },
        )
    }
}

@Composable
private fun EmptyState(onGallery: () -> Unit, onCamera: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(32.dp),
    ) {
        Text("Edit text inside any photo", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Pick an image or take a photo. Detected text lines are highlighted - tap one to change it.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Row {
            Button(onClick = onGallery) { Text("Choose image") }
            Spacer(Modifier.width(12.dp))
            Button(onClick = onCamera) { Text("Take photo") }
        }
    }
}
