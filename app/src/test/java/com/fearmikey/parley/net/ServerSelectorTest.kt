package com.fearmikey.parley.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerSelectorTest {
    private val home = "http://192.168.1.20:8000"
    private val tail = "http://speech.tailnet.ts.net:8000"
    private val proxy = "https://speech.example.com"
    private val urls = listOf(home, tail, proxy)

    @Test fun userOrderUntilSomethingAnswers() {
        assertEquals(urls, ServerSelector().order(urls))
    }

    @Test fun lastAddressThatWorkedGoesFirst() {
        val s = ServerSelector()
        s.succeeded(proxy, 1_000)
        assertEquals(listOf(proxy, home, tail), s.order(urls))
        assertEquals(ServerSelector.Status(proxy, 1_000, 0), s.status())
    }

    @Test fun succeededReportsChangeOnlyOnce() {
        val s = ServerSelector()
        assertTrue(s.succeeded(tail, 1))
        assertFalse(s.succeeded(tail, 2))
        assertTrue(s.succeeded(home, 3))
    }

    @Test fun forgottenAddressFallsBackToUserOrder() {
        val s = ServerSelector()
        s.succeeded("http://old:8000", 1)
        assertEquals(urls, s.order(urls))
        assertFalse(s.claimPrimaryProbe(urls, 100_000))
    }

    @Test fun probesPrimaryAtMostOncePerInterval() {
        val s = ServerSelector(probeIntervalMs = 60_000)
        s.succeeded(tail, 0)
        assertTrue(s.claimPrimaryProbe(urls, 1_000))
        assertFalse(s.claimPrimaryProbe(urls, 30_000))
        assertFalse(s.claimPrimaryProbe(urls, 60_999))
        assertTrue(s.claimPrimaryProbe(urls, 61_000))
    }

    @Test fun noProbeWhilePrimaryWorksOrWithOneAddress() {
        val s = ServerSelector()
        assertFalse(s.claimPrimaryProbe(urls, 1_000_000)) // nothing answered yet: primary is tried first anyway
        s.succeeded(home, 0)
        assertFalse(s.claimPrimaryProbe(urls, 1_000_000))
        s.succeeded(tail, 0)
        assertFalse(s.claimPrimaryProbe(listOf(tail), 1_000_000))
    }

    @Test fun movesBackWhenPrimaryAnswers() {
        val s = ServerSelector()
        s.succeeded(tail, 0)
        assertTrue(s.claimPrimaryProbe(urls, 0))
        s.succeeded(home, 5)
        assertEquals(urls, s.order(urls))
    }

    @Test fun allFailedKeepsPreferredAndRecordsTime() {
        val s = ServerSelector()
        s.succeeded(tail, 10)
        s.allFailed(20)
        assertEquals(ServerSelector.Status(tail, 10, 20), s.status())
        assertEquals(tail, s.order(urls).first())
    }

    @Test fun restoreOnlyFillsAnEmptySlot() {
        val s = ServerSelector()
        s.restore(" ")
        assertNull(s.status().url)
        s.restore(tail)
        s.restore(proxy)
        assertEquals(tail, s.status().url)
        assertEquals(0L, s.status().okAt)
    }

    @Test fun gatewayErrorsMeanTryNext() {
        assertTrue(ServerSelector.isGatewayError(502))
        assertTrue(ServerSelector.isGatewayError(503))
        assertTrue(ServerSelector.isGatewayError(504))
        assertFalse(ServerSelector.isGatewayError(500))
        assertFalse(ServerSelector.isGatewayError(401))
    }

    @Test fun shortConnectTimeoutOnlyWithSeveralAddresses() {
        assertEquals(8_000, ServerSelector.connectTimeout(8_000, 1))
        assertEquals(4_000, ServerSelector.connectTimeout(8_000, 2))
        assertEquals(3_000, ServerSelector.connectTimeout(3_000, 3))
    }

    @Test fun configUrlsDropBlanksAndDuplicates() {
        val cfg = ServerConfig(baseUrl = " $home/ ", backupUrls = listOf("", "$home/v1", tail, " "))
        assertEquals(listOf("$home/", tail), cfg.urls)
        assertEquals(emptyList<String>(), ServerConfig().urls)
    }
}
