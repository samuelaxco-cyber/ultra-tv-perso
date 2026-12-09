package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.*
import org.junit.Test

class DecoderIdentityTest {
    @Test fun identifieSeulementLesFamillesConnues() {
        assertEquals(true, DecoderIdentity.hardware("OMX.MTK.VIDEO.DECODER.AVC"))
        assertEquals(false, DecoderIdentity.hardware("OMX.google.h264.decoder"))
        assertEquals(false, DecoderIdentity.hardware("c2.android.avc.decoder"))
        assertNull(DecoderIdentity.hardware("unknown.decoder"))
        assertNull(DecoderIdentity.hardware(null))
    }
}
