package dev.kiborde

import android.app.Application
import dev.kiborde.feature.emoji.EmojiFont
import dev.kiborde.prefs.Prefs

class KibordeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.get(this)
        EmojiFont.init(this)
    }
}
