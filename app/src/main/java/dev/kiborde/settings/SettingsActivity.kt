package dev.kiborde.settings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.kiborde.prefs.Prefs

/**
 * Launcher activity of Kiborde and `settingsActivity` of the input method: onboarding wizard,
 * status overview and every settings screen (see [SettingsApp]).
 */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs.get(this)
        setContent { SettingsApp(prefs) }
    }
}
