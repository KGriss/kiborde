package dev.kiborde.feature.emoji

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kiborde.panel.TextFieldEditor

/** Internal text field backing the emoji search (keystrokes are routed here by the IME). */
class EmojiSearchEditor : TextFieldEditor() {
    override var value by mutableStateOf("")
    override val hint: String = "Rechercher un emoji"

    override fun onAction() = Unit

    fun clear() {
        value = ""
    }
}
