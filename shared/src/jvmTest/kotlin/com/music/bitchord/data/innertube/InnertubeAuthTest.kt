package com.music.bitchord.data.innertube

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InnertubeAuthTest {

    @AfterTest
    fun tearDown() {
        Innertube.applySession(null, null, null, null)
    }

    @Test
    fun `never leaks onBehalfOfUser when cookie is null or unsignable`() {
        Innertube.applySession(
            cookie = "SAPISID=secret; SID=s1",
            pageId = null,
            dataSyncId = "1234567890",
            authUser = "0",
        )
        assertEquals("1234567890", Innertube.effectiveOnBehalfOfUserSnapshot())

        // Clearing cookie via selectChannel or cookie = null must also drop onBehalfOfUser
        Innertube.cookie = null
        assertNull(Innertube.effectiveOnBehalfOfUserSnapshot())

        // Selecting channel while signed out must not reintroduce onBehalfOfUser
        Innertube.selectChannel(null, "1234567890", "0")
        assertNull(Innertube.effectiveOnBehalfOfUserSnapshot())

        // Cookie without any SAPISID signing secret must not emit onBehalfOfUser (would 401)
        Innertube.applySession(
            cookie = "SID=only_sid; PREF=f4=4000000",
            pageId = null,
            dataSyncId = "1234567890",
            authUser = "0",
        )
        assertNull(Innertube.effectiveOnBehalfOfUserSnapshot())
    }
}
