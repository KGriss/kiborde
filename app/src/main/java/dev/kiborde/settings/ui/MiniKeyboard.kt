package dev.kiborde.settings.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kiborde.theme.KeyboardTheme

/**
 * Miniature keyboard drawn from a [KeyboardTheme], used for the live previews of the appearance
 * screen. It reproduces the structure (suggestion strip, letter rows, space bar) and the main
 * visual options (borders, hints, label size, height), not the exact rendering of the real view.
 */
@Composable
fun MiniKeyboard(
    theme: KeyboardTheme,
    modifier: Modifier = Modifier,
    keyBorders: Boolean = true,
    showHints: Boolean = true,
    labelScale: Float = 1f,
    heightScale: Float = 1f,
    numberRow: Boolean = false,
    compact: Boolean = false,
) {
    val keyHeight = (if (compact) 17f else 26f) * heightScale
    val rows = buildList {
        if (numberRow) add("1234567890")
        add("azertyuiop"); add("qsdfghjklm"); add("wxcvbn")
    }
    val corner = (theme.keyCornerRadiusDp * if (compact) 0.6f else 0.8f).dp
    val keyShape = RoundedCornerShape(corner)
    val text = Color(theme.keyText)
    val fontSize = ((if (compact) 8f else 12f) * labelScale).sp

    Column(
        modifier
            .fillMaxWidth()
            .background(Color(theme.background), RoundedCornerShape(10.dp))
            .padding(if (compact) 4.dp else 6.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 3.dp),
    ) {
        if (!compact) {
            Row(
                Modifier.fillMaxWidth().height(22.dp).background(Color(theme.stripBackground)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("Bonjour", "bonsoir", "bon").forEachIndexed { i, w ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(w, color = Color(theme.stripText), fontSize = 11.sp, fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        rows.forEach { letters ->
            Row(Modifier.fillMaxWidth().height(keyHeight.dp), horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 3.dp)) {
                if (letters == "wxcvbn") Key(Modifier.weight(1.4f), "⇧", theme, theme.specialKeyBackground, keyShape, keyBorders, fontSize)
                letters.forEachIndexed { i, c ->
                    val hint = if (showHints && !compact && letters == "azertyuiop") "${(i + 1) % 10}" else null
                    Key(Modifier.weight(1f), c.toString(), theme, theme.keyBackground, keyShape, keyBorders, fontSize, hint)
                }
                if (letters == "wxcvbn") Key(Modifier.weight(1.4f), "⌫", theme, theme.specialKeyBackground, keyShape, keyBorders, fontSize)
            }
        }
        Row(Modifier.fillMaxWidth().height(keyHeight.dp), horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 3.dp)) {
            Key(Modifier.weight(1.5f), "?123", theme, theme.specialKeyBackground, keyShape, keyBorders, fontSize * 0.85f)
            Key(Modifier.weight(5f), if (compact) "" else "Français", theme, theme.keyBackground, keyShape, keyBorders, fontSize * 0.8f)
            Key(Modifier.weight(1.5f), "↵", theme, theme.accent, keyShape, keyBorders, fontSize, textColor = Color(theme.onAccent))
        }
    }
}

@Composable
private fun Key(
    modifier: Modifier,
    label: String,
    theme: KeyboardTheme,
    background: Int,
    shape: RoundedCornerShape,
    borders: Boolean,
    fontSize: androidx.compose.ui.unit.TextUnit,
    hint: String? = null,
    textColor: Color = Color(theme.keyText),
) {
    Surface(
        modifier = modifier.fillMaxHeight(),
        shape = shape,
        color = Color(background),
        border = if (borders) BorderStroke(0.5.dp, Color(theme.keyBorder)) else null,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, color = textColor, fontSize = fontSize, maxLines = 1)
            if (hint != null) {
                Text(
                    hint, color = Color(theme.keyHintText), fontSize = 6.sp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp, top = 1.dp),
                )
            }
        }
    }
}
