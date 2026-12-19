package dev.kiborde.suggestions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kiborde.R

/** Side strip shown next to the keyboard in one-handed mode: switch side / exit. */
@Composable
fun OneHandedBar(state: ImeUiState, onSwitchSide: () -> Unit, onExit: () -> Unit) {
    val fg = Color(state.theme.keyText)
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(state.theme.background)),
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val toRight = state.oneHanded == "left"
        RoundButton(onSwitchSide) {
            Icon(
                if (toRight) Icons.AutoMirrored.Outlined.KeyboardArrowRight else Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.kb_one_handed_switch), tint = fg,
                modifier = Modifier.size(28.dp),
            )
        }
        RoundButton(onExit) {
            Icon(Icons.Outlined.Fullscreen, contentDescription = stringResource(R.string.kb_one_handed_exit), tint = fg, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun RoundButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}
