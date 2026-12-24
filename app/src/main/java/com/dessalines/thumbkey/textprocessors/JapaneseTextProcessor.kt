package com.dessalines.thumbkey.textprocessors

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dessalines.thumbkey.IMEService
import com.dessalines.thumbkey.japanese.Candidate
import com.dessalines.thumbkey.japanese.KanaKanjiConverter
import com.dessalines.thumbkey.japanese.LearningHistory
import com.dessalines.thumbkey.japanese.heldKana
import com.dessalines.thumbkey.japanese.parseUserDictionary
import com.dessalines.thumbkey.japanese.replaceEnd
import com.dessalines.thumbkey.japanese.withLaughs
import com.dessalines.thumbkey.japanese.youon
import com.dessalines.thumbkey.utils.KeyAction
import com.dessalines.thumbkey.utils.sendDownUpKeyEvent
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Keeps typed hiragana as composing text until it's converted or committed. Space steps through
 * the candidates, Enter confirms, and what's shown is what gets committed.
 */
object JapaneseTextProcessor : TextProcessor {
    var candidates by mutableStateOf(emptyList<Candidate>())
        private set
    var selected by mutableIntStateOf(-1)
        private set

    const val PREFS = "ja_settings"
    const val PREF_AUTO_YOUON = "auto_youon"

    const val PREF_LAUGH = "auto_laugh"

    const val PREF_LIVE = "live_conversion"

    /** Marks that can each be set to confirm the composition when typed, as they do by default. */
    val PUNCTUATION = listOf("、", "。", "？", "！")

    fun commitOnKey(mark: String) = "commit_on_$mark"

    const val PREF_USER_DICTIONARY = "user_dictionary"
    const val HISTORY_PREFS = "ja_history"

    private var userDictionaryText = ""
    private var userDictionary = emptyMap<String, List<String>>()

    private const val HISTORY_KEY = "v2"
    private var historyText: String? = null
    private var learned = LearningHistory()

    // What was committed last, to learn which words follow which
    private var context = ""

    private var reading = ""

    // Live conversion: the best candidate is in the text field although none was picked
    private var showingConversion = false

    // Set by a long press that wants a large や, ゆ or よ, for the next key only
    private var keepNextLarge = false
    private var converter: KanaKanjiConverter? = null

    val isComposing: Boolean get() = reading.isNotEmpty()

    /** The reading's last character, for the dakuten key, or null when not composing. */
    fun composingTail(): String? = reading.takeLast(1).ifEmpty { null }

    fun replaceTail(
        ime: IMEService,
        text: String,
    ) = update(ime, reading.dropLast(1) + text)

    /** What a long press or swipe-and-hold on a key does instead of [action], if anything. */
    fun heldAction(
        ime: IMEService,
        action: KeyAction,
    ): KeyAction? =
        when {
            action is KeyAction.CommitText -> heldText(ime, action.text)?.let { KeyAction.CommitText(it) }
            action is KeyAction.ComposeLastKey && action.text == "゛" -> heldDakutenKey(ime)
            else -> null
        }

    // Holding ゛ types ゔ, taking the place of a う or ぅ just typed
    private fun heldDakutenKey(ime: IMEService): KeyAction {
        val ic = ime.currentInputConnection
        val before = composingTail() ?: ic.getTextBeforeCursor(1, 0)?.toString()
        val vu = if (before == "ウ" || before == "ゥ") "ヴ" else "ゔ"
        if (before !in listOf("う", "ぅ", "ウ", "ゥ")) return KeyAction.CommitText(vu)
        if (isComposing) {
            replaceTail(ime, vu)
            return KeyAction.Noop
        }
        ic.deleteSurroundingText(1, 0)
        return KeyAction.CommitText(vu)
    }

    private fun heldText(
        ime: IMEService,
        kana: String,
    ): String? {
        // Where a tap would shrink や, ゆ or よ, holding keeps it large. Elsewhere it shrinks it.
        if (autoSmall(ime, kana) != null) {
            keepNextLarge = true
            return kana
        }
        return heldKana(kana)
    }

