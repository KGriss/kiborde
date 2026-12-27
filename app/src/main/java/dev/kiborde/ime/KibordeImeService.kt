package dev.kiborde.ime

import android.content.Intent
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.kiborde.R
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.Suggestion
import dev.kiborde.engine.TouchPoint
import dev.kiborde.feature.clipboard.ClipboardRepository
import dev.kiborde.feature.emoji.EmojiRepository
import dev.kiborde.keyboard.layout.Key
import dev.kiborde.keyboard.layout.KeyIcon
import dev.kiborde.keyboard.layout.KeyType
import dev.kiborde.keyboard.layout.Keyboard
import dev.kiborde.keyboard.layout.KeyboardLayouts
import dev.kiborde.keyboard.layout.KeyboardMode
import dev.kiborde.keyboard.layout.LayoutRequest
import dev.kiborde.keyboard.view.KeyboardActionListener
import dev.kiborde.keyboard.view.KeyboardOverlayView
import dev.kiborde.keyboard.view.KeyboardView
import dev.kiborde.keyboard.view.KeyboardViewConfig
import dev.kiborde.panel.InternalEditor
import dev.kiborde.panel.PanelId
import dev.kiborde.panel.PanelRegistry
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.SettingsActivity
import dev.kiborde.suggestions.ImeUiState
import dev.kiborde.suggestions.OneHandedBar
import dev.kiborde.suggestions.RecentClipProvider
import dev.kiborde.suggestions.StripArrangement
import dev.kiborde.suggestions.ToolbarAction
import dev.kiborde.suggestions.TopBar
import dev.kiborde.suggestions.TopBarActions
import dev.kiborde.theme.KeyboardTheme
import kotlinx.coroutines.launch

/**
 * The Kiborde input method.
 *
 * Window content: [TopBar] (Compose: suggestions / toolbar / panel header), then either the
 * [KeyboardView] or a panel from [PanelRegistry] (or both: compact panel above the keys while an
 * [InternalEditor] is active), with a [KeyboardOverlayView] on top for key previews and popups.
 *
 * The service is the LifecycleOwner / SavedStateRegistryOwner / ViewModelStoreOwner of its window
 * so that ComposeViews work inside the IME window.
 */
