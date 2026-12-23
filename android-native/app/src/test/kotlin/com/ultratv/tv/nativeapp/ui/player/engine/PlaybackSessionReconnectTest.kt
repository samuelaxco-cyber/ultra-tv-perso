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
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Direct coupé par le serveur (session fermée, réseau, flux figé) : reconnexion automatique sur la même adresse. */
@OptIn(ExperimentalCoroutinesApi::class)
@androidx.media3.common.util.UnstableApi
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class PlaybackSessionReconnectTest {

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

    @Test
    fun gelsRepetes_recreentLeMoteurEnConservantLaChaineEtLeDecodeur() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        val freeze = PlaybackSession::class.java.getDeclaredMethod("reconnectLive", LiveRecoveryPolicy.Cause::class.java).apply { isAccessible = true }
        emit(EngineEvent.FirstFrame)
        freeze.invoke(s, LiveRecoveryPolicy.Cause.FROZEN)
        scope.advanceTimeBy(600); scope.runCurrent()
        assertEquals(1, created.size)
        assertEquals(2, created.first().loads.size)
        emit(EngineEvent.FirstFrame)
        freeze.invoke(s, LiveRecoveryPolicy.Cause.FROZEN)
        scope.advanceTimeBy(1_100); scope.runCurrent()
        assertEquals(2, created.size)
        assertEquals(listOf("http://a/1"), created.last().loads)
        assertEquals(DecoderMode.AUTO, created.last().config.decoder)
        assertEquals(EngineKind.EXO, created.last().kind)
    }

    @Test
    fun directQuiJouait_serveurFermeLaSession_seReconnecte() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Ended)
        scope.advanceTimeBy(600); scope.runCurrent()
        assertEquals(listOf("http://a/1", "http://a/1"), created.single().loads)
        assertEquals(Phase.LOADING == s.state.value.phase || s.state.value.phase == Phase.PLAYING, true)
    }

    @Test
    fun directQuiJouait_erreurReseau_seReconnecteSansChangerDeMoteur() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Error(PlayErrorKind.NETWORK))
        scope.advanceTimeBy(600); scope.runCurrent()
        assertEquals(1, created.size)
        assertEquals(2, created.single().loads.size)
    }

    @Test
    fun directFigeEnChargement_seReconnecteApres12s() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Buffering)
        scope.advanceTimeBy(11_000); scope.runCurrent()
        assertEquals(1, created.single().loads.size)
        scope.advanceTimeBy(2_000); scope.runCurrent()
        assertEquals(2, created.single().loads.size)
    }

    @Test
    fun directRepartiAvantLeDelai_pasDeReconnexion() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Buffering)
        scope.advanceTimeBy(3_000); scope.runCurrent()
        emit(EngineEvent.Ready)
        scope.advanceTimeBy(20_000); scope.runCurrent()
        assertEquals(1, created.single().loads.size)
    }

    @Test
    fun coupuresRepetees_abandonApresLesTentatives() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(9) {
            emit(EngineEvent.Ended)
            scope.advanceTimeBy(11_000); scope.runCurrent()
        }
        assertEquals(Phase.ERROR, s.state.value.phase)
        assertEquals(9, created.single().loads.size)   // 1 ouverture + 8 reconnexions
    }

    @Test
    fun video_aLaDemande_finNormale_pasDeReconnexion() {
        val s = session(isLive = false); s.start("http://a/film", "1:f"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Ended)
        scope.advanceTimeBy(5_000); scope.runCurrent()
        assertEquals(Phase.ENDED, s.state.value.phase)
        assertEquals(1, created.single().loads.size)
    }

    @Test
    fun directJamaisDemarre_erreurReseau_pasDeBoucleDeReconnexion() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.Error(PlayErrorKind.NOT_FOUND))
        scope.advanceTimeBy(15_000); scope.runCurrent()
        assertEquals(Phase.ERROR, s.state.value.phase)
    }

    @Test
    fun replay_finNormale_pasDeReconnexion() {
        val s = session(); s.liveReconnect = false; s.start("http://a/replay", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Ended)
        scope.advanceTimeBy(15_000); scope.runCurrent()
        assertEquals(Phase.ENDED, s.state.value.phase)
        assertEquals(1, created.single().loads.size)
    }

    @Test
    fun appliEnArrierePlan_pasDeRechargement() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        com.ultratv.tv.nativeapp.ui.common.AppForeground.visible = false
        emit(EngineEvent.Ended)
        scope.advanceTimeBy(15_000); scope.runCurrent()
        assertEquals(1, created.single().loads.size)
    }

    @Test
    fun directQuiJouait_formatIllisible_deuxReconnexionsPuisRepli() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        repeat(2) {
            emit(EngineEvent.FirstFrame)
            emit(EngineEvent.Error(PlayErrorKind.FORMAT))
            scope.advanceTimeBy(2_000); scope.runCurrent()
        }
        assertEquals(DecoderMode.AUTO, created.last().config.decoder)   // la même combinaison est relancée
        val before = created.size
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Error(PlayErrorKind.FORMAT))
        scope.advanceTimeBy(2_000); scope.runCurrent()
        assertEquals(before + 1, created.size)                           // 3e : vrai format illisible, repli
    }

    @Test
    fun directQuiJouait_adresseIntrouvable_seReconnecte() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Error(PlayErrorKind.NOT_FOUND, 404))
        scope.advanceTimeBy(600); scope.runCurrent()
        assertEquals(2, created.single().loads.size)
    }

    @Test
    fun film_coupureEtReessayer_reprennentALaPositionAtteinte() {
        val s = session(isLive = false); s.start("http://a/film", "1:f", 0); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        created.last().positionMs = 3_600_000
        emit(EngineEvent.Error(PlayErrorKind.NETWORK))
        scope.advanceTimeBy(3_000); scope.runCurrent()
        assertEquals(3_600_000L, created.last().starts.last())
        emit(EngineEvent.FirstFrame)
        created.last().positionMs = 3_700_000
        s.retryByUser(); scope.runCurrent()
        assertEquals(3_700_000L, created.last().starts.last())
    }

    @Test
    fun filmSuivant_nePrendPasLaPositionDuPrecedent() {
        val s = session(isLive = false); s.start("http://a/film", "1:f", 0); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        created.last().positionMs = 3_600_000
        s.start("http://a/film2", "1:g", 0); scope.runCurrent()
        assertEquals(0L, created.last().starts.last())
    }

    @Test
    fun directSansSon_audioDuSystemePuisImageSeule() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        created.last().silent = true
        emit(EngineEvent.FirstFrame)
        scope.advanceTimeBy(4_100); scope.runCurrent()
        assertEquals(true, created.last().config.platformAudioFirst); assertEquals(false, created.last().config.audioOff)
        created.last().silent = true
        emit(EngineEvent.FirstFrame)
        scope.advanceTimeBy(4_100); scope.runCurrent()
        assertEquals(true, created.last().config.audioOff)
        // La chaîne suivante garde son propre son : le moteur muet n'est pas réutilisé.
        s.start("http://a/2", "1:b"); scope.runCurrent()
        assertEquals(false, created.last().config.audioOff); assertEquals(false, created.last().config.platformAudioFirst)
    }

    @Test
    fun abandon_nouvelEssaiAutomatiqueSansAppuyer() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(9) { emit(EngineEvent.Ended); scope.advanceTimeBy(11_000); scope.runCurrent() }
        assertEquals(Phase.ERROR, s.state.value.phase)
        val before = created.sumOf { it.loads.size }
        scope.advanceTimeBy(COMEBACK_MS); scope.runCurrent()
        assertEquals(before + 1, created.sumOf { it.loads.size })
        emit(EngineEvent.FirstFrame)
        assertEquals(Phase.PLAYING, s.state.value.phase)
    }

    @Test
    fun appliQuittee_leDirectLibereLaConnexion_puisReprend() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        s.suspendLive()
        assertEquals(true, created.single().released); assertEquals(null, s.engine)
        scope.advanceTimeBy(60_000); scope.runCurrent()
        assertEquals(1, created.size)
        s.retry(); scope.runCurrent()
        assertEquals(listOf("http://a/1"), created.last().loads); assertEquals(2, created.size)
    }

    @Test
    fun reessayer_apresAbandon_repartDeZero() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(9) { emit(EngineEvent.Ended); scope.advanceTimeBy(11_000); scope.runCurrent() }
        assertEquals(Phase.ERROR, s.state.value.phase)
        s.retry(); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Ended)
        scope.advanceTimeBy(600); scope.runCurrent()
        assertEquals(Phase.LOADING == s.state.value.phase || s.state.value.phase == Phase.PLAYING, true)
    }

    // Boucle gel / reconnexion relevée sur la box (1.3.73-rc7) : 3 pannes ExoPlayer rapprochées → VLC pour la chaîne,
    // retenu pour la session (pas sur disque), et la chaîne rouverte plus tard repart directement sur VLC.
    @Test
    fun pannesExoRepetees_basculeSurVlcPourLaSession() {
        val s = session(choice = EngineChoice.AUTO); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Error(PlayErrorKind.NETWORK)); scope.advanceTimeBy(600); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Error(PlayErrorKind.NETWORK)); scope.advanceTimeBy(1_100); scope.runCurrent()
        assertEquals(listOf(EngineKind.EXO), created.map { it.kind })
        assertEquals(3, created.single().loads.size)
        emit(EngineEvent.FirstFrame)
        emit(EngineEvent.Error(PlayErrorKind.NETWORK)); scope.advanceTimeBy(600); scope.runCurrent()
        assertEquals(listOf(EngineKind.EXO, EngineKind.VLC), created.map { it.kind })
        assertEquals(EngineKind.VLC, s.state.value.combo.engine)
        assertEquals(true, memo.prefersVlc("1:a"))
        emit(EngineEvent.FirstFrame); scope.advanceTimeBy(6_000); scope.runCurrent()
        assertEquals(null, memory.combo("1:a"))          // jamais retenu durablement
        // Zap ailleurs puis retour sur la chaîne : VLC d'emblée.
        s.start("http://a/2", "1:b"); scope.runCurrent()
        assertEquals(EngineKind.EXO, created.last().kind)
        s.start("http://a/1", "1:a"); scope.runCurrent()
        assertEquals(EngineKind.VLC, created.last().kind)
    }

    @Test
    fun exoImpose_pannesRepetees_resteSurExo() {
        val s = session(choice = EngineChoice.EXO); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(4) { emit(EngineEvent.Error(PlayErrorKind.NETWORK)); scope.advanceTimeBy(4_000); scope.runCurrent(); emit(EngineEvent.FirstFrame) }
        assertEquals(listOf(EngineKind.EXO), created.map { it.kind })
        assertEquals(5, created.single().loads.size)
    }

    // Reconnexions qui se succèdent malgré des images entre deux : le compteur ne repart plus à zéro (avant : « #1 »
    // à chaque fois, sans fin) ; au plafond, écran d'erreur.
    @Test
    fun boucleDeReconnexions_plafonnee() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(9) { emit(EngineEvent.FirstFrame); emit(EngineEvent.Error(PlayErrorKind.NETWORK)); scope.advanceTimeBy(11_000); scope.runCurrent() }
        assertEquals(Phase.ERROR, s.state.value.phase)
        assertEquals(9, created.single().loads.size)
    }

    /** Direct sans son, resté en chargement : image là, rien ne joue. */
    private fun muetEnChargement(): PlaybackSession {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        created.last().apply { silent = true; isPlaying = false; bytes = 0; otherTrack = true }
        emit(EngineEvent.FirstFrame)
        return s
    }

    private fun avance(ms: Long) { scope.advanceTimeBy(ms); scope.runCurrent() }

    @Test
    fun sonMuetEnChargement_octetsQuiArrivent_pisteSuivante() {
        muetEnChargement()
        created.last().bytes = 5_000_000
        avance(4_100)
        assertEquals(1, created.last().trackTries)
    }

    @Test
    fun sonMuetEnChargement_reseauLent_rienNeChange() {
        muetEnChargement()
        created.last().bytes = 100_000
        avance(30_000)
        assertEquals(0, created.single().trackTries)
        assertEquals(false, created.single().config.platformAudioFirst)
        assertEquals(1, created.single().loads.size)
    }

    @Test
    fun sonMuetPendantUnAppel_essaiSeulementApres() {
        muetEnChargement()
        created.last().apply { held = true; bytes = 5_000_000 }
        avance(30_000)
        assertEquals(0, created.last().trackTries)
        created.last().held = false
        avance(6_000)
        assertEquals(1, created.last().trackTries)
    }

    @Test
    fun chargementMuet_casLimites() {
        assertEquals(false, silentLoading(3_999, -1))
        assertEquals(true, silentLoading(4_000, -1))
        assertEquals(false, silentLoading(4_000, 2_999_999))
        assertEquals(true, silentLoading(4_000, 3_000_000))
        assertEquals(false, silentLoading(7_999, 500_000))
        assertEquals(true, silentLoading(8_000, 500_000))
        assertEquals(false, silentLoading(8_000, 499_999))
        assertEquals(false, silentLoading(60_000, 0))
    }

    @Test
    fun attentesDeRelance_casLimites() {
        assertEquals(listOf(30_000L, 30_000L, 60_000L, 120_000L, 240_000L, 300_000L, 300_000L), listOf(-1, 0, 1, 2, 3, 4, 100).map(::comebackDelayMs))
    }

    @Test
    fun refusDuServeur_casLimites() {
        assertEquals(true, refusedByServer(PlayErrorKind.REFUSED, null))
        assertEquals(true, refusedByServer(PlayErrorKind.PORTAL_REFUSED, null))
        listOf(400, 401, 403, 458, 499).forEach { assertEquals("$it", true, refusedByServer(PlayErrorKind.NETWORK, it)) }
        listOf(null, 399, 404, 408, 410, 500, 503).forEach { assertEquals("$it", false, refusedByServer(PlayErrorKind.NETWORK, it)) }
    }

    /** Lecture des propriétés retenue à la main : l'ouverture reste en attente tant qu'on ne la libère pas. */
    private val gates = mutableListOf<kotlinx.coroutines.CompletableDeferred<com.ultratv.tv.nativeapp.data.m3u.StreamProps?>>()
    private fun slowSession() = session(lookup = { kotlinx.coroutines.CompletableDeferred<com.ultratv.tv.nativeapp.data.m3u.StreamProps?>().also { gates += it }.await() })
    private fun libere() { gates.last().complete(null); scope.runCurrent() }
    private fun visible(v: Boolean) { com.ultratv.tv.nativeapp.ui.common.AppForeground.visible = v }
    private fun ouvertes() = created.flatMap { it.loads }

    @Test
    fun accueilPendantUnZap_auRetourCestLaChaineDemandee() {
        val s = slowSession(); s.start("http://a/1", "1:a"); scope.runCurrent(); libere()
        emit(EngineEvent.FirstFrame)
        s.start("http://a/2", "1:b"); scope.runCurrent()
        visible(false); s.suspendLive(); libere(); avance(60_000)
        assertEquals(listOf("http://a/1"), ouvertes())
        visible(true); s.resumeLive(); scope.runCurrent(); libere()
        assertEquals(listOf("http://a/1", "http://a/2"), ouvertes())
    }

    @Test
    fun accueilPendantLaPremiereOuverture_rienEnArrierePlan() {
        val s = slowSession(); s.start("http://a/2", "1:b"); scope.runCurrent()
        visible(false); s.suspendLive(); libere(); avance(60_000)
        assertEquals(0, created.size)
        visible(true); s.resumeLive(); scope.runCurrent(); libere()
        assertEquals(listOf("http://a/2"), ouvertes())
    }

    @Test
    fun ouvertureDemandeeAppliInvisible_attendLeRetour() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        visible(false); s.suspendLive()
        s.start("http://a/2", "1:b"); avance(60_000)
        assertEquals(listOf("http://a/1"), ouvertes())
        visible(true); s.resumeLive(); scope.runCurrent()
        assertEquals(listOf("http://a/1", "http://a/2"), ouvertes())
    }

    @Test
    fun appliVisible_startOuvreSansResumeLive() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        s.suspendLive()
        s.start("http://a/2", "1:b"); scope.runCurrent()
        assertEquals(listOf("http://a/1", "http://a/2"), ouvertes())
    }

    @Test
    fun refusDuFournisseur_deuxRelancesPuisPlusRien() {
        for (code in listOf(403, 458)) {
            val s = session(); s.start("http://a/$code", "1:$code"); scope.runCurrent()
            emit(EngineEvent.FirstFrame)
            repeat(9) { emit(EngineEvent.Error(PlayErrorKind.REFUSED, code)); avance(11_000) }
            assertEquals(Phase.ERROR, s.state.value.phase)
            val before = ouvertes().size
            var tries = 0
            // Pas d'une seconde : l'essai est refusé aussitôt ouvert, avant tout délai de démarrage.
            repeat(3_600) {
                avance(1_000)
                if (ouvertes().size > before + tries) { tries++; emit(EngineEvent.Error(PlayErrorKind.REFUSED, code)) }
            }
            assertEquals("$code", 2, tries)
            assertEquals("$code", before + 2, ouvertes().size)
            assertEquals(Phase.ERROR, s.state.value.phase)
        }
    }

    @Test
    fun choixDuLecteurPendantUneRelance_essaiNormal() {
        val s = session(); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(9) { emit(EngineEvent.Ended); avance(11_000) }
        assertEquals(Phase.ERROR, s.state.value.phase)
        val abandon = ouvertes().size
        while (ouvertes().size == abandon) avance(1_000)
        s.switchTo(Combo(EngineKind.EXO, DecoderMode.AUTO)); scope.runCurrent()
        val before = ouvertes().size
        emit(EngineEvent.Error(PlayErrorKind.NETWORK))
        assertEquals(false, s.state.value.phase == Phase.ERROR)
        avance(1_600)
        assertEquals(before + 1, ouvertes().size)
        assertEquals(EngineKind.EXO, created.last().kind)
    }

    @Test
    fun panneReseau_relancesEspacees_douzeAuPlus_sansVlcNiMemoire() {
        val s = session(choice = EngineChoice.AUTO); s.start("http://a/1", "1:a"); scope.runCurrent()
        emit(EngineEvent.FirstFrame)
        repeat(9) { emit(EngineEvent.Ended); avance(11_000) }
        assertEquals(Phase.ERROR, s.state.value.phase)
        // L'abandon est survenu pendant le dernier pas de 11 s : la première attente est déjà entamée.
        var before = ouvertes().size
        var waited = 0L
        while (ouvertes().size == before) { avance(1_000); waited += 1_000 }
        assertEquals(true, waited in 19_000L..30_000L)
        for (i in 1..11) {
            emit(EngineEvent.Error(PlayErrorKind.NETWORK))
            before = ouvertes().size
            avance(comebackDelayMs(i) - 2_000)
            assertEquals("essai ${i + 1} trop tôt", before, ouvertes().size)
            avance(2_000)
            assertEquals("essai ${i + 1}", before + 1, ouvertes().size)
        }
        emit(EngineEvent.Error(PlayErrorKind.NETWORK))
        before = ouvertes().size
        avance(3_600_000)
        assertEquals(before, ouvertes().size)
        assertEquals(Phase.ERROR, s.state.value.phase)
        assertEquals(listOf(EngineKind.EXO), created.map { it.kind }.distinct())
        assertEquals(false, memo.prefersVlc("1:a"))
        assertEquals(null, memory.combo("1:a"))
    }
}
