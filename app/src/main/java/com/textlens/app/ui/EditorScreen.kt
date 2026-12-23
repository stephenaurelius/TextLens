package com.textlens.app.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.textlens.app.EditorViewModel
import com.textlens.app.R
import com.textlens.app.io.ImageSaver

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

    val idle = vm.busy == null
    val shown = vm.rendered
    val original = vm.original

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(Modifier.fillMaxSize()) {
            TopBar(
                showSave = original != null,
                canSave = idle && vm.hasEdits,
                onSave = vm::save,
            )
            if (shown == null || original == null) {
                EmptyState(onGallery = openGallery, onCamera = openCamera, enabled = idle)
            } else {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) {
                    ZoomableImage(
                        bitmap = shown,
                        resetKey = original,
                        regions = vm.regions,
                        showBoxes = showBoxes && vm.draft == null,
                        selectedId = vm.draft?.id,
                        onTapRegion = vm::select,
                        modifier = Modifier.clip(MaterialTheme.shapes.medium),
                    )
                    val hint = when {
                        !idle || vm.draft != null -> null
                        vm.regions.isEmpty() -> "No text found in this image"
                        !vm.hasEdits -> "Tap a highlighted line to edit it"
                        else -> null
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = hint != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp),
                    ) {
                        HintPill(hint.orEmpty())
                    }
                }
                Toolbar(
                    enabled = idle,
                    showBoxes = showBoxes,
                    hasEdits = vm.hasEdits,
                    onGallery = openGallery,
                    onCamera = openCamera,
                    onToggleBoxes = { showBoxes = !showBoxes },
                    onRevert = vm::revertAll,
                )
            }
        }

        SnackbarHost(
            snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 96.dp, start = 16.dp, end = 16.dp),
        ) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(14.dp),
                containerColor = Palette.Ink,
                contentColor = Palette.Surface,
            )
        }

        vm.busy?.let { label -> BusyOverlay(label) }
    }

    vm.draft?.let { draft ->
        EditSheet(
            draft = draft,
            fonts = vm.fonts,
            onChange = vm::updateDraft,
            onApply = vm::applyDraft,
            onCancel = vm::cancelDraft,
            onReset = vm::resetDraft,
        )
    }
}

@Composable
private fun TopBar(showSave: Boolean, canSave: Boolean, onSave: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(64.dp)
            .padding(start = 20.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Palette.AccentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_edit), null, tint = Palette.Accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text("TextLens", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.weight(1f))
        if (showSave) {
            Button(
                onClick = onSave,
                enabled = canSave,
                shape = CircleShape,
                contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
                modifier = Modifier.height(40.dp),
            ) {
                Icon(painterResource(R.drawable.ic_save), null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save")
            }
        }
    }
}

@Composable
private fun EmptyState(onGallery: () -> Unit, onCamera: () -> Unit, enabled: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = Palette.Surface,
            border = BorderStroke(1.dp, Palette.Outline),
            modifier = Modifier.size(128.dp),
        ) {
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(28.dp))
        Text("Edit text in any photo", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Pick an image or take a photo, then tap a line of text to change it. The original font and size are kept.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        Spacer(Modifier.height(32.dp))
        Column(
            modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onGallery,
                enabled = enabled,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Icon(painterResource(R.drawable.ic_image), null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Choose image")
            }
            OutlinedButton(
                onClick = onCamera,
                enabled = enabled,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, Palette.Outline),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Icon(painterResource(R.drawable.ic_camera), null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Take photo")
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Text detection runs on your device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HintPill(text: String) {
    Surface(
        shape = CircleShape,
        color = Palette.Surface.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, Palette.Outline),
        shadowElevation = 2.dp,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = Palette.Ink,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun Toolbar(
    enabled: Boolean,
    showBoxes: Boolean,
    hasEdits: Boolean,
    onGallery: () -> Unit,
    onCamera: () -> Unit,
    onToggleBoxes: () -> Unit,
    onRevert: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Palette.Surface,
            border = BorderStroke(1.dp, Palette.Outline),
            shadowElevation = 3.dp,
        ) {
            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                ToolItem(R.drawable.ic_image, "Gallery", enabled, onGallery)
                ToolItem(R.drawable.ic_camera, "Camera", enabled, onCamera)
                ToolItem(if (showBoxes) R.drawable.ic_eye else R.drawable.ic_eye_off, if (showBoxes) "Boxes" else "Hidden", enabled, onToggleBoxes)
                if (hasEdits) ToolItem(R.drawable.ic_undo, "Revert", enabled, onRevert)
            }
        }
    }
}

@Composable
private fun ToolItem(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .width(72.dp)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), contentDescription = label, tint = Palette.Ink, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 12.sp, color = Palette.InkMuted)
    }
}

@Composable
private fun BusyOverlay(label: String) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Background.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Palette.Surface,
            border = BorderStroke(1.dp, Palette.Outline),
            shadowElevation = 4.dp,
        ) {
            Row(
                Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    color = Palette.Accent,
                    trackColor = Palette.AccentSoft,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(14.dp))
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}