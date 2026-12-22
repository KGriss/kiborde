package dev.kiborde.ime

import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.State
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import dev.kiborde.panel.InternalEditor
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.PanelId
import dev.kiborde.prefs.Prefs
import dev.kiborde.theme.KeyboardTheme

/** [PanelHost] implementation: what the IME offers to panels (emoji, clipboard, translator...). */
class ImePanelHost(
    private val service: KibordeImeService,
    override val theme: State<KeyboardTheme>,
) : PanelHost {

    override val context: Context get() = service
    override val prefs: Prefs get() = service.prefs

    private val logic get() = service.inputLogic
    private val connector get() = service.connector

    override val inputSession: Int get() = service.inputSession

    override fun commitText(text: String) {
        if (text.isEmpty()) return
        logic.commitExternalText(text)
    }

    override fun deleteBackward() = logic.onDelete(false)

    override fun commitImage(uri: Uri, mimeType: String, description: String): Boolean {
        val info = service.currentInputEditorInfo ?: return false
        val ic = service.currentInputConnection ?: return false
        val accepted = EditorInfoCompat.getContentMimeTypes(info)
        if (accepted.none { ClipDescription.compareMimeTypes(mimeType, it) }) return false
        val content = InputContentInfoCompat(uri, ClipDescription(description, arrayOf(mimeType)), null)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
        } else {
            service.grantUriPermission(info.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            0
        }
        logic.finishComposing()
        return try {
            InputConnectionCompat.commitContent(ic, info, content, flags, null)
        } catch (_: RuntimeException) {
            false
        }
    }

    override fun acceptedMimeTypes(): List<String> {
        val info = service.currentInputEditorInfo ?: return emptyList()
        return EditorInfoCompat.getContentMimeTypes(info).toList()
    }

    override fun textBeforeCursor(maxChars: Int): String = connector.getTextBeforeCursor(maxChars)?.toString().orEmpty()
    override fun textAfterCursor(maxChars: Int): String = connector.getTextAfterCursor(maxChars)?.toString().orEmpty()
    override fun selectedText(): String? = connector.getSelectedText()?.toString()
    override fun fullText(): String? = connector.getExtractedText()?.toString()

    override val isPasswordField: Boolean get() = service.isPasswordField

    override fun replaceFullText(text: String) {
        logic.finishComposing()
        val current = connector.getExtractedText()
        connector.beginBatchEdit()
        if (current != null) {
            connector.setSelection(0, current.length)
        } else {
            connector.performContextMenuAction(android.R.id.selectAll)
        }
        connector.commitText(text)
        connector.endBatchEdit()
        // The cursor may not move, and then nothing says that the text changed.
        logic.reloadText()
    }

    override fun sendKey(keyCode: Int, metaState: Int) {
        logic.finishComposing()
        connector.sendKey(keyCode, metaState)
    }

    override fun performContextMenuAction(id: Int) {
        logic.finishComposing()
        connector.performContextMenuAction(id)
    }

    override fun openPanel(panel: PanelId) = service.openPanel(panel)
    override fun setInternalEditor(editor: InternalEditor?) = service.setInternalEditor(editor)
    override fun showMessage(message: String) = service.showMessage(message)
    override fun keyFeedback() = service.panelFeedback()
}
