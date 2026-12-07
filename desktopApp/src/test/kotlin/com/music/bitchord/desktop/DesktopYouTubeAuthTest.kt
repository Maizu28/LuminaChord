package com.music.bitchord.desktop

import com.music.bitchord.data.innertube.Innertube
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopYouTubeAuthTest {

    @AfterTest
    fun cleanup() {
        DesktopYouTubeAuth.adopt(null)
    }

    @Test
    fun `signedInFlow stays synchronized across adopt, unsignable cookie rejection, and server invalidation`() {
        DesktopYouTubeAuth.adopt(null)
        assertFalse(DesktopYouTubeAuth.isSignedIn)
        assertFalse(DesktopYouTubeAuth.signedInFlow.value)

        // Cookie without SAPISID is rejected before setting Innertube headers/channel
        DesktopYouTubeAuth.adopt(
            DesktopYouTubeAuth.Session(
                cookie = "PREF=f4=4000000; SID=x",
                dataSyncId = "sync-123",
            ),
        )
        assertFalse(DesktopYouTubeAuth.isSignedIn)
        assertFalse(DesktopYouTubeAuth.signedInFlow.value)
        assertNull(Innertube.cookie)

        // Valid signable session updates both DesktopYouTubeAuth and Innertube atomically
        DesktopYouTubeAuth.adopt(
            DesktopYouTubeAuth.Session(
                cookie = "SID=x; __Secure-3PAPISID=secret123",
                authUser = "1",
                dataSyncId = "sync-456",
            ),
        )
        assertTrue(DesktopYouTubeAuth.isSignedIn)
        assertTrue(DesktopYouTubeAuth.signedInFlow.value)
        assertEquals("sync-456", DesktopYouTubeAuth.onBehalfOfUser())

        // Simulated server shell invalidation signs UI state out immediately
        Innertube.onSessionInvalidated?.invoke()
        assertFalse(DesktopYouTubeAuth.isSignedIn)
        assertFalse(DesktopYouTubeAuth.signedInFlow.value)
        assertNull(Innertube.cookie)
    }
}
