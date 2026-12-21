package com.textlens.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.textlens.app.text.FontOption
import com.textlens.app.text.TextRegion
import kotlin.math.roundToInt

/**
 * Edits only the words of a line. Font, weight, size, width, italic and color stay exactly as
 * detected from the photo, so the replacement looks like the original text.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditSheet(
    draft: TextRegion,
    fonts: List<FontOption>,
    onChange: (TextRegion) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit,
    onReset: () -> Unit,
) {
    val style = draft.style ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val font = fonts.firstOrNull { it.id == style.fontId } ?: fonts.first()

    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = sheetState,
        scrimColor = Color.Transparent,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = draft.text,
                onValueChange = { onChange(draft.copy(text = it.replace("\n", " "))) },
                label = { Text("Text") },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FontFamily(font.typeface(style.weight, style.italic))),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Style kept from the photo: ${font.label}, weight ${style.weight}" +
                    "${if (style.italic) ", italic" else ""}, ${style.textSize.roundToInt()} px",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onReset) { Text("Reset") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onApply) { Text("Apply") }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}