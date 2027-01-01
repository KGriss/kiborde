package dev.kiborde.feature.emoji

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.TextUnit

/** One emoji, drawn with the font of the app when the phone does not have it. */
@Composable
fun EmojiText(emoji: String, fontSize: TextUnit, modifier: Modifier = Modifier) {
    val family = remember(emoji) { EmojiFont.familyFor(emoji) }
    Text(emoji, fontSize = fontSize, fontFamily = family, maxLines = 1, modifier = modifier)
}
