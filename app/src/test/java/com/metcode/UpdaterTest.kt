package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

class UpdaterTest {

    @Test
    fun testTrustedReleaseAssetUrl() {
        val trustedMethod = Updater::class.java.getDeclaredMethod("isTrustedReleaseAssetUrl", String::class.java).apply {
            isAccessible = true
        }

        fun check(url: String): Boolean = trustedMethod.invoke(Updater, url) as Boolean

        // Valid official HTTPS release URLs
        assertTrue(check("https://github.com/Saeid008/MetCode/releases/download/v0.1.1/MetCode.apk"))
        assertTrue(check("https://github.com/Saeid008/MetCode/releases/download/v0.1.1/MetCode.apk.sha256"))

        // Untrusted hosts
        assertFalse(check("https://malicious.com/Saeid008/MetCode/releases/download/v0.1.1/MetCode.apk"))
        assertFalse(check("https://github.com.attacker.com/Saeid008/MetCode/releases/download/v0.1.1/MetCode.apk"))

        // Untrusted protocols (HTTP non-SSL)
        assertFalse(check("http://github.com/Saeid008/MetCode/releases/download/v0.1.1/MetCode.apk"))

        // Untrusted repositories
        assertFalse(check("https://github.com/otheruser/otherrepo/releases/download/v0.1.1/MetCode.apk"))
    }

    @Test
    fun testTrustedFinalAssetUrl() {
        val trustedFinalMethod = Updater::class.java.getDeclaredMethod("isTrustedFinalAssetUrl", URL::class.java).apply {
            isAccessible = true
        }

        fun check(urlStr: String): Boolean = trustedFinalMethod.invoke(Updater, URL(urlStr)) as Boolean

        // Valid hosts
        assertTrue(check("https://github.com/Saeid008/MetCode/releases/download/v0.1.1/MetCode.apk"))
        assertTrue(check("https://release-assets.githubusercontent.com/12345/MetCode.apk"))

        // Untrusted hosts or HTTP
        assertFalse(check("http://release-assets.githubusercontent.com/12345/MetCode.apk"))
        assertFalse(check("https://evil-storage.com/MetCode.apk"))
    }

    @Test
    fun testChecksumParsing() {
        // Test Regex matching logic used by fetchSha
        val regex = Regex("""^\s*([0-9a-fA-F]{64})(?:\s+[*]?[^\r\n]+)?\s*$""")

        fun extract(content: String): String? {
            val match = regex.matchEntire(content) ?: return null
            return match.groupValues[1].lowercase()
        }

        val validHash = "9cab4a9763b7cde5d8a86498068e587bd56196218b269d28ac6ab22aef84fa2a"

        // Standard format: hash only
        assertEquals(validHash, extract(validHash))

        // Standard sha256sum format: hash + filename
        assertEquals(validHash, extract("$validHash  MetCode.apk"))
        assertEquals(validHash, extract("$validHash *MetCode.apk"))
        assertEquals(validHash, extract("  $validHash  MetCode.apk  \n"))

        // Malformed formats that must fail validation (return null)
        assertEquals(null, extract("not-a-hash"))
        assertEquals(null, extract("9cab4a97")) // too short
        assertEquals(null, extract("$validHash extra text on next line\nsecond line")) // multiline HTML/text injection
        assertEquals(null, extract("prefix text $validHash")) // prepended text
    }

    @Test
    fun testVersionComparison() {
        val newerMethod = Updater::class.java.getDeclaredMethod("newer", String::class.java, String::class.java).apply {
            isAccessible = true
        }

        fun isNewer(tag: String, current: String): Boolean = newerMethod.invoke(Updater, tag, current) as Boolean

        assertTrue(isNewer("v0.1.2", "0.1.1"))
        assertTrue(isNewer("0.2.0", "0.1.1"))
        assertTrue(isNewer("v1.0.0", "0.1.1"))

        assertFalse(isNewer("v0.1.1", "0.1.1"))
        assertFalse(isNewer("v0.1.0", "0.1.1"))
    }
}
