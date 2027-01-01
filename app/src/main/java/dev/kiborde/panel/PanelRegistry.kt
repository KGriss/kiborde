package dev.kiborde.panel

import dev.kiborde.feature.browser.BrowserPanel
import dev.kiborde.feature.clipboard.ClipboardPanel
import dev.kiborde.feature.emoji.EmojiPanel
import dev.kiborde.feature.kaomoji.KaomojiPanel
import dev.kiborde.feature.images.ImagesPanel
import dev.kiborde.feature.textedit.TextEditPanel
import dev.kiborde.feature.translate.TranslatePanel

/** All panels, by id. Each feature lives in its own package under dev.kiborde.feature. */
object PanelRegistry {
    private val panels: Map<PanelId, KeyboardPanel> = listOf(
        EmojiPanel, ClipboardPanel, TranslatePanel, ImagesPanel, BrowserPanel, TextEditPanel, KaomojiPanel,
    ).associateBy { it.id }

    operator fun get(id: PanelId): KeyboardPanel? = panels[id]
}
