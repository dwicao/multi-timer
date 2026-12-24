package com.dwicao.multitimer.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseApiTest {

    @Test
    fun tagFromLocationExtractsTag() {
        assertEquals(
            "v1.3.0",
            ReleaseApi.tagFromLocation(
                "https://github.com/dwicao/multi-timer/releases/tag/v1.3.0"
            )
        )
        assertEquals(
            "v1.3.1",
            ReleaseApi.tagFromLocation(
                "https://github.com/dwicao/multi-timer/releases/tag/v1.3.1/"
            )
        )
        assertEquals(
            "v2.0.0",
            ReleaseApi.tagFromLocation(
                "https://github.com/dwicao/multi-timer/releases/tag/v2.0.0?expanded=true"
            )
        )
    }

    @Test
    fun tagFromLocationRejectsNonTagTargets() {
        assertNull(ReleaseApi.tagFromLocation(null))
        assertNull(ReleaseApi.tagFromLocation(""))
        assertNull(ReleaseApi.tagFromLocation("   "))
        assertNull(
            ReleaseApi.tagFromLocation("https://github.com/dwicao/multi-timer/releases")
        )
        assertNull(
            ReleaseApi.tagFromLocation(
                "https://github.com/dwicao/multi-timer/releases/tag/not-a-version"
            )
        )
        assertNull(
            ReleaseApi.tagFromLocation(
                "https://github.com/dwicao/multi-timer/releases/download/v1.3.0/x.apk"
            )
        )
    }

    @Test
    fun assetAndDownloadUrlsFollowCiNaming() {
        assertEquals(
            "multi-timer-1.3.1-release-testkey.apk",
            ReleaseApi.assetNameForVersion("1.3.1")
        )
        assertEquals(
            "https://github.com/dwicao/multi-timer/releases/download/" +
                "v1.3.1/multi-timer-1.3.1-release-testkey.apk",
            ReleaseApi.downloadUrlFor("v1.3.1", "multi-timer-1.3.1-release-testkey.apk")
        )
        assertEquals(
            "https://github.com/dwicao/multi-timer/releases/download/" +
                "v1.3.1/multi-timer-1.3.1-release-testkey.apk.sha256",
            ReleaseApi.checksumUrlFor(
                ReleaseApi.downloadUrlFor("v1.3.1", "multi-timer-1.3.1-release-testkey.apk")
            )
        )
    }
}
