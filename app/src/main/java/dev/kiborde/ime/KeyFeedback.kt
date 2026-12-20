package dev.kiborde.ime

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import dev.kiborde.keyboard.layout.KeyType
import dev.kiborde.prefs.Prefs

/** Haptic and audio feedback for key presses, following the user's preferences. */
class KeyFeedback(context: Context, private val prefs: Prefs) {

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    // Cached preference values (refreshed by [reload]) to avoid map lookups on every key.
    private var vibrate = true
    private var vibrationMs = -1
    private var sound = false
    private var volume = 0.3f

    init {
        reload()
    }

    fun reload() {
        vibrate = prefs.vibrateOnKeypress
        vibrationMs = prefs.vibrationMs
        sound = prefs.soundOnKeypress
        volume = prefs.soundVolume.coerceIn(0, 100) / 100f
    }

    /** Called on key DOWN, from the key view. */
    fun onKeyDown(view: View, type: KeyType) {
        if (vibrate) haptic(view)
        if (sound) playSound(type)
    }

    private fun haptic(view: View) {
        // Silent mode (not "vibrate only") mutes the key vibrations as well as the key sounds.
        if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        if (vibrationMs < 0) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            return
        }
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        // Respect "silent / do not disturb" vibration policy: the system mutes VibrationEffect with
        // USAGE_TOUCH attributes when touch haptics are disabled.
        try {
            v.vibrate(VibrationEffect.createOneShot(vibrationMs.coerceIn(1, 100).toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: RuntimeException) {
        }
    }

    private fun playSound(type: KeyType) {
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val effect = when (type) {
            KeyType.DELETE -> AudioManager.FX_KEYPRESS_DELETE
            KeyType.ENTER -> AudioManager.FX_KEYPRESS_RETURN
            KeyType.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
        audio.playSoundEffect(effect, volume)
    }
}
