package dev.kiborde.feature.translate

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.net.PanelButton
import dev.kiborde.feature.net.PanelChip
import dev.kiborde.feature.net.FakeTextField
import dev.kiborde.feature.net.hintColor
import dev.kiborde.feature.net.keyColor
import dev.kiborde.feature.net.textColor
import dev.kiborde.panel.KeyboardPanel
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.PanelId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Translator panel (SwiftKey style). The text to translate is typed with the keyboard through
 * an [dev.kiborde.panel.InternalEditor]; the translation is computed live (600 ms debounce) and
 * can be inserted in the app's field, or the whole field can be translated and replaced.
 *
 * Network work happens in [TranslationService] on the IO dispatcher and is cancelled as soon
 * as the input changes or the panel leaves the screen.
 */
object TranslatePanel : KeyboardPanel {
    override val id = PanelId.TRANSLATE

    private const val DEBOUNCE_MS = 600L
    private val ErrorColor = Color(0xFFE57373)

    private enum class Picker { SOURCE, TARGET }

    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        val model = remember { TranslateModel.get(host) }
        val editor = remember(host) { TranslateEditor(model, host) }
        val scope = rememberCoroutineScope()
        var picker by remember { mutableStateOf<Picker?>(null) }

        DisposableEffect(model) {
            onDispose {
                if (model.editorActive) {
                    model.editorActive = false
                    host.setInternalEditor(null)
                }
            }
        }

        // The default languages may have changed in the settings since the panel was last open.
        LaunchedEffect(model) {
            model.source = host.prefs.translatorSourceLang
            model.target = host.prefs.translatorTargetLang
        }

