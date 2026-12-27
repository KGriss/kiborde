package dev.kiborde.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Size
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import dev.kiborde.R
import dev.kiborde.theme.KeyboardTheme

private const val MAX_SUGGESTIONS = 6

/**
 * Inline autofill (Android 11+): the autofill service (password manager...) draws its own chips,
 * shown in the top bar. The keyboard cannot read what is in them.
 */
@RequiresApi(Build.VERSION_CODES.R)
object InlineAutofill {
    // UiVersions is the documented way to build the styles; lint flags it as library-restricted.
    @SuppressLint("RestrictedApi")
    fun request(context: Context, theme: KeyboardTheme): InlineSuggestionsRequest {
        // Without a style the chips are white whatever the keyboard theme.
        val chip = ViewStyle.Builder()
            .setBackground(Icon.createWithResource(context, R.drawable.autofill_chip).setTint(theme.keyBackground))
            .build()
        fun text(color: Int) = TextViewStyle.Builder().setTextColor(color).build()
        val style = InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(chip)
            .setSingleIconChipStyle(chip)
            .setTitleStyle(text(theme.keyText))
            .setSubtitleStyle(text(theme.keyHintText))
            .build()
        val styles = UiVersions.newStylesBuilder()
            .addStyle(style)
            .build()
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val spec = InlinePresentationSpec.Builder(Size(dp(40), dp(32)), Size(dp(280), dp(44)))
            .setStyle(styles)
            .build()
        return InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(MAX_SUGGESTIONS)
            .build()
    }

    /** Inflates the chips, then calls [onReady] once with those that worked, in the service's order. */
    fun inflate(context: Context, suggestions: List<InlineSuggestion>, onReady: (List<View>) -> Unit) {
        val views = arrayOfNulls<View>(suggestions.size)
        var pending = suggestions.size
        suggestions.forEachIndexed { index, suggestion ->
            suggestion.inflate(context, Size(WRAP_CONTENT, WRAP_CONTENT), context.mainExecutor) { view ->
                views[index] = view
                if (--pending == 0) onReady(views.filterNotNull())
            }
        }
    }
}
