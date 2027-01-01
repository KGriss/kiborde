package dev.kiborde.feature.emoji

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import androidx.compose.ui.text.font.FontFamily

/**
 * The emoji font shipped with the app. An old phone only has the emoji of its time (Android 10: 2019),
 * while messaging apps bring the newer ones with them: so does the keyboard. The phone's own emoji are
 * kept wherever it has them.
 */
object EmojiFont {
    /** Comes with the `emoji2-bundled` library; stored uncompressed, so it is mapped and not read. */
    private const val ASSET = "NotoColorEmojiCompat.ttf"

    private lateinit var appContext: Context

    private val typeface: Typeface? by lazy {
        runCatching { Typeface.createFromAsset(appContext.assets, ASSET) }
            .onFailure { Log.w("EmojiFont", "Font unavailable", it) }
            .getOrNull()
    }
    private val fontFamily: FontFamily? by lazy { typeface?.let { FontFamily(it) } }

    // Used by the engine thread, the loading of the panel and the interface.
    private val systemPaint = ThreadLocal.withInitial { Paint() }
    private val ownPaint = ThreadLocal.withInitial { Paint().apply { typeface = this@EmojiFont.typeface } }

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** True if the phone or the font of the app draws [emoji] as a single image. */
    fun canDraw(emoji: String): Boolean = systemHas(emoji) || typeface != null && ownPaint.get()!!.hasGlyph(emoji)

    /** Font to draw [emoji] with; null for the phone's. */
    fun familyFor(emoji: String): FontFamily? = if (systemHas(emoji)) null else fontFamily

    private fun systemHas(emoji: String): Boolean = systemPaint.get()!!.hasGlyph(emoji)
}
