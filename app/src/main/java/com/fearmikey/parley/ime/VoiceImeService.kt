package com.fearmikey.parley.ime

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.fearmikey.parley.R
import com.fearmikey.parley.audio.VoiceRecorder
import com.fearmikey.parley.parley
import com.fearmikey.parley.stt.Dictation
import com.fearmikey.parley.stt.PartialSchedule
import com.fearmikey.parley.ui.MainActivity
import kotlin.concurrent.thread

/**
 * Voice typing keyboard (the Gboard voice-typing equivalent). Starts listening when shown, types
 * each utterance into the field, and keeps listening for the next one until the user stops it or
 * switches back to their keyboard. Shows live text while the user talks and understands spoken
 * commands ([VoiceCommands]).
 */
class VoiceImeService : InputMethodService() {

    private enum class Phase { IDLE, LISTENING, TRANSCRIBING }

    private val main = Handler(Looper.getMainLooper())
    private var phase = Phase.IDLE
    private var dictation: Dictation? = null
    private var continuous = true
    /** Live text of the utterance in progress ("" = none yet). */
    private var partial = ""
    /** The current utterance holds speech, so leaving the field now would lose words. */
    private var spoke = false
    /** What each recent utterance typed, newest last, for "delete that". */
    private val commits = ArrayDeque<Commit>()
    /** A phrase dropped because the user left its field before it was typed. */
    private val lostPhrase = LostPhrase()
    /** Something to tell the user above the keyboard's state ("Nothing to delete."). */
    private var notice: Int? = null
    /** Why the last attempt failed; shown instead of the state until the next one. */
    private var error: Int? = null
    /** The failed dictation whose recording "Try again" sends; lives only while the user is in this field. */
    private var failed: Dictation? = null
    /** When the user tapped the mic while the server was working; a second tap cancels. */
    private var cancelAskedAt: Long? = null
    /** Listening started in a password field: nothing of it may show on the keyboard. */
    private var secret = false

    // Where the user is and where the current phrase was spoken, see SameField.
    private var box: FieldBox? = null
    private var cursor: CursorSpot? = null
    private var placeKnown = false
    private var phraseField: FieldState? = null
    /** The screen was rotated (or resized) during the phrase, so places can't be compared. */
    private var rotated = false
    /** The field restarted during a phrase; its text waits in [held] until it's clear which field this is. */
    private var checkingField = false
    private var held: Dictation.Outcome? = null
    private val fieldCheckTimeout = Runnable { finishFieldCheck() }
    /** The cursor jumped without a restart so far: scrolling, or a tap whose restart is still on its way. */
    private var jumping = false
    private val jumpTimeout = Runnable { deliverHeld() }

    private lateinit var status: TextView
    private lateinit var mic: ImageButton
    private lateinit var halo: View
    private lateinit var retry: TextView

