package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Looper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** « Sortie audio débranchée » reçue par le vrai lecteur Exo : fausse alerte juste après notre bascule HDMI, vraie sinon. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExoUnpluggedTest {
    private fun heldAfterUnplug(television: Boolean, switched: Boolean): Boolean {
        val act = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        shadowOf(act.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, television)
        val e = ExoEngine(act, EngineConfig(DecoderMode.AUTO, BufferParams(5_000, 10_000, 1_000, 2_000, 1_000_000, 5_000), isLive = false, autoFrameRate = true, userAgent = "test"))
        try {
            e.play(); settle()
            assertFalse(e.playHeld)
            DisplayModeGate.noteSwitch(if (switched) System.currentTimeMillis() else 1L)
            act.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY)); settle()
            return e.playHeld
        } finally { e.release(); DisplayModeGate.noteSwitch(1L) }
    }

    /** Media3 enregistre et reçoit sur son fil de lecture : on laisse passer les deux fils. */
    private fun settle() = repeat(10) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }

    @Test fun `télé, juste après la bascule, la lecture continue`() = assertFalse(heldAfterUnplug(television = true, switched = true))
    @Test fun `télé, sans bascule, pause`() = assertTrue(heldAfterUnplug(television = true, switched = false))
    @Test fun `téléphone, casque débranché, pause`() = assertTrue(heldAfterUnplug(television = false, switched = true))
}
