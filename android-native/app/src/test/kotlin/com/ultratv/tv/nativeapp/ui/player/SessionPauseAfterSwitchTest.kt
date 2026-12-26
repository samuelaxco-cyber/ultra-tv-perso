package com.ultratv.tv.nativeapp.ui.player

import android.os.Looper
import com.ultratv.tv.nativeapp.ui.player.engine.DisplayModeGate
import com.ultratv.tv.nativeapp.ui.player.engine.Phase
import com.ultratv.tv.nativeapp.ui.player.engine.PlayerEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** Commande « pause » envoyée par Fire OS à la session média quand notre changement de fréquence coupe la prise HDMI. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionPauseAfterSwitchTest {
    private val calls = mutableListOf<String>()
    private var playing = true
    private val engine = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(PlayerEngine::class.java)) { _, m, _ ->
        when (m.name) {
            "pause" -> { calls += "pause"; playing = false; null }
            "play" -> { calls += "play"; playing = true; null }
            "isPlaying" -> playing
            "getPositionMs" -> 1_000L
            "getDurationMs" -> 60_000L
            else -> error("inattendu : ${m.name}")
        }
    } as PlayerEngine

    @After fun fin() = DisplayModeGate.noteSwitch(1L)

    private fun pause(television: Boolean, switchedAgoMs: Long): EnginePlayer {
        DisplayModeGate.noteSwitch(System.currentTimeMillis() - switchedAgoMs)
        val p = EnginePlayer({ engine }, { Phase.PLAYING }, television)
        p.pause(); shadowOf(Looper.getMainLooper()).idle()
        return p
    }

    @Test fun `télé, juste après la bascule, la lecture continue et reste commandable`() {
        val p = pause(television = true, switchedAgoMs = 240)
        assertEquals(emptyList<String>(), calls)
        assertEquals(true, p.playWhenReady)
        // Passé le délai, la même commande (assistant vocal, télécommande de la télé) met bien en pause.
        DisplayModeGate.noteSwitch(System.currentTimeMillis() - DisplayModeGate.SETTLE_MS)
        p.pause(); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("pause"), calls)
    }

    @Test fun `téléphone, pause respectée`() { pause(television = false, switchedAgoMs = 240); assertEquals(listOf("pause"), calls) }
}
