package com.textlens.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.textlens.app.text.FontOption
import com.textlens.app.text.GlyphStyle
import com.textlens.app.text.TextAlignment
import com.textlens.app.text.TextRegion
import kotlin.math.roundToInt
import android.graphics.Color as AColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditSheet(
    draft: TextRegion,
    fonts: List<FontOption>,
    onChange: (TextRegion) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit,
    onReset: () -> Unit,
    onImportFont: () -> Unit,
) {
    val style = draft.style ?: return
    val auto = draft.autoStyle ?: style
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val font = fonts.firstOrNull { it.id == style.fontId } ?: fonts.first()
    fun update(s: GlyphStyle) = onChange(draft.copy(style = s))

    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = sheetState,
        scrimColor = Color.Transparent,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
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
                "Detected: ${fonts.firstOrNull { it.id == auto.fontId }?.label ?: auto.fontId}, " +
                    "weight ${auto.weight}${if (auto.italic) ", italic" else ""}, ${auto.textSize.roundToInt()} px",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FontPicker(fonts, font, onSelect = { update(style.copy(fontId = it.id)) }, onImportFont = onImportFont)

            LabeledSlider("Weight", style.weight.toString(), style.weight.toFloat(), 100f..900f, steps = 7) {
                update(style.copy(weight = (it / 100f).roundToInt() * 100))
            }
            LabeledSlider("Size", "${style.textSize.roundToInt()} px", style.textSize, auto.textSize * 0.3f..auto.textSize * 3f) {
                update(style.copy(textSize = it))
            }
            LabeledSlider("Width", "${(style.scaleX * 100).roundToInt()}%", style.scaleX, 0.4f..2.5f) {
                update(style.copy(scaleX = it))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Italic", modifier = Modifier.weight(1f))
                Switch(checked = style.italic, onCheckedChange = { update(style.copy(italic = it)) })
            }

            Text("Alignment", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextAlignment.entries.forEach { a ->
                    FilterChip(
                        selected = style.align == a,
                        onClick = { update(style.copy(align = a)) },
                        label = { Text(a.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    )
                }
            }

            ColorPicker(style.color, auto.color) { update(style.copy(color = it)) }

            HorizontalDivider()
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

@Composable
private fun FontPicker(fonts: List<FontOption>, selected: FontOption, onSelect: (FontOption) -> Unit, onImportFont: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Font", modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text(selected.label, fontFamily = FontFamily(selected.base))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                fonts.forEach { f ->
                    DropdownMenuItem(
                        text = { Text(f.label, fontFamily = FontFamily(f.base)) },
                        onClick = {
                            expanded = false
                            onSelect(f)
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Import font file (.ttf / .otf)…") },
                    onClick = {
                        expanded = false
                        onImportFont()
                    },
                )
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column {
        Row {
            Text(label, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.bodySmall)
        }
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun ColorPicker(color: Int, detected: Int, onChange: (Int) -> Unit) {
    val swatches = listOf(detected, AColor.BLACK, AColor.WHITE, AColor.DKGRAY, 0xFFD32F2F.toInt(), 0xFF1976D2.toInt(), 0xFF388E3C.toInt())
        .distinct()
    var hex by remember(color) { mutableStateOf(String.format("%06X", color and 0xFFFFFF)) }
    Text("Color", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        swatches.forEach { c ->
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(Color(c), CircleShape)
                    .border(
                        width = if (c == color) 3.dp else 1.dp,
                        color = if (c == color) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    )
                    .clickable { onChange(c) },
            )
        }
    }
    OutlinedTextField(
        value = hex,
        onValueChange = { input ->
            hex = input.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
            if (hex.length == 6) onChange(AColor.parseColor("#$hex"))
        },
        label = { Text("Hex (detected first swatch)") },
        prefix = { Text("#") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
