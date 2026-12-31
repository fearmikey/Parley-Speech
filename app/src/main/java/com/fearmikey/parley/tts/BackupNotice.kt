package com.fearmikey.parley.tts

import com.fearmikey.parley.R
import com.fearmikey.parley.net.NotSpeechServerException
import com.fearmikey.parley.net.ServerException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Why the backup voice spoke although the server is there. */
enum class BackupReason(val text: Int) {
    KEY_REFUSED(R.string.backup_because_key),
    SERVER_ERROR(R.string.backup_because_error),
    SLOW(R.string.backup_because_slow),
    NOT_SPEECH(R.string.backup_because_not_speech);

    companion object {
        /** Null when the server just can't be reached: that's what the backup voice is for, so no notice. */
        fun of(e: Throwable): BackupReason? = when {
            e is SlowServerException -> SLOW
            e is ServerException && (e.code == 401 || e.code == 403) -> KEY_REFUSED
            Failures.isGateway(e) -> null
            e is ServerException -> SERVER_ERROR
            e is NotSpeechServerException -> NOT_SPEECH
            else -> null
        }
    }
}

/**
 * Tells the user that the backup voice is covering for a server problem, so a bad key doesn't stay
 * hidden (pure, JVM-tested). The home screen shows [current] until the server speaks again or the
 * user closes it, and the voice says the reason when it's [due]. In memory only.
 */
object BackupNotice {
    const val REPEAT_MS = 60 * 60 * 1000L

    private val _current = MutableStateFlow<BackupReason?>(null)
    val current: StateFlow<BackupReason?> = _current.asStateFlow()

    private var lastSaid: BackupReason? = null
    private var lastSaidAt = 0L

    fun show(reason: BackupReason) { _current.value = reason }

    /** At once for a new reason, then at most every [REPEAT_MS]: maps speak several times a minute. */
    @Synchronized
    fun due(reason: BackupReason, now: Long): Boolean = reason != lastSaid || now - lastSaidAt !in 0 until REPEAT_MS

    @Synchronized
    fun said(reason: BackupReason, now: Long) {
        lastSaid = reason
        lastSaidAt = now
    }

    /** The server spoke again. */
    fun solved() { _current.value = null }

    /** New address or key: whatever goes wrong next is news. */
    @Synchronized
    fun settingsChanged() {
        _current.value = null
        lastSaid = null
    }

    /** The user closed the card; it's back when the backup voice has to speak again. */
    fun dismiss() { _current.value = null }
}
