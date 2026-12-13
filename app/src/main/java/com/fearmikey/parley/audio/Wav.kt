package com.fearmikey.parley.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 16-bit PCM WAV helpers (pure, JVM-tested). */
object Wav {
    fun encode(pcm: ByteArray, sampleRate: Int, channels: Int = 1): ByteArray {
        val byteRate = sampleRate * channels * 2
        val b = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort())
        b.putInt(sampleRate).putInt(byteRate).putShort((channels * 2).toShort()).putShort(16)
        b.put("data".toByteArray()).putInt(pcm.size).put(pcm)
        return b.array()
    }

    data class Info(val sampleRate: Int, val channels: Int, val bitsPerSample: Int, val dataOffset: Int, val dataSize: Int)

    /** Parses a RIFF/WAVE header; tolerates streaming headers whose sizes are 0 or 0xFFFFFFFF. */
    fun parse(bytes: ByteArray): Info? {
        if (bytes.size < 12) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
        var pos = 12
        var rate = 0; var ch = 0; var bits = 0; var fmt = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val size = b.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt " && body + 16 <= bytes.size) {
                fmt = b.getShort(body).toInt() and 0xffff
                ch = b.getShort(body + 2).toInt()
                rate = b.getInt(body + 4)
                bits = b.getShort(body + 14).toInt()
            } else if (id == "data") {
                if (rate == 0 || (fmt != 1 && fmt != 0xFFFE)) return null
                val avail = bytes.size - body
                val ds = if (size <= 0 || size > avail) avail else size
                return Info(rate, ch, bits, body, ds)
            }
            if (size < 0) return null
            pos = body + size + (size and 1)
        }
        return null
    }

    /** Mixes interleaved 16-bit PCM down to mono. */
    fun toMono(pcm: ByteArray, channels: Int): ByteArray {
        if (channels <= 1) return pcm
        val frames = pcm.size / (2 * channels)
        val out = ByteArray(frames * 2)
        for (f in 0 until frames) {
            var sum = 0
            for (c in 0 until channels) {
                val i = (f * channels + c) * 2
                sum += (pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)
            }
            val s = sum / channels
            out[f * 2] = s.toByte()
            out[f * 2 + 1] = (s shr 8).toByte()
        }
        return out
    }

    /** Linear-interpolation resample of mono 16-bit PCM (used when a backup voice's rate differs). */
    fun resample(pcm: ByteArray, from: Int, to: Int): ByteArray {
        if (from == to || from <= 0 || to <= 0) return pcm
        val n = pcm.size / 2
        if (n == 0) return ByteArray(0)
        val outN = ((n.toLong() * to) / from).toInt().coerceAtLeast(1)
        val out = ByteArray(outN * 2)
        fun sample(i: Int): Int = (pcm[i * 2].toInt() and 0xff) or (pcm[i * 2 + 1].toInt() shl 8)
        for (j in 0 until outN) {
            val pos = j.toDouble() * from / to
            val i = pos.toInt().coerceAtMost(n - 1)
            val frac = pos - i
            val a = sample(i)
            val b = sample(minOf(i + 1, n - 1))
            val v = (a + (b - a) * frac).toInt().coerceIn(-32768, 32767)
            out[j * 2] = v.toByte()
            out[j * 2 + 1] = (v shr 8).toByte()
        }
        return out
    }
}
