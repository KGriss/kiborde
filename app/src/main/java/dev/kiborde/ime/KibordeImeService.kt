package dev.kiborde.ime

import android.inputmethodservice.InputMethodService
import android.view.View
import android.widget.TextView

/** Placeholder IME service – the real implementation lives in this package. */
class KibordeImeService : InputMethodService() {
    override fun onCreateInputView(): View = TextView(this).apply {
        text = "Kiborde"
        textSize = 24f
        setPadding(48, 96, 48, 96)
    }
}
