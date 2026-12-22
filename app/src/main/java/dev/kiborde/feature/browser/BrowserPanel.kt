package dev.kiborde.feature.browser

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.kiborde.feature.net.FakeTextField
import dev.kiborde.feature.net.ImageSender
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.net.PanelButton
import dev.kiborde.feature.net.accentColor
import dev.kiborde.feature.net.hintColor
import dev.kiborde.feature.net.textColor
import dev.kiborde.panel.InternalEditor
import dev.kiborde.panel.TextFieldEditor
import dev.kiborde.panel.KeyboardPanel
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.PanelId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Mini browser inside the keyboard: look something up and drop the link, the title or a text
 * selection (or an image, by long-pressing it) into the conversation without leaving the app.
 *
 * The address bar is an [InternalEditor], and so is the page ([PageEditor]): tapping one of its
 * text fields sends the keys there until the user taps elsewhere or "Terminé". Selecting text in a page relies on the WebView's own long-press selection.
 */
object BrowserPanel : KeyboardPanel {
    override val id = PanelId.BROWSER
    override val aboveKeys = true

    private val ErrorColor = Color(0xFFE57373)

    /** Address bar text while editing; the first keystroke replaces the whole URL (like "select all"). */
    private class AddressEditor(private val onSubmit: (String) -> Unit) : TextFieldEditor() {
        override var value by mutableStateOf("")
        private var fresh = false
        override val hint = "Adresse ou recherche"

        fun start(initial: String) {
            value = initial
            fresh = initial.isNotEmpty()
        }

        private fun clearIfFresh(): Boolean {
            if (!fresh) return false
            fresh = false
            value = ""
            return true
        }

        override fun insert(text: String) {
            clearIfFresh()
            super.insert(text)
        }

        override fun deleteBackward() {
            if (!clearIfFresh()) super.deleteBackward()
        }

        override fun deleteWordBackward() {
            if (!clearIfFresh()) super.deleteWordBackward()
        }

        // Moving in the address means correcting it: the next key no longer replaces it.
        override fun moveCursorTo(position: Int) {
            fresh = false
            super.moveCursorTo(position)
        }

        override fun moveCursor(delta: Int) {
            fresh = false
            super.moveCursor(delta)
        }

        override fun onAction() = onSubmit(value)
    }

    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        val session = remember { BrowserSession.get(host.context) }
        val scope = rememberCoroutineScope()
        var editing by remember { mutableStateOf(false) }
        var typingInPage by remember { mutableStateOf(false) }
        val theme = host.theme.value

        fun navigate(input: String) {
            val url = UrlResolver.resolve(input, host.prefs.browserSearchEngine)
            session.load(url)
        }

        fun stopEditing() {
            if (editing) {
                editing = false
                host.setInternalEditor(null)
            }
        }

        val editor = remember(host) {
            AddressEditor { text ->
                navigate(text)
                editing = false
                host.setInternalEditor(null)
            }
        }

        val pageEditor = remember(session) { PageEditor(session) }

        DisposableEffect(session) {
            session.onMessage = host::showMessage
            session.onFieldFocus = { focused ->
                if (focused != typingInPage) {
                    typingInPage = focused
                    if (focused) editing = false
                    // Leaving the page for the address bar: the keys already have their new owner.
                    if (!editing) host.setInternalEditor(if (focused) pageEditor else null)
                }
            }
            onDispose {
                session.onMessage = {}
                session.onFieldFocus = {}
                if (editing || typingInPage) host.setInternalEditor(null)
                session.detach()
            }
        }

