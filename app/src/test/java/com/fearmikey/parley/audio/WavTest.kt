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

    @Test fun resampleChangesLengthAndKeepsLevel() {
        val pcm = ByteArray(2000) { if (it % 2 == 0) 0x10 else 0x01 } // constant 0x0110
        val up = Wav.resample(pcm, 16000, 24000)
        org.junit.Assert.assertEquals(1500 * 2, up.size)
        org.junit.Assert.assertTrue(up.withIndex().all { (i, b) -> b == (if (i % 2 == 0) 0x10 else 0x01).toByte() })
        org.junit.Assert.assertEquals(500 * 2, Wav.resample(pcm, 22050, 11025).size)
        org.junit.Assert.assertSame(pcm, Wav.resample(pcm, 24000, 24000))
    }
}
