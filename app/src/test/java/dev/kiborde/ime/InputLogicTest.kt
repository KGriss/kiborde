package dev.kiborde.ime

import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import dev.kiborde.engine.Suggestion
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.SuggestionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InputLogicTest {

    private lateinit var editor: FakeEditor
    private lateinit var backend: FakeBackend
    private lateinit var logic: InputLogic
    private var now = 1_000_000L
    private val updates = mutableListOf<SuggestionsUpdate>()

    private val textField = FieldConfig.from(
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
        EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION,
    )

    @Before
    fun setUp() {
        editor = FakeEditor()
        backend = FakeBackend()
        logic = InputLogic(editor, backend) { now }
        editor.onUpdate = { s, e, cs, ce -> logic.onUpdateSelection(s, e, cs, ce) }
        logic.listener = object : InputLogic.Listener {
            override fun onSuggestions(update: SuggestionsUpdate) { updates += update }
            override fun onShiftStateChanged(state: ShiftState) = Unit
        }
        start(textField)
    }

    private fun start(field: FieldConfig, settings: TypingSettings = TypingSettings(autoSpaceAfterPunctuation = false)) {
        logic.settings = settings
        logic.setInitialSelection(editor.selStart, editor.selEnd)
        logic.startInput(field)
    }

    /** Types [s] key by key (no shift handling: letters are given already cased). */
    private fun type(s: String) {
        for (c in s) {
            now += 120
            when (c) {
                '<' -> logic.onDelete()
                else -> logic.onCharacter(c.toString())
            }
            editor.flushUpdates()
        }
    }

    private fun correction(typed: String, corrected: String) {
        backend.scripted[typed] = SuggestionResult(
            listOf(Suggestion(corrected, SuggestionKind.CORRECTION, 1f)),
            autoCorrection = Suggestion(corrected, SuggestionKind.CORRECTION, 1f),
            typedWordIsValid = false,
        )
    }

    @Test
    fun typingWordAndSpaceCommitsIt() {
        type("bonjour ")
        assertEquals("bonjour ", editor.toString())
        assertEquals(-1, editor.compStart)
        assertEquals("bonjour", backend.commits.single().committed)
    }

    @Test
    fun autocorrectionAppliedOnSpace() {
        correction("bonjoru", "bonjour")
        type("bonjoru ")
        assertEquals("bonjour ", editor.toString())
        val commit = backend.commits.single()
        assertTrue(commit.wasAutoCorrected)
        assertEquals("bonjoru", commit.typed)
    }

    @Test
    fun autocorrectionAppliedOnPunctuation() {
        correction("bonjoru", "bonjour")
        type("bonjoru,")
        assertEquals("bonjour,", editor.toString())
    }

    @Test
    fun backspaceRightAfterAutocorrectionRevertsIt() {
        correction("bonjoru", "bonjour")
        type("bonjoru <")
        // The undo consumes the space: no double space when the user goes on typing.
        assertEquals("bonjoru", editor.toString())
        assertEquals("bonjoru" to "bonjour", backend.reverts.single())
        // A second backspace deletes normally.
        type("<")
        assertEquals("bonjor", editor.toString())
    }

    @Test
    fun revertKeepsPunctuationSeparator() {
        correction("bonjoru", "bonjour")
        type("bonjoru,<")
        assertEquals("bonjoru,", editor.toString())
        assertEquals("bonjoru" to "bonjour", backend.reverts.single())
        // The restored word is final here, so its commit is reported.
        val last = backend.commits.last()
        assertEquals("bonjoru", last.committed)
        assertEquals(false, last.wasAutoCorrected)
    }

    @Test
    fun endOfANumberOrOfANameIsNotLearnedAsAWord() {
        type("la 2eme fois ")
        assertEquals(listOf("eme"), backend.commits.filterNot { it.learningAllowed }.map { it.committed })
        assertEquals("fois", backend.commits.last().committed)
        assertTrue(backend.commits.last().learningAllowed)
    }

    @Test
    fun revertedWordIsReportedOnceWhenTheSpaceIsTypedAgain() {
        correction("bonjoru", "bonjour")
        type("bonjoru <")
        val before = backend.commits.size
        type(" ")
        assertEquals("bonjoru ", editor.toString())
        assertEquals(before + 1, backend.commits.size)
        assertEquals("bonjoru", backend.commits.last().committed)
    }

    @Test
    fun noRevertAfterAnotherKey() {
        correction("bonjoru", "bonjour")
        type("bonjoru a<")
        assertEquals("bonjour ", editor.toString())
        assertTrue(backend.reverts.isEmpty())
    }

    @Test
    fun secondLookRevisesThePreviousWord() {
        backend.revisions["mange une"] = "manger"
        type("je vais mange une ")
        assertEquals("je vais manger une ", editor.toString())
        val req = backend.revisionRequests.last()
        assertEquals(listOf("vais"), req.previousTokens.takeLast(1))
        assertEquals(listOf("une"), req.nextTokens)
        // The next word sees the revised context.
        type("pomme ")
        val next = backend.revisionRequests.last()
        assertEquals("une", next.word)
        assertEquals(listOf("vais", "manger"), next.previousTokens.takeLast(2))
    }

    @Test
    fun backspaceUndoesTheSecondLook() {
        backend.revisions["mange une"] = "manger"
        type("je vais mange une <")
        assertEquals("je vais mange une ", editor.toString())
        assertEquals("mange" to "manger", backend.reverts.single())
        // Then it deletes normally.
        type("<")
        assertEquals("je vais mange une", editor.toString())
    }

    @Test
    fun secondLookThenAutocorrectionUndoneOneAfterTheOther() {
        backend.revisions["a la"] = "à"
        correction("al", "la")
        type("je suis a al <")
        assertEquals("je suis a la ", editor.toString())
        type("<")
        assertEquals("je suis a al", editor.toString())
        assertEquals(listOf("a" to "à", "al" to "la"), backend.reverts)
    }

    @Test
    fun noSecondLookOnAccentsTypedOnPurposeOrWithoutAutocorrect() {
        backend.revisions["à la"] = "a"
        type("je pense à la ")
        assertEquals("je pense à la ", editor.toString())
        backend.revisions["mange une"] = "manger"
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, autocorrect = false))
        type("je vais mange une ")
        assertEquals("je pense à la je vais mange une ", editor.toString())
    }

    @Test
    fun noSecondLookAcrossPunctuationOrAfterAPick() {
        backend.revisions["mange une"] = "manger"
        type("il mange, une ")
        assertEquals("il mange, une ", editor.toString())
        type("mange")
        logic.pickSuggestion(Suggestion("mange", SuggestionKind.TYPED, 1f))
        type("une ")
        assertEquals("il mange, une mange une ", editor.toString())
    }

    @Test
    fun secondLookAtTheLastWordOfASentenceOrClause() {
        backend.revisions["parti <s>"] = "parties"
        type("elles sont parti. ")
        assertEquals("elles sont parties. ", editor.toString())
        assertEquals(listOf("<s>"), backend.revisionRequests.last().nextTokens)
        assertEquals(listOf("sont"), backend.revisionRequests.last().previousTokens.takeLast(1))
        backend.revisions["mangé <c>"] = "mangées"
        type("je les ai mangé, ")
        assertEquals("elles sont parties. je les ai mangées, ", editor.toString())
        assertEquals(listOf("<c>"), backend.revisionRequests.last { it.word == "mangé" }.nextTokens)
    }

    @Test
    fun backspaceUndoesTheSecondLookAtTheLastWord() {
        backend.revisions["parti <s>"] = "parties"
        type("elles sont parti.<")
        assertEquals("elles sont parti.", editor.toString())
        assertEquals("parti" to "parties", backend.reverts.single())
    }

    @Test
    fun secondLookAtTheLastWordThenAutocorrectionUndoneOneAfterTheOther() {
        correction("partu", "parti")
        backend.revisions["parti <s>"] = "parties"
        type("elles sont partu.")
        assertEquals("elles sont parties.", editor.toString())
        type("<")
        assertEquals("elles sont parti.", editor.toString())
        type("<")
        assertEquals("elles sont partu.", editor.toString())
        assertEquals(listOf("parti" to "parties", "partu" to "parti"), backend.reverts)
    }

    @Test
    fun accentsTypedOnPurposeAreOnlyCompleted() {
        backend.revisions["mangé <s>"] = "mangées"
        backend.revisions["là <s>"] = "la"
        type("je les ai mangé. il est là.")
        assertEquals("je les ai mangées. il est là.", editor.toString())
    }

    @Test
    fun noAutocorrectionInEmailField() {
        correction("bonjoru", "bonjour")
        start(FieldConfig.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0))
        type("bonjoru ")
        assertEquals("bonjoru ", editor.toString())
    }

    @Test
    fun noAutocorrectionWhenDisabled() {
        correction("bonjoru", "bonjour")
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, autocorrect = false))
        type("bonjoru ")
        assertEquals("bonjoru ", editor.toString())
    }

    @Test
    fun pickingSuggestionAddsPhantomSpaceThatPunctuationAbsorbs() {
        type("bonj")
        logic.pickSuggestion(Suggestion("bonjour", SuggestionKind.COMPLETION, 1f))
        editor.flushUpdates()
        assertEquals("bonjour ", editor.toString())
        type(".")
        assertEquals("bonjour. ", editor.toString())
        assertTrue(backend.commits.last().wasPickedFromSuggestions)
    }

    @Test
    fun phantomSpaceNotDoubledBySpaceWithoutDoubleSpacePeriod() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, doubleSpacePeriod = false))
        type("bonj")
        logic.pickSuggestion(Suggestion("bonjour", SuggestionKind.COMPLETION, 1f))
        editor.flushUpdates()
        type(" ")
        assertEquals("bonjour ", editor.toString())
    }

    @Test
    fun frenchSpacingBeforeQuestionMarkAfterPick() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, frenchPunctuationSpacing = true))
        type("quoi")
        logic.pickSuggestion(Suggestion("quoi", SuggestionKind.TYPED, 1f))
        editor.flushUpdates()
        type("?")
        assertEquals("quoi ? ", editor.toString())
    }

    @Test
    fun frenchSpacingWhenTypingDirectly() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, frenchPunctuationSpacing = true))
        type("quoi?")
        assertEquals("quoi ?", editor.toString())
        editor.setTextExternally("")
        editor.flushUpdates()
        type("il dit :")
        assertEquals("il dit :", editor.toString())
    }

    @Test
    fun frenchGuillemets() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, frenchPunctuationSpacing = true))
        type("«oui»")
        assertEquals("« oui »", editor.toString())
    }

    @Test
    fun noFrenchSpacingInTimes() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, frenchPunctuationSpacing = true))
        type("12:30")
        assertEquals("12:30", editor.toString())
    }

    @Test
    fun elisionIsCommittedAsItsOwnToken() {
        type("j'ai ")
        assertEquals("j'ai ", editor.toString())
        assertEquals(listOf("j'", "ai"), backend.commits.map { it.committed })
        assertEquals("j'", backend.commits[1].previousTokens.last())
    }

    @Test
    fun elisionWithTypographicApostrophe() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, typographicApostrophe = true))
        type("qu'il ")
        assertEquals("qu’il ", editor.toString())
        assertEquals(listOf("qu'", "il"), backend.commits.map { it.committed })
    }

    @Test
    fun apostropheInsideWordIsKept() {
        type("aujourd'hui ")
        assertEquals("aujourd'hui ", editor.toString())
        assertEquals("aujourd'hui", backend.commits.single().committed)
    }

    @Test
    fun hyphenIsPartOfWord() {
        type("peut-être ")
        assertEquals("peut-être", backend.commits.single().committed)
    }

    @Test
    fun suggestionEndingWithApostropheHasNoTrailingSpace() {
        type("bonjour ")
        logic.pickSuggestion(Suggestion("j'", SuggestionKind.PREDICTION, 1f))
        editor.flushUpdates()
        assertEquals("bonjour j'", editor.toString())
    }

    @Test
    fun doubleSpaceInsertsPeriod() {
        type("salut  ")
        assertEquals("salut. ", editor.toString())
    }

    @Test
    fun slowDoubleSpaceDoesNotInsertPeriod() {
        type("salut ")
        now += 2_000
        type(" ")
        assertEquals("salut  ", editor.toString())
    }

    @Test
    fun doubleSpaceDisabled() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, doubleSpacePeriod = false))
        type("salut  ")
        assertEquals("salut  ", editor.toString())
    }

    @Test
    fun deletesWholeEmojiClusters() {
        val emojis = listOf("👍🏽", "👨‍👩‍👧", "🇫🇷", "❤️", "é")
        for (e in emojis) {
            editor.setTextExternally("a$e")
            editor.flushUpdates()
            logic.onDelete()
            editor.flushUpdates()
            assertEquals("deleting $e", "a", editor.toString())
        }
    }

    @Test
    fun deleteOnEmptyFieldDoesNothing() {
        logic.onDelete()
        assertTrue(editor.keys.isEmpty())
        assertEquals("", editor.toString())
    }

    @Test
    fun deleteRemovesComposingChars() {
        type("bonj<<")
        assertEquals("bo", editor.toString())
        assertEquals(0, editor.compStart)
        assertEquals(2, editor.compEnd)
    }

    @Test
    fun deletingBackIntoWordReopensIt() {
        type("salut ")
        type("<")
        assertEquals("salut", editor.toString())
        assertEquals(0, editor.compStart)
        assertEquals(5, editor.compEnd)
        assertEquals("salut", logic.composingText)
    }

    @Test
    fun movingCursorToWordReopensItAndPickReplacesIt() {
        editor.setTextExternally("bonjour monde", cursor = 13)
        editor.flushUpdates()
        editor.userMoveCursor(7)
        assertEquals("bonjour", logic.composingText)
        assertEquals(0 to 7, editor.compStart to editor.compEnd)
        logic.pickSuggestion(Suggestion("Bonjour", SuggestionKind.CORRECTION, 1f))
        editor.flushUpdates()
        assertEquals("Bonjour monde", editor.toString())
    }

    @Test
    fun typingInMiddleOfWordInsertsAtCursor() {
        editor.setTextExternally("bonjour", cursor = 7)
        editor.flushUpdates()
        editor.userMoveCursor(3)
        type("x")
        assertEquals("bonxjour", editor.toString())
    }

    @Test
    fun deletesSelection() {
        editor.setTextExternally("bonjour monde", cursor = 13)
        editor.flushUpdates()
        editor.userMoveCursor(0, 8)
        logic.onDelete()
        editor.flushUpdates()
        assertEquals("monde", editor.toString())
    }

    @Test
    fun enterPerformsActionOrNewline() {
        type("salut\n")
        assertEquals("salut\n", editor.toString())
        start(FieldConfig.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND))
        type("ok")
        logic.onEnter()
        assertEquals(listOf(EditorInfo.IME_ACTION_SEND), editor.actions)
    }

    @Test
    fun rawFieldSendsKeyEvents() {
        start(FieldConfig.from(InputType.TYPE_NULL, 0))
        logic.onDelete()
        logic.onEnter()
        assertEquals(listOf(KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_ENTER), editor.keys)
    }

    @Test
    fun autoCapsAtSentenceStart() {
        assertEquals(ShiftState.AUTO, logic.shift.state)
        type("Salut")
        assertEquals(ShiftState.OFF, logic.shift.state)
        type(". ")
        assertEquals(ShiftState.AUTO, logic.shift.state)
    }

    @Test
    fun noAutoCapsWhenDisabled() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, autoCapitalization = false))
        assertEquals(ShiftState.OFF, logic.shift.state)
    }

    @Test
    fun noSuggestionsInPasswordField() {
        start(FieldConfig.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0))
        updates.clear()
        backend.requests.clear()
        type("secret")
        assertTrue(backend.requests.isEmpty())
        assertTrue(updates.all { !it.enabled })
        assertTrue(backend.commits.isEmpty())
    }

    @Test
    fun previousTokensPassedToEngine() {
        type("je pense qu'il")
        val last = backend.requests.last()
        assertEquals("il", last.composing.text)
        assertEquals(listOf("je", "pense", "qu'"), last.previousTokens.takeLast(3))
    }

    @Test
    fun wordGluedToDigitIsNotAutocorrected() {
        correction("e", "é")
        type("2e ")
        assertEquals("2e ", editor.toString())
    }

    @Test
    fun aPickedEmojiReplacesItsWord() {
        for ((typed, expected) in listOf(
            "chat" to "🐱 ", "mon chat" to "mon 🐱 ", "mon chat " to "mon 🐱 ",
            "oui\nchat" to "oui\n🐱 ", "oui, j'aime" to "oui, 🐱 ", "oui, j'aime " to "oui, 🐱 ", "" to "🐱 ",
        )) {
            editor.setTextExternally("")
            start(textField)
            type(typed)
            logic.pickSuggestion(Suggestion("🐱", SuggestionKind.EMOJI, 1f))
            editor.flushUpdates()
            assertEquals("after \"$typed\"", expected, editor.toString())
        }
    }

    @Test
    fun aSecondEmojiLeavesTheFirstOneAndTheTextAlone() {
        type("joyeux anniv ")
        for (emoji in listOf("🎂", "🎉")) {
            logic.pickSuggestion(Suggestion(emoji, SuggestionKind.EMOJI, 1f))
            editor.flushUpdates()
        }
        assertEquals("joyeux 🎂 🎉 ", editor.toString())
    }

    @Test
    fun blacklistForwardsToEngine() {
        logic.blacklist("cnnard")
        assertEquals(listOf("cnnard"), backend.blacklisted)
    }

    @Test
    fun autoSpaceAfterPunctuation() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = true))
        type("oui?!?non.")
        assertEquals("oui ?!? non. ", editor.toString())
    }

    @Test
    fun autoSpaceKeepsNumbersTogether() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = true))
        type("3,5 et 12:30.")
        assertEquals("3,5 et 12:30. ", editor.toString())
    }

    @Test
    fun autoSpaceWithFrenchSpacing() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = true, frenchPunctuationSpacing = true))
        type("quoi?!ok")
        assertEquals("quoi\u202F?! ok", editor.toString())
    }

    @Test
    fun spaceAfterAutoSpaceIsNotDoubled() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = true, doubleSpacePeriod = false))
        type("oui, non")
        assertEquals("oui, non", editor.toString())
    }

    private fun shortcut(typed: String, text: String) {
        val s = Suggestion(text, SuggestionKind.SHORTCUT, 1f)
        backend.scripted[typed] = SuggestionResult(listOf(s, Suggestion(typed, SuggestionKind.TYPED, 0f)), s, false)
    }

    @Test
    fun ownShortcutExpandsOnSpaceAndBackspaceRestoresIt() {
        shortcut("adr", "12 rue des Lilas")
        type("adr ")
        assertEquals("12 rue des Lilas ", editor.toString())
        type("<")
        assertEquals("adr", editor.toString())
        // Kept as typed this time.
        type(" ")
        assertEquals("adr ", editor.toString())
    }

    @Test
    fun shortcutWithDigitExpandsButDigitsAreNotAutocorrected() {
        shortcut("a2", "à deux")
        correction("b2", "bd")
        type("a2 b2 ")
        assertEquals("à deux b2 ", editor.toString())
    }

    @Test
    fun spaceTypedBeforeCommaOrPeriodIsRemoved() {
        type("salut , oui .")
        assertEquals("salut, oui.", editor.toString())
        start(textField, TypingSettings(autoSpaceAfterPunctuation = true, doubleSpacePeriod = false))
        type("non  ,bon ...ah")
        assertEquals("salut, oui.non, bon... ah", editor.toString())
        type(" , oui")
        assertEquals("salut, oui.non, bon... ah, oui", editor.toString())
    }

    @Test
    fun spaceBeforeOtherMarksOrAtLineStartIsKept() {
        type("quoi ?")
        assertEquals("quoi ?", editor.toString())
        type("\n .")
        assertEquals("quoi ?\n .", editor.toString())
    }

    @Test
    fun autoSpaceIsNotDoubledWhenTheAppReportsEveryStep() {
        editor.ignoresBatches = true
        start(textField, TypingSettings(autoSpaceAfterPunctuation = true))
        type("salut , oui . non!? ok")
        assertEquals("salut, oui. non !? ok", editor.toString())
    }

    @Test
    fun spaceIsAddedBeforeTheFirstQuestionOrExclamationMarkOnly() {
        start(textField, TypingSettings(autoSpaceAfterPunctuation = true, doubleSpacePeriod = false))
        type("quoi?! non ! ? (?) ah...!")
        assertEquals("quoi ?! non !? (?) ah... ! ", editor.toString())
    }

    @Test
    fun noSpaceBeforeQuestionMarkAtStartOrInEnglish() {
        type("?")
        assertEquals("?", editor.toString())
        editor.setTextExternally("")
        start(textField, TypingSettings(autoSpaceAfterPunctuation = false, language = "en"))
        type("what?")
        assertEquals("what?", editor.toString())
    }

    // ------------------------------------------------------------------ with the shipped settings

    /** A field with the settings a new user has. */
    private fun startShipped(field: FieldConfig = textField) = start(field, TypingSettings())

    // Passwords and codes

    @Test
    fun passwordsAreTypedExactly() {
        for (variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            editor.setTextExternally("")
            startShipped(FieldConfig.from(InputType.TYPE_CLASS_TEXT or variation, 0))
            logic.settings = TypingSettings(typographicApostrophe = true, frenchPunctuationSpacing = true)
            type("Passw0rd!x.y  z'a?b ,c")
            assertEquals("Passw0rd!x.y  z'a?b ,c", editor.toString())
        }
    }

    @Test
    fun fieldsWithoutSuggestionsAreTypedExactly() {
        startShipped(FieldConfig.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0))
        type("jean.dupont ab,c ")
        assertEquals("jean.dupont ab,c ", editor.toString())
    }

    // What may be learned

    @Test
    fun fieldsWithoutSuggestionsAreNotLearned() {
        startShipped(FieldConfig.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0))
        type("jdupont42 ab ")
        assertTrue(backend.commits.none { it.learningAllowed })
    }

    // Incognito

    @Test
    fun undoneCorrectionIsNotLearnedInIncognito() {
        start(textField, TypingSettings(learning = false))
        correction("bonjoru", "bonjour")
        type("bonjoru <")
        assertEquals(listOf(false), backend.revertLearning)
    }

    // Smileys

    @Test
    fun smileysStayWhole() {
        for (smiley in listOf(":)", ":(", ";)", ":/", ":D", ":p", ":P", ":o", ":*", ":|", ":-)", ":'(")) {
            editor.setTextExternally("")
            startShipped()
            type("salut $smiley ok")
            assertEquals("salut $smiley ok", editor.toString())
        }
    }

    @Test
    fun aWordAfterAColonKeepsItsSpace() {
        startShipped()
        type("exemple:pomme")
        assertEquals("exemple: pomme", editor.toString())
        type(" et:D'accord")
        assertEquals("exemple: pomme et: D'accord", editor.toString())
    }

    @Test
    fun aColonKeepsTheSpaceOfAPickedWord() {
        for ((mark, expected) in listOf(":" to "bonjour : ", ";" to "bonjour ; ", ":)" to "bonjour :)", "::" to "bonjour :: ", "," to "bonjour, ")) {
            editor.setTextExternally("")
            startShipped()
            type("bonj")
            logic.pickSuggestion(Suggestion("bonjour", SuggestionKind.COMPLETION, 1f))
            editor.flushUpdates()
            type(mark)
            assertEquals(expected, editor.toString())
        }
    }

    @Test
    fun aColonIsStuckToThePickedWordInEnglish() {
        start(textField, TypingSettings(language = "en"))
        type("hel")
        logic.pickSuggestion(Suggestion("hello", SuggestionKind.COMPLETION, 1f))
        editor.flushUpdates()
        type(":")
        assertEquals("hello: ", editor.toString())
    }

    // Addresses

    @Test
    fun addressesStayWhole() {
        for (address in listOf(
            "google.com", "www.youtube.com", "https://github.com/a?b=c", "jean.dupont@gmail.com", "exemple.fr/page?x", "http://a.b.org",
        )) {
            editor.setTextExternally("")
            startShipped()
            type("va sur $address ")
            assertEquals("va sur $address ", editor.toString())
        }
    }

    @Test
    fun aSentenceAfterAPeriodIsNotAnAddress() {
        startShipped()
        type("fini.Comme ça")
        assertEquals("fini. Comme ça", editor.toString())
        // A space typed by hand is never taken back.
        type(". com ")
        assertEquals("fini. Comme ça. com ", editor.toString())
    }

    // Automatic space after a suggestion

    @Test
    fun spaceAfterAPickedSuggestionIsAbsorbedEvenRightAfterAnotherOne() {
        startShipped()
        type("je ")
        now += 100
        logic.pickSuggestion(Suggestion("suis", SuggestionKind.PREDICTION, 1f))
        editor.flushUpdates()
        now -= 100
        type(" ")
        assertEquals("je suis ", editor.toString())
        type(" ")
        assertEquals("je suis. ", editor.toString())
    }

    // Swipes

    @Test
    fun backspaceSwipeSelectsMoreWordsAsItGoes() {
        type("un deux trois quatre")
        for (words in 1..3) {
            logic.selectWordsBackward(words)
            editor.flushUpdates()
        }
        assertEquals(3, editor.selStart)
        logic.selectWordsBackward(2)
        editor.flushUpdates()
        logic.endBackspaceSwipe()
        editor.flushUpdates()
        assertEquals("un deux ", editor.toString())
        type("fin")
        assertEquals("un deux fin", editor.toString())
    }

    // Swipe on the space bar

    @Test
    fun fastSpaceSwipeLosesNoStep() {
        type("abc \uD83D\uDE00 def ")
        logic.setCursorGestureActive(true)
        repeat(5) { logic.moveCursor(-1) } // No report from the editor in between.
        editor.flushUpdates()
        assertEquals("abc \uD83D\uDE00".length, editor.selStart)
        logic.moveCursor(-1)
        assertEquals(4, editor.selStart)
        logic.moveCursor(1)
        logic.moveCursor(1)
        editor.flushUpdates()
        assertEquals("abc \uD83D\uDE00 ".length, editor.selStart)
    }

    // Keyboard hidden and shown again

    @Test
    fun keyboardShownAgainUsesTheCurrentCursor() {
        type("bonjour tout le monde")
        logic.finishInput()
        editor.userMoveCursor(7)
        logic.startInput(textField)
        type("a")
        assertEquals("bonjoura tout le monde", editor.toString())
        editor.flushUpdates()
        assertEquals(8, logic.selStart)
    }

    @Test
    fun wordInProgressSurvivesARestart() {
        type("bonj")
        logic.setInitialSelection(4, 4)
        logic.startInput(textField)
        type("our ")
        assertEquals("bonjour ", editor.toString())
    }

    // Input restarted by the app

    @Test
    fun capsLockSurvivesARestart() {
        logic.onShiftLongPress()
        logic.startInput(textField, restarting = true)
        assertEquals(ShiftState.LOCKED, logic.shift.state)
        logic.startInput(textField)
        assertEquals(ShiftState.AUTO, logic.shift.state)
    }

    // Selection

    @Test
    fun reversedSelectionIsReplaced() {
        type("un deux trois")
        editor.userMoveCursor(3, 7)
        logic.onUpdateSelection(7, 3, -1, -1)
        assertEquals(3, logic.selStart)
        assertEquals(7, logic.selEnd)
        type("<")
        assertEquals("un  trois", editor.toString())
    }

    // Dictation

    @Test
    fun dictationReplacesNothingAroundIt() {
        startShipped()
        type("je pense que")
        logic.setVoiceComposing("tu as")
        logic.setVoiceComposing("tu as raison")
        editor.flushUpdates()
        logic.commitVoice("tu as raison")
        editor.flushUpdates()
        assertEquals("je pense que tu as raison ", editor.toString())
        type(". ")
        assertEquals("je pense que tu as raison. ", editor.toString())
        logic.setVoiceComposing("bonjour")
        logic.cancelVoiceComposing()
        editor.flushUpdates()
        assertEquals("je pense que tu as raison. ", editor.toString())
    }

    @Test
    fun movingTheCursorEndsTheDictation() {
        var interrupted = 0
        logic.listener = object : InputLogic.Listener {
            override fun onSuggestions(update: SuggestionsUpdate) = Unit
            override fun onShiftStateChanged(state: ShiftState) = Unit
            override fun onVoiceInterrupted() { interrupted++ }
        }
        type("un deux ")
        logic.setVoiceComposing("trois")
        editor.flushUpdates()
        assertEquals(0, interrupted)
        editor.userMoveCursor(2)
        assertEquals(1, interrupted)
        assertEquals("un deux trois", editor.toString())
    }

    // Capitals of the dictation

    @Test
    fun dictationStartsSentencesWithACapital() {
        startShipped()
        logic.commitVoice("bonjour à tous")
        assertEquals("Bonjour à tous ", editor.toString())
    }

    // End of a message: button of the app

    @Test
    fun lastWordOfAMessageSentByTheAppIsLearned() {
        type("salut mdr")
        editor.setTextExternally("")
        editor.flushUpdates()
        assertEquals("mdr", backend.commits.last().committed)
        // Moving the cursor to the start is not sending.
        type("coucou toi")
        val count = backend.commits.size
        editor.userMoveCursor(0)
        assertEquals(count, backend.commits.size)
    }

    // End of a message: Enter

    @Test
    fun enterLooksAtTheLastWordAgain() {
        start(FieldConfig.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND))
        backend.revisions["parti <s>"] = "parties"
        type("elles sont parti")
        logic.onEnter()
        assertEquals("elles sont parties", editor.toString())
        assertEquals(EditorInfo.IME_ACTION_SEND, editor.actions.single())
    }
}
