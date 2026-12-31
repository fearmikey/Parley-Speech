package com.fearmikey.parley.ui

import kotlin.math.roundToInt

// Screen decisions without Android imports (JVM-tested).

/** The speed slider's 0.05 steps: the step nearest to where the thumb is. */
fun snapSpeed(v: Float): Float = (v * 20).roundToInt() / 20f

/**
 * How much room the text has: the width in dp divided by the font scale, so a large font and a
 * larger display size count the same way as a narrower phone.
 */
object TextRoom {
    /** Below this, a status or button next to a title squeezes it into broken words: put it above or below. */
    const val STACK_BELOW = 260f
    /** Below this, even the round icon next to a title takes too much width. */
    const val TIGHT_BELOW = 200f

    fun stacked(widthDp: Float, fontScale: Float) = widthDp / fontScale < STACK_BELOW
    fun tight(widthDp: Float, fontScale: Float) = widthDp / fontScale < TIGHT_BELOW

    /** Whether [count] equal segments of [totalPx] can each show the widest label ([padPx] = both sides). */
    fun segmentsFit(totalPx: Int, count: Int, widestLabelPx: Int, padPx: Int) = count * (widestLabelPx + padPx) <= totalPx
}

/** Where an unfinished setup guide opens, so visiting Android's settings doesn't restart it. */
object GuideStart {
    /** The page the user was on, for as long as the app's process lives. */
    @Volatile var lastStep: Int? = null

    fun step(last: Int?, urlTyped: Boolean, connected: Boolean, micAllowed: Boolean): Int = when {
        last != null -> last
        connected && micAllowed -> GUIDE_EVERYWHERE
        connected -> GUIDE_PERMISSIONS
        urlTyped -> GUIDE_SERVER
        else -> GUIDE_WELCOME
    }
}
