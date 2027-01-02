package com.fearmikey.parley.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiLogicTest {
    @Test fun `every speed step keeps its own value`() {
        for (i in 10..40) assertEquals(i / 20f, snapSpeed(i / 20f), 0.0001f)
    }

    @Test fun `the slider lands on the nearest step`() {
        assertEquals(1.05f, snapSpeed(1.04f), 0.0001f)
        assertEquals(1.00f, snapSpeed(1.02f), 0.0001f)
        assertEquals(1.30f, snapSpeed(1.299f), 0.0001f)
        assertEquals(2.00f, snapSpeed(1.99f), 0.0001f)
        assertEquals(0.50f, snapSpeed(0.5f), 0.0001f)
    }

    @Test fun `normal font on a normal phone keeps the side by side layout`() {
        assertFalse(TextRoom.stacked(360f, 1.0f))
        assertFalse(TextRoom.stacked(360f, 1.3f))
        assertFalse(TextRoom.stacked(313f, 1.0f))
        assertFalse(TextRoom.tight(360f, 1.3f))
    }

    @Test fun `large font stacks, also with a larger display size`() {
        assertTrue(TextRoom.stacked(360f, 1.5f))
        assertTrue(TextRoom.stacked(313f, 1.3f))
        assertTrue(TextRoom.tight(360f, 2.0f))
        assertTrue(TextRoom.tight(313f, 2.0f))
        assertFalse(TextRoom.tight(720f, 2.0f)) // landscape has room
    }

    @Test fun `segments fit only when the widest label does`() {
        // 312 dp at density 2: "Open WebUI" is 158 px at font 1.0 and about 316 px at 2.0.
        assertTrue(TextRoom.segmentsFit(624, 3, 158, 48))
        assertFalse(TextRoom.segmentsFit(624, 3, 316, 48))
    }

    @Test fun `guide returns to the page the user left`() {
        assertEquals(GUIDE_EVERYWHERE, GuideStart.step(GUIDE_EVERYWHERE, urlTyped = false, connected = false, micAllowed = false))
        assertEquals(GUIDE_WELCOME, GuideStart.step(GUIDE_WELCOME, urlTyped = true, connected = true, micAllowed = true))
    }

    @Test fun `without a remembered page the guide goes on from what is done`() {
        assertEquals(GUIDE_WELCOME, GuideStart.step(null, urlTyped = false, connected = false, micAllowed = false))
        assertEquals(GUIDE_SERVER, GuideStart.step(null, urlTyped = true, connected = false, micAllowed = false))
        assertEquals(GUIDE_PHRASES, GuideStart.step(null, urlTyped = true, connected = true, micAllowed = false))
        assertEquals(GUIDE_EVERYWHERE, GuideStart.step(null, urlTyped = true, connected = true, micAllowed = true))
    }

    @Test fun `the guide offers navigation phrases only when the server answers`() {
        assertEquals(GUIDE_PHRASES, guideNext(GUIDE_SERVER, serverGood = true))
        assertEquals(GUIDE_PERMISSIONS, guideNext(GUIDE_SERVER, serverGood = false))
        assertEquals(GUIDE_PHRASES, guideBack(GUIDE_PERMISSIONS, serverGood = true))
        assertEquals(GUIDE_SERVER, guideBack(GUIDE_PERMISSIONS, serverGood = false))
    }

    @Test fun `the other guide pages follow each other`() {
        for (good in listOf(true, false)) {
            assertEquals(GUIDE_SERVER, guideNext(GUIDE_WELCOME, good))
            assertEquals(GUIDE_PERMISSIONS, guideNext(GUIDE_PHRASES, good))
            assertEquals(GUIDE_EVERYWHERE, guideNext(GUIDE_PERMISSIONS, good))
            assertEquals(GUIDE_PERMISSIONS, guideBack(GUIDE_EVERYWHERE, good))
            assertEquals(GUIDE_SERVER, guideBack(GUIDE_PHRASES, good))
            assertEquals(GUIDE_WELCOME, guideBack(GUIDE_SERVER, good))
        }
    }

    @Test fun `an address keeps its port`() {
        assertEquals("127.0.0.1:18800", addressOf("127.0.0.1:18800"))
        assertEquals("192.168.1.20:8000", addressOf("http://192.168.1.20:8000/v1"))
        assertEquals("ai.example.com", addressOf("https://ai.example.com"))
    }
}
