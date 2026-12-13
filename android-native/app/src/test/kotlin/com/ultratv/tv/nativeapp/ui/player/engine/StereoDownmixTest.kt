package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.1 / 7.1 → stéréo : voix (centre) des deux côtés, basses gardées, limiteur doux, mesure des canaux. */
class StereoDownmixTest {
    private fun mix(vararg f: Float, surround: Boolean = true): FloatArray = FloatArray(2).also { StereoDownmix.mix(f, f.size, it, surround) }

    @Test fun voix_du_centre_dans_les_deux_cotes() {
        val o = mix(0f, 0f, 0.5f, 0f, 0f, 0f)
        assertEquals(0.7071f * 0.5f, o[0], 1e-4f); assertEquals(o[0], o[1], 1e-6f)
    }

    @Test fun basses_gardees_et_cotes_respectes() {
        assertEquals(0.25f, mix(0f, 0f, 0f, 0.5f, 0f, 0f)[0], 1e-6f)          // caisson à 0,5
        val l = mix(0.5f, 0f, 0f, 0f, 0f, 0f); assertEquals(0.5f, l[0], 1e-6f); assertEquals(0f, l[1], 1e-6f)
        val rr = mix(0f, 0f, 0f, 0f, 0f, 0.5f); assertEquals(0f, rr[0], 1e-6f); assertEquals(0.7071f * 0.5f, rr[1], 1e-4f)
        assertEquals(0f, mix(0f, 0f, 0f, 0f, 0.5f, 0f, surround = false)[0], 0f)   // arrière retiré
        val side = mix(0f, 0f, 0f, 0f, 0f, 0f, 0.5f, 0f); assertEquals(0.7071f * 0.5f, side[0], 1e-4f)
    }

    @Test fun limiteur_doux_et_dispositions() {
        val o = mix(1f, 1f, 1f, 1f, 1f, 1f); assertTrue(o[0] <= 1f && o[0] > 0.95f)
        assertEquals(0.5f, StereoDownmix.limit(0.5f), 0f)
        assertTrue(StereoDownmix.limit(5f) <= 1f && StereoDownmix.limit(0.9f) < 0.9f); assertEquals(-StereoDownmix.limit(2f), StereoDownmix.limit(-2f), 0f)
        assertTrue(StereoDownmix.handles(6)); assertTrue(StereoDownmix.handles(8))
        assertFalse(StereoDownmix.handles(2)); assertFalse(StereoDownmix.handles(1)); assertFalse(StereoDownmix.handles(5))
    }

    @Test fun mesure_detecte_l_opposition_de_phase() {
        val inv = StereoDownmix.Stats(6, 100)
        var done = false
        repeat(100) { i -> val s = if (i % 2 == 0) 0.5f else -0.5f; done = inv.add(floatArrayOf(s, s, 0.2f, 0f, -s, -s)) }
        assertTrue(done); assertFalse(inv.keepSurround())
        assertTrue(inv.report().startsWith("db=["))
        val ok = StereoDownmix.Stats(6, 10)
        repeat(10) { ok.add(floatArrayOf(0.5f, 0.5f, 0.2f, 0f, 0.3f, 0.3f)) }
        assertTrue(ok.keepSurround())
    }
}