    private fun autoSmall(
        ime: IMEService,
        kana: String,
    ): String? {
        val enabled = ime.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_AUTO_YOUON, true)
        // Not right after picking a candidate: the next kana starts a new word
        return if (enabled && selected < 0 && !isDirect(ime)) youon(composingTail(), kana) else null
    }

    override fun handleCommitText(
        ime: IMEService,
        input: CharSequence,
    ) {
        val keepLarge = keepNextLarge
        keepNextLarge = false
        val ic = ime.currentInputConnection
        if (isDirect(ime)) {
            handleFinishInput(ime)
            ic.commitText(input, 1)
            return
        }
        val rules =
            ime.currentKeyboardDefinition
                ?.settings
                ?.replacements
                .orEmpty()
        val isKana = input.isNotEmpty() && input.all { it in 'ぁ'..'ゖ' || it == 'ー' || it == 'ゝ' || it == 'ゞ' }
        // Symbols that a replacement rule looks for have to stay composing too
        val inRule = input.isNotBlank() && rules.keys.any { input.toString() in it }
        val mark = input.toString()
        val compose =
            when {
                isKana -> true

                // With auto-confirm off, a mark joins the composition like a kana
                mark in PUNCTUATION -> !confirms(ime, mark) && (isComposing || inRule)

                else -> inRule
            }
        if (compose) {
            val kana = (if (keepLarge) null else autoSmall(ime, input.toString())) ?: input
            ic.beginBatchEdit()
            if (selected >= 0) choose(ime, candidates[selected])
            val laugh = ime.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_LAUGH, true)
            val typed = if (laugh) withLaughs(reading, kana.toString()) else reading + kana
            update(ime, replaceEnd(typed, rules))
            ic.endBatchEdit()
        } else if (input.toString() == " " && isComposing) {
            if (candidates.isNotEmpty()) {
                // The first press has to change something, so it skips what is already shown
                selected = (if (selected < 0 && showingConversion) 1 else selected + 1) % candidates.size
                val candidate = candidates[selected]
                ic.setComposingText(candidate.surface + reading.drop(candidate.length), 1)
            }
        } else {
            acceptShown(ime)
            ic.commitText(input, 1)
            if (mark in PUNCTUATION) context = "" // the next word starts a new phrase
        }
    }

    private fun confirms(
        ime: IMEService,
        mark: String,
    ): Boolean = ime.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(commitOnKey(mark), true)

    /** Commits [candidate]; any reading it doesn't cover stays composing. */
    fun choose(
        ime: IMEService,
        candidate: Candidate,
    ) {
        if (!isComposing) return
        val ic = ime.currentInputConnection
        ime.ignoreNextCursorMove()
        learn(ime, reading.take(candidate.length), candidate.surface, 1.0)
        context = candidate.surface
        val rest = reading.drop(candidate.length)
        ic.beginBatchEdit()
        ic.commitText(candidate.surface, 1)
        update(ime, rest)
        ic.endBatchEdit()
    }

    /** Enter: confirms the selected candidate, or the kana as typed. False when not composing. */
    fun handleEnter(ime: IMEService): Boolean {
        if (!isComposing) return false
        if (selected >= 0) {
            choose(ime, candidates[selected])
        } else {
            acceptShown(ime)
        }
        return true
    }

    override fun handleKeyEvent(
        ime: IMEService,
        ev: KeyEvent,
    ) {
        val down = ev.action == KeyEvent.ACTION_DOWN
        if (down && isComposing) {
            when (ev.keyCode) {
                KeyEvent.KEYCODE_DEL -> {
                    // Back to the kana first, then delete
                    update(ime, if (selected >= 0) reading else reading.dropLast(1))
                    return
                }

                KeyEvent.KEYCODE_ENTER -> {
                    handleEnter(ime)
                    return
                }

                else -> {
                    handleFinishInput(ime)
                }
            }
        }
        sendDownUpKeyEvent(ime.currentInputConnection, ev)
    }

    override fun handleFinishInput(ime: IMEService) {
        if (!isComposing) return
        ime.currentInputConnection.finishComposingText()
        val committed =
            when {
                selected >= 0 -> candidates[selected].surface
                showingConversion -> candidates.first().surface
                else -> reading
            }
        reset()
        context = committed
    }

    /** Forgets the composition without touching the text field. */
    fun reset() {
        context = ""
        reading = ""
        showingConversion = false
        candidates = emptyList()
        selected = -1
    }

    // IMEService.onUpdateSelection watches the cursor, which works without cursor anchor updates
    override fun handleCursorUpdate(
        ime: IMEService,
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
    ) {}

    override fun updateCursorPosition(ime: IMEService) {}

    // Committing what live conversion showed counts too, but less than picking a word
    private fun acceptShown(ime: IMEService) {
        if (showingConversion && selected < 0) learn(ime, reading, candidates.first().surface, 0.3)
        handleFinishInput(ime)
    }

    private fun update(
        ime: IMEService,
        newReading: String,
    ) {
        reading = newReading
        selected = -1
        candidates =
            if (reading.isEmpty()) emptyList() else withLearned(ime, converter(ime).convert(reading, userWords(ime), history(ime)::bonus))
        val live = ime.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_LIVE, false)
        // A single kana is left alone, or particles would turn into kanji as they are typed
        showingConversion = live && reading.length > 1
        val shown = if (showingConversion) candidates.first().surface else reading
        ime.currentInputConnection.setComposingText(shown, 1)
    }

    // Parsed again only after an edit
    private fun userWords(context: Context): Map<String, List<String>> {
        val text = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_USER_DICTIONARY, "").orEmpty()
        if (text != userDictionaryText) {
            userDictionaryText = text
            userDictionary = parseUserDictionary(text)
        }
        return userDictionary
    }

    // Read again only when the stored text changes, such as after "forget" in the settings
    private fun history(context: Context): LearningHistory {
        val prefs = context.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
        var text = prefs.getString(HISTORY_KEY, null)
        if (text == null) {
            // Carry over what earlier versions stored: one word per reading
            val old = LearningHistory()
            prefs.all.forEach { (key, value) -> if (value is String) old.record("", key, value, 1.0) }
            text = old.serialize()
            prefs
                .edit()
                .clear()
                .putString(HISTORY_KEY, text)
                .apply()
        }
        if (text != historyText) {
            historyText = text
            learned = LearningHistory.parse(text)
        }
        return learned
    }

    private fun withLearned(
        ime: IMEService,
        converted: List<Candidate>,
    ): List<Candidate> {
        val history = history(ime)
        val whole = history.ranked(reading, context).map { Candidate(it, reading.length) }
        // Among candidates for the start of the reading, learned words move up within their length
        val rest =
            converted
                .groupBy { it.length }
                .flatMap { (length, group) ->
                    if (length == reading.length) return@flatMap group
                    val order = history.ranked(reading.take(length), context)
                    group.sortedBy { order.indexOf(it.surface).let { i -> if (i < 0) order.size else i } }
                }
        return (whole + rest).distinct()
    }

    private fun learn(
        ime: IMEService,
        key: String,
        surface: String,
        weight: Double,
    ) {
        val options = ime.currentInputEditorInfo?.imeOptions ?: 0
        // The flag is a constant, so older versions of Android just never set it
        if (options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return
        val history = history(ime)
        history.record(context, key, surface, weight)
        val text = history.serialize()
        historyText = text
        ime
            .getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(HISTORY_KEY, text)
            .apply()
    }

    // Password fields, terminals and the keyboard's own search fields get the keys as typed
    private fun isDirect(ime: IMEService): Boolean {
        if (ime.isInputRedirected) return true
        val type = ime.currentInputEditorInfo?.inputType ?: return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return type == InputType.TYPE_NULL ||
            (
                type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
                    (
                        variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                    )
            )
    }

    private fun converter(context: Context): KanaKanjiConverter =
        converter ?: KanaKanjiConverter(map(context, "ja/dict.bin"), map(context, "ja/connection.bin"))
            .also { converter = it }

    // Memory-mapped, so the dictionary takes no heap. Needs the assets stored uncompressed.
    private fun map(
        context: Context,
        name: String,
    ): ByteBuffer =
        context.assets.openFd(name).use { fd ->
            FileInputStream(fd.fileDescriptor).use {
                it.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
            }
        }
}
