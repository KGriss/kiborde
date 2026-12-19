package dev.kiborde.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build

/**
 * Colors used to draw the keyboard and its panels. Colors are ARGB ints so that both the
 * Canvas-drawn key view and Compose panels (via androidx.compose.ui.graphics.Color(int)) can use them.
 */
data class KeyboardTheme(
    val id: String,
    val isDark: Boolean,
    /** Background behind the keys and the toolbar. */
    val background: Int,
    val keyBackground: Int,
    val keyBackgroundPressed: Int,
    /** Shift, backspace, symbols, enter... */
    val specialKeyBackground: Int,
    val keyText: Int,
    /** Small long-press hint drawn in the key corner. */
    val keyHintText: Int,
    /** Accent: enter key, active shift / caps lock, highlighted suggestion. */
    val accent: Int,
    val onAccent: Int,
    val keyBorder: Int,
    val stripBackground: Int,
    val stripText: Int,
    val stripDivider: Int,
    val popupBackground: Int,
    val popupText: Int,
    val keyCornerRadiusDp: Float = 6f,
) {
    companion object {
        val LIGHT = KeyboardTheme(
            id = "light", isDark = false,
            background = 0xFFE8EAED.toInt(),
            keyBackground = 0xFFFFFFFF.toInt(),
            keyBackgroundPressed = 0xFFD2D5DA.toInt(),
            specialKeyBackground = 0xFFCDD1D7.toInt(),
            keyText = 0xFF202124.toInt(),
            keyHintText = 0xFF80868B.toInt(),
            accent = 0xFF3D5AFE.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            keyBorder = 0x33000000,
            stripBackground = 0xFFE8EAED.toInt(),
            stripText = 0xFF202124.toInt(),
            stripDivider = 0x33000000,
            popupBackground = 0xFFFFFFFF.toInt(),
            popupText = 0xFF202124.toInt(),
        )

        val DARK = KeyboardTheme(
            id = "dark", isDark = true,
            background = 0xFF202124.toInt(),
            keyBackground = 0xFF3C4043.toInt(),
            keyBackgroundPressed = 0xFF5F6368.toInt(),
            specialKeyBackground = 0xFF2D2F33.toInt(),
            keyText = 0xFFE8EAED.toInt(),
            keyHintText = 0xFF9AA0A6.toInt(),
            accent = 0xFF8C9EFF.toInt(),
            onAccent = 0xFF0B1A66.toInt(),
            keyBorder = 0x55000000,
            stripBackground = 0xFF202124.toInt(),
            stripText = 0xFFE8EAED.toInt(),
            stripDivider = 0x33FFFFFF,
            popupBackground = 0xFF3C4043.toInt(),
            popupText = 0xFFE8EAED.toInt(),
        )

        val BLACK = DARK.copy(
            id = "black",
            background = 0xFF000000.toInt(),
            keyBackground = 0xFF1A1A1A.toInt(),
            keyBackgroundPressed = 0xFF3A3A3A.toInt(),
            specialKeyBackground = 0xFF0E0E0E.toInt(),
            stripBackground = 0xFF000000.toInt(),
            popupBackground = 0xFF1A1A1A.toInt(),
        )

        /** Presets selectable in settings (besides "system" and "dynamic"). */
        val PRESETS: List<KeyboardTheme> = listOf(LIGHT, DARK, BLACK)

        /**
         * Resolves the theme for a preference value. "system" follows the night mode,
         * "dynamic" uses Material You colors on Android 12+ (falls back to system otherwise).
         */
        fun resolve(context: Context, prefValue: String): KeyboardTheme {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            return when (prefValue) {
                "system" -> if (night) DARK else LIGHT
                "dynamic" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) dynamic(context, night) else if (night) DARK else LIGHT
                else -> PRESETS.firstOrNull { it.id == prefValue } ?: if (night) DARK else LIGHT
            }
        }

        @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
        private fun dynamic(context: Context, night: Boolean): KeyboardTheme {
            fun c(id: Int) = context.getColor(id)
            return if (night) {
                DARK.copy(
                    id = "dynamic",
                    background = c(android.R.color.system_neutral1_900),
                    keyBackground = c(android.R.color.system_neutral1_800),
                    keyBackgroundPressed = c(android.R.color.system_neutral1_600),
                    specialKeyBackground = c(android.R.color.system_neutral2_800),
                    keyText = c(android.R.color.system_neutral1_50),
                    accent = c(android.R.color.system_accent1_200),
                    onAccent = c(android.R.color.system_accent1_800),
                    stripBackground = c(android.R.color.system_neutral1_900),
                    stripText = c(android.R.color.system_neutral1_50),
                    popupBackground = c(android.R.color.system_neutral1_800),
                    popupText = c(android.R.color.system_neutral1_50),
                )
            } else {
                LIGHT.copy(
                    id = "dynamic",
                    background = c(android.R.color.system_neutral1_100),
                    keyBackground = c(android.R.color.system_neutral1_10),
                    keyBackgroundPressed = c(android.R.color.system_neutral1_200),
                    specialKeyBackground = c(android.R.color.system_accent2_100),
                    keyText = c(android.R.color.system_neutral1_900),
                    accent = c(android.R.color.system_accent1_600),
                    onAccent = c(android.R.color.system_accent1_0),
                    stripBackground = c(android.R.color.system_neutral1_100),
                    stripText = c(android.R.color.system_neutral1_900),
                    popupBackground = c(android.R.color.system_neutral1_10),
                    popupText = c(android.R.color.system_neutral1_900),
                )
            }
        }
    }
}
