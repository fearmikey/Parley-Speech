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
 * user closes it; [report] says whether to show a toast as well: at once for a new reason, then at
 * most every [REPEAT_MS], since maps speak several times a minute. In memory only.
 */
object BackupNotice {
    const val REPEAT_MS = 10 * 60 * 1000L

    private val _current = MutableStateFlow<BackupReason?>(null)
    val current: StateFlow<BackupReason?> = _current.asStateFlow()

    private var toasted: BackupReason? = null
    private var toastedAt = 0L

    @Synchronized
    fun report(reason: BackupReason, now: Long): Boolean {
        _current.value = reason
        if (reason == toasted && now - toastedAt in 0 until REPEAT_MS) return false
        toasted = reason
        toastedAt = now
        return true
    }

    /** The server spoke again. */
    fun solved() { _current.value = null }

    /** New address or key: whatever goes wrong next is news. */
    @Synchronized
    fun settingsChanged() {
        _current.value = null
        toasted = null
    }

    /** The user closed the notice; the same reason stays quiet until it's due again. */
    fun dismiss() { _current.value = null }
}
