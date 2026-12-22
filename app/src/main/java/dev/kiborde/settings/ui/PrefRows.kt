package dev.kiborde.settings.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.kiborde.prefs.Prefs
import kotlin.math.roundToInt
import kotlin.reflect.KMutableProperty0

private val RowPadding = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)

@Composable
private fun RowTexts(title: String, summary: String?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val alpha = if (enabled) 1f else 0.38f
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
        if (!summary.isNullOrEmpty()) {
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
        }
    }
}

/** A row with a switch. Stateless: see [BoolPrefRow] for the preference-bound variant. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RowTexts(title, summary, Modifier.weight(1f), enabled)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun BoolPrefRow(
    prefs: Prefs,
    property: KMutableProperty0<Boolean>,
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
) {
    SwitchRow(title, property.observed(prefs), { property.set(it) }, summary = summary, enabled = enabled)
}

/** Slider with a title and a formatted current value. */
@Suppress("DEPRECATION")
@Composable
fun SliderRow(
    title: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    valueLabel: (Int) -> String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    step: Int = 1,
    enabled: Boolean = true,
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: value.toFloat()
    val steps = ((range.last - range.first) / step - 1).coerceAtLeast(0)
    Column(modifier.fillMaxWidth().then(RowPadding)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowTexts(title, summary, Modifier.weight(1f), enabled)
            Text(
                valueLabel(shown.roundToInt()),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.38f),
            )
        }
        Slider(
            value = shown,
            onValueChange = {
                dragging = it
                val snapped = (range.first + Math.round((it - range.first) / step) * step).coerceIn(range.first, range.last)
                if (snapped != value) onValueChange(snapped)
            },
            onValueChangeFinished = { dragging = null },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = steps,
            enabled = enabled,
        )
    }
}

@Composable
fun IntSliderPrefRow(
    prefs: Prefs,
    property: KMutableProperty0<Int>,
    title: String,
    range: IntRange,
    valueLabel: (Int) -> String,
    summary: String? = null,
    step: Int = 1,
    enabled: Boolean = true,
) {
    SliderRow(title, property.observed(prefs), range, { property.set(it) }, valueLabel, summary = summary, step = step, enabled = enabled)
}

/** A row showing the current choice that opens a radio dialog. */
@Composable
fun <T> ChoiceRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second ?: selected.toString()
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled) { open = true }
            .then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowTexts(title, summary ?: current, Modifier.weight(1f), enabled)
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column {
                    options.forEach { (value, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = value == selected, role = Role.RadioButton) {
                                    onSelect(value); open = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = value == selected, onClick = null)
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Annuler") } },
        )
    }
}

@Composable
fun StringChoicePrefRow(
    prefs: Prefs,
    property: KMutableProperty0<String>,
    title: String,
    options: List<Pair<String, String>>,
    summary: String? = null,
    enabled: Boolean = true,
) {
    ChoiceRow(title, options, property.observed(prefs), { property.set(it) }, summary = summary, enabled = enabled)
}

@Composable
fun IntChoicePrefRow(
    prefs: Prefs,
    property: KMutableProperty0<Int>,
    title: String,
    options: List<Pair<Int, String>>,
    enabled: Boolean = true,
) {
    ChoiceRow(title, options, property.observed(prefs), { property.set(it) }, enabled = enabled)
}

/** Text field persisted on every change. */
@Suppress("DEPRECATION")
@Composable
fun TextFieldRow(
    prefs: Prefs,
    property: KMutableProperty0<String>,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supporting: String? = null,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    val stored = property.observed(prefs)
    var text by remember { mutableStateOf(stored) }
    var lastWritten by remember { mutableStateOf(stored) }
    // Follow external changes (backup restore...) without fighting the user's typing.
    LaunchedEffect(stored) { if (stored != lastWritten) { text = stored; lastWritten = stored } }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; lastWritten = it; property.set(it) },
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = supporting?.let { { Text(it) } },
        singleLine = singleLine,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** A navigation row with a leading icon. */
@Composable
fun NavRow(
    icon: ImageVector,
    title: String,
    summary: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        RowTexts(title, summary, Modifier.weight(1f))
    }
}

/** Rounded information box. */
@Composable
fun InfoCard(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.secondaryContainer,
    content: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Card(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Radio choices with a short explanation under each option (e.g. autocorrect strength). */
@Composable
fun <T> ExplainedRadioGroup(
    options: List<Triple<T, String, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    enabled: Boolean = true,
) {
    Column(Modifier.fillMaxWidth()) {
        options.forEach { (value, label, explanation) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = value == selected, enabled = enabled, role = Role.RadioButton) { onSelect(value) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RadioButton(selected = value == selected, onClick = null, enabled = enabled)
                RowTexts(label, explanation, enabled = enabled)
            }
        }
    }
}
