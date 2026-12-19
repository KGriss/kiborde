package dev.kiborde.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import dev.kiborde.prefs.Prefs
import kotlin.reflect.KMutableProperty0

/**
 * Reads a [Prefs] property inside a composition and re-reads it whenever any preference changes
 * (through [Prefs.changes]), so that every screen stays in sync with the stored values.
 */
@Composable
fun <T> KMutableProperty0<T>.observed(prefs: Prefs): T {
    prefs.changes.collectAsState().value
    return get()
}

/** Splits a comma-separated preference into a trimmed, non-empty list. */
fun String.csv(): List<String> = split(',').map { it.trim() }.filter { it.isNotEmpty() }
