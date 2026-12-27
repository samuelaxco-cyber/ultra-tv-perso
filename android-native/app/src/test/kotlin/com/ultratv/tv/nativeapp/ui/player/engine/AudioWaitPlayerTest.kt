package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Context
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioTrack
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

/**
 * Le son attend la télé sans bloquer le film : Media3 ne déclare le lecteur prêt que si la sortie audio dit avoir du son.
 * Sortie fermée et muette = film jamais parti.
 */
@androidx.media3.common.util.UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioWaitPlayerTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    private fun wav(seconds: Int): File {
        val data = 48_000 * 4 * seconds
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
            .putInt(48_000).putInt(48_000 * 4).putShort(4).putShort(16).put("data".toByteArray()).putInt(data)
        return File.createTempFile("son", ".wav", ctx.cacheDir).apply { writeBytes(b.array()) }
    }

    @Test fun `le film devient prêt pendant l'attente, le son s'ouvre après`() {
        var waiting = true
        var written = 0
        val l = ShadowAudioTrack.OnAudioDataWrittenListener { _, d, _ -> written += d.size }
        ShadowAudioTrack.addAudioDataListener(l)
        val factory = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                JumpTolerantAudioSink(DefaultAudioSink.Builder(context).build(), wait = { waiting })
        }
        val player = ExoPlayer.Builder(ctx, factory).build()
        fun until(what: () -> Boolean): Boolean {
            repeat(250) { if (what()) return true; Thread.sleep(20); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
            return what()
        }
        try {
            player.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(wav(4))))
            player.playWhenReady = true
            player.prepare()
            assertTrue("état ${player.playbackState} ${player.playerError}", until { player.playbackState == Player.STATE_READY })
            assertEquals(0, written)
            waiting = false
            assertTrue("aucun son", until { written > 0 })
        } finally { player.release(); ShadowAudioTrack.removeAudioDataListener(l) }
    }
}
