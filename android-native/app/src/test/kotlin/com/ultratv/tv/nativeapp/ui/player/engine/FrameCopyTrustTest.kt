package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Une copie noire d'une SurfaceView n'est crue qu'après une vraie image du même genre (SDR / HDR) sur l'appareil. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class FrameCopyTrustTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun confianceParGenre() {
        ctx.getSharedPreferences("ultra_framecopy", Context.MODE_PRIVATE).edit().clear().commit()
        assertFalse(FrameCopyTrust.trusted(ctx, FrameCopyTrust.SDR))
        assertFalse(FrameCopyTrust.trusted(ctx, FrameCopyTrust.HDR))
        FrameCopyTrust.proved(ctx, FrameCopyTrust.SDR)
        assertTrue(FrameCopyTrust.trusted(ctx, FrameCopyTrust.SDR))
        assertFalse("le HDR se juge à part", FrameCopyTrust.trusted(ctx, FrameCopyTrust.HDR))
        FrameCopyTrust.proved(ctx, FrameCopyTrust.HDR)
        assertTrue(FrameCopyTrust.trusted(ctx, FrameCopyTrust.HDR))
    }

    @Test fun imageNoire_seuil() {
        assertTrue(FrameProbe.isBlack(IntArray(576) { 0xFF000000.toInt() }))
        assertFalse(FrameProbe.isBlack(IntArray(576) { if (it == 7) 0xFFC0C0C0.toInt() else 0xFF000000.toInt() }))
    }
}
