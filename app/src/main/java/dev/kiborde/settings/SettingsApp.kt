package dev.kiborde.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.screens.AboutScreen
import dev.kiborde.settings.screens.AppearanceScreen
import dev.kiborde.settings.screens.BackupScreen
import dev.kiborde.settings.screens.ClipboardScreen
import dev.kiborde.settings.screens.DictionaryScreen
import dev.kiborde.settings.screens.ExtrasScreen
import dev.kiborde.settings.screens.FeedbackScreen
import dev.kiborde.settings.screens.GesturesScreen
import dev.kiborde.settings.screens.HomeScreen
import dev.kiborde.settings.screens.LanguagesScreen
import dev.kiborde.settings.screens.LicensesScreen
import dev.kiborde.settings.screens.OnboardingScreen
import dev.kiborde.settings.screens.PrivacyScreen
import dev.kiborde.settings.screens.ToolbarScreen
import dev.kiborde.settings.screens.TypingScreen
import dev.kiborde.settings.ui.KibordeSettingsTheme

/** Root composable: onboarding until done, then a tiny state-based navigation between screens. */
@Composable
fun SettingsApp(prefs: Prefs) {
    KibordeSettingsTheme {
        // Local state flipped by the wizard itself: leaving the onboarding must not depend on the
        // global preference-change notification (a missed or no-op write left users stuck on it).
        var onboardingDone by rememberSaveable { mutableStateOf(prefs.onboardingDone) }
        if (!onboardingDone) {
            OnboardingScreen(prefs, onDone = {
                prefs.onboardingDone = true
                onboardingDone = true
            })
            return@KibordeSettingsTheme
        }

        var routeName by rememberSaveable { mutableStateOf(SettingsRoute.Home.name) }
        val route = SettingsRoute.valueOf(routeName)
        BackHandler(enabled = route.parent != null) { routeName = route.parent!!.name }

        AnimatedContent(
            targetState = route,
            transitionSpec = {
                val forward = targetState.parent == initialState || (targetState != SettingsRoute.Home && initialState == SettingsRoute.Home)
                if (forward) {
                    (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
                }
            },
            label = "settings-nav",
        ) { r ->
            val back = { routeName = (r.parent ?: SettingsRoute.Home).name }
            val open = { target: SettingsRoute -> routeName = target.name }
            when (r) {
                SettingsRoute.Home -> HomeScreen(prefs, onOpen = open)
                SettingsRoute.Languages -> LanguagesScreen(prefs, back)
                SettingsRoute.Typing -> TypingScreen(prefs, back)
                SettingsRoute.Appearance -> AppearanceScreen(prefs, back)
                SettingsRoute.Feedback -> FeedbackScreen(prefs, back)
                SettingsRoute.Gestures -> GesturesScreen(prefs, back)
                SettingsRoute.Toolbar -> ToolbarScreen(prefs, back)
                SettingsRoute.Clipboard -> ClipboardScreen(prefs, back)
                SettingsRoute.Extras -> ExtrasScreen(prefs, back)
                SettingsRoute.Dictionary -> DictionaryScreen(prefs, back)
                SettingsRoute.Privacy -> PrivacyScreen(prefs, back)
                SettingsRoute.Backup -> BackupScreen(prefs, back)
                SettingsRoute.About -> AboutScreen(onBack = back, onOpenLicenses = { open(SettingsRoute.Licenses) })
                SettingsRoute.Licenses -> LicensesScreen(back)
            }
        }
    }
}
