package com.fearmikey.parley.ime

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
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
    /** What each recent utterance typed, newest last, for "delete that". */
    private val commits = ArrayDeque<String>()
    /** A phrase dropped because the user left its field before it was typed. */
    private val lostPhrase = LostPhrase()

    private lateinit var status: TextView
    private lateinit var mic: ImageButton
    private lateinit var halo: View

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
            setText(R.string.tap_to_speak)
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
            contentDescription = getString(R.string.ime_mic)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(getColor(R.color.ime_accent)) }
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setOnClickListener { if (VoiceRecorder.hasPermission(ctx)) onMicTapped() else startActivity(MainActivity.allowMicIntent(ctx)) }
        }
        micBox.addView(mic, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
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
            isClickable = true
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(surface) }
            if (ripple != 0) foreground = getDrawable(ripple)
            if (repeat) setOnTouchListener(RepeatListener(action)) else setOnClickListener { action() }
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
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        continuous = true
        if (!restarting) {
            commits.clear()
            lostPhrase.onFieldStarted(SystemClock.elapsedRealtime())
        }
        if (!restarting && phase == Phase.IDLE) startListening()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // The pending phrase must not land in another field, so it's dropped: say so in the next one.
        if (phase == Phase.TRANSCRIBING || partial.isNotEmpty()) lostPhrase.lost(SystemClock.elapsedRealtime())
        stopAll()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        stopAll()
        super.onDestroy()
    }

    private fun onMicTapped() {
        when (phase) {
            Phase.IDLE -> { continuous = true; lostPhrase.clear(); startListening() }
            Phase.LISTENING -> { continuous = false; dictation?.stop() }
            Phase.TRANSCRIBING -> continuous = false
        }
    }

    private fun startListening() {
        if (!VoiceRecorder.hasPermission(this)) {
            show(R.string.mic_permission_needed)
            status.setOnClickListener {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        status.setOnClickListener(null)
        val d = Dictation(this, silenceMs = 1_200, maxDurationMs = 120_000)
        dictation = d
        partial = ""
        setPhase(Phase.LISTENING)
        thread(name = "parley-ime") {
            val outcome = d.run(object : Dictation.Listener {
                override fun onLevel(db: Float) = main.post { setLevel(((db - 30f) / 40f).coerceIn(0f, 1f)) }.let {}
                override fun onTranscribing() = main.post { if (dictation === d) setPhase(Phase.TRANSCRIBING) }.let {}
                override fun onPartial(text: String, clipped: Boolean) = main.post {
                    if (dictation === d) showPartial(PartialSchedule.preview(text, 90, clipped))
                }.let {}
            }, partials = true)
            main.post { onOutcome(d, outcome) }
        }
    }

    private fun onOutcome(d: Dictation, outcome: Dictation.Outcome) {
        if (dictation !== d) return
        dictation = null
        setPhase(Phase.IDLE)
        when (outcome) {
            is Dictation.Outcome.Text -> {
                lostPhrase.clear()
                val ic = currentInputConnection ?: return
                val r = if (parley.settings.load().voiceCommands) VoiceCommands.parse(outcome.text)
                    else VoiceCommands.Result(outcome.text)
                when (r.action) {
                    VoiceCommands.Action.DELETE_PREVIOUS -> deletePrevious(ic)
                    VoiceCommands.Action.SEND -> { commits.clear(); send() }
                    VoiceCommands.Action.NONE -> {
                        val typed = (if (r.text.isEmpty()) "" else TextJoin.join(ic.getTextBeforeCursor(64, 0), r.text)) + r.breaks
                        if (typed.isNotEmpty()) {
                            ic.commitText(typed, 1)
                            commits.addLast(typed)
                            if (commits.size > MAX_UNDO) commits.removeFirst()
                        }
                    }
                }
                if (continuous) startListening()
            }
            Dictation.Outcome.NoSpeech -> show(idleText())
            Dictation.Outcome.Cancelled -> {}
            is Dictation.Outcome.Failed -> show(
                when (outcome.error) {
                    Dictation.Error.NOT_CONFIGURED -> R.string.not_configured
                    Dictation.Error.NO_PERMISSION -> R.string.mic_permission_needed
                    Dictation.Error.NETWORK -> R.string.error_network
                    else -> R.string.error_server
                },
            )
        }
    }

    private fun stopAll() {
        dictation?.cancel()
        dictation = null
        if (::mic.isInitialized) setPhase(Phase.IDLE)
    }

    /** Removes what the previous utterance typed, if the text before the cursor is still exactly that. */
    private fun deletePrevious(ic: android.view.inputmethod.InputConnection) {
        val last = commits.removeLastOrNull() ?: return
        val before = ic.getTextBeforeCursor(last.length, 0)?.toString()
        if (before == last && ic.getSelectedText(0).isNullOrEmpty()) ic.deleteSurroundingText(last.length, 0)
        else commits.clear() // The user edited or moved the cursor: don't guess.
    }

    private fun showPartial(text: String) {
        partial = text
        if (::status.isInitialized && text.isNotEmpty() && (phase == Phase.LISTENING || phase == Phase.TRANSCRIBING)) {
            status.text = text
        }
    }

    private fun setPhase(p: Phase) {
        phase = p
        if (!::mic.isInitialized) return
        val color = getColor(if (p == Phase.LISTENING) R.color.ime_listening else R.color.ime_accent)
        (mic.background as? GradientDrawable)?.setColor(color)
        (halo.background as? GradientDrawable)?.setColor(color)
        mic.isEnabled = true
        when (p) {
            Phase.IDLE -> { partial = ""; status.setText(idleText()); setLevel(0f) }
            Phase.LISTENING -> when {
                partial.isNotEmpty() -> status.text = partial
                lostPhrase.pending -> status.setText(R.string.ime_phrase_lost_listening)
                else -> status.setText(R.string.listening)
            }
            // Keep the live text on screen until the final text is typed.
            Phase.TRANSCRIBING -> { if (partial.isEmpty()) status.setText(R.string.transcribing); setLevel(0f) }
        }
    }

    private fun idleText() = if (lostPhrase.pending) R.string.ime_phrase_lost_idle else R.string.tap_to_speak

    private fun setLevel(level: Float) {
        val s = 0.8f + level * 0.45f
        halo.scaleX = s; halo.scaleY = s
    }

    private fun show(msg: Int) { if (::status.isInitialized) status.setText(msg) }

    private fun deleteBack() {
        val ic = currentInputConnection ?: return
        if (ic.getSelectedText(0).isNullOrEmpty()) ic.deleteSurroundingText(1, 0) else ic.commitText("", 1)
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

    private companion object {
        const val MAX_UNDO = 20
    }

    /** Repeats an action while a key is held (delete). */
    private inner class RepeatListener(private val action: () -> Unit) : View.OnTouchListener {
        private val tick = object : Runnable {
            override fun run() { action(); main.postDelayed(this, 60) }
        }
        override fun onTouch(v: View, e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { v.isPressed = true; action(); main.postDelayed(tick, 400) }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false; main.removeCallbacks(tick); if (e.actionMasked == android.view.MotionEvent.ACTION_UP) v.performClick()
                }
            }
            return true
        }
    }
}
