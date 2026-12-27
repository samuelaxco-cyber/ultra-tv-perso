package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy

/** Décalage du son dans la sortie, et refus des formats compressés quand « Voix plus fortes » est active. */
@androidx.media3.common.util.UnstableApi
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class AudioDelaySinkTest {
    private var position = 1_000_000L
    private var delayUs = 0L
    private var own = false
    private var jumps = 0

    private val inner = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, m, _ ->
        when (m.name) {
            "getCurrentPositionUs" -> position
            "supportsFormat" -> true
            "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
            else -> null
        }
    } as AudioSink

    private val sink = JumpTolerantAudioSink(inner, delayUs = { delayUs }, ownDecode = { own }, decodable = { it == MimeTypes.AUDIO_AC3 }).apply {
        setListener(Proxy.newProxyInstance(AudioSink.Listener::class.java.classLoader, arrayOf(AudioSink.Listener::class.java)) { _, m, _ ->
            if (m.name == "onPositionDiscontinuity") jumps++
            null
        } as AudioSink.Listener)
    }

    private fun read() = sink.getCurrentPositionUs(false)

    @Test fun zero_identique() {
        assertEquals(1_000_000L, read())
        position = 1_020_000L
        assertEquals(1_020_000L, read())
        assertEquals(0, jumps)
    }

    @Test fun decalageAjoute_reculAnnonceQuandIlDiminue() {
        delayUs = 100_000
        assertEquals(1_100_000L, read())
        delayUs = 200_000
        assertEquals(1_200_000L, read())
        assertEquals(0, jumps)
        delayUs = -100_000
        assertEquals(900_000L, read())
        assertEquals(1, jumps)
        assertEquals(900_000L, read())
        assertEquals(1, jumps)
    }

    @Test fun positionPasEncoreConnue_intacte() {
        delayUs = 300_000
        position = AudioSink.CURRENT_POSITION_NOT_SET
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, read())
    }

    @Test fun voix_refuseSeulementLeCompresseDecodableParLApp() {
        fun f(mime: String) = Format.Builder().setSampleMimeType(mime).build()
        assertTrue(sink.supportsFormat(f(MimeTypes.AUDIO_AC3)))
        own = true
        assertFalse(sink.supportsFormat(f(MimeTypes.AUDIO_AC3)))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(f(MimeTypes.AUDIO_AC3)))
        assertTrue(sink.supportsFormat(f(MimeTypes.AUDIO_RAW)))
        assertTrue(sink.supportsFormat(f(MimeTypes.AUDIO_DTS)))   // sans décodeur dans l'app : laissé tel quel
    }
}
