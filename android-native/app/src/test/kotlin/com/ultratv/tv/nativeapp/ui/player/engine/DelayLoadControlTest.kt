package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.exoplayer.source.TrackGroupArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Image figée par le décalage du son (Disney, 27 déc., 1.5.80), rejouée avec la VRAIE règle de chargement de Media3. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DelayLoadControlTest {
    private val ms = 1_000L
    private val b = BufferPlanner.resolve(BufferPreset.AUTO, CustomBuffer(), heapClassMb = 192, lowRam = true)

    @Test fun `réserve suffisante, départ retenu par la bascule de la télé, reprise après coupure jamais retenue`() {
        var now = 0L
        val hold = FrameRateHold { now }.apply { arm(true); measuring(generation) }
        val lc = DelayLoadControl(media3(), b.maxBytes, hold) { 0L }
        val full = 30_000 * ms
        assertFalse(lc.shouldStartPlayback(params(0, full)))
        assertTrue(lc.shouldStartPlayback(params(0, full, rebuffering = true)))
        hold.decided(hold.generation, switched = true)
        assertFalse(lc.shouldStartPlayback(params(0, full)))
        now += FrameRateHold.SETTLE_MS
        assertTrue(lc.shouldStartPlayback(params(0, full)))
        assertFalse(lc.shouldStartPlayback(params(0, 0)))
    }

    private val timeline: Timeline = SinglePeriodTimeline(C.TIME_UNSET, false, true, true, null, MediaItem.fromUri("http://exemple.test/direct"))
    private val period = MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0))

    private fun params(posUs: Long, bufferedUs: Long, rebuffering: Boolean = false) = LoadControl.Parameters(
        PlayerId.UNSET, timeline, period, posUs, bufferedUs, 1f, true, rebuffering, C.TIME_UNSET, C.TIME_UNSET,
    )

    private fun media3(): LoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(b.minMs, b.maxMs, b.startMs, b.rebufferMs).setTargetBufferBytes(b.maxBytes).setPrioritizeTimeOverSizeThresholds(false).build()
        .apply { onPrepared(PlayerId.UNSET); onTracksSelected(params(0, 0), TrackGroupArray.EMPTY, arrayOf()) }

    /** Lit 60 s par pas de 100 ms (réseau : 4 s de direct par seconde) ; rend la position atteinte par l'image, en ms. */
    private fun play(lc: LoadControl, delayMs: Long): Long {
        var received = 0L; var audio = 0L; var started = false; var rebuffering = false
        repeat(600) {
            val clock = if (audio == 0L) 0L else (audio + delayMs).coerceAtLeast(0L)
            val p = params(clock * ms, (received - clock).coerceAtLeast(0L) * ms, rebuffering)
            if (lc.shouldContinueLoading(p)) received += 400
            if (!started) started = lc.shouldStartPlayback(p)
            else if (maxOf(audio, clock) + 100 <= received) audio += 100
            else if (clock >= received) { started = false; rebuffering = true }
        }
        return audio + delayMs
    }

    @Test fun sonAvanceDe5s_media3Seul_seFige_etNotreRegleJoue() {
        assertTrue("le défaut doit être reproduit", play(media3(), -5_000) < 15_000)
        assertTrue(play(DelayLoadControl(media3(), b.maxBytes) { -5_000 * ms }, -5_000) > 45_000)
    }

    @Test fun toutesLesValeursDuReglage_neFigentJamais() {
        for (d in -5_000L..15_000L step 500) {
            val got = play(DelayLoadControl(media3(), b.maxBytes) { d * ms }, d)
            assertTrue("décalage $d : position $got", got > 40_000)
        }
    }

    @Test fun sansDecalage_memesReponsesQueMedia3() {
        val a = media3(); val c = DelayLoadControl(media3(), b.maxBytes) { 0L }
        for (x in 0L..20_000L step 250) {
            assertEquals(a.shouldContinueLoading(params(0, x * ms)), c.shouldContinueLoading(params(0, x * ms)))
            assertEquals(a.shouldStartPlayback(params(0, x * ms)), c.shouldStartPlayback(params(0, x * ms)))
        }
    }

    @Test fun plafondDOctets_depasseSeulementSiLeSonEstPresqueASec() {
        assertTrue(DelayBuffer.mustLoad(500_000, -5_000_000, 16, 16))
        assertFalse(DelayBuffer.mustLoad(3_000_000, -5_000_000, 16, 16))
        assertFalse(DelayBuffer.mustLoad(500_000, -5_000_000, 32, 16))
        assertFalse(DelayBuffer.mustLoad(500_000, 0, 16, 16))
    }

    @Test fun decalageBaisse_leGelAttenduNEstPasUnePanne() {
        val s = DelaySettle()
        s.changed(1_000, 0, 7_000); assertFalse(s.settling(1_001))
        s.changed(1_000, 7_000, 6_500); s.changed(1_100, 6_500, -5_000)
        assertTrue(s.settling(12_900)); assertFalse(s.settling(13_000))
    }
}
