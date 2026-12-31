package com.fearmikey.parley.tts

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * Disk LRU of synthesized phrases (mono 16-bit PCM + sample rate), so repeated prompts such as
 * "In 300 feet, turn left" play instantly and keep working when the server is unreachable.
 * Only short phrases are cached ([MAX_TEXT_CHARS]); long messages are not kept on disk.
 */
class TtsCache(private val dir: File, private val maxBytes: Long) {

    class Entry(val sampleRate: Int, val pcm: ByteArray)

    /** Key for already-normalized [text]; whitespace and a trailing period don't matter ([canonical]). */
    fun key(model: String, voice: String, speed: Float, text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update("$model\u0000$voice\u0000${"%.2f".format(java.util.Locale.ROOT, speed)}\u0000${canonical(text)}".toByteArray())
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun get(key: String): Entry? {
        val f = File(dir, "$key.pcm")
        if (!f.isFile) return null
        return runCatching {
            DataInputStream(f.inputStream().buffered()).use { inp ->
                if (inp.readInt() != MAGIC) return null
                val rate = inp.readInt()
                val pcm = inp.readBytes()
                f.setLastModified(System.currentTimeMillis())
                Entry(rate, pcm)
            }
        }.getOrNull()
    }

    fun contains(key: String): Boolean = File(dir, "$key.pcm").isFile

    @Synchronized
    fun put(key: String, entry: Entry) {
        if (entry.pcm.isEmpty()) return
        dir.mkdirs()
        val tmp = File(dir, "$key.tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC); out.writeInt(entry.sampleRate); out.write(entry.pcm)
        }
        tmp.renameTo(File(dir, "$key.pcm"))
        trim()
    }

    @Synchronized
    fun trim() {
        val files = dir.listFiles { f -> f.name.endsWith(".pcm") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= maxBytes) break
            total -= f.length()
            f.delete()
        }
    }

    fun sizeBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    @Synchronized
    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    companion object {
        const val MAX_TEXT_CHARS = 300
        private const val MAGIC = 0x50524c59 // "PRLY"

        fun cacheable(text: String) = text.isNotBlank() && text.length <= MAX_TEXT_CHARS

        /** Collapses whitespace and drops one trailing period, so "Turn left." and "Turn left" share audio. */
        fun canonical(text: String): String = text.trim().replace(Regex("\\s+"), " ").removeSuffix(".").trimEnd()
    }
}
