package com.trydent.pantry.ui.pantry

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.trydent.pantry.model.PantryLocation

internal fun PantryLocation.short() = when (this) {
    PantryLocation.PANTRY -> "Pantry"; PantryLocation.FRIDGE -> "Fridge"; PantryLocation.FREEZER -> "Freezer"
    PantryLocation.SPICES -> "Spices"; PantryLocation.OTHER -> "Other"
}

/** The next place in the cycle the place chip steps through. */
internal fun PantryLocation.next(): PantryLocation = PantryLocation.entries.let { it[(it.indexOf(this) + 1) % it.size] }

/** "Added 2 new items and marked 1 existing in stock" (or "updated" when quantities were added up). */
internal fun ReceiptMergePlan.summary(updatedWord: String = "marked ${updated.size} existing in stock"): String = buildString {
    append("Added ${created.size} new item${if (created.size == 1) "" else "s"}")
    if (updated.isNotEmpty()) append(" and $updatedWord")
}

/** The quantity stepper: minus at 1 calls [onRemove]. */
@Composable
internal fun CountStepper(count: Int, onChange: (Int) -> Unit, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = { if (count <= 1) onRemove() else onChange(count - 1) }, Modifier.size(36.dp)) {
            Icon(Icons.Default.Remove, if (count <= 1) "Remove" else "One less", Modifier.size(18.dp))
        }
        Text("$count", Modifier.widthIn(min = 32.dp), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton(onClick = { onChange(count + 1) }, Modifier.size(36.dp)) {
            Icon(Icons.Default.Add, "One more", Modifier.size(18.dp))
        }
    }
}

/**
 * One reviewable food row, shared by the receipt, barcode and photo screens: name field, details, original text
 * and place chip. Everything else is optional: a [checked] box, a [count] stepper, a remove button, a [busy]
 * spinner, a [status] line (with [onRetry]) and a [note] such as "You have 2, will be 3".
 */
@Composable
internal fun ScanRow(
    name: String, onName: (String) -> Unit,
    location: PantryLocation, onLocation: (PantryLocation) -> Unit,
    modifier: Modifier = Modifier,
    details: String = "",
    raw: String = "",
    placeholder: String? = null,
    checked: Boolean? = null, onChecked: (Boolean) -> Unit = {},
    count: Int? = null, onCount: (Int) -> Unit = {},
    onRemove: (() -> Unit)? = null,
    busy: Boolean = false,
    status: String? = null, onRetry: (() -> Unit)? = null,
    note: String? = null,
) {
    val hint: (@Composable () -> Unit)? = if (placeholder != null) { { Text(placeholder) } } else null
    val spinner: (@Composable () -> Unit)? = if (busy) { { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) } } else null
    val placeChip: @Composable (Modifier) -> Unit = { m -> AssistChip(onClick = { onLocation(location.next()) }, label = { Text(location.short()) }, modifier = m) }
    Row(modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
        if (checked != null) Checkbox(checked, onChecked)
        Column(Modifier.weight(1f).padding(top = 4.dp, start = if (checked == null) 8.dp else 0.dp, end = if (count != null) 8.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            OutlinedTextField(
                name, onName, Modifier.fillMaxWidth(), singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge,
                placeholder = hint, trailingIcon = spinner,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
            if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (raw.isNotBlank() && raw.lowercase() != name.lowercase())
                Text(raw, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            if (status != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(status, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (onRetry != null) TextButton(onClick = onRetry) { Text("Try again") }
            }
            if (count != null || onRemove != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // With a stepper there is a second line anyway: the place goes there and the name gets the full width.
                if (count != null) { CountStepper(count, onCount, onRemove ?: {}); placeChip(Modifier.padding(start = 12.dp)) }
                Spacer(Modifier.weight(1f))
                if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Default.Close, "Remove ${name.ifBlank { "this row" }}") }
            }
        }
        if (count == null) placeChip(Modifier.padding(top = 8.dp, end = 4.dp))
    }
}
