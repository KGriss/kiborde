package dev.kiborde.debug

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Debug-only activity with one text field per interesting input type (text, email, URL, number,
 * phone, password, multi-line, send / search actions). Used for manual and adb-driven tests.
 */
class TypingTestActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (12 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 3, pad, pad)
        }
        fun field(tag: String, hint: String, type: Int, action: Int = EditorInfo.IME_ACTION_UNSPECIFIED, lines: Int = 1) {
            column.addView(TextView(this).apply { text = hint; textSize = 12f })
            column.addView(
                EditText(this).apply {
                    this.tag = tag
                    this.hint = hint
                    inputType = type
                    if (action != EditorInfo.IME_ACTION_UNSPECIFIED) imeOptions = action
                    if (lines > 1) {
                        minLines = lines
                        gravity = Gravity.TOP or Gravity.START
                    }
                    setOnEditorActionListener { v, actionId, _ ->
                        Toast.makeText(this@TypingTestActivity, "action $actionId : ${v.text}", Toast.LENGTH_SHORT).show()
                        false
                    }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        val text = InputType.TYPE_CLASS_TEXT
        field("text", "Texte (phrases)", text or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        field("multiline", "Multiligne", text or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE, lines = 3)
        field("send", "Message (envoyer)", text or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, EditorInfo.IME_ACTION_SEND)
        field("search", "Recherche", text, EditorInfo.IME_ACTION_SEARCH)
        field("email", "E-mail", text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_NEXT)
        field("url", "URL", text or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO)
        field("password", "Mot de passe", text or InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE)
        field("number", "Nombre décimal", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED)
        field("phone", "Téléphone", InputType.TYPE_CLASS_PHONE)
        field("nosuggest", "Sans suggestions", text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        field("raw", "TYPE_NULL (terminal)", InputType.TYPE_NULL)
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
    }
}
