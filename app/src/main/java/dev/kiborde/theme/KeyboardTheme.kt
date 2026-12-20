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
    val keyCornerRadiusDp: Float = 10f,
    /** Pill behind the space bar in the borderless style (0 = keyBackground). */
    val spaceBackground: Int = 0,
) {
    /** Space bar pill color of the borderless style. */
    val spaceFill: Int get() = if (spaceBackground != 0) spaceBackground else keyBackground

    companion object {
        /** Material 3 baseline (purple) light scheme: surface, surface-container and primary tones. */
        val LIGHT = KeyboardTheme(
            id = "light", isDark = false,
            background = 0xFFF7F2FA.toInt(),
            keyBackground = 0xFFFFFFFF.toInt(),
            keyBackgroundPressed = 0xFFE8DEF8.toInt(),
            specialKeyBackground = 0xFFE6E0E9.toInt(),
            keyText = 0xFF1D1B20.toInt(),
            keyHintText = 0xFF605A6B.toInt(),
            accent = 0xFF6750A4.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            keyBorder = 0x22000000,
            stripBackground = 0xFFF7F2FA.toInt(),
            stripText = 0xFF1D1B20.toInt(),
            stripDivider = 0x33000000,
            popupBackground = 0xFFFFFFFF.toInt(),
            popupText = 0xFF1D1B20.toInt(),
            spaceBackground = 0xFFECE6F0.toInt(),
        )

        /** Material 3 baseline (purple) dark scheme. */
        val DARK = KeyboardTheme(
            id = "dark", isDark = true,
            background = 0xFF18161D.toInt(),
            keyBackground = 0xFF2B2930.toInt(),
            keyBackgroundPressed = 0xFF4A4458.toInt(),
            specialKeyBackground = 0xFF36343B.toInt(),
            keyText = 0xFFECE6F0.toInt(),
            keyHintText = 0xFFA9A2B3.toInt(),
            accent = 0xFFD0BCFF.toInt(),
            onAccent = 0xFF381E72.toInt(),
            keyBorder = 0x55000000,
            stripBackground = 0xFF18161D.toInt(),
            stripText = 0xFFECE6F0.toInt(),
            stripDivider = 0x33FFFFFF,
            popupBackground = 0xFF2B2930.toInt(),
            popupText = 0xFFECE6F0.toInt(),
            spaceBackground = 0xFF2B2930.toInt(),
        )

        val BLACK = DARK.copy(
            id = "black",
            background = 0xFF000000.toInt(),
            keyBackground = 0xFF1A1A1A.toInt(),
            keyBackgroundPressed = 0xFF3A3A3A.toInt(),
            specialKeyBackground = 0xFF0E0E0E.toInt(),
            stripBackground = 0xFF000000.toInt(),
            popupBackground = 0xFF1A1A1A.toInt(),
            spaceBackground = 0xFF1A1A1A.toInt(),
        )

        /** Deep blue-green dark theme. */
        val OCEAN = DARK.copy(
            id = "ocean",
            background = 0xFF0B2A3A.toInt(),
            keyBackground = 0xFF15465E.toInt(),
            keyBackgroundPressed = 0xFF1F6685.toInt(),
            specialKeyBackground = 0xFF0F3549.toInt(),
            keyText = 0xFFE3F4FB.toInt(),
            keyHintText = 0xFF8FB8CC.toInt(),
            accent = 0xFF4DD0E1.toInt(),
            onAccent = 0xFF00262E.toInt(),
            stripBackground = 0xFF0B2A3A.toInt(),
            stripText = 0xFFE3F4FB.toInt(),
            popupBackground = 0xFF15465E.toInt(),
            popupText = 0xFFE3F4FB.toInt(),
            spaceBackground = 0,
        )

        /** Soft green light theme. */
        val FOREST = LIGHT.copy(
            id = "forest",
            background = 0xFFDCE8D8.toInt(),
            keyBackground = 0xFFF6FBF3.toInt(),
            keyBackgroundPressed = 0xFFBBD0B4.toInt(),
            specialKeyBackground = 0xFFB9CFB2.toInt(),
            keyText = 0xFF1B2E1A.toInt(),
            keyHintText = 0xFF5E7A5B.toInt(),
            accent = 0xFF2E7D32.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            stripBackground = 0xFFDCE8D8.toInt(),
            stripText = 0xFF1B2E1A.toInt(),
            popupBackground = 0xFFF6FBF3.toInt(),
            popupText = 0xFF1B2E1A.toInt(),
            spaceBackground = 0,
        )

        /** Purple dark theme. */
        val LAVENDER = DARK.copy(
            id = "lavender",
            background = 0xFF2A2140.toInt(),
            keyBackground = 0xFF433562.toInt(),
            keyBackgroundPressed = 0xFF5D4B87.toInt(),
            specialKeyBackground = 0xFF352A52.toInt(),
            keyText = 0xFFF0EAFB.toInt(),
            keyHintText = 0xFFB4A6D6.toInt(),
            accent = 0xFFCE93D8.toInt(),
            onAccent = 0xFF2B0F33.toInt(),
            stripBackground = 0xFF2A2140.toInt(),
            stripText = 0xFFF0EAFB.toInt(),
            popupBackground = 0xFF433562.toInt(),
            popupText = 0xFFF0EAFB.toInt(),
            spaceBackground = 0,
        )

        /** Warm beige light theme. */
        val SAND = LIGHT.copy(
            id = "sand",
            background = 0xFFEADFCB.toInt(),
            keyBackground = 0xFFFBF6EC.toInt(),
            keyBackgroundPressed = 0xFFD3C3A4.toInt(),
            specialKeyBackground = 0xFFD8CBB0.toInt(),
            keyText = 0xFF3A2E1C.toInt(),
            keyHintText = 0xFF8A7757.toInt(),
            accent = 0xFFB86A1E.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            stripBackground = 0xFFEADFCB.toInt(),
            stripText = 0xFF3A2E1C.toInt(),
            popupBackground = 0xFFFBF6EC.toInt(),
            popupText = 0xFF3A2E1C.toInt(),
            spaceBackground = 0,
        )

        /** Black / white / yellow, strong borders: maximum legibility. */
        val HIGH_CONTRAST = DARK.copy(
            id = "contrast",
            background = 0xFF000000.toInt(),
            keyBackground = 0xFF000000.toInt(),
            keyBackgroundPressed = 0xFF4A4A4A.toInt(),
            specialKeyBackground = 0xFF1C1C1C.toInt(),
            keyText = 0xFFFFFFFF.toInt(),
            keyHintText = 0xFFE0E0E0.toInt(),
            accent = 0xFFFFEB3B.toInt(),
            onAccent = 0xFF000000.toInt(),
            keyBorder = 0xFFFFFFFF.toInt(),
            stripBackground = 0xFF000000.toInt(),
            stripText = 0xFFFFFFFF.toInt(),
            stripDivider = 0x66FFFFFF,
            popupBackground = 0xFF000000.toInt(),
            popupText = 0xFFFFFFFF.toInt(),
            spaceBackground = 0,
        )

        /** Presets selectable in settings (besides "system" and "dynamic"). */
        val PRESETS: List<KeyboardTheme> = listOf(LIGHT, DARK, BLACK, OCEAN, FOREST, LAVENDER, SAND, HIGH_CONTRAST)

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
                    keyHintText = c(android.R.color.system_neutral2_300),
                    spaceBackground = c(android.R.color.system_neutral1_800),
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
                    keyHintText = c(android.R.color.system_neutral2_600),
                    spaceBackground = c(android.R.color.system_neutral1_10),
                )
            }
        }
    }
}
