package com.fearmikey.parley.tts

import android.speech.tts.SynthesisCallback

/**
 * Ends a request with an error the calling app really gets. Android only stores the code passed to
 * error(); it delivers it in done(), which it calls itself only when start() was called. An error
 * before any audio therefore needs done(), or the app waits forever.
 */
fun SynthesisCallback.fail(code: Int) {
    error(code)
    if (!hasStarted()) done()
}
