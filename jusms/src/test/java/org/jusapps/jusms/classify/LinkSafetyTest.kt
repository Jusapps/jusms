package org.jusapps.jusms.classify

import org.jusapps.jusms.classify.LinkSafety.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkSafetyTest {
    private fun check(url: String, contact: Boolean = true, business: Boolean = false, spam: Boolean = false) =
        LinkSafety.check(url, contact, business, spam)

    @Test fun cleanLinkFromContactIsOk() {
        val v = check("https://www.wikipedia.org/wiki/SMS")
        assertEquals(Level.Ok, v.level)
        assertEquals("www.wikipedia.org", v.host)
        assertEquals("wikipedia.org", v.site)
    }

    @Test fun scriptsAndAppSchemesAreBlocked() {
        for (u in listOf("javascript:alert(1)", "data:text/html,<script>x</script>", "intent://scan#Intent;scheme=zxing;end", "file:///sdcard/a", "content://x/y")) {
            assertEquals(u, Level.Blocked, check(u).level)
        }
    }

    @Test fun userInfoTrickShowsRealHost() {
        val v = check("https://www.sbi.co.in@evil.example.xyz/login")
        assertEquals("evil.example.xyz", v.host)
        assertEquals(Level.Danger, v.level)
    }

    @Test fun hiddenCharactersAreRemovedAndFlagged() {
        val v = check("https://exa​mple.com")
        assertEquals("example.com", v.host)
        assertTrue(v.reasons.any { "hidden" in it })
    }

    @Test fun lookAlikeInternationalHostIsDanger() {
        // Cyrillic "а" in place of Latin "a".
        val v = check("https://аpple.com/id")
        assertTrue(v.host.startsWith("xn--"))
        assertEquals(Level.Danger, v.level)
    }

    @Test fun bareIpApkAndShortenersAreFlagged() {
        assertEquals(Level.Danger, check("http://192.168.4.20:8080/x").level)
        assertEquals(Level.Danger, check("https://example.com/app.apk").level)
        assertEquals(Level.Caution, check("https://bit.ly/abc").level)
    }

    @Test fun spamAndStrangersRaiseTheLevel() {
        assertEquals(Level.Danger, check("https://example.com", spam = true).level)
        assertEquals(Level.Caution, check("https://example.com", contact = false).level)
        assertEquals(Level.Ok, check("https://example.com", contact = false, business = true).level)
    }

    @Test fun schemeLessLinksGetHttps() {
        val v = check("tiny.jio.com/dtracksrstat", contact = false, business = true)
        assertEquals("https://tiny.jio.com/dtracksrstat", v.url)
        assertEquals("jio.com", v.site)
    }

    @Test fun siteKeepsCountrySecondLevel() {
        assertEquals("sbi.co.in", LinkSafety.site("retail.onlinesbi.sbi.co.in"))
        assertEquals("example.xyz", LinkSafety.site("secure-login.sbi.co.in.example.xyz"))
    }
}