class KibordeImeService : InputMethodService(),
    LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner,
    KeyboardActionListener, InputLogic.Listener, TopBarActions, VoiceInputController.Callbacks {

    // ------------------------------------------------------------------------------ owners
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    // ------------------------------------------------------------------------------ components
    lateinit var prefs: Prefs
        private set
    private lateinit var engine: EngineManager
    lateinit var connector: TextConnector
        private set
    lateinit var inputLogic: InputLogic
        private set
    private lateinit var feedback: KeyFeedback
    private lateinit var voice: VoiceInputController
    private val main = Handler(Looper.getMainLooper())

    val ui = ImeUiState()
    private val themeState = mutableStateOf(KeyboardTheme.LIGHT)
    private lateinit var panelHost: ImePanelHost

    private lateinit var clipboard: ClipboardRepository

    /** Source of the strip's clipboard chip: text copied less than [RECENT_CLIP_MAX_AGE_MS] ago. */
    private val recentClipProvider = RecentClipProvider { clipboard.recentClip(RECENT_CLIP_MAX_AGE_MS)?.text }

    // ------------------------------------------------------------------------------ views
    private var root: FrameLayout? = null
    private var mainColumn: LinearLayout? = null
    private var keyboardView: KeyboardView? = null
    private var overlay: KeyboardOverlayView? = null
    private var panelView: ComposeView? = null
    private var sideBar: ComposeView? = null

    // ------------------------------------------------------------------------------ state
    private var field = FieldConfig.DEFAULT
    val isPasswordField: Boolean get() = this.field.isPassword
    private var baseMode = KeyboardMode.TEXT
    private var mode = KeyboardMode.TEXT
    private var layoutId = KeyboardLayouts.DEFAULT_LAYOUT
    /** See [dev.kiborde.panel.PanelHost.inputSession]. */
    var inputSession = 0
        private set

    /** Words that the current backspace swipe will delete in the internal editor. */
    private var editorWordsToDelete = 0
    private val clearMessage = Runnable { ui.message = null }
    private val resumeClipboard = Runnable { clipboard.suppressRecording = false }

    // ============================================================================== lifecycle

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        prefs = Prefs.get(this)
        layoutId = validLayout()
        engine = EngineManager(applicationContext, engineConfig())
        connector = AndroidTextConnector { currentInputConnection }
        inputLogic = InputLogic(connector, engine) { SystemClock.uptimeMillis() }
        inputLogic.listener = this
        feedback = KeyFeedback(this, prefs)
        voice = VoiceInputController(this, this)
        panelHost = ImePanelHost(this, themeState)
        clipboard = ClipboardRepository.get(applicationContext).also { it.start() }
        EmojiRepository.get(applicationContext).ensureLoaded()
        reloadSettings()
        // The window is always "resumed" for Compose: the recomposer pauses below STARTED.
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        var userDictVersion = prefs.userDictVersion
        var learnedDataVersion = prefs.learnedDataVersion
        lifecycleScope.launch {
            prefs.changes.collect { (counter, _) ->
                // The versions are compared: the flow repeats its last change to a new service, and
                // skips one that is followed at once by another.
                if (prefs.userDictVersion != userDictVersion) {
                    userDictVersion = prefs.userDictVersion
                    engine.reloadUserFiles()
                }
                if (prefs.learnedDataVersion != learnedDataVersion) {
                    learnedDataVersion = prefs.learnedDataVersion
                    engine.clearLearnedData()
                }
                if (counter > 0) {
                    reloadSettings()
                    applySettingsToViews()
                }
            }
        }
        // Keep the "paste what you just copied" chip in sync while the keyboard is visible.
        lifecycleScope.launch {
            clipboard.items.collect { refreshRecentClip() }
        }
    }

    private fun refreshRecentClip() {
        ui.recentClip = if (prefs.clipboardSuggestion && !field.isPassword) recentClipProvider.recentClip() else null
    }

    override fun onDestroy() {
        voice.cancel()
        clipboard.stop()
        main.removeCallbacksAndMessages(null)
        // Ends the input in progress (onFinishInput): the engine must still be there.
        super.onDestroy()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        engine.shutdown()
    }

    override fun onCreateInputView(): View {
        // Compose needs the owners on the window's decor view (classic IME pitfall).
        window.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
        }
        return buildViews()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        reloadSettings()
        applySettingsToViews()
    }

    // ============================================================================== inline autofill

    /** Outdates chips still being inflated when newer ones arrive or the field changes. */
    private var autofillGeneration = 0

    private fun clearAutofill() {
        autofillGeneration++
        ui.autofill = emptyList()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest =
        InlineAutofill.request(this, KeyboardTheme.resolve(this, prefs.theme))

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        clearAutofill()
        val suggestions = response.inlineSuggestions
        if (suggestions.isEmpty()) return false
        val generation = autofillGeneration
        InlineAutofill.inflate(this, suggestions) { if (generation == autofillGeneration) ui.autofill = it }
        return true
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        // Before the request for this field's chips: theirs cannot be lost here.
        if (!restarting) clearAutofill()
        // Only true at this moment: the info is not updated when the keyboard is shown again later.
        inputLogic.setInitialSelection(info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        clipboard.refresh()
        field = FieldConfig.from(info)
        reloadSettings()
        if (!restarting) {
            closePanelInternal()
            ui.toolbarRequested = false
            ui.pendingRemoval = null
        }
        // An app may restart the input at every key: the page of symbols stays open then.
        if (!restarting || baseMode != field.keyboardMode) mode = field.keyboardMode
        baseMode = field.keyboardMode
        inputLogic.startInput(field, restarting)
        ui.suggestionsEnabled = field.suggestionsAllowed && prefs.showSuggestions
        main.removeCallbacks(resumeClipboard)
        clipboard.suppressRecording = field.isPassword
        refreshRecentClip()
        keyboardView?.apply {
            setEnterAction(field.enterAction)
            setGestureAllowed(field.gestureAllowed)
            setShiftState(inputLogic.shift.state)
        }
        applySettingsToViews()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        clearAutofill()
        keyboardView?.cancelAllPointers()
        if (voice.isListening) voice.cancel()
        // Not at once: the password itself may be copied from another app right now.
        if (clipboard.suppressRecording) main.postDelayed(resumeClipboard, CLIPBOARD_RESUME_MS)
        inputLogic.finishInput()
        // Nothing goes on behind a hidden keyboard (web page, video, search in progress).
        closePanelInternal()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        inputSession++
        inputLogic.finishInput()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        inputLogic.onUpdateSelection(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && isInputViewShown && ui.panel != PanelId.KEYBOARD) {
            closePanel()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ============================================================================== settings

    private fun reloadSettings() {
        layoutId = validLayout()
        inputLogic.settings = TypingSettings(
            autoCapitalization = prefs.autoCapitalization,
            doubleSpacePeriod = prefs.doubleSpacePeriod,
            autocorrect = prefs.autocorrect,
            showSuggestions = prefs.showSuggestions,
            nextWordPrediction = prefs.nextWordPrediction,
            autoSpaceAfterSuggestion = prefs.autoSpaceAfterSuggestion,
            frenchPunctuationSpacing = prefs.frenchPunctuationSpacing,
            autoSpaceAfterPunctuation = prefs.autoSpaceAfterPunctuation,
            typographicApostrophe = prefs.typographicApostrophe,
            learning = prefs.learnWords && !prefs.incognito,
            language = KeyboardLayouts.language(layoutId),
        )
        engine.setConfig(engineConfig())
        feedback.reload()
        val theme = KeyboardTheme.resolve(this, prefs.theme)
        themeState.value = theme
        ui.theme = theme
        ui.toolbarItems = ToolbarAction.parse(prefs.toolbarItems).filter { it != ToolbarAction.VOICE || prefs.voiceInput }
        ui.oneHanded = prefs.oneHandedMode
        ui.suggestionsEnabled = field.suggestionsAllowed && prefs.showSuggestions
    }

    private fun validLayout() = prefs.layout.takeIf { it in KeyboardLayouts.LAYOUT_IDS } ?: KeyboardLayouts.DEFAULT_LAYOUT

    private fun engineConfig() = EngineConfig(
        autocorrectStrength = prefs.autocorrectStrength,
        nextWordPrediction = prefs.nextWordPrediction,
        emojiSuggestions = prefs.emojiSuggestions,
        learning = prefs.learnWords && !prefs.incognito,
        // The current layout's language is the primary one (highest prior in the engine).
        languages = (listOf(KeyboardLayouts.language(layoutId)) + prefs.languages.split(',').map { it.trim() }.filter { it.isNotEmpty() }).distinct(),
        gestureTyping = prefs.gestureTyping,
    )

    private fun enabledLayouts(): List<String> {
        val list = prefs.enabledLayouts.split(',').map { it.trim() }.filter { it in KeyboardLayouts.LAYOUT_IDS }
        return if (layoutId in list) list else listOf(layoutId) + list
    }

    private fun viewConfig() = KeyboardViewConfig(
        showHints = prefs.showKeyHints,
        popupPreview = prefs.keyPopupPreview,
        keyBorders = prefs.keyBorders,
        labelScale = prefs.keyLabelScalePercent.coerceIn(60, 160) / 100f,
        longPressDelayMs = prefs.longPressDelayMs.coerceIn(0, 1000).toLong(),
        gestureTyping = prefs.gestureTyping,
        gestureTrail = prefs.gestureTrail,
        spaceSwipe = prefs.spaceSwipeCursor,
        backspaceSwipe = prefs.backspaceSwipeDelete,
    )

    private fun rowHeightPx(): Int {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val base = if (landscape) 40f else 54f
        val percent = prefs.keyHeightPercent.coerceIn(70, 140) / 100f
        return (base * percent * resources.displayMetrics.density).toInt()
    }

    /** In landscape, a panel shown with the keys takes the place of the digits: it would have no room. */
    private fun givesNumberRowToPanel() = prefs.numberRow && ui.panel != PanelId.KEYBOARD &&
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun currentKeyboard(): Keyboard {
        val m = mode
        // The letters behind a symbol page: both must have the same height.
        val letters = if (m in LETTER_MODES) m else if (ui.internalEditor != null) KeyboardMode.TEXT else baseMode
        return KeyboardLayouts.build(
            LayoutRequest(
                layoutId = layoutId,
                mode = m,
                numberRow = prefs.numberRow && letters == KeyboardMode.TEXT && !givesNumberRowToPanel(),
                showLanguageKey = enabledLayouts().size > 1,
                showEmojiKey = ui.internalEditor == null,
                voiceOnComma = prefs.voiceInput && ui.internalEditor == null,
            ),
        )
    }

    // ============================================================================== views

    private fun buildViews(): View {
        val ctx = this
        val overlayView = KeyboardOverlayView(ctx)
        val kv = KeyboardView(ctx, overlayView).also { it.listener = this }
        val topBar = ComposeView(ctx).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { TopBar(ui, this@KibordeImeService) }
        }
        val panel = ComposeView(ctx).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            visibility = View.GONE
            setContent {
                val id = ui.panel
                Box(Modifier.fillMaxSize().background(Color(ui.theme.background))) {
                    if (id != PanelId.KEYBOARD) PanelRegistry[id]?.Content(panelHost, compact = ui.internalEditor?.compactPanel == true)
                }
            }
        }
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
            addView(kv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val side = ComposeView(ctx).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            visibility = View.GONE
            setContent { OneHandedBar(ui, onSwitchSide = ::switchOneHandedSide, onExit = ::exitOneHanded) }
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            // Baseline alignment makes LinearLayout measure weighted children with an UNSPECIFIED
            // width first, which crashes Compose lazy rows (emoji tabs) with infinite constraints.
            isBaselineAligned = false
            addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(side, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f))
        }
        val rootView = KeyboardRootLayout(ctx, row, overlayView)
        // Keep the keys above the navigation bar / gesture area (edge-to-edge on Android 15+).
        // With gestures, Android draws its own bar over the bottom of the keyboard (close, switch
        // keyboard). It is a caption bar, and can be taller than the navigation bar: HyperOS seems
        // to report no navigation bar at all, which left the bottom row under it.
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or
                    WindowInsetsCompat.Type.captionBar() or
                    WindowInsetsCompat.Type.displayCutout(),
            )
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        root = rootView
        mainColumn = column
        keyboardView = kv
        overlay = overlayView
        panelView = panel
        sideBar = side
        kv.setEnterAction(field.enterAction)
        kv.setGestureAllowed(field.gestureAllowed)
        kv.setShiftState(inputLogic.shift.state)
        applySettingsToViews()
        return rootView
    }

    /** Pushes theme / sizes / layout / panel state to the classic views. */
    private fun applySettingsToViews() {
        val kv = keyboardView ?: return
        val theme = themeState.value
        root?.setBackgroundColor(theme.background)
        window.window?.let { w ->
            // Match the navigation bar with the keyboard (no-op where the system forbids it).
            @Suppress("DEPRECATION")
            w.navigationBarColor = theme.background
            val bars = WindowCompat.getInsetsController(w, w.decorView)
            bars.isAppearanceLightNavigationBars = !theme.isDark
            // The bar Android draws over the keyboard; it can be hidden since Android 15. The keyboard
            // list, which its globe opens, stays on a long press on space.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val bar = WindowInsetsCompat.Type.captionBar()
                if (prefs.hideSystemBar) bars.hide(bar) else bars.show(bar)
            }
        }
        kv.setTheme(theme)
        kv.setConfig(viewConfig())
        kv.rowHeightPx = rowHeightPx()
        kv.bottomPaddingPx = (prefs.bottomPaddingDp.coerceIn(0, 64) * resources.displayMetrics.density).toInt()
        kv.setKeyboard(currentKeyboard())
        applyOneHanded()
        applyPanelLayout()
    }

    private fun applyOneHanded() {
        val column = mainColumn ?: return
        val side = sideBar ?: return
        val mode = prefs.oneHandedMode
        val row = column.parent as? LinearLayout ?: return
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (mode == "off" || landscape) {
            side.visibility = View.GONE
            (side.layoutParams as LinearLayout.LayoutParams).weight = 0f
            (column.layoutParams as LinearLayout.LayoutParams).weight = 1f
        } else {
            side.visibility = View.VISIBLE
            (side.layoutParams as LinearLayout.LayoutParams).weight = 0.2f
            (column.layoutParams as LinearLayout.LayoutParams).weight = 0.8f
            val wanted = if (mode == "left") 1 else 0
            if (row.indexOfChild(side) != wanted) {
                row.removeView(side)
                row.addView(side, wanted)
            }
        }
        row.requestLayout()
    }

    private fun applyPanelLayout() {
        val kv = keyboardView ?: return
        val panel = panelView ?: return
        val lettersHeight = kv.heightFor(
            KeyboardLayouts.build(LayoutRequest(layoutId, KeyboardMode.TEXT, numberRow = prefs.numberRow, showLanguageKey = enabledLayouts().size > 1)),
        )
        val lp = panel.layoutParams
        val extraHeight = if (givesNumberRowToPanel()) lettersHeight - kv.heightFor(currentKeyboard()) else 0
        val aboveKeys = ui.panel != PanelId.KEYBOARD && PanelRegistry[ui.panel]?.aboveKeys == true
        // A panel above the keys goes on top of the strip; the others sit between strip and keys.
        mainColumn?.let { col ->
            val wanted = if (aboveKeys) 0 else 1
            if (col.indexOfChild(panel) != wanted) {
                col.removeView(panel)
                col.addView(panel, wanted)
            }
        }
        when {
            ui.panel == PanelId.KEYBOARD -> {
                panel.visibility = View.GONE
                kv.visibility = View.VISIBLE
            }
            aboveKeys -> {
                lp.height = (resources.displayMetrics.heightPixels * if (ui.internalEditor?.compactPanel == true) 0.22f else 0.32f).toInt() + extraHeight
                panel.visibility = View.VISIBLE
                kv.visibility = View.VISIBLE
            }
            ui.internalEditor != null -> {
                lp.height = (kv.rowHeightPx * 3.2f).toInt() + extraHeight
                panel.visibility = View.VISIBLE
                kv.visibility = View.VISIBLE
            }
            else -> {
                lp.height = lettersHeight
                panel.visibility = View.VISIBLE
                kv.visibility = View.GONE
                kv.cancelAllPointers()
            }
        }
        panel.layoutParams = lp
    }

    private fun setMode(m: KeyboardMode) {
        if (mode == m) return
        mode = m
        keyboardView?.setKeyboard(currentKeyboard())
        inputLogic.updateAutoCaps()
    }

    // ============================================================================== panels

    fun openPanel(id: PanelId) {
        voice.cancel()
        if (id == PanelId.KEYBOARD) {
            closePanel()
            return
        }
        inputLogic.finishComposing()
        leaveInternalEditor()
        ui.pendingRemoval = null
        ui.panel = id
        applyPanelLayout()
        keyboardView?.setKeyboard(currentKeyboard())
    }

    fun closePanel() {
        closePanelInternal()
        inputLogic.requestSuggestions()
    }

    private fun closePanelInternal() {
        leaveInternalEditor()
        ui.panel = PanelId.KEYBOARD
        applyPanelLayout()
        keyboardView?.setKeyboard(currentKeyboard())
    }

    /** Back to the keyboard of the app's field, if a panel's own field was being typed into. */
    private fun leaveInternalEditor() {
        if (ui.internalEditor == null) return
        ui.internalEditor = null
        mode = baseMode
        inputLogic.updateAutoCaps()
    }

    fun setInternalEditor(editor: InternalEditor?) {
        ui.internalEditor = editor
        if (editor != null && mode !in SYMBOL_MODES) mode = KeyboardMode.TEXT
        // Internal fields (search, address…) start in lower case, whatever the app's field wanted.
        if (editor != null) inputLogic.shift.setAuto(false)
        if (editor == null) {
            mode = baseMode
            inputLogic.updateAutoCaps()
        }
        applyPanelLayout()
        keyboardView?.setKeyboard(currentKeyboard())
    }

    fun showMessage(message: String) {
        ui.message = message
        main.removeCallbacks(clearMessage)
        main.postDelayed(clearMessage, 2500)
    }

    fun panelFeedback() {
        keyboardView?.let { feedback.onKeyDown(it, KeyType.CHARACTER) }
    }

    // ============================================================================== KeyboardActionListener

    override fun onKeyDown(key: Key) {
        keyboardView?.let { feedback.onKeyDown(it, key.type) }
    }

    override fun onCharacter(key: Key, text: String, x: Float, y: Float) {
        val editor = ui.internalEditor
        if (editor != null) {
            editor.insert(text)
            if (key.isLetter) inputLogic.shift.onLetterTyped()
            return
        }
        voice.cancel()
        val touch = if (!x.isNaN() && (key.isLetter || key.output == "'")) TouchPoint(x, y) else TouchPoint.NONE
        if (ui.toolbarRequested && key.isLetter) ui.toolbarRequested = false
        clearAutofill() // A word is being typed: the bar goes back to the words.
        inputLogic.onCharacter(text, touch)
    }

    override fun onSpecialKey(key: Key) {
        val editor = ui.internalEditor
        if (key.type == KeyType.SPACE || key.type == KeyType.ENTER) voice.cancel()
        when (key.type) {
            KeyType.SPACE -> {
                if (editor != null) editor.insert(" ") else inputLogic.onSpace()
                returnFromSymbolsAfterSeparator()
            }
            KeyType.ENTER -> {
                if (editor != null) editor.onAction() else inputLogic.onEnter()
                returnFromSymbolsAfterSeparator()
            }
            KeyType.SYMBOLS -> setMode(KeyboardMode.SYMBOLS)
            KeyType.SYMBOLS_MORE -> setMode(KeyboardMode.SYMBOLS_MORE)
            KeyType.ALPHA -> setMode(
                when {
                    ui.internalEditor != null -> KeyboardMode.TEXT
                    else -> baseMode
                },
            )
            KeyType.NUMPAD -> setMode(KeyboardMode.NUMBER)
            KeyType.EMOJI -> openPanel(PanelId.EMOJI)
            KeyType.LANGUAGE -> switchLanguage()
            else -> Unit
        }
    }

    private fun returnFromSymbolsAfterSeparator() {
        if (mode in SYMBOL_MODES && baseMode in LETTER_MODES) setMode(baseMode)
    }

    override fun onLongPress(key: Key): Boolean = when (key.type) {
        KeyType.SPACE, KeyType.LANGUAGE -> {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            true
        }
        KeyType.EMOJI -> {
            openPanel(PanelId.KAOMOJI)
            true
        }
        KeyType.CHARACTER -> if (key.hintIcon == KeyIcon.MIC && prefs.voiceInput) {
            startVoice()
            true
        } else {
            false
        }
        KeyType.SYMBOLS -> {
            setMode(KeyboardMode.NUMBER)
            true
        }
        else -> false
    }

    override fun onShiftDown() {
        if (keyboardView?.keyboard?.isAlphabetic == true) inputLogic.onShiftDown()
    }

    override fun onShiftUp() = inputLogic.onShiftUp()
    override fun onShiftLongPress() = inputLogic.onShiftLongPress()

    override fun onDelete(repeat: Boolean) {
        val editor = ui.internalEditor
        voice.cancel()
        if (editor != null) editor.deleteBackward() else inputLogic.onDelete(repeat)
    }

    override fun onDeleteWord() {
        val editor = ui.internalEditor
        if (editor != null) editor.deleteWordBackward() else inputLogic.onDeleteWord()
    }

    override fun onCursorGesture(active: Boolean) {
        if (ui.internalEditor == null) inputLogic.setCursorGestureActive(active)
    }

    override fun onCursorMove(delta: Int) {
        val editor = ui.internalEditor
        if (editor != null) editor.moveCursor(delta) else inputLogic.moveCursor(delta)
    }

    override fun onBackspaceSwipe(words: Int) {
        if (ui.internalEditor != null) editorWordsToDelete = words else inputLogic.selectWordsBackward(words)
    }

    override fun onBackspaceSwipeEnd() {
        val editor = ui.internalEditor
        if (editor != null) repeat(editorWordsToDelete) { editor.deleteWordBackward() } else inputLogic.endBackspaceSwipe()
        editorWordsToDelete = 0
    }

    override fun onGesture(points: List<TouchPoint>, times: List<Long>) {
        clearAutofill()
        if (ui.internalEditor == null) inputLogic.onGesture(points, times)
    }

    override fun onGeometryChanged(geometry: KeyboardGeometry) = engine.setGeometry(geometry)

    private fun switchLanguage() {
        val layouts = enabledLayouts()
        val idx = layouts.indexOf(layoutId)
        if (idx in 0 until layouts.size - 1) {
            prefs.layout = layouts[idx + 1]
        } else {
            if (layouts.size > 1) prefs.layout = layouts[0]
            switchToNextKeyboardApp()
        }
        // reloadSettings() runs through the prefs observer.
    }

    /** Hands over to the next enabled keyboard app, if the system offers one. */
    private fun switchToNextKeyboardApp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (shouldOfferSwitchingToNextInputMethod()) switchToNextInputMethod(false)
        } else {
            val token = window?.window?.attributes?.token ?: return
            val imm = getSystemService(InputMethodManager::class.java) ?: return
            @Suppress("DEPRECATION")
            if (imm.shouldOfferSwitchingToNextInputMethod(token)) imm.switchToNextInputMethod(token, false)
        }
    }

    // ============================================================================== InputLogic.Listener

    override fun onSuggestions(update: SuggestionsUpdate) {
        ui.strip = StripArrangement.from(update)
        ui.contextEmpty = update.typed.isEmpty() && update.contextEmpty
        if (update.typed.isNotEmpty()) {
            ui.toolbarRequested = false
            ui.pendingRemoval = null
            ui.recentClip = null
        }
    }

    override fun onShiftStateChanged(state: ShiftState) {
        keyboardView?.setShiftState(state)
    }

    override fun onVoiceInterrupted() = voice.abort()

    // ============================================================================== TopBarActions

    override fun onSuggestionPicked(suggestion: Suggestion) {
        ui.toolbarRequested = false
        inputLogic.pickSuggestion(suggestion)
    }

    override fun onSuggestionLongPressed(suggestion: Suggestion) {
        ui.pendingRemoval = suggestion.text
    }

    override fun onRemovalConfirmed(word: String) {
        ui.pendingRemoval = null
        inputLogic.blacklist(word)
        showMessage(getString(R.string.kb_word_removed, word))
    }

    override fun onRemovalCancelled() {
        ui.pendingRemoval = null
    }

    override fun onToolbarAction(action: ToolbarAction) {
        val panel = action.panel
        if (panel != null) openPanel(panel) else startVoice()
    }

    override fun onDismissAutofill() = clearAutofill()

    override fun onToggleToolbar() {
        ui.toolbarRequested = !ui.toolbarRequested
    }

    override fun onOpenSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        requestHideSelf(0)
    }

    override fun onToggleOneHanded() {
        prefs.oneHandedMode = if (prefs.oneHandedMode == "off") "right" else "off"
    }

    private fun switchOneHandedSide() {
        prefs.oneHandedMode = if (prefs.oneHandedMode == "left") "right" else "left"
    }

    private fun exitOneHanded() {
        prefs.oneHandedMode = "off"
    }

    override fun onClosePanel() = closePanel()

    override fun onPasteClip(text: String) {
        ui.recentClip = null
        inputLogic.commitExternalText(text)
    }

    override fun onStopVoice() = voice.stop()

    override fun onFeedback() = panelFeedback()

    // ============================================================================== voice

    private fun startVoice() {
        if (!prefs.voiceInput) return
        voice.start(KeyboardLayouts.languageTag(layoutId))
    }

    override fun onVoiceStateChanged(listening: Boolean) {
        ui.voiceListening = listening
    }

    override fun onVoicePartial(text: String) = inputLogic.setVoiceComposing(text)
    override fun onVoiceFinal(text: String) = inputLogic.commitVoice(text)
    override fun onVoiceCancelled() = inputLogic.cancelVoiceComposing()
    override fun onVoiceMessage(resId: Int) = showMessage(getString(resId))

    companion object {
        /** The clipboard chip only offers text copied within the last minute. */
        private const val RECENT_CLIP_MAX_AGE_MS = 60_000L
        /** Copies are ignored in a password field and for this long after it. */
        private const val CLIPBOARD_RESUME_MS = 60_000L
        private val SYMBOL_MODES = setOf(KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE)
        private val LETTER_MODES = setOf(KeyboardMode.TEXT, KeyboardMode.EMAIL, KeyboardMode.URL)
    }
}
