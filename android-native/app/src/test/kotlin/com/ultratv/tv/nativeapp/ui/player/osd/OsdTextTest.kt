package com.ultratv.tv.nativeapp.ui.player.osd

import org.junit.Assert.assertEquals
import org.junit.Test

/** Petits calculs de texte de l'OSD (purs). */
class OsdTextTest {
    @Test fun initiales() {
        assertEquals("FI", OsdText.initials("France Info"))
        assertEquals("TF", OsdText.initials("TF1"))
        assertEquals("BS", OsdText.initials("beIN Sports 1"))
        assertEquals("M6", OsdText.initials("M6"))
        assertEquals("·", OsdText.initials("  "))
    }

    @Test fun qualiteEtHdr() {
        assertEquals("4K", OsdText.qualityLabel(4)); assertEquals("FHD", OsdText.qualityLabel(3))
        assertEquals("HD", OsdText.qualityLabel(2)); assertEquals("SD", OsdText.qualityLabel(1))
        assertEquals(null, OsdText.qualityLabel(0))
        assertEquals("HDR10", OsdText.hdrLabel("hdr10")); assertEquals("HLG", OsdText.hdrLabel("hlg"))
        assertEquals("Dolby Vision", OsdText.hdrLabel("dv")); assertEquals(null, OsdText.hdrLabel(null))
    }
}
