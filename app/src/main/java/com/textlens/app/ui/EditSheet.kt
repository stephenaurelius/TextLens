package com.textlens.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.textlens.app.R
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
        containerColor = Palette.Surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Palette.AccentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_edit), null, tint = Palette.Accent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Edit text", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Only the words change. The style stays the same.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = draft.text,
                onValueChange = { onChange(draft.copy(text = it.replace("\n", " "))) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                textStyle = TextStyle(fontFamily = FontFamily(font.typeface(style.weight, style.italic)), fontSize = 17.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Palette.Accent,
                    unfocusedBorderColor = Palette.Outline,
                    cursorColor = Palette.Accent,
                    focusedContainerColor = Palette.Surface,
                    unfocusedContainerColor = Palette.Background,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StyleChip(font.label)
                StyleChip(weightName(style.weight))
                if (style.italic) StyleChip("Italic")
                StyleChip("${style.textSize.roundToInt()} px")
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onReset) {
                    Icon(painterResource(R.drawable.ic_undo), null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset")
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Palette.Outline),
                    modifier = Modifier.height(46.dp),
                ) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onApply,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(46.dp),
                ) { Text("Apply") }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun StyleChip(text: String) {
    Text(
        text,
        style = ChipTextStyle,
        color = Palette.InkMuted,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Palette.SurfaceMuted)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

private fun weightName(weight: Int) = when {
    weight <= 300 -> "Light"
    weight < 500 -> "Regular"
    weight < 600 -> "Medium"
    weight < 800 -> "Bold"
    else -> "Black"
}