package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowAudioTrack
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Films légèrement décalés selon les fois (27 déc. 2026) : la prise HDMI se coupait alors que du son attendait déjà dans la sortie. */
@androidx.media3.common.util.UnstableApi
@RunWith(RobolectricTestRunner::class)
class AudioReopenSinkTest {
    private var waiting = false
    private var accept = true
    private val calls = ArrayList<String>()
    private val inner = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, m, a ->
        when (m.name) {
            "handleBuffer" -> { calls += "write ${a[1]}"; accept }
            "flush" -> { calls += "flush"; null }
            else -> null
        }
    } as AudioSink
    private val sink = JumpTolerantAudioSink(inner, wait = { waiting })
    private fun block() = ByteBuffer.allocateDirect(1_920).order(ByteOrder.nativeOrder())

    @Test fun `rien n'est écrit pendant la bascule, puis le même bloc passe`() {
        waiting = true
        val b = block()
        assertFalse(sink.handleBuffer(b, 0, 1))
        assertFalse("rien d'ouvert : rien à rouvrir", sink.reopen())
        waiting = false
        assertTrue(sink.handleBuffer(b, 0, 1))
        assertEquals(listOf("write 0"), calls)
    }

    @Test fun `sortie déjà ouverte, l'attente ne coupe pas le son`() {
        sink.handleBuffer(block(), 0, 1); waiting = true
        assertTrue(sink.handleBuffer(block(), 10, 1))
    }

    @Test fun `réouverture une seule fois, entre deux blocs`() {
        sink.handleBuffer(block(), 0, 1)
        accept = false
        val b = block()
        sink.handleBuffer(b, 10, 1)
        assertTrue(sink.reopen())
        accept = true
        sink.handleBuffer(b, 10, 1)       // bloc entamé : terminé d'abord
        sink.handleBuffer(block(), 20, 1)
        sink.handleBuffer(block(), 30, 1)
        assertEquals(listOf("write 0", "write 10", "write 10", "flush", "write 20", "write 30"), calls)
    }

    /** Vraie sortie de Media3 : après réouverture elle joue encore, et son horloge repart de l'heure du bloc suivant. */
    @Test fun `vraie sortie, le son continue après la réouverture`() {
        var written = 0
        val l = ShadowAudioTrack.OnAudioDataWrittenListener { _, data, _ -> written += data.size }
        ShadowAudioTrack.addAudioDataListener(l)
        try {
            val real = JumpTolerantAudioSink(DefaultAudioSink.Builder(ApplicationProvider.getApplicationContext()).build())
            real.configure(AudioSink.AudioSinkConfig.Builder(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(C.ENCODING_PCM_16BIT).setChannelCount(2).setSampleRate(48_000).build()).build())
            real.play()
            fun feed(us: Long) { val b = block(); var n = 0; while (!real.handleBuffer(b, us, 1) && n++ < 50) Unit }
            repeat(5) { feed(it * 10_000L) }
            assertTrue(real.reopen())
            val before = written
            repeat(5) { feed(5_000_000L + it * 10_000L) }
            assertTrue(written > before)
            assertTrue("horloge ${real.getCurrentPositionUs(false)}", real.getCurrentPositionUs(false) >= 5_000_000L)
            real.reset()
        } finally { ShadowAudioTrack.removeAudioDataListener(l) }
    }
}
