package dev.kiborde.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.kiborde.prefs.Prefs

/**
 * Debug builds only: changes a preference from adb, e.g.
 *   adb shell am broadcast -a dev.kiborde.debug.SET_PREF -p dev.kiborde.keyboard.debug --es key theme --es value dark
 *   ... --es key number_row --ez value true      ... --es key key_height_percent --ei value 110
 *   ... --es key theme --es remove 1  (reset to default)
 */
class DebugPrefsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        val sp = Prefs.get(context).sp
        val extras = intent.extras ?: return
        val editor = sp.edit()
        when {
            extras.containsKey("remove") -> editor.remove(key)
            else -> when (val v = extras.get("value")) {
                is Boolean -> editor.putBoolean(key, v)
                is Int -> editor.putInt(key, v)
                is String -> editor.putString(key, v)
                else -> return
            }
        }
        editor.apply()
        Log.i("KibordeDebug", "pref $key updated")
    }
}