        Column(Modifier.fillMaxSize().background(Color(theme.background))) {
            // ---- row A: navigation + address bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (editing) {
                    PanelButton(host, icon = Icons.Filled.Close, contentDescription = "Annuler") { stopEditing() }
                } else {
                    PanelButton(host, icon = Icons.Filled.ArrowBack, contentDescription = "Page précédente", enabled = session.canGoBack) { session.goBack() }
                    if (!compact) {
                        PanelButton(host, icon = Icons.Filled.ArrowForward, contentDescription = "Page suivante", enabled = session.canGoForward) { session.goForward() }
                    }
                }
                FakeTextField(
                    host = host,
                    text = if (editing) editor.text.value else UrlResolver.display(session.url),
                    hint = if (editing) editor.hint else "Rechercher ou saisir une adresse",
                    active = editing,
                    maxLines = 1,
                    editor = editor.takeIf { editing },
                    modifier = Modifier.weight(1f),
                    leading = {
                        Icon(
                            if (editing) Icons.Filled.Search else if (session.url.startsWith("https://")) Icons.Filled.Lock else Icons.Filled.Search,
                            null, tint = theme.hintColor(), modifier = Modifier.size(16.dp),
                        )
                    },
                ) {
                    if (!editing) {
                        editing = true
                        if (typingInPage) session.leaveField()
                        editor.start(session.url.takeIf { it.startsWith("http") }.orEmpty())
                        host.setInternalEditor(editor)
                    }
                }
                if (editing) {
                    PanelButton(host, icon = Icons.Filled.Check, contentDescription = "Aller", primary = true) { editor.onAction() }
                } else if (session.loading) {
                    PanelButton(host, icon = Icons.Filled.Close, contentDescription = "Arrêter") { session.stop() }
                } else {
                    PanelButton(host, icon = Icons.Filled.Refresh, contentDescription = "Actualiser") { session.reload() }
                }
                if (!editing) {
                    PanelButton(host, icon = Icons.Filled.KeyboardArrowDown, contentDescription = "Fermer le navigateur") { host.closePanel() }
                }
            }

            // ---- row B: actions bringing content into the conversation
            if (typingInPage) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Vous écrivez dans la page", color = theme.hintColor(), fontSize = 13.sp, maxLines = 1,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    PanelButton(host, label = "Terminé", icon = Icons.Filled.Check, primary = true) { session.leaveField() }
                }
            } else if (!compact) {
                val actions = remember { listOf("Accueil", "Lien", "Titre + lien", "Sélection", "Ouvrir") }
                LazyRow(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(actions) { a ->
                        val hasPage = session.url.startsWith("http")
                        when (a) {
                            "Accueil" -> PanelButton(host, label = "Accueil", icon = Icons.Filled.Home) {
                                stopEditing()
                                navigate("")
                            }
                            "Lien" -> PanelButton(host, label = "Insérer le lien", icon = Icons.Filled.Link, enabled = hasPage) {
                                stopEditing()
                                host.commitText(session.url)
                            }
                            "Titre + lien" -> PanelButton(host, label = "Titre + lien", icon = Icons.Filled.Title, enabled = hasPage) {
                                stopEditing()
                                host.commitText(listOf(session.title.trim(), session.url).filter { it.isNotEmpty() }.joinToString(" "))
                            }
                            "Sélection" -> PanelButton(host, label = "Insérer la sélection", icon = Icons.Filled.SelectAll, enabled = hasPage) {
                                stopEditing()
                                session.selection { sel ->
                                    if (sel == null) host.showMessage("Aucun texte sélectionné dans la page") else host.commitText(sel)
                                }
                            }
                            else -> PanelButton(host, label = "Ouvrir", icon = Icons.Filled.OpenInBrowser, enabled = hasPage) {
                                openExternally(host, session.url)
                            }
                        }
                    }
                }
            }

            if (session.loading && session.progress < 100) {
                LinearProgressIndicator(
                    progress = { session.progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = theme.accentColor(),
                    trackColor = Color.Transparent,
                )
            } else {
                Box(Modifier.height(2.dp))
            }

            // ---- the page
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val dark = theme.isDark
                key(session.generation) {
                    AndroidView(
                        factory = { session.obtain(dark) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                LaunchedEffect(session) {
                    if (session.isBlank) session.load(UrlResolver.home(host.prefs.browserSearchEngine))
                }

                session.error?.let { msg ->
                    Column(
                        Modifier.fillMaxSize().background(Color(theme.background)).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(msg, color = ErrorColor, fontSize = 13.sp, textAlign = TextAlign.Center)
                        Box(Modifier.height(8.dp))
                        PanelButton(host, label = "Réessayer", icon = Icons.Filled.Refresh) { session.reload() }
                    }
                }

                session.target?.let { t ->
                    TargetBar(host, t, onDismiss = { session.target = null }) { action ->
                        session.target = null
                        when (action) {
                            TargetAction.INSERT_IMAGE -> insertImage(host, scope, t.url)
                            TargetAction.INSERT_LINK -> host.commitText(t.url)
                        }
                    }
                }
            }
        }
    }

    private enum class TargetAction { INSERT_IMAGE, INSERT_LINK }

    /** Bar offered after a long press on an image or a link. */
    @Composable
    private fun TargetBar(host: PanelHost, t: PageTarget, onDismiss: () -> Unit, onAction: (TargetAction) -> Unit) {
        val theme = host.theme.value
        Row(
            Modifier.fillMaxWidth().background(Color(theme.background).copy(alpha = 0.96f)).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                UrlResolver.display(t.url), color = theme.textColor(), fontSize = 11.sp, maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (t.isImage) {
                PanelButton(host, label = "Insérer l'image", icon = Icons.Filled.Image, primary = true) { onAction(TargetAction.INSERT_IMAGE) }
            }
            PanelButton(host, label = "Lien", icon = Icons.Filled.Link, primary = !t.isImage) { onAction(TargetAction.INSERT_LINK) }
            PanelButton(host, icon = Icons.Filled.Close, contentDescription = "Fermer") { onDismiss() }
        }
    }

    /** Downloads the image and sends it like a meme (commitContent, link or clipboard fallback). */
    private fun insertImage(host: PanelHost, scope: kotlinx.coroutines.CoroutineScope, url: String) {
        host.showMessage("Téléchargement de l'image…")
        val session = host.inputSession
        scope.launch {
            try {
                val img = ImageSender.prepareFrom(host.context, url)
                withContext(Dispatchers.IO) { dev.kiborde.feature.net.SharedMedia.cleanOld(host.context) }
                if (host.inputSession != session) host.showMessage(ImageSender.FIELD_CHANGED)
                else ImageSender.deliver(host, img, "Image", url)?.let(host::showMessage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                host.showMessage(e.message ?: "Téléchargement impossible.")
            } catch (e: Exception) {
                host.showMessage("Insertion impossible.")
            }
        }
    }

    private fun openExternally(host: PanelHost, url: String) {
        try {
            host.context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: ActivityNotFoundException) {
            host.showMessage("Aucun navigateur disponible")
        }
    }
}
