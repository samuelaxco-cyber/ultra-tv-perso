package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.player.VoiceBoost
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowAudioTrack
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** « Voix plus fortes » mesurée au bout de la vraie chaîne : ce qui est écrit dans la sortie audio d'Android. */
@androidx.media3.common.util.UnstableApi
@RunWith(RobolectricTestRunner::class)
class VoiceBoostSinkTest {
    private fun written(level: VoiceBoost, during: VoiceBoost = level): ShortArray {
        val bytes = ByteArrayOutputStream()
        val l = ShadowAudioTrack.OnAudioDataWrittenListener { _, data, _ -> bytes.write(data) }
        ShadowAudioTrack.addAudioDataListener(l)
        try {
            val voice = VoiceBoostProcessor().apply { this.level = level }
            val sink = JumpTolerantAudioSink(
                DefaultAudioSink.Builder(ApplicationProvider.getApplicationContext())
                    .setAudioProcessors(arrayOf<AudioProcessor>(StereoDownmixProcessor().apply { otherMultichannel = true }, voice)).build(),
                ownDecode = { voice.level != VoiceBoost.OFF },
            )
            sink.configure(AudioSink.AudioSinkConfig.Builder(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(C.ENCODING_PCM_16BIT).setChannelCount(6).setSampleRate(48_000).build()).build())
            sink.play()
            repeat(20) { n ->
                if (n == 10) voice.level = during
                val b = ByteBuffer.allocateDirect(480 * 12).order(ByteOrder.nativeOrder())
                repeat(480 * 6) { b.putShort(3_000) }
                b.flip()
                var tries = 0
                while (!sink.handleBuffer(b, n * 10_000L, 1) && tries++ < 50) Unit
            }
            sink.reset()
        } finally { ShadowAudioTrack.removeAudioDataListener(l) }
        val a = bytes.toByteArray()
        return ShortArray(a.size / 2).also { ByteBuffer.wrap(a).order(ByteOrder.nativeOrder()).asShortBuffer().get(it) }
    }

    /** Trame [i] (6 canaux) : début (après la montée du volume de la sortie) ou fin. */
    private fun ShortArray.at(i: Int) = toList().subList(i * 6, i * 6 + 6)

    @Test fun beaucoup_arriveJusquaLaSortie() {
        val f = written(VoiceBoost.STRONG).let { it.at(it.size / 6 - 1) }
        assertEquals(8_455f, f[2].toFloat(), 40f)
        assertEquals(1_503f, f[0].toFloat(), 20f)
    }

    @Test fun changeEnCoursDeLecture() {
        val out = written(VoiceBoost.OFF, during = VoiceBoost.STRONG)
        assertEquals(3_000, out.at(4_000)[2].toInt())
        assertEquals(8_455f, out.at(out.size / 6 - 1)[2].toFloat(), 40f)
    }
}
