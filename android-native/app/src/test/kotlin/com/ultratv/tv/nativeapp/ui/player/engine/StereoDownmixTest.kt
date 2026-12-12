package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.1 / 7.1 → stéréo : la voix (centre) reste dans les deux côtés, le caisson est omis, rien ne dépasse ±1. */
class StereoDownmixTest {
    private fun mix(vararg f: Float): FloatArray = FloatArray(2).also { StereoDownmix.mix(f, f.size, it) }

    @Test fun voix_du_centre_dans_les_deux_cotes() {
        val o = mix(0f, 0f, 1f, 0f, 0f, 0f)
        assertEquals(0.7071f * 0.7f, o[0], 1e-4f); assertEquals(o[0], o[1], 1e-6f)
    }

    @Test fun avant_et_arriere_restent_de_leur_cote() {
        val l = mix(1f, 0f, 0f, 0f, 0f, 0f); assertEquals(0.7f, l[0], 1e-6f); assertEquals(0f, l[1], 1e-6f)
        val rr = mix(0f, 0f, 0f, 0f, 0f, 1f); assertEquals(0f, rr[0], 1e-6f); assertEquals(0.7071f * 0.7f, rr[1], 1e-4f)
        assertEquals(0f, mix(0f, 0f, 0f, 1f, 0f, 0f)[0], 0f)   // caisson omis
        val side = mix(0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f); assertEquals(0.7071f * 0.7f, side[0], 1e-4f)
    }

    @Test fun ecretage_et_dispositions() {
        val o = mix(1f, 1f, 1f, 1f, 1f, 1f); assertEquals(1f, o[0], 0f); assertEquals(1f, o[1], 0f)
        assertTrue(StereoDownmix.handles(6)); assertTrue(StereoDownmix.handles(8))
        assertFalse(StereoDownmix.handles(2)); assertFalse(StereoDownmix.handles(1)); assertFalse(StereoDownmix.handles(5))
    }
}
