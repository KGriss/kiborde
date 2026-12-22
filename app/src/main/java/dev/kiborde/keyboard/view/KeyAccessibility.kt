package dev.kiborde.keyboard.view

import android.graphics.Rect
import android.os.Bundle
import android.widget.Button
import androidx.annotation.StringRes
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import dev.kiborde.R
import dev.kiborde.keyboard.layout.Key
import dev.kiborde.keyboard.layout.KeyType

/**
 * Presents the keys, which are only drawings, to screen readers such as TalkBack: they read the key
 * under the finger and press it when the finger is lifted.
 */
internal class KeyAccessibility(private val view: KeyboardView) : ExploreByTouchHelper(view) {

    override fun getVirtualViewAt(x: Float, y: Float): Int = view.keyAt(x, y).takeIf { it >= 0 } ?: INVALID_ID

    override fun getVisibleVirtualViews(ids: MutableList<Int>) {
        ids += view.touchableKeys()
    }

    override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
        val bounds = Rect()
        val key = view.keyWithBounds(id, bounds)
        // The helper wants a description and an area, even for a key that has just disappeared.
        node.contentDescription = key?.let(::describe) ?: ""
        @Suppress("DEPRECATION")
        node.setBoundsInParent(if (bounds.isEmpty) Rect(0, 0, 1, 1) else bounds)
        node.className = Button::class.java.name
        node.isTextEntryKey = true
        node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
    }

    override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
        if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
        view.press(id)
        return true
    }

    private fun describe(key: Key): String {
        val name = nameOf(key.type)
        return if (name != null) view.context.getString(name) else view.shownLabel(key)
    }

    @StringRes
    private fun nameOf(type: KeyType): Int? = when (type) {
        KeyType.SHIFT -> R.string.kb_key_shift
        KeyType.DELETE -> R.string.kb_key_delete
        KeyType.SYMBOLS, KeyType.SYMBOLS_MORE -> R.string.kb_key_symbols
        KeyType.ALPHA -> R.string.kb_key_letters
        KeyType.NUMPAD -> R.string.kb_key_numbers
        KeyType.ENTER -> R.string.kb_key_enter
        KeyType.SPACE -> R.string.kb_key_space
        KeyType.EMOJI -> R.string.panel_emoji
        KeyType.LANGUAGE -> R.string.kb_key_language
        KeyType.CHARACTER, KeyType.SPACER -> null
    }
}
