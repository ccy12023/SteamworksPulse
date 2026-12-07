package com.steampulse.monitor.data.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SteamPortalClientTest {

    @Test
    fun seededCookieJar_loadsCookiesOnlyForAllowedSteamHttpsHosts() {
        val jar = SeededCookieJar("sessionid=abc123; steamLoginSecure=token456")

        val allowed = jar.loadForRequest("https://partner.steampowered.com/app/details/480/".toHttpUrl())
        assertEquals(2, allowed.size)

        val allowedRoot = jar.loadForRequest("https://steampowered.com/".toHttpUrl())
        assertEquals(2, allowedRoot.size)

        val spoofingHost = jar.loadForRequest("https://evilsteampowered.com/steal".toHttpUrl())
        assertTrue(spoofingHost.isEmpty())

        val externalHost = jar.loadForRequest("https://example.com/".toHttpUrl())
        assertTrue(externalHost.isEmpty())

        val insecureHttp = jar.loadForRequest("http://partner.steampowered.com/".toHttpUrl())
        assertTrue(insecureHttp.isEmpty())
    }

    @Test
    fun isAllowedSteamHost_rejectsLookalikeDomains() {
        assertTrue(isAllowedSteamHost("partner.steampowered.com"))
        assertTrue(isAllowedSteamHost("steampowered.com"))
        assertTrue(isAllowedSteamHost("partner.steamgames.com"))
        assertFalse(isAllowedSteamHost("notsteampowered.com"))
        assertFalse(isAllowedSteamHost("steamgames.com.evil.org"))
    }
}
