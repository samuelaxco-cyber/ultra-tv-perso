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

    /** Basses : un son très grave (continu) double (+6 dB), un son aigu reste presque inchangé. */
    @Test fun renfort_des_basses() {
        val b = StereoDownmix.Bass(48000)
        var y = 0f
        repeat(48000) { y = b.left(0.1f) }
        assertEquals(0.2f, y, 1e-3f)
        val h = StereoDownmix.Bass(48000)
        var maxOut = 0f
        repeat(4800) { i -> val x = if (i % 2 == 0) 0.1f else -0.1f; maxOut = maxOf(maxOut, kotlin.math.abs(h.right(x))) }
        assertTrue(maxOut < 0.11f)
        val st = StereoDownmix.Stats(6, 10)
        repeat(10) { st.add(floatArrayOf(0.5f, 0.5f, 0.2f, 0f, 0.3f, 0.3f)) }
        assertTrue(st.report().contains("low%=[") && st.report().contains("high%=["))
    }

    /** Seul l'AAC multicanal est réduit : AC-3, E-AC-3, DTS en 5.1 et toute stéréo restent inchangés (films qui sonnaient bien). */
    @Test fun seul_l_aac_multicanal_est_touche() {
        assertTrue(StereoDownmix.isAacMultichannel("audio/mp4a-latm", 8))
        assertTrue(StereoDownmix.isAacMultichannel(androidx.media3.common.MimeTypes.AUDIO_AAC, 6))
        assertFalse(StereoDownmix.isAacMultichannel(androidx.media3.common.MimeTypes.AUDIO_AAC, 2))
        assertFalse(StereoDownmix.isAacMultichannel(androidx.media3.common.MimeTypes.AUDIO_AC3, 6))
        assertFalse(StereoDownmix.isAacMultichannel(androidx.media3.common.MimeTypes.AUDIO_E_AC3, 6))
        assertFalse(StereoDownmix.isAacMultichannel(androidx.media3.common.MimeTypes.AUDIO_DTS, 6))
        assertFalse(StereoDownmix.isAacMultichannel(null, 6))
        // Laissés tels quels : seulement un multicanal CONNU et autre que l'AAC ; l'AAC et l'inconnu sont réduits (Frozen 2).
        assertTrue(StereoDownmix.isOtherMultichannel(androidx.media3.common.MimeTypes.AUDIO_E_AC3, 6))
        assertTrue(StereoDownmix.isOtherMultichannel(androidx.media3.common.MimeTypes.AUDIO_AC3, 6))
        assertFalse(StereoDownmix.isOtherMultichannel("audio/mp4a-latm", 8))
        assertFalse(StereoDownmix.isOtherMultichannel(null, 8))
        assertFalse(StereoDownmix.isOtherMultichannel(androidx.media3.common.MimeTypes.AUDIO_AC3, 2))
    }
}
