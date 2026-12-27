package com.ultratv.tv.nativeapp.ui.player.engine

import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.adaptive.NetworkMonitor
import com.ultratv.tv.nativeapp.adaptive.ResolvedPlayback
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Source d'un direct en panne : une autre copie de la chaîne est demandée au lecteur, sinon le comportement d'avant est gardé. */
@OptIn(ExperimentalCoroutinesApi::class)
@androidx.media3.common.util.UnstableApi
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class PlaybackSessionOtherCopyTest {

    private class FakeEngine(override val kind: EngineKind, override val config: EngineConfig) : PlayerEngine {
        val loads = mutableListOf<String>()
        val bus = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val view: View = View(ApplicationProvider.getApplicationContext())
        override val events = bus
        override val reusable: Boolean get() = true
        val starts = mutableListOf<Long>()
        override fun load(url: String, startPositionMs: Long) { loads += url; starts += startPositionMs }
        var silent = false
        var released = false
        override fun audioNeverStarted() = silent
        var offsetMs = 0L
        override fun audioOffsetMs() = offsetMs
        override fun play() {}
        override fun pause() {}
        override fun seekTo(ms: Long) {}
        override var isPlaying = true
        var held = false
        override val playHeld get() = held
        var bytes = -1L
        override fun bytesReceived() = bytes
        var otherTrack = false
        var trackTries = 0
        override fun tryNextAudioTrack(): Boolean { trackTries++; return otherTrack }
        override var positionMs = 0L
        override val durationMs = -1L
        override fun audioTracks() = emptyList<TrackInfo>()
        override fun subtitleTracks() = emptyList<TrackInfo>()
        override fun selectAudio(id: String) {}
        override fun selectSubtitle(id: String?) {}
        override fun setAspect(mode: AspectMode) {}
        override fun setSpeed(speed: Float) {}
        override val hasVideo = true
        override fun limitQuality(maxHeight: Int, maxBitrateBps: Int?) {}
        override fun stats() = EngineStats()
        override fun release() { released = true }
    }

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val buffer = BufferPlanner.resolve(BufferPreset.AUTO, CustomBuffer(), 192, lowRam = false)
    private val settings = ResolvedPlayback(
        engine = EngineChoice.EXO, decoder = DecoderMode.AUTO, buffer = buffer, bufferPreset = BufferPreset.AUTO,
        maxVideoHeight = 0, maxVideoBitrateBps = null, preferH264 = false,
        manualEngine = false, manualDecoder = false, manualBuffer = false,
    )
    private val scope = TestScope(StandardTestDispatcher())

    @org.junit.Before fun visible() { com.ultratv.tv.nativeapp.ui.common.AppForeground.visible = true }
    @org.junit.After fun hidden() { com.ultratv.tv.nativeapp.ui.common.AppForeground.visible = false; scope.cancel() }
    private val created = mutableListOf<FakeEngine>()

    private val memo = LiveEngineMemo()
    private val memory = InMemoryChannelPlaybackMemory()

    private fun session(
        isLive: Boolean = true, choice: EngineChoice = EngineChoice.EXO,
        lookup: (suspend (String) -> com.ultratv.tv.nativeapp.data.m3u.StreamProps?)? = null,
    ) = PlaybackSession(
        ctx, scope, FrameLayout(ctx), { settings.copy(engine = choice) }, memory, NetworkMonitor(ctx),
        isLive = isLive, autoFrameRate = false, userAgent = "test",
        engineFactory = { k, c -> FakeEngine(k, c).also { created += it } },
        liveEngineMemo = memo, propsLookup = lookup,
    )

    private fun emit(e: EngineEvent) { created.last().bus.tryEmit(e); scope.runCurrent() }

    private var asked = 0
    private fun PlaybackSession.withCopy(found: Boolean) = apply { otherCopy = { asked++; found } }
    private fun PlaybackSession.fail(cause: LiveRecoveryPolicy.Cause) {
        PlaybackSession::class.java.getDeclaredMethod("reconnectLive", LiveRecoveryPolicy.Cause::class.java).apply { isAccessible = true }.invoke(this, cause)
        scope.advanceTimeBy(11_000); scope.runCurrent()
    }

    @Test
    fun sonDecaleDansLeSignal_autreCopie_sansRelanceDuMemeFlux() {
        val s = session().withCopy(true); s.start("http://a/1", "1:a"); scope.runCurrent()
        created.last().offsetMs = 25_000; created.last().silent = true
        emit(EngineEvent.FirstFrame); scope.advanceTimeBy(20_000); scope.runCurrent()
        assertEquals(1, asked)
        assertEquals(1, created.size)
        assertEquals(false, memo.prefersPlatformAudio("1:a"))
    }

    @Test
    fun sonDecale_aucuneAutreCopie_unSeulAvis_laLectureContinue() {
        val s = session().withCopy(false); s.start("http://a/1", "1:a"); scope.runCurrent()
        val seen = mutableListOf<Notice>()
        scope.backgroundScope.launch { s.notices.collect { seen += it } }; scope.runCurrent()
        created.last().offsetMs = 25_000
        emit(EngineEvent.FirstFrame); scope.advanceTimeBy(20_000); scope.runCurrent()
        assertEquals(1, asked)
        assertEquals(listOf(Notice.SOUND_OFFSET), seen)
        assertEquals(1, created.size)
    }

    @Test
    fun sonDecale_puisLecteurBloque_jamaisImageSeule() {
        val s = session().withCopy(false); s.start("http://a/1", "1:a"); scope.runCurrent()
        memo.preferPlatformAudio("1:a")
        created.last().offsetMs = 30_000; created.last().silent = true
        emit(EngineEvent.FirstFrame); scope.advanceTimeBy(5_000); scope.runCurrent()
        s.fail(LiveRecoveryPolicy.Cause.ERROR)
        assertEquals(false, memo.prefersVideoOnly("1:a"))
    }

    @Test
    fun sonDecaleEnApercu_autreCopieSeulementEnPleinEcran() {
        val s = session().withCopy(true); s.previewMode = true; s.start("http://a/1", "1:a"); scope.runCurrent()
        created.last().offsetMs = 25_000
        emit(EngineEvent.FirstFrame); scope.advanceTimeBy(8_000); scope.runCurrent()
        assertEquals(0, asked)
        s.previewMode = false; scope.advanceTimeBy(3_000); scope.runCurrent()
        assertEquals(1, asked)
    }

    @Test
    fun sonNormal_aucunChangement() {
        val s = session().withCopy(true); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame); scope.advanceTimeBy(20_000); scope.runCurrent()
        assertEquals(0, asked)
    }

    @Test
    fun troisGels_autreCopieAvantVlc() {
        val s = session(choice = EngineChoice.AUTO).withCopy(true); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(3) { s.fail(LiveRecoveryPolicy.Cause.FROZEN); if (it < 2) emit(EngineEvent.FirstFrame) }
        assertEquals(1, asked)
        assertEquals(false, created.any { it.kind == EngineKind.VLC })
        assertEquals(false, memo.prefersVlc("1:a"))
    }

    @Test
    fun troisGels_aucuneAutreCopie_vlcCommeAvant() {
        val s = session(choice = EngineChoice.AUTO).withCopy(false); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(3) { s.fail(LiveRecoveryPolicy.Cause.FROZEN); if (it < 2) emit(EngineEvent.FirstFrame) }
        assertEquals(1, asked)
        assertEquals(EngineKind.VLC, created.last().kind)
    }

    @Test
    fun exoImpose_quatriemePanne_autreCopieDemandeeUneFois() {
        val s = session().withCopy(false); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(3) { s.fail(LiveRecoveryPolicy.Cause.STALL) }
        assertEquals(0, asked)
        s.fail(LiveRecoveryPolicy.Cause.STALL)
        assertEquals(1, asked)
        s.fail(LiveRecoveryPolicy.Cause.STALL)
        assertEquals(1, asked)
    }

    @Test
    fun finsDeSessionDuServeur_pasDeChangementDeCopie() {
        val s = session().withCopy(true); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(5) { s.fail(LiveRecoveryPolicy.Cause.ENDED) }
        assertEquals(0, asked)
    }

    @Test
    fun echecAuDemarrage_autreCopie_pasDEcranDErreur() {
        val s = session().withCopy(true); s.start("http://a/1", "1:a"); scope.runCurrent()
        repeat(4) { if (asked == 0) { emit(EngineEvent.Error(PlayErrorKind.NOT_FOUND, 404)); scope.advanceTimeBy(2_000); scope.runCurrent() } }
        assertEquals(1, asked)
        assertEquals(Phase.LOADING, s.state.value.phase)
    }

    @Test
    fun echecAuDemarrage_aucuneCopie_ecranDErreur() {
        val s = session().withCopy(false); s.start("http://a/1", "1:a"); scope.runCurrent()
        repeat(4) { if (s.state.value.phase != Phase.ERROR) { emit(EngineEvent.Error(PlayErrorKind.NOT_FOUND, 404)); scope.advanceTimeBy(2_000); scope.runCurrent() } }
        assertEquals(Phase.ERROR, s.state.value.phase)
    }

    /** Connexion unique déjà prise ou trop de demandes : essayer d'autres copies couperait l'autre appareil. */
    @Test
    fun refusDuFournisseur_jamaisDAutreCopie() {
        val s = session().withCopy(true); s.start("http://a/1", "1:a"); scope.runCurrent()
        repeat(4) { if (s.state.value.phase != Phase.ERROR) { emit(EngineEvent.Error(PlayErrorKind.REFUSED, 403)); scope.advanceTimeBy(2_000); scope.runCurrent() } }
        assertEquals(0, asked)
        assertEquals(Phase.ERROR, s.state.value.phase)
    }

    @Test
    fun apercuEtDiffere_jamaisDAutreCopie() {
        val s = session().withCopy(true); s.previewMode = true; s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.Error(PlayErrorKind.NOT_FOUND, 404)); scope.advanceTimeBy(2_000); scope.runCurrent()
        s.previewMode = false; s.liveReconnect = false; s.start("http://a/2", "1:b"); scope.runCurrent()
        repeat(3) { emit(EngineEvent.Error(PlayErrorKind.NOT_FOUND, 404)); scope.advanceTimeBy(2_000); scope.runCurrent() }
        assertEquals(0, asked)
    }

    @Test
    fun sansAucunSon_audioDuSysteme_puisAutreCopie_pasDImageMuette() {
        val s = session().withCopy(true); s.start("http://a/1", "1:a"); scope.runCurrent()
        repeat(2) {
            created.last().silent = true
            emit(EngineEvent.FirstFrame)
            scope.advanceTimeBy(9_000); scope.runCurrent()
        }
        assertEquals(1, asked)
        assertEquals(true, memo.prefersPlatformAudio("1:a"))
        assertEquals(false, memo.prefersVideoOnly("1:a"))
    }
}
