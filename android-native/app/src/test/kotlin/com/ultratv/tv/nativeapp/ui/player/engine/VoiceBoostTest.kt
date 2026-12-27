package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.ultratv.tv.nativeapp.data.player.VoiceBoost
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** « Voix plus fortes » : « Non » au bit près, bande de la voix montée, centre seul en 5.1, jamais au-delà de ±1. */
@androidx.media3.common.util.UnstableApi
class VoiceBoostTest {
    private val rate = 48_000

    private fun passThrough(encoding: Int) {
        val p = VoiceBoostProcessor()
        p.configure(AudioProcessor.AudioFormat(rate, 2, encoding))
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertTrue(p.isActive)
        val bytes = ByteArray(4_096) { (it * 37 + 11).toByte() }
        val input = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).apply { flip() }
        p.queueInput(input)
        val out = p.output
        val got = ByteArray(out.remaining()).also { out.get(it) }
        assertArrayEquals(bytes, got)
    }

    @Test fun non_auBitPres_16bits() = passThrough(C.ENCODING_PCM_16BIT)
    @Test fun non_auBitPres_float() = passThrough(C.ENCODING_PCM_FLOAT)

    /** Gain (dB) d'un sinus identique à gauche et à droite, mesuré après établissement des filtres. */
    private fun gainDb(hz: Double, level: VoiceBoost): Double {
        val m = VoiceMix(2, rate)
        var ein = 0.0
        var eout = 0.0
        val f = FloatArray(2)
        for (i in 0 until rate) {
            val x = (0.1 * sin(2 * PI * hz * i / rate)).toFloat()
            f[0] = x; f[1] = x
            m.process(f, level)
            if (i > rate / 2) { ein += (x * x).toDouble(); eout += (f[0] * f[0]).toDouble() }
        }
        return 20 * log10(sqrt(eout / ein))
    }

    @Test fun bandeDeLaVoix_monteeEtResteBaisse() {
        for (level in listOf(VoiceBoost.LIGHT, VoiceBoost.STRONG)) {
            val voice = gainDb(1_000.0, level)
            val bass = gainDb(50.0, level)
            val treble = gainDb(14_000.0, level)
            assertTrue("voix $voice", voice > if (level == VoiceBoost.LIGHT) 2.0 else 7.0)
            assertTrue("graves $bass", bass < 0.0)
            assertTrue("aigus $treble", treble < 0.0)
            assertTrue(voice - bass > if (level == VoiceBoost.LIGHT) 3.0 else 12.0)
        }
    }

    @Test fun cinqPointUn_seulLeCentreMonte() {
        val f = FloatArray(6) { 0.2f }
        VoiceMix(6, rate).process(f, VoiceBoost.STRONG)
        for (c in 0 until 6) if (c == 2) assertTrue(f[c] > 0.5f) else assertTrue(f[c] < 0.2f)
    }

    /** Gain (dB) de l'avant et part prise dans l'avant après 6 s d'une voix à 1 kHz dans l'avant et [centre] au milieu. */
    private fun frontGain(centre: Double): Pair<Double, Float> {
        val m = VoiceMix(6, rate)
        val f = FloatArray(6)
        var ein = 0.0
        var eout = 0.0
        for (i in 0 until rate * 6) {
            val x = 0.1 * sin(2 * PI * 1_000 * i / rate)
            f.fill(0f); f[0] = x.toFloat(); f[1] = x.toFloat(); f[2] = (x * centre).toFloat()
            m.process(f, VoiceBoost.STRONG)
            if (i > rate * 5) { ein += x * x; eout += (f[0] * f[0]).toDouble() }
        }
        return 20 * log10(sqrt(eout / ein)) to m.front
    }

    @Test fun cinqPointUn_centreVide_laVoixDeLavantMonte() {
        val (gain, front) = frontGain(centre = 0.0)
        assertTrue("avant $gain", gain > 7.0)
        assertTrue(front > 0.9f)
    }

    @Test fun cinqPointUn_centrePlein_lavantBaisse() {
        for (c in listOf(0.3, 1.0)) {
            val (gain, front) = frontGain(c)
            assertEquals(-6.0, gain, 0.2)
            assertEquals(0f, front, 0f)
        }
    }

    @Test fun mesurePourLeJournal() {
        val m = VoiceMeter(2, 2)
        val f = floatArrayOf(0.1f, 0f)
        m.before(f); assertTrue(!m.after(floatArrayOf(1f, 0f)))
        m.before(f); assertTrue(m.after(floatArrayOf(1f, 0f)))
        assertEquals("in=[-20 -120] out=[0 -120]", m.report())
    }

    @Test fun jamaisAuDelaDeUn() {
        for (ch in listOf(1, 2, 6, 8)) {
            val m = VoiceMix(ch, rate)
            val f = FloatArray(ch)
            for (i in 0 until 4_800) {
                f.fill((1.0 * sin(2 * PI * 1_000 * i / rate)).toFloat())
                m.process(f, VoiceBoost.STRONG)
                f.forEach { assertTrue(abs(it) <= 1f) }
            }
        }
    }

    @Test fun egaliseurVlc_seulesLesBandesDeLaVoix() {
        assertEquals(0f, VlcVoiceEq.amp(VoiceBoost.STRONG, 60f), 0f)
        assertEquals(0f, VlcVoiceEq.amp(VoiceBoost.STRONG, 14_000f), 0f)
        assertEquals(15f, VlcVoiceEq.amp(VoiceBoost.STRONG, 1_000f), 0f)
        assertEquals(11f, VlcVoiceEq.preAmp(VoiceBoost.LIGHT), 0f)
    }
}
