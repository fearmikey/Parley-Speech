package com.fearmikey.parley.tts

import com.fearmikey.parley.data.AppVoice
import com.fearmikey.parley.data.Pronunciation
import com.fearmikey.parley.data.RecentApp
import com.fearmikey.parley.data.TtsExtras
import com.fearmikey.parley.net.ServerException
import com.fearmikey.parley.net.TtsVoiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Navigation phrases, failure classification, per-app voice choice and the settings codecs. */
class TtsExtrasTest {
    @Test fun navPhrasesAreUniqueShortAndStableUnderNormalization() {
        val all = NavPhrases.ALL
        assertTrue(all.size in 60..100)
        assertEquals(all.size, all.distinct().size)
        assertTrue(all.all { TtsCache.cacheable(it) && it.length < SentenceSplitter.SPLIT_ABOVE })
        assertTrue("In 500 feet, turn left" in all)
        assertTrue("At the roundabout, take the fourth exit" in all)
        // The engine keys the cache on normalized text: the built-ins must not change these phrases.
        val n = TextNormalizer()
        assertTrue(all.all { n.normalize(it) == it })
    }

    @Test fun cacheKeyIgnoresTrailingPeriodAndSpacing() {
        val c = TtsCache(java.io.File("unused"), 1)
        assertEquals(c.key("m", "v", 1f, "In 500 feet, turn left"), c.key("m", "v", 1f, " In 500  feet, turn left. "))
        assertEquals("Turn left", TtsCache.canonical("Turn left."))
    }

    @Test fun unreachableFailures() {
        assertTrue(Failures.isUnreachable(ConnectException("refused")))
        assertTrue(Failures.isUnreachable(SocketTimeoutException("connect timed out")))
        assertTrue(Failures.isUnreachable(UnknownHostException("nas.lan")))
        assertTrue(Failures.isUnreachable(IOException("unexpected end of stream")))
        assertTrue(Failures.isUnreachable(ServerException(502, "Bad gateway")))
        assertTrue(Failures.isUnreachable(RuntimeException(ConnectException("wrapped"))))
        assertFalse(Failures.isUnreachable(ServerException(401, "Unauthorized")))
        assertFalse(Failures.isUnreachable(ServerException(500, "Internal error")))
        assertFalse(Failures.isUnreachable(IllegalStateException("No audio in reply")))
    }

    private val voices = listOf(
        TtsVoiceInfo("af_heart", language = "en-us"),
        TtsVoiceInfo("bf_emma", language = "en-gb"),
        TtsVoiceInfo("ff_siwis", language = "fr-fr"),
    )

    @Test fun perAppVoiceWinsOverTheAppsOwnChoice() {
        assertEquals("bf_emma", VoiceLocales.choose(voices, "bf_emma", "af_heart", "af_heart", "eng", "USA")?.id)
        assertEquals("bf_emma", VoiceLocales.choose(voices, "bf_emma", null, "af_heart", "", "")?.id)
    }

    @Test fun perAppVoiceSkippedForAnotherLanguage() {
        assertEquals("ff_siwis", VoiceLocales.choose(voices, "bf_emma", null, "af_heart", "fra", "FRA")?.id)
    }

    @Test fun withoutOverrideAppVoiceThenLanguagePick() {
        assertEquals("ff_siwis", VoiceLocales.choose(voices, "", "ff_siwis", "af_heart", "eng", "USA")?.id)
        assertEquals("af_heart", VoiceLocales.choose(voices, "", null, "af_heart", "eng", "USA")?.id)
        assertEquals("bf_emma", VoiceLocales.choose(voices, "", "unknown", "af_heart", "eng", "GBR")?.id)
        assertEquals("af_heart", VoiceLocales.choose(voices, "gone_voice", null, "af_heart", "", "")?.id)
    }

    @Test fun codecsRoundTrip() {
        val pr = listOf(Pronunciation("Coit", "Coyt"), Pronunciation("C++", "C plus plus \"quoted\""))
        assertEquals(pr, TtsExtras.decodePronunciations(TtsExtras.encodePronunciations(pr)))
        val av = listOf(AppVoice("com.a", "bf_emma", 0f), AppVoice("com.b", "", 1.25f))
        assertEquals(av, TtsExtras.decodeAppVoices(TtsExtras.encodeAppVoices(av + AppVoice("com.c"))))
        val ra = listOf(RecentApp("com.a", 5L, "Maps"), RecentApp("com.b", 3L))
        assertEquals(ra, TtsExtras.decodeRecentApps(TtsExtras.encodeRecentApps(ra)))
        assertEquals(emptyList<Pronunciation>(), TtsExtras.decodePronunciations("not json"))
        assertEquals(emptyList<AppVoice>(), TtsExtras.decodeAppVoices(null))
    }

    @Test fun recentAppsMoveToFrontAndAreCapped() {
        var list = emptyList<RecentApp>()
        for (i in 1..20) list = TtsExtras.touch(list, "app$i", i.toLong(), "App $i")
        assertEquals(TtsExtras.MAX_RECENT_APPS, list.size)
        assertEquals("app20", list.first().pkg)
        list = TtsExtras.touch(list, "app15", 100L)
        assertEquals(RecentApp("app15", 100L, "App 15"), list.first())
        assertEquals(1, list.count { it.pkg == "app15" })
    }

    @Test fun recentAppsAreNotRewrittenForEveryPrompt() {
        val list = listOf(RecentApp("maps", 1_000L))
        assertFalse(TtsExtras.needsTouch(list, "maps", 2_000L))
        assertTrue(TtsExtras.needsTouch(list, "maps", 1_000L + TtsExtras.RECENT_REFRESH_MS))
        assertTrue(TtsExtras.needsTouch(list, "reader", 2_000L))
        assertTrue(TtsExtras.needsTouch(emptyList(), "maps", 0L))
    }

    @Test fun defaultOverrideRemovesTheEntry() {
        val list = TtsExtras.setAppVoice(emptyList(), AppVoice("com.a", "bf_emma"))
        assertEquals(1, list.size)
        assertEquals(emptyList<AppVoice>(), TtsExtras.setAppVoice(list, AppVoice("com.a")))
        assertEquals(listOf(AppVoice("com.a", "", 1.5f)), TtsExtras.setAppVoice(list, AppVoice("com.a", "", 1.5f)))
    }
}