    // The delete key repeats via a touch listener that still calls performClick() on release.
    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateInputView(): View {
        val ctx = this
        val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt() }
        val bg = getColor(R.color.ime_background)
        val surface = getColor(R.color.ime_surface)
        val text = getColor(R.color.ime_text)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(12), dp(10), dp(12), dp(12))
        }
        status = TextView(ctx).apply {
            setTextColor(text)
            textSize = 15f
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            minLines = 2
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val micBox = FrameLayout(ctx)
        halo = View(ctx).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(getColor(R.color.ime_accent)) }
            alpha = 0.18f
        }
        micBox.addView(halo, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
        mic = ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_mic)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(getColor(R.color.ime_accent)) }
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setOnClickListener { if (VoiceRecorder.hasPermission(ctx)) onMicTapped() else startActivity(MainActivity.allowMicIntent(ctx)) }
        }
        micBox.addView(mic, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
        retry = TextView(ctx).apply {
            setText(R.string.ime_try_again)
            setTextColor(text)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 2
            setAutoSizeTextTypeUniformWithConfiguration(8, 16, 1, TypedValue.COMPLEX_UNIT_SP)
            setPadding(dp(6), 0, dp(6), 0)
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(surface) }
            setOnClickListener { tryAgain() }
        }
        micBox.addView(retry, FrameLayout.LayoutParams(dp(88), dp(52), Gravity.END or Gravity.CENTER_VERTICAL))
        root.addView(micBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(124)))

        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val ripple = TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
        fun key(label: Int, desc: Int, weight: Float, action: () -> Unit, repeat: Boolean = false) = TextView(ctx).apply {
            setText(label)
            contentDescription = getString(desc)
            setTextColor(text)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            // Large font settings: shrink the label instead of cutting it off.
            setAutoSizeTextTypeUniformWithConfiguration(8, 16, 1, TypedValue.COMPLEX_UNIT_SP)
            isClickable = true
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(surface) }
            if (ripple != 0) foreground = getDrawable(ripple)
            if (repeat) RepeatListener(action).attach(this) else setOnClickListener { action() }
            row.addView(this, LinearLayout.LayoutParams(0, dp(52), weight).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
        key(R.string.ime_switch, R.string.ime_switch_desc, 1f, { switchBack() })
        key(R.string.ime_space, R.string.ime_space, 2.2f, { currentInputConnection?.commitText(" ", 1) })
        key(R.string.ime_delete, R.string.ime_delete_desc, 1f, { deleteBack() }, repeat = true)
        key(R.string.ime_enter, R.string.ime_enter_desc, 1f, { enter() })
        root.addView(row)
        // Edge-to-edge (Android 15+): keep the keys above the navigation bar.
        val basePad = root.paddingBottom
        root.setOnApplyWindowInsetsListener { v, insets ->
            val nav = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
                else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, basePad + nav)
            insets
        }
        // Android builds a new view after a rotation, also in the middle of a phrase.
        render()
        return root
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        box = null
        cursor = null
        placeKnown = false
        jumping = false
        currentInputConnection?.requestCursorUpdates(InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR)
    }

    override fun onUpdateCursorAnchorInfo(info: CursorAnchorInfo?) {
        super.onUpdateCursorAnchorInfo(info ?: return)
        val field = if (Build.VERSION.SDK_INT >= 33) info.editorBoundsInfo?.editorBounds?.let { RectF(it) } else null
        val x = info.insertionMarkerHorizontal
        // Right after a tap on another field, browsers report its cursor with the old field's box.
        if (field != null && !x.isNaN() && !field.contains(x, info.insertionMarkerTop) && !field.contains(x, info.insertionMarkerBottom)) {
            jumping = true
            return
        }
        jumping = false
        val points = floatArrayOf(x, info.insertionMarkerTop, x, info.insertionMarkerBottom)
        info.matrix.mapPoints(points)
        cursor = if (x.isNaN()) null else CursorSpot(points[0], points[1], points[3])
        field?.let { info.matrix.mapRect(it) }
        box = field?.let { FieldBox(it.left, it.top, it.right, it.bottom) }
        val first = !placeKnown
        placeKnown = true
        if (checkingField) finishFieldCheck()
        // The phrase began before the field's first report. Later ones may already be another field's.
        else if (first && !rotated) phraseField?.let { if (it.box == null && it.cursor == null) phraseField = it.copy(box = box, cursor = cursor) }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (restarting) {
            // The same field again, or another field of the same web page: Android doesn't say.
            if (phraseField != null) startFieldCheck()
            else if (phase == Phase.LISTENING && isPassword(info) && !secret) stopAll()
            return
        }
        // Leaving a field drops the failed recording, so this is the same field after a rotation.
        if (failed != null) { render(); return }
        continuous = true
        commits.clear()
        notice = null
        error = null
        lostPhrase.onFieldStarted(SystemClock.elapsedRealtime())
        // Passwords: listen only when asked to.
        if (phase == Phase.IDLE && !isPassword(info)) startListening() else render()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // Everything moves on the screen, so only the text can tell fields apart now.
        phraseField = phraseField?.copy(box = null, cursor = null)
        rotated = phraseField != null
        super.onConfigurationChanged(newConfig)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // The pending phrase must not land in another field, so it's dropped: say so in the next one.
        if (phraseInProgress) lostPhrase.lost(SystemClock.elapsedRealtime())
        stopAll()
        super.onFinishInputView(finishingInput)
    }

    private val phraseInProgress get() = phase == Phase.TRANSCRIBING || spoke || partial.isNotEmpty()

    private fun fieldState(): FieldState {
        val ic = currentInputConnection
        val before = ic?.getTextBeforeCursor(FIELD_CHARS, 0)
        val after = ic?.getTextAfterCursor(FIELD_CHARS, 0)
        val text = if (before == null || after == null) null else "$before$after"
        return FieldState(currentInputEditorInfo?.packageName, currentInputEditorInfo?.fieldId ?: 0, text,
            box.takeUnless { rotated }, cursor.takeUnless { rotated })
    }

    private fun startFieldCheck() {
        checkingField = true
        main.removeCallbacks(jumpTimeout)
        main.removeCallbacks(fieldCheckTimeout)
        val reportsPlace = phraseField?.let { it.box != null || it.cursor != null } == true
        if (placeKnown) finishFieldCheck()
        else main.postDelayed(fieldCheckTimeout, if (reportsPlace) PLACE_WAIT_MS else FIELD_CHECK_MS)
    }

    private fun finishFieldCheck() {
        main.removeCallbacks(fieldCheckTimeout)
        checkingField = false
        val then = phraseField
        if (then == null || SameField.isSame(then, fieldState())) {
            deliverHeld()
            return
        }
        if (failed != null && phase == Phase.IDLE) {
            // The user moved on after an error: the recording belongs to the other field.
            error = null
            stopAll()
            return
        }
        lostPhrase.lost(SystemClock.elapsedRealtime())
        stopAll()
        commits.clear()
        if (continuous && !isPassword(currentInputEditorInfo)) startListening()
    }

    private fun deliverHeld() {
        val outcome = held ?: return
        held = null
        dictation?.let { onOutcome(it, outcome, fieldChecked = true) }
    }

    private fun isPassword(info: EditorInfo?): Boolean {
        val type = info?.inputType ?: return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    override fun onDestroy() {
        stopAll()
        super.onDestroy()
    }

    private fun onMicTapped() {
        when (phase) {
            Phase.IDLE -> { continuous = true; notice = null; lostPhrase.clear(); startListening() }
            Phase.LISTENING -> { continuous = false; dictation?.stop() }
            // Asks first, so an impatient tap doesn't throw the words away.
            Phase.TRANSCRIBING -> {
                val now = SystemClock.elapsedRealtime()
                val asked = cancelAskedAt
                if (asked == null) {
                    continuous = false
                    cancelAskedAt = now
                    render()
                } else if (now - asked >= DOUBLE_TAP_MS) {
                    notice = R.string.ime_canceled
                    stopAll()
                }
            }
        }
    }

    private fun startListening() {
        error = null
        if (!VoiceRecorder.hasPermission(this)) {
            fail(R.string.mic_permission_needed)
            return
        }
        clearPhrase()
        secret = isPassword(currentInputEditorInfo)
        val d = Dictation(this, silenceMs = 1_200, maxDurationMs = 120_000, keepFailed = !secret)
        dictation = d
        setPhase(Phase.LISTENING)
        val showText = !secret
        thread(name = "parley-ime") {
            val outcome = d.run(object : Dictation.Listener {
                override fun onSpeechStart() = main.post { if (dictation === d) onSpoke() }.let {}
                override fun onLevel(db: Float) = main.post { setLevel(((db - 30f) / 40f).coerceIn(0f, 1f)) }.let {}
                override fun onTranscribing() = main.post {
                    if (dictation === d) { if (!spoke) onSpoke(); setPhase(Phase.TRANSCRIBING) }
                }.let {}
                override fun onPartial(text: String, clipped: Boolean) = main.post {
                    if (dictation === d) showPartial(PartialSchedule.preview(text, 90, clipped))
                }.let {}
            }, partials = showText, wantsLastPart = ::mayEndWithCommand)
            main.post { onOutcome(d, outcome) }
        }
    }

    private fun mayEndWithCommand(text: String) =
        parley.settings.load().voiceCommands && VoiceCommands.mayEndWithCommand(text)

    /** Sends the recording of the failed dictation again. */
    private fun tryAgain() {
        val d = failed ?: return
        if (phase != Phase.IDLE || checkingField) return
        failed = null
        error = null
        dictation = d
        spoke = true
        setPhase(Phase.TRANSCRIBING)
        thread(name = "parley-ime-retry") {
            val outcome = d.retry(::mayEndWithCommand)
            main.post { onOutcome(d, outcome) }
        }
    }

    /** The user said something: remember in which field. */
    private fun onSpoke() {
        spoke = true
        phraseField = fieldState()
    }

    private fun onOutcome(d: Dictation, outcome: Dictation.Outcome, fieldChecked: Boolean = false) {
        if (dictation !== d) return
        if (checkingField) { held = outcome; return }
        val field = phraseField
        if (!fieldChecked && outcome is Dictation.Outcome.Text && field != null && (jumping && !rotated || !SameField.isSame(field, fieldState()))) {
            // The user may have just tapped another field: give its restart a moment to arrive.
            held = outcome
            main.postDelayed(jumpTimeout, FIELD_CHECK_MS)
            return
        }
        val spoken = spoke
        val spokenIn = phraseField
        dictation = null
        notice = null
        clearPhrase()
        setPhase(Phase.IDLE)
        when (outcome) {
            is Dictation.Outcome.Text -> {
                val ic = currentInputConnection
                if (ic == null) {
                    lostPhrase.lost(SystemClock.elapsedRealtime())
                    render()
                    return
                }
                lostPhrase.clear()
                val commands = parley.settings.load().voiceCommands
                val r = if (commands) VoiceCommands.parse(outcome.text, outcome.lastPart) else VoiceCommands.Result(outcome.text)
                when (r.action) {
                    VoiceCommands.Action.DELETE_PREVIOUS -> if (!deletePrevious(ic)) notice = R.string.ime_nothing_to_delete
                    VoiceCommands.Action.SEND -> { commits.clear(); send() }
                    VoiceCommands.Action.NONE -> type(ic, r, spokenMark = r != VoiceCommands.Result(outcome.text.trim()))
                }
                if (continuous && !secret) startListening() else render()
            }
            Dictation.Outcome.NoSpeech -> {
                // After a tap on Stop in silence there's nothing to explain.
                if (spoken || continuous) notice = R.string.heard_nothing
                render()
            }
            Dictation.Outcome.Cancelled -> {}
            is Dictation.Outcome.Failed -> {
                if (d.canRetry) { failed = d; phraseField = spokenIn }
                fail(outcome.error.message)
            }
        }
    }

    /** Types an utterance at the cursor and remembers it for "delete that". */
    private fun type(ic: InputConnection, r: VoiceCommands.Result, spokenMark: Boolean) {
        val before = ic.getTextBeforeCursor(64, 0)
        val replaced = if (ic.getSelectedText(0).isNullOrEmpty()) TextJoin.replacedByMark(before, r.text) else ""
        val text = when {
            r.text.isEmpty() -> ""
            replaced.isNotEmpty() -> r.text
            else -> {
                // Before a line break the sentence ends here, whatever comes after.
                val after = if (r.breaks.isEmpty()) ic.getTextAfterCursor(64, 0) else null
                TextJoin.join(before, r.text, after, keepMark = spokenMark)
            }
        }
        val typed = text + r.breaks
        if (typed.isEmpty()) return
        ic.beginBatchEdit()
        if (replaced.isNotEmpty()) ic.deleteSurroundingText(replaced.length, 0)
        ic.commitText(typed, 1)
        ic.endBatchEdit()
        commits.addLast(Commit(typed, replaced))
        if (commits.size > MAX_UNDO) commits.removeFirst()
    }

    private fun stopAll() {
        dictation?.cancel()
        dictation = null
        clearPhrase()
        setPhase(Phase.IDLE)
    }

    /** Forgets the utterance in progress (not the notice about it). */
    private fun clearPhrase() {
        partial = ""
        spoke = false
        phraseField = null
        failed = null
        rotated = false
        checkingField = false
        held = null
        cancelAskedAt = null
        main.removeCallbacks(fieldCheckTimeout)
        main.removeCallbacks(jumpTimeout)
    }

    /**
     * Removes what the previous utterance typed, if the text before the cursor is still exactly
     * that; false when there is nothing to remove.
     */
    private fun deletePrevious(ic: InputConnection): Boolean {
        val last = commits.removeLastOrNull() ?: return false
        val before = ic.getTextBeforeCursor(last.typed.length, 0)?.toString()
        if (before != last.typed || !ic.getSelectedText(0).isNullOrEmpty()) {
            commits.clear() // The user edited or moved the cursor: don't guess.
            return false
        }
        ic.beginBatchEdit()
        ic.deleteSurroundingText(last.typed.length, 0)
        if (last.replaced.isNotEmpty()) ic.commitText(last.replaced, 1)
        ic.endBatchEdit()
        return true
    }

    private fun showPartial(text: String) {
        if (text.isEmpty()) return
        partial = text
        render()
    }

    private fun fail(message: Int) {
        error = message
        render()
    }

    private fun setPhase(p: Phase) {
        phase = p
        render()
    }

    /** Draws the state; called after every change and for a new view. */
    private fun render() {
        if (!::mic.isInitialized) return
        val listening = phase == Phase.LISTENING
        val color = getColor(if (listening) R.color.ime_listening else R.color.ime_accent)
        (mic.background as? GradientDrawable)?.setColor(color)
        (halo.background as? GradientDrawable)?.setColor(color)
        mic.contentDescription = getString(
            when (phase) {
                Phase.IDLE -> R.string.ime_mic_start
                Phase.LISTENING -> R.string.ime_mic_stop
                Phase.TRANSCRIBING -> R.string.ime_mic_cancel
            },
        )
        if (!listening) setLevel(0f)
        retry.visibility = if (phase == Phase.IDLE && failed != null) View.VISIBLE else View.GONE

        // Keep the live text on screen until the final text is typed.
        val live = phase != Phase.IDLE && partial.isNotEmpty() && cancelAskedAt == null
        val text = if (live) partial else stateText()
        // Screen readers announce each new state, but not every step of the live text: they would
        // talk over the user.
        status.accessibilityLiveRegion = if (live) View.ACCESSIBILITY_LIVE_REGION_NONE else View.ACCESSIBILITY_LIVE_REGION_POLITE
        status.maxLines = if (live) 2 else 4
        if (status.text.toString() != text) status.text = text

        if (phase == Phase.IDLE && error == R.string.mic_permission_needed) {
            status.setOnClickListener {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } else {
            status.setOnClickListener(null)
            status.isClickable = false
        }
    }

    private fun stateText(): String {
        val first = notice
        return when (phase) {
            Phase.TRANSCRIBING -> getString(if (cancelAskedAt != null) R.string.ime_tap_to_cancel else R.string.transcribing)
            Phase.LISTENING -> when {
                lostPhrase.pending -> getString(R.string.ime_phrase_lost_listening)
                first != null -> getString(R.string.ime_notice, getString(first), getString(R.string.listening))
                else -> getString(R.string.listening)
            }
            Phase.IDLE -> when {
                error != null -> getString(error ?: 0)
                lostPhrase.pending -> getString(R.string.ime_phrase_lost_idle)
                first != null -> getString(R.string.ime_notice, getString(first), getString(R.string.tap_to_speak))
                else -> getString(R.string.tap_to_speak)
            }
        }
    }

    private fun setLevel(level: Float) {
        val s = 0.8f + level * 0.45f
        halo.scaleX = s; halo.scaleY = s
    }

    private fun deleteBack() {
        val ic = currentInputConnection ?: return
        if (!ic.getSelectedText(0).isNullOrEmpty()) { ic.commitText("", 1); return }
        val before = ic.getTextBeforeCursor(64, 0) ?: ""
        ic.deleteSurroundingText(TextJoin.lastCharLength(before), 0)
    }

    private fun enter() {
        val ei = currentInputEditorInfo
        val action = ei?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnter = (ei?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (!noEnter && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    /**
     * "send": the field's own action (Send, Go, Search...), even in chat fields that ask for a
     * plain Enter key (IME_FLAG_NO_ENTER_ACTION) so the Enter key can add lines; else Enter.
     */
    private fun send() {
        val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun switchBack() {
        stopAll()
        val switched = if (Build.VERSION.SDK_INT >= 28) switchToPreviousInputMethod() else false
        if (!switched) {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.showInputMethodPicker()
        }
    }

    /** What an utterance typed, and the mark it replaced ("Hello." + "question mark"). */
    private class Commit(val typed: String, val replaced: String)

    private companion object {
        const val MAX_UNDO = 20
        /** Text compared to recognize a field, on each side of the cursor. */
        const val FIELD_CHARS = 500
        /** How long to wait for a restarted field to say where it is. */
        const val FIELD_CHECK_MS = 600L
        /** The same for an app that has reported places before: a slow phone can take a while. */
        const val PLACE_WAIT_MS = 3_000L
        const val DOUBLE_TAP_MS = 400L
    }

    /** Repeats an action while a key is held (delete); a screen reader's click runs it once. */
    private inner class RepeatListener(private val action: () -> Unit) : View.OnTouchListener {
        private var touching = false
        private val tick = object : Runnable {
            override fun run() { action(); main.postDelayed(this, 60) }
        }

        @SuppressLint("ClickableViewAccessibility")
        fun attach(v: View) {
            v.setOnTouchListener(this)
            v.setOnClickListener { if (!touching) action() }
        }

        override fun onTouch(v: View, e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true; touching = true; action(); main.postDelayed(tick, 400)
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    main.removeCallbacks(tick)
                    if (e.actionMasked == android.view.MotionEvent.ACTION_UP) v.performClick()
                    touching = false
                }
            }
            return true
        }
    }
}
