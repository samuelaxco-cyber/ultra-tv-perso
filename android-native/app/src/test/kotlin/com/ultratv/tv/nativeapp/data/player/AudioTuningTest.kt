package com.ultratv.tv.nativeapp.data.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class AudioTuningTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Test fun delai_pasDe50_borneA500() {
        assertEquals(50, AudioDelay.step(0, 1))
        assertEquals(-50, AudioDelay.step(0, -1))
        assertEquals(500, AudioDelay.step(500, 1))
        assertEquals(-500, AudioDelay.step(-500, -1))
        assertEquals("+100 ms", AudioDelay.label(100))
        assertEquals("−50 ms", AudioDelay.label(-50))
        assertEquals("0 ms", AudioDelay.label(0))
        assertEquals("+2.5 s", AudioDelay.label(2_500)); assertEquals("−5 s", AudioDelay.label(-5_000))
    }

    @Test fun reglages_gardesDUneLectureALAutre() {
        AudioTuning(ctx).apply { setDelayMs(150); setVoice(VoiceBoost.STRONG) }
        assertEquals(AudioTuning.Values(150, VoiceBoost.STRONG), AudioTuning(ctx).state.value)
        AudioTuning(ctx).setDelayMs(9_000)
        assertEquals(500, AudioTuning(ctx).state.value.delayMs)
    }

    @Test fun direct_bornesElargies_etPasCroissants() {
        assertEquals(600, AudioDelay.step(500, 1, live = true))
        assertEquals(450, AudioDelay.step(500, -1, live = true))
        assertEquals(2_000, AudioDelay.step(1_900, 1, live = true))
        assertEquals(2_500, AudioDelay.step(2_000, 1, live = true))
        assertEquals(1_900, AudioDelay.step(2_000, -1, live = true))
        assertEquals(-600, AudioDelay.step(-500, -1, live = true))
        assertEquals(-450, AudioDelay.step(-500, 1, live = true))
        assertEquals(-2_500, AudioDelay.step(-2_000, -1, live = true))
        assertEquals(15_000, AudioDelay.step(15_000, 1, live = true))
        assertEquals(-5_000, AudioDelay.step(-5_000, -1, live = true))
        // Aller puis retour : on retombe sur les mêmes crans.
        var v = 0
        val up = List(37) { AudioDelay.step(v, 1, live = true).also { v = it } }
        val down = List(37) { AudioDelay.step(v, -1, live = true).also { v = it } }
        assertEquals((listOf(0) + up).dropLast(1).reversed(), down)
    }

    @Test fun parChaine_repliGeneral_etZeroMemorise() {
        val t = AudioTuning(ctx)
        t.setDelayMs(200)
        assertEquals(200, t.values("1:a").delayMs)
        t.setDelayMs(3_000, "1:a")
        assertEquals(3_000, AudioTuning(ctx).values("1:a").delayMs)
        assertEquals(200, t.values("1:b").delayMs)
        assertEquals(200, t.values(null).delayMs)
        t.setDelayMs(0, "1:a")
        assertEquals(0, t.values("1:a").delayMs)
        t.setDelayMs(99_000, "1:a"); assertEquals(15_000, t.values("1:a").delayMs)
        t.setDelayMs(-99_000, "1:a"); assertEquals(-5_000, t.values("1:a").delayMs)
        t.setVoice(VoiceBoost.LIGHT)
        assertEquals(VoiceBoost.LIGHT, t.values("1:a").voice)
    }

    @Test fun cleDeChaine_jamaisEcriteEnClair() {
        AudioTuning(ctx).setDelayMs(100, "1:http://hote.invalide/utilisateur/secret")
        val keys = ctx.getSharedPreferences("audio_tuning", Context.MODE_PRIVATE).all.keys
        assertEquals(emptyList<String>(), keys.filter { "hote" in it || "secret" in it })
    }
}
