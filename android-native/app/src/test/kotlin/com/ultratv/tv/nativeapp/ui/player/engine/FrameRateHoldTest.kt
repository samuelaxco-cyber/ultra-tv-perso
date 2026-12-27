package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Écran noir 2 s après le début de chaque film (Fire TV, 27 déc. 2026) : la fréquence change maintenant avant le départ. */
@androidx.media3.common.util.UnstableApi
class FrameRateHoldTest {
    private var now = 1_000L
    private val hold = FrameRateHold { now }

    private fun measuring() { hold.arm(true); hold.measuring(hold.generation) }

    @Test fun `bascule, le film attend que la télé reprenne l'image`() {
        measuring(); assertTrue(hold.holds())
        hold.decided(hold.generation, switched = true)
        now += FrameRateHold.SETTLE_MS - 1; assertTrue(hold.holds())
        now += 1; assertFalse(hold.holds()); assertFalse(hold.active())
    }

    @Test fun `le son reste fermé jusqu'au retour de la télé, même si le film est parti`() {
        measuring(); assertTrue(hold.soundWaits())
        hold.decided(hold.generation, switched = true)
        hold.started(); assertTrue(hold.soundWaits())
        now += FrameRateHold.SETTLE_MS; assertFalse(hold.soundWaits())
        measuring(); hold.decided(hold.generation, switched = false); assertFalse(hold.soundWaits())
        measuring(); hold.decided(hold.generation, switched = true); hold.arm(false); assertFalse(hold.soundWaits())
    }

    @Test fun `aucune bascule nécessaire, départ immédiat`() {
        measuring(); hold.decided(hold.generation, switched = false)
        assertFalse(hold.holds())
    }

    @Test fun `cadence jamais trouvée, attente bornée`() {
        measuring(); now += 60_000   // chargement lent : ne compte pas
        assertTrue(hold.holds())
        now += FrameRateHold.MEASURE_MS; assertFalse(hold.holds())
        hold.decided(hold.generation, switched = true); assertFalse(hold.holds())   // film déjà parti
    }

    @Test fun `option coupée ou flux sans piste mesurable, rien n'est retenu`() {
        hold.arm(false); hold.measuring(hold.generation); assertFalse(hold.holds())
        hold.arm(true); assertFalse(hold.holds())
    }

    @Test fun `mesure du film précédent ignorée`() {
        measuring(); val old = hold.generation
        measuring(); hold.decided(old, switched = false)
        assertTrue(hold.holds())
    }

    /** Images dans l'ordre de décodage (I P B B), horodatages MKV arrondis à la milliseconde. */
    private fun decodeOrder(fps: Double, n: Int, fromUs: Long = 0) = (0 until n).map { i ->
        val shown = if (i == 0) 0 else { val g = (i - 1) / 3; when ((i - 1) % 3) { 0 -> g * 3 + 3; 1 -> g * 3 + 1; else -> g * 3 + 2 } }
        fromUs + Math.round(shown * 1_000 / fps) * 1_000
    }

    private fun measure(times: List<Long>) = CadenceSampler().let { s -> times.mapNotNull(s::add) }

    @Test fun `cadence trouvée malgré les images B`() {
        for ((real, expected) in listOf(23.976 to 23.976f, 25.0 to 25f, 50.0 to 50f)) {
            val found = measure(decodeOrder(real, 200))
            assertEquals(1, found.size)
            val snapped = FrameRatePolicy.snap(found.single())!!
            assertTrue("$real -> $snapped", FrameRatePolicy.compatible(expected, snapped))
        }
    }

    @Test fun `reprise au milieu du film`() {
        val found = measure(decodeOrder(25.0, 20) + decodeOrder(25.0, 80, fromUs = 4_200_000_000L))
        assertEquals(25f, FrameRatePolicy.snap(found.single()))
    }

    @Test fun `la piste vidéo téléchargée déclenche la mesure, pas la piste audio`() {
        class Fake : androidx.media3.extractor.Extractor {
            lateinit var out: androidx.media3.extractor.ExtractorOutput
            override fun sniff(input: androidx.media3.extractor.ExtractorInput) = true
            override fun init(output: androidx.media3.extractor.ExtractorOutput) { out = output }
            override fun read(input: androidx.media3.extractor.ExtractorInput, seekPosition: androidx.media3.extractor.PositionHolder) = 0
            override fun seek(position: Long, timeUs: Long) = Unit
            override fun release() = Unit
        }
        val fake = Fake()
        val found = ArrayList<Pair<Int, Float>>()
        hold.arm(true)
        val gen = hold.generation
        CadenceExtractorsFactory({ arrayOf(fake) }, hold) { g, f -> found += g to f }.createExtractors().single()
            .init(object : androidx.media3.extractor.ExtractorOutput {
                override fun track(id: Int, type: Int) = androidx.media3.extractor.DiscardingTrackOutput()
                override fun endTracks() = Unit
                override fun seekMap(seekMap: androidx.media3.extractor.SeekMap) = Unit
            })
        val audio = fake.out.track(1, androidx.media3.common.C.TRACK_TYPE_AUDIO)
        decodeOrder(25.0, 80).forEach { audio.sampleMetadata(it, 0, 1, 0, null) }
        assertFalse(hold.active()); assertTrue(found.isEmpty())
        val video = fake.out.track(2, androidx.media3.common.C.TRACK_TYPE_VIDEO)
        assertTrue(hold.active())
        decodeOrder(25.0, 80).forEach { video.sampleMetadata(it, 0, 1, 0, null) }
        assertEquals(gen, found.single().first); assertEquals(25f, FrameRatePolicy.snap(found.single().second))
    }

    @Test fun `pas assez d'images, inconnue`() = assertNull(measure(decodeOrder(25.0, 59)).firstOrNull())
}
