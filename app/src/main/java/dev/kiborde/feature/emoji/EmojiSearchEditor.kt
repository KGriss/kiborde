package dev.kiborde.feature.emoji

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kiborde.panel.InternalEditor

/** Internal text field backing the emoji search (keystrokes are routed here by the IME). */
class EmojiSearchEditor : InternalEditor {
    private var query by mutableStateOf("")
    override val text: State<String> = object : State<String> {
        override val value: String get() = query
    }
    override val hint: String = "Rechercher un emoji"

    override fun insert(text: String) {
        query += text
    }

    override fun deleteBackward() {
        if (query.isEmpty()) return
        query = query.substring(0, query.offsetByCodePoints(query.length, -1))
    }

    override fun onAction() = Unit

    fun clear() {
        query = ""
    }
}