        // Live translation: restarts (and cancels the running request) whenever an input changes.
        val providerId = host.prefs.translatorProvider
        LaunchedEffect(model.input, model.source, model.target, providerId, model.retryTick) {
            val text = model.input
            if (text.isBlank()) {
                model.ui = TranslateUiState.Idle
                return@LaunchedEffect
            }
            if (!model.immediate) delay(DEBOUNCE_MS)
            model.immediate = false
            model.ui = TranslateUiState.Loading
            val src = model.source
            val tgt = model.target
            try {
                val r = model.service.translate(text, src, tgt)
                model.ui = TranslateUiState.Done(r, text, src, tgt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                model.ui = TranslateUiState.Failed(e.message ?: "Erreur de traduction.")
            } catch (e: Exception) {
                model.ui = TranslateUiState.Failed("Erreur de traduction.")
            }
        }

        // The undo offer disappears after a while.
        LaunchedEffect(model.undo) {
            if (model.undo != null) {
                delay(20_000)
                model.undo = null
            }
        }

        val theme = host.theme.value
        Box(Modifier.fillMaxSize().background(Color(theme.background))) {
            val p = picker
            if (p != null) {
                LanguagePicker(host, withAuto = p == Picker.SOURCE, current = if (p == Picker.SOURCE) model.source else model.target,
                    title = if (p == Picker.SOURCE) "Langue source" else "Langue cible",
                    onDismiss = { picker = null },
                ) { code ->
                    picker = null
                    if (p == Picker.SOURCE) model.setLanguages(code, model.target, host.prefs)
                    else model.setLanguages(model.source, code, host.prefs)
                    model.pendingReplace = null
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LanguageRow(host, model, onPick = { picker = it })
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val inputBox: @Composable (Modifier) -> Unit = { m ->
                            FakeTextField(
                                host = host,
                                text = model.input,
                                hint = "Touchez ici puis tapez le texte à traduire",
                                active = model.editorActive,
                                editor = editor,
                                modifier = m,
                                maxLines = if (compact) 5 else 4,
                                trailing = {
                                    if (model.input.isNotEmpty()) {
                                        Icon(
                                            Icons.Filled.Close, "Effacer",
                                            tint = theme.hintColor(),
                                            modifier = Modifier.size(20.dp).clickable {
                                                host.keyFeedback()
                                                model.input = ""
                                                model.pendingReplace = null
                                            },
                                        )
                                    }
                                },
                            ) {
                                model.editorActive = true
                                host.setInternalEditor(editor)
                            }
                        }
                        val resultBox: @Composable (Modifier) -> Unit = { m -> ResultBox(host, model, m) }
                        if (compact) {
                            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                inputBox(Modifier.weight(1f).fillMaxSize())
                                resultBox(Modifier.weight(1f).fillMaxSize())
                            }
                        } else {
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                inputBox(Modifier.weight(1f).fillMaxWidth())
                                resultBox(Modifier.weight(1f).fillMaxWidth())
                            }
                        }
                    }
                    ActionRow(host, model, scope, compact)
                }
            }
        }
    }

    // ------------------------------------------------------------------------------ pieces

    @Composable
    private fun LanguageRow(host: PanelHost, model: TranslateModel, onPick: (Picker) -> Unit) {
        val theme = host.theme.value
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val detected = (model.ui as? TranslateUiState.Done)?.result?.detectedSource
            val srcLabel = if (model.source == Language.AUTO) {
                if (detected != null) "Détecté : ${Languages.name(detected)}" else "Détecter"
            } else {
                Languages.name(model.source)
            }
            LangButton(host, srcLabel, Modifier.weight(1f)) { onPick(Picker.SOURCE) }
            PanelButton(host, icon = Icons.Filled.SwapHoriz, contentDescription = "Inverser les langues") {
                model.swap(host.prefs)
            }
            LangButton(host, Languages.name(model.target), Modifier.weight(1f)) { onPick(Picker.TARGET) }
            val done = model.ui as? TranslateUiState.Done
            val providerName = done?.result?.provider?.takeIf { it.isNotEmpty() }?.let(::providerName)
            if (providerName != null) {
                Text(providerName, color = theme.hintColor(), fontSize = 10.sp, maxLines = 1)
            }
        }
    }

    private fun providerName(id: String) = when (id) {
        MyMemoryTranslator.ID -> "MyMemory"
        LingvaTranslator.ID -> "Lingva"
        LibreTranslator.ID -> "Libre"
        else -> id
    }

    @Composable
    private fun LangButton(host: PanelHost, label: String, modifier: Modifier, onClick: () -> Unit) {
        val theme = host.theme.value
        Row(
            modifier
                .clip(RoundedCornerShape(10.dp))
                .background(theme.keyColor())
                .clickable { host.keyFeedback(); onClick() }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                label, color = theme.textColor(), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = theme.hintColor(), modifier = Modifier.size(18.dp))
        }
    }

    @Composable
    private fun ResultBox(host: PanelHost, model: TranslateModel, modifier: Modifier) {
        val theme = host.theme.value
        Box(
            modifier
                .clip(RoundedCornerShape(10.dp))
                .background(theme.keyColor().copy(alpha = 0.55f))
                .padding(10.dp),
        ) {
            when (val ui = model.ui) {
                TranslateUiState.Idle -> Text(
                    "La traduction apparaîtra ici.",
                    color = theme.hintColor(), fontSize = 14.sp,
                )
                TranslateUiState.Loading -> Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(theme.accent))
                    Text("Traduction…", color = theme.hintColor(), fontSize = 14.sp)
                }
                is TranslateUiState.Done -> Text(
                    ui.result.text,
                    color = theme.textColor(), fontSize = 16.sp,
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                )
                is TranslateUiState.Failed -> Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(ui.message, color = ErrorColor, fontSize = 13.sp)
                    PanelButton(host, label = "Réessayer", icon = Icons.Filled.Refresh) {
                        model.immediate = true
                        model.retryTick++
                    }
                }
            }
        }
    }

    @Composable
    private fun ActionRow(host: PanelHost, model: TranslateModel, scope: kotlinx.coroutines.CoroutineScope, compact: Boolean) {
        val done = model.currentResult
        val resultText = done?.result?.text.orEmpty()
        val pending = model.pendingReplace?.takeIf { it.original.session == host.inputSession }
        val canReplace = pending != null && done != null && done.result.text.isNotBlank() && model.input == pending.sourceText
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PanelButton(host, label = "Insérer", icon = Icons.Filled.Done, primary = true, enabled = resultText.isNotBlank()) {
                releaseEditor(host, model)
                host.commitText(resultText)
                host.closePanel()
            }
            if (canReplace && pending != null) {
                PanelButton(host, label = "Remplacer", primary = false, selected = true) {
                    releaseEditor(host, model)
                    // Still selected: only the selection changes, the rest keeps its mentions and styles.
                    if (host.selectedText() == pending.sourceText) host.commitText(resultText)
                    else host.replaceFullText(pending.prefix + resultText + pending.suffix)
                    model.undo = pending.original
                    model.pendingReplace = null
                    host.closePanel()
                }
            } else {
                PanelButton(host, label = if (compact) "Champ" else "Traduire le champ") {
                    translateField(host, model)
                }
            }
            val undo = model.undo?.takeIf { it.session == host.inputSession }
            if (undo != null) {
                PanelButton(host, label = "Annuler", icon = Icons.Filled.Undo) {
                    host.replaceFullText(undo.text)
                    model.undo = null
                }
            }
            Box(Modifier.weight(1f))
            PanelButton(host, icon = Icons.Filled.ContentCopy, contentDescription = "Copier", enabled = resultText.isNotBlank()) {
                val cm = host.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Traduction", resultText))
                host.showMessage("Traduction copiée")
            }
            if (!compact) {
                PanelButton(host, icon = Icons.Filled.DeleteOutline, contentDescription = "Tout effacer", enabled = model.input.isNotEmpty()) {
                    model.input = ""
                    model.pendingReplace = null
                }
            }
        }
    }

    private fun releaseEditor(host: PanelHost, model: TranslateModel) {
        if (model.editorActive) {
            model.editorActive = false
            host.setInternalEditor(null)
        }
    }

    /** "Traduire le champ": loads the selection (or the whole field) as input and offers to replace it. */
    private fun translateField(host: PanelHost, model: TranslateModel) {
        if (host.isPasswordField) {
            host.showMessage("Indisponible dans un champ de mot de passe")
            return
        }
        releaseEditor(host, model)
        val session = host.inputSession
        val selection = host.selectedText()?.takeIf { it.isNotEmpty() }
        val before = host.textBeforeCursor(MAX_FIELD)
        val after = host.textAfterCursor(MAX_FIELD)
        val request: ReplaceRequest? = if (selection != null) {
            ReplaceRequest(selection, before, after, FieldText(before + selection + after, session))
        } else {
            val full = host.fullText() ?: (before + after)
            if (full.isBlank()) null else ReplaceRequest(full, "", "", FieldText(full, session))
        }
        if (request == null) {
            host.showMessage("Le champ est vide")
            return
        }
        model.input = request.sourceText
        model.pendingReplace = request
        model.immediate = true
        model.undo = null
    }

    private const val MAX_FIELD = 20_000

    @Composable
    private fun LanguagePicker(
        host: PanelHost,
        withAuto: Boolean,
        current: String,
        title: String,
        onDismiss: () -> Unit,
        onPick: (String) -> Unit,
    ) {
        val theme = host.theme.value
        Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = theme.textColor(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                PanelButton(host, icon = Icons.Filled.Close, contentDescription = "Fermer") { onDismiss() }
            }
            val langs = if (withAuto) listOf(Languages.AUTO) + Languages.all else Languages.all
            LazyVerticalGrid(
                columns = GridCells.Adaptive(96.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(langs, key = { it.code }) { l ->
                    PanelChip(host, l.name, selected = l.code == current, modifier = Modifier.fillMaxWidth()) { onPick(l.code) }
                }
            }
        }
    }
}
