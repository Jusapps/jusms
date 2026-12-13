package org.jusapps.jusms.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test
    fun versionsCompareAsNumbers() {
        assertTrue(Updates.compareVersions("1.0.10", "1.0.9") > 0)
        assertTrue(Updates.compareVersions("1.1", "1.0.9") > 0)
        assertEquals(0, Updates.compareVersions("v1.0.3", "1.0.3"))
        assertEquals(0, Updates.compareVersions("1.0", "1.0.0"))
        assertTrue(Updates.compareVersions("1.0.2", "1.0.3") < 0)
    }

    @Test
    fun newerVersionOrSameVersionWithHigherBuild() {
        assertTrue(Updates.isNewer("1.0.4", 100, "1.0.3", 120))
        assertTrue(Updates.isNewer("1.0.3", 121, "1.0.3", 120))
        assertFalse(Updates.isNewer("1.0.3", 120, "1.0.3", 120))
        assertFalse(Updates.isNewer("1.0.2", 500, "1.0.3", 120))
    }

    @Test
    fun downloadPicksThePhonesAbiThenUniversalThenPage() {
        val apks = mapOf("armeabi-v7a" to "https://x/v7.apk", "universal" to "https://x/all.apk")
        assertEquals("https://x/v7.apk", Updates.downloadUrl(listOf("arm64-v8a", "armeabi-v7a"), apks, "https://x/page"))
        assertEquals("https://x/all.apk", Updates.downloadUrl(listOf("x86_64"), apks, "https://x/page"))
        assertEquals("https://x/page", Updates.downloadUrl(listOf("x86_64"), emptyMap(), "https://x/page"))
        assertNull(Updates.downloadUrl(listOf("x86_64"), emptyMap(), null))
    }
}
