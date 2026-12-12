package com.fearmikey.parley.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WavTest {
    @Test fun roundTrip() {
        val pcm = ByteArray(100) { it.toByte() }
        val info = Wav.parse(Wav.encode(pcm, 16000))!!
        assertEquals(16000, info.sampleRate)
        assertEquals(1, info.channels)
        assertEquals(44, info.dataOffset)
        assertEquals(100, info.dataSize)
    }

    @Test fun streamingHeaderWithUnknownSize() {
        val wav = Wav.encode(ByteArray(10), 24000)
        // streaming servers write 0xFFFFFFFF as the data size
        wav[40] = -1; wav[41] = -1; wav[42] = -1; wav[43] = -1
        assertEquals(10, Wav.parse(wav)!!.dataSize)
    }

    @Test fun notWav() { assertNull(Wav.parse("ID3hello world!".toByteArray())) }

    @Test fun stereoToMono() {
        // L=100, R=300 -> 200 ; L=-2, R=-4 -> -3
        val st = byteArrayOf(100, 0, 44, 1, -2, -1, -4, -1)
        assertArrayEquals(byteArrayOf(-56, 0, -3, -1), Wav.toMono(st, 2))
    }
}
