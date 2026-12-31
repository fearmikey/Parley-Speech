package com.fearmikey.parley.ime

import kotlin.math.abs

/** Screen position of a text field. */
data class FieldBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Screen position of the text cursor. */
data class CursorSpot(val x: Float, val top: Float, val bottom: Float)

/** What the keyboard knows about the field it types into. */
data class FieldState(
    val app: String?,
    val viewId: Int,
    /** The text around the cursor, null when the app doesn't say. */
    val text: String?,
    val box: FieldBox? = null,
    val cursor: CursorSpot? = null,
)

/**
 * Tells whether the keyboard is still in the field where a phrase was spoken (pure, JVM-tested).
 *
 * Android calls it "restarting" both when an app refreshes the field the user is in and when the
 * user moves to another field of the same web page (or Compose screen), and describes both fields
 * the same way. The phrase must be typed in the first case and must not land in the second, so
 * this compares the text and the place on the screen.
 */
object SameField {
    private const val SLACK = 4f

    /** Text at least this long is unlikely to be the same in two fields. */
    private const val TELLING_CHARS = 3

    fun isSame(then: FieldState, now: FieldState): Boolean {
        if (then.app != now.app || then.viewId != now.viewId) return false
        val sameText = then.text != null && then.text == now.text
        if (then.box != null && now.box != null) {
            // The page may have scrolled, which only moves the field up or down.
            if (sameText && now.text.orEmpty().length >= TELLING_CHARS) return sideMatches(then.box, now.box)
            // A field can grow or shrink with its text, so one corner is enough.
            return sideMatches(then.box, now.box) &&
                (near(then.box.top, now.box.top) || near(then.box.bottom, now.box.bottom))
        }
        if (sameText && now.text.orEmpty().length >= TELLING_CHARS) return true
        // This app reports places, so without one now there is nothing to say it's the same field.
        if ((then.box != null || then.cursor != null) && now.box == null && now.cursor == null) return false
        if (then.cursor != null && now.cursor != null) {
            val sameLine = abs(then.cursor.top - now.cursor.top) <= (then.cursor.bottom - then.cursor.top).coerceAtLeast(SLACK) / 2
            return sameLine && (!sameText || near(then.cursor.x, now.cursor.x))
        }
        // Nothing but the text to go by: only a clear change means another field.
        if (then.text == null || now.text == null || sameText) return true
        return then.text.isNotEmpty() && now.text.contains(then.text) ||
            now.text.isNotEmpty() && then.text.contains(now.text)
    }

    private fun sideMatches(a: FieldBox, b: FieldBox) = near(a.left, b.left) || near(a.right, b.right)
    private fun near(a: Float, b: Float) = abs(a - b) <= SLACK
}
