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
    }

    @Test fun reglages_gardesDUneLectureALAutre() {
        AudioTuning(ctx).apply { setDelayMs(150); setVoice(VoiceBoost.STRONG) }
        assertEquals(AudioTuning.Values(150, VoiceBoost.STRONG), AudioTuning(ctx).state.value)
        AudioTuning(ctx).setDelayMs(9_000)
        assertEquals(500, AudioTuning(ctx).state.value.delayMs)
    }
}
