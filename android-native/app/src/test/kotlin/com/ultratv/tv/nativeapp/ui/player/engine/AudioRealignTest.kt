package com.ultratv.tv.nativeapp.ui.player.engine

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import com.ultratv.tv.nativeapp.data.sync.SyntheticLiveTs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Son daté trop tôt dans un direct : la règle seule, puis à travers le VRAI extracteur MPEG-TS du lecteur. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioRealignTest {
    private val s = 1_000_000L

    private fun AudioRealign.feed(videoStart: Long, audioStart: Long, n: Int = 40) {
        repeat(n) { audio(audioStart + it * 40_000L); video(videoStart + it * 40_000L) }
    }

    @Test fun vingtCinqSecondes_leSonRejointLImage() {
        val r = AudioRealign(); r.feed(0, -25 * s)
        assertEquals(25 * s, r.shiftUs)
        assertEquals(10 * s, r.audio(-15 * s))
    }

    @Test fun releve_seulementPourUnSignalDecale() {
        fun lignes(ecart: Long): List<String> {
            var ms = 0L; val tr = SignalTrace { ms }
            return (0 until 1_600).mapNotNull { ms += 40; tr.audio(it * 40_000L - ecart); tr.video(it * 40_000L) }
        }
        assertEquals(emptyList<String>(), lignes(800_000L))
        val l = lignes(28 * s)
        assertEquals(2, l.size)
        assertTrue(l[0], l[0].startsWith("live signal trace v0=0 a0=-28000 audioBefore=1 gap@ms: n1=28000@0 n15=28000@560"))
    }

    @Test fun troisMinutes_leSonRejointLImage() {
        val r = AudioRealign(); r.feed(0, -179 * s)
        assertEquals(179 * s, r.shiftUs)
    }

    @Test fun fluxNormal_rienNeChange() {
        val r = AudioRealign(); r.feed(0, -800_000L)
        assertEquals(0L, r.shiftUs)
    }

    @Test fun sonApresLImage_ouEcartAbsurde_rienNeChange() {
        assertEquals(0L, AudioRealign().apply { feed(0, 25 * s) }.shiftUs)
        assertEquals(0L, AudioRealign().apply { feed(0, -3_600 * s) }.shiftUs)
    }

    @Test fun premierPaquetEstDuSon_lImageRevientAuDepart_etLeSonSuit() {
        for (audioFirst in listOf(true, false)) {
            val r = AudioRealign()
            if (audioFirst) r.audio(0)
            r.video(25 * s); assertEquals(0L, r.picture(25 * s))
            r.feed(25 * s, 0)
            assertEquals(r.picture(40 * s), r.audio(15 * s))
        }
    }

    @Test fun imageArriveeTard_maisALHeure_rienNeChange() {
        val r = AudioRealign(); repeat(200) { r.audio(it * 40_000L) }
        r.feed(8 * s, 8 * s)
        assertEquals(0L, r.shiftUs); assertEquals(9 * s, r.picture(9 * s))
    }

    @Test fun deplacement_mesureRefaite() {
        val r = AudioRealign(); r.feed(0, -25 * s); r.reset(); r.feed(0, 0)
        assertEquals(0L, r.shiftUs)
    }

    private class Track : TrackOutput {
        val times = mutableListOf<Long>()
        override fun format(format: Format) {}
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int = input.read(ByteArray(length), 0, length)
        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) { times += timeUs }
    }

    private fun lastTimes(lagMs: Long, onShift: ((Long) -> Unit)?): Pair<Long, Long> {
        val tracks = HashMap<Int, Track>()
        val ds = ByteArrayDataSource(SyntheticLiveTs.bytes(frames = 60, audioLagMs = lagMs)); ds.open(DataSpec(Uri.EMPTY))
        val input = DefaultExtractorInput(ds, 0, C.LENGTH_UNSET.toLong())
        val ex = LiveCaptions.extractorsFactory(onAudioShift = onShift).createExtractors().first { e -> e.sniff(input).also { input.resetPeekPosition() } }
        ex.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = tracks.getOrPut(type) { Track() }
            override fun endTracks() {}
            override fun seekMap(seekMap: SeekMap) {}
        })
        val pos = PositionHolder()
        while (ex.read(input, pos) != Extractor.RESULT_END_OF_INPUT) Unit
        return tracks.getValue(C.TRACK_TYPE_VIDEO).times.last() to tracks.getValue(C.TRACK_TYPE_AUDIO).times.last()
    }

    @Test fun vraiExtracteur_directDecale_sonEtImageEnsemble() {
        val shifts = mutableListOf<Long>()
        val (video, audio) = lastTimes(25_000) { shifts += it }
        assertEquals(1, shifts.size)
        assertTrue("écart restant ${(video - audio) / 1000} ms", kotlin.math.abs(video - audio) < 150_000L)
    }

    /** RDS, 29 déc. : connexion rouverte par le lecteur (même extracteur, retour à zéro), autre horloge chez le fournisseur. */
    @Test fun vraiExtracteur_connexionRouverte_repartDeZero_quelleQueSoitLHorloge() {
        for (second in listOf(1_040L, 2_033L, 2_600L)) for (lag in listOf(0L, 25_000L)) {
            val tracks = HashMap<Int, Track>()
            val ex = LiveCaptions.extractorsFactory(onAudioShift = {}).createExtractors()
            var used: Extractor? = null
            for (start in listOf(2_000L, second)) {
                val ds = ByteArrayDataSource(SyntheticLiveTs.bytes(frames = 60, audioLagMs = lag, startSec = start)); ds.open(DataSpec(Uri.EMPTY))
                val input = DefaultExtractorInput(ds, 0, C.LENGTH_UNSET.toLong())
                val e = used ?: ex.first { it.sniff(input).also { input.resetPeekPosition() } }.also { x ->
                    used = x
                    x.init(object : ExtractorOutput {
                        override fun track(id: Int, type: Int): TrackOutput = tracks.getOrPut(type) { Track() }
                        override fun endTracks() {}
                        override fun seekMap(seekMap: SeekMap) {}
                    })
                }
                tracks.values.forEach { it.times.clear() }
                e.seek(0, 0)
                val pos = PositionHolder()
                while (e.read(input, pos) != Extractor.RESULT_END_OF_INPUT) Unit
                val video = tracks.getValue(C.TRACK_TYPE_VIDEO).times; val audio = tracks.getValue(C.TRACK_TYPE_AUDIO).times
                assertTrue("départ $start lag $lag : ${video.first()}", kotlin.math.abs(video.first()) < 200_000L)
                assertTrue("son $start lag $lag : ${video.last() - audio.last()}", kotlin.math.abs(video.last() - audio.last()) < 150_000L)
            }
        }
    }

    @Test fun horloge_premiereConnexionIntacte_departDansLePasseRecale_deplacementRespecte() {
        val c = ConnectionClock(); c.seek(0)
        assertEquals(300_000L, c.avTime(300_000L)); assertEquals(2 * s, c.avTime(2 * s))
        c.seek(0); assertEquals(0L, c.avTime(-960 * s)); assertEquals(s, c.textTime(-959 * s))
        c.seek(40 * s); assertEquals(40 * s, c.avTime(40 * s))
        assertEquals(0L, ConnectionClock().avTime(-960 * s))
    }

    @Test fun vraiExtracteur_directNormal_ouFilm_heuresInchangees() {
        val shifts = mutableListOf<Long>()
        val (v, a) = lastTimes(0) { shifts += it }
        assertTrue(shifts.isEmpty()); assertTrue(kotlin.math.abs(v - a) < 150_000L)
        val (fv, fa) = lastTimes(25_000, null)
        assertTrue("un film n'est jamais recalé", fv - fa > 24_000_000L)
    }
}
