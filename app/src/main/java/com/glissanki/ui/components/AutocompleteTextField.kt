package com.glissanki.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.KeyboardOptions

// ─────────────────────────────────────────────────────────────────────────────
// Pure filter helper (JVM-testable — no Compose dependency)
// ─────────────────────────────────────────────────────────────────────────────

/** Maximum number of suggestions shown at once. */
private const val MAX_SUGGESTIONS = 6

/**
 * Filters [suggestions] to those that case-insensitively contain [query] as a substring,
 * excluding an exact (case-insensitive) match to the current input (no point suggesting
 * what the user already typed exactly).
 *
 * Results are capped at [MAX_SUGGESTIONS] and preserve the original sorted order.
 *
 * Examples:
 * ```
 * filterSuggestions("antonio", listOf("Antonio Vivaldi", "J.S. Bach"))
 *   → listOf("Antonio Vivaldi")
 *
 * filterSuggestions("vivaldi", listOf("Antonio Vivaldi"))
 *   → listOf("Antonio Vivaldi")
 *
 * filterSuggestions("Antonio Vivaldi", listOf("Antonio Vivaldi"))
 *   → emptyList()   // exact match excluded
 * ```
 */
internal fun filterSuggestions(query: String, suggestions: List<String>): List<String> {
    if (query.isBlank()) return emptyList()
    val lower = query.trim().lowercase()
    return suggestions
        .filter { it.lowercase().contains(lower) && it.lowercase() != lower }
        .take(MAX_SUGGESTIONS)
}

// ─────────────────────────────────────────────────────────────────────────────
// Composable
// ─────────────────────────────────────────────────────────────────────────────

/**
 * An editable [OutlinedTextField] with a live-filtered suggestion dropdown.
 *
 * Reused for Composer, Instrument, and Arranger fields in [SongEditScreen].
 * Suggestions are shown while the field is focused and [filterSuggestions] returns ≥1 match.
 * Tapping a suggestion calls [onValueChange] with the full suggestion string and collapses
 * the dropdown. The field accepts free-text entry at all times.
 *
 * [keyboardOptions] is forwarded to the inner [OutlinedTextField] so callers can set
 * capitalization, input type, etc.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutocompleteTextField(
    value: String,
    onValueChange: (String) -> Unit,
    suggestions: List<String>,
    label: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val filtered = remember(value, suggestions) { filterSuggestions(value, suggestions) }
    var isFocused by remember { mutableStateOf(false) }
    val expanded = isFocused && filtered.isNotEmpty()

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { /* controlled by focus + filter */ },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            singleLine = true,
            keyboardOptions = keyboardOptions,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                .onFocusChanged { isFocused = it.isFocused },
        )
        if (expanded) {
            ExposedDropdownMenu(
                expanded = true,
                onDismissRequest = { isFocused = false },
            ) {
                filtered.forEach { suggestion ->
                    DropdownMenuItem(
                        text = { Text(suggestion) },
                        onClick = {
                            onValueChange(suggestion)
                            isFocused = false
                        },
                    )
                }
            }
        }
    }
}
