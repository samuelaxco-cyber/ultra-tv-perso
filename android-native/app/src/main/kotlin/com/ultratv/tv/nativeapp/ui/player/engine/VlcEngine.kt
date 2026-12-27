package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Context
import android.net.Uri
import android.view.View
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Moteur LibVLC : MPEG-TS difficiles, AC3/E-AC3/DTS sans passthrough, MKV exotiques, flux mal formés.
 * `--quiet` : LibVLC ne journalise rien (ses messages peuvent contenir l'URL du flux).
 */
class VlcEngine(private val ctx: Context, override val config: EngineConfig) : PlayerEngine {
    override val kind = EngineKind.VLC
    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val events: Flow<EngineEvent> = _events

    // Jamais de focus dans la vue vidéo native : la télécommande doit rester sur l'interface (touches perdues en VLC).
    private val layout = VLCVideoLayout(ctx).apply { isFocusable = false; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS }
    override val view: View get() = layout

    private val libVlc: LibVLC
    private val mp: MediaPlayer
    private var firstFrame = false
    @Volatile private var audioDelayMs = config.audioDelayMs
    @Volatile private var voice = config.voiceBoost

    /**
     * Direct : 2 s (borné par le tampon minimum) — 1 s (1.2.37) laissait trop peu de marge sur un fournisseur irrégulier
     * (saccades), 5 s (avant) retardait la première image.
     */
    private val networkCachingMs = if (config.isLive) maxOf(config.buffer.startMs, 2_000).coerceAtMost(maxOf(config.buffer.minMs, 2_000)) else config.buffer.vlcNetworkCachingMs
    @Volatile private var released = false

    /** Appels natifs bloquants (stop, piste vidéo, libération) hors du fil principal, dans l'ordre : voir [VlcCommandQueue]. */
    private val commands = VlcCommandQueue("vlc-engine")

    /**
     * Ce que lit l'interface (position, durée, lecture, pistes, statistiques) : jamais d'appel natif depuis le fil
     * principal (ANR getLength, getVideoTracksCount). Voir [VlcStateCache].
     */
    private val cache = VlcStateCache()
    @Volatile private var voutCount = 0
    private val refreshPending = java.util.concurrent.atomic.AtomicBoolean(false)
    private val autoSelectPending = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Relit pistes et statistiques sur le fil du moteur (une seule demande en attente à la fois). */
    private fun requestRefresh() {
        if (released || !refreshPending.compareAndSet(false, true)) return
        commands.post { refreshPending.set(false); if (!released) refreshNow() }
    }

    private fun refreshNow() {
        cache.videoTracks = maxOf(runCatching { mp.videoTracksCount }.getOrDefault(0), if (voutCount > 0) 1 else 0)
        cache.audio = snapshot(runCatching { mp.audioTracks }.getOrNull(), runCatching { mp.audioTrack }.getOrDefault(-1))
        cache.text = snapshot(runCatching { mp.spuTracks }.getOrNull(), runCatching { mp.spuTrack }.getOrDefault(-1))
        cache.stats = runCatching { readStats() }.getOrDefault(cache.stats)
    }

    private fun snapshot(list: Array<MediaPlayer.TrackDescription>?, selected: Int) =
        VlcStateCache.Tracks(list.orEmpty().filter { it.id >= 0 }.map { it.id to (it.name ?: "") }, selected)

    init {
        val b = config.buffer
        val opts = arrayListOf(
            // VLC peut SAUTER une image en retard (par défaut) : l'interdire faisait s'accumuler le retard sur une box
            // modeste — lecture qui « lague ».
            "--quiet",
            "--network-caching=$networkCachingMs", "--live-caching=${b.vlcLiveCachingMs}", "--file-caching=${b.vlcFileCachingMs}",
            "--http-user-agent=${config.userAgent}", "--codec=all",
        )
        // Affichage direct du décodeur matériel (MediaCodec DR) GARDÉ : le désactiver (avant, en mode Auto) recopiait
        // chaque image par le processeur — très lourd sur une box. Seul le mode Logiciel n'utilise pas MediaCodec.
        if (config.decoder == DecoderMode.SOFTWARE) opts += "--no-mediacodec-dr"
        opts += com.ultratv.tv.nativeapp.data.subtitles.SubtitleStyleMapper.toVlcOptions(config.subtitleStyle)
        libVlc = LibVLC(ctx, opts)
        mp = MediaPlayer(libVlc)
        mp.attachViews(layout, null, false, config.textureView)
        // Événements reçus sur le fil principal : aucun appel natif ici (choix des pistes, relectures : fil du moteur).
        mp.setEventListener { e ->
            if (released) return@setEventListener
            when (e.type) {
                MediaPlayer.Event.Buffering -> _events.tryEmit(if (e.buffering >= 100f) EngineEvent.Ready else EngineEvent.Buffering)
                MediaPlayer.Event.Playing -> { cache.onPlaying(true); applySavedAudioDelay(); _events.tryEmit(EngineEvent.Ready); requestRefresh() }
                MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped -> cache.onPlaying(false)
                MediaPlayer.Event.TimeChanged -> cache.onTime(e.timeChanged)
                MediaPlayer.Event.LengthChanged -> cache.onLength(e.lengthChanged)
                MediaPlayer.Event.Vout -> {
                    voutCount = e.voutCount
                    cache.onVout(e.voutCount)
                    if (e.voutCount > 0 && !firstFrame) { firstFrame = true; _events.tryEmit(EngineEvent.FirstFrame); postAutoSelect(); applySavedDelay(); applySavedAudioDelay() }
                }
                // Les pistes arrivent au fil de l'analyse du flux (souvent APRÈS la première image) : on réessaie à chaque ajout.
                MediaPlayer.Event.ESAdded -> if (!released) { postAutoSelect(); requestRefresh() }
                MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> requestRefresh()
                MediaPlayer.Event.EndReached -> { cache.onPlaying(false); _events.tryEmit(EngineEvent.Ended) }
                // LibVLC n'expose pas de code : on classe selon qu'une image est déjà passée.
                MediaPlayer.Event.EncounteredError -> { cache.onPlaying(false); _events.tryEmit(EngineEvent.Error(if (firstFrame) PlayErrorKind.NETWORK else PlayErrorKind.FORMAT)) }
            }
        }
        // L'égaliseur appartient au lecteur : il reste en place d'un média à l'autre.
        if (voice != com.ultratv.tv.nativeapp.data.player.VoiceBoost.OFF) commands.post { applyVoice() }
    }

    @Volatile private var audioManual = false
    @Volatile private var textManual = false
    private var lastAutoAudio: String? = null
    private var textOffDone = false
    private var lastAutoText: String? = null

    /**
     * Choix automatique audio / sous-titres selon les langues préférées. LibVLC n'a aucune préférence automatique :
     * il joue la première piste (souvent l'anglaise). Jamais de remplacement d'un choix manuel de la séance.
     */
    private fun autoSelectTracks() {
        val tc = com.ultratv.tv.nativeapp.data.subtitles.TrackChoice
        if (!audioManual && config.preferredAudio.isNotEmpty()) {
            val tracks = mp.audioTracks.orEmpty().filter { it.id >= 0 }
            if (tracks.size > 1) tc.bestIndex(tracks.map { com.ultratv.tv.nativeapp.data.subtitles.TrackChoice.Candidate(null, it.name) }, config.preferredAudio)?.let { tracks[it] }
                ?.takeIf { it.id != mp.audioTrack && lastAutoAudio != it.id.toString() }?.let { lastAutoAudio = it.id.toString(); mp.audioTrack = it.id }
        }
        if (!textManual) {
            val tracks = mp.spuTracks.orEmpty().filter { it.id >= 0 }
            if (config.textOff) { if (!textOffDone && tracks.isNotEmpty()) { textOffDone = true; mp.spuTrack = -1 } }
            else if (config.preferredText.isNotEmpty()) tc.bestIndex(tracks.map { com.ultratv.tv.nativeapp.data.subtitles.TrackChoice.Candidate(null, it.name) }, config.preferredText)?.let { tracks[it] }
                ?.takeIf { it.id != mp.spuTrack && lastAutoText != it.id.toString() }?.let { lastAutoText = it.id.toString(); mp.spuTrack = it.id }
        }
    }

    /** Choix automatique des pistes sur le fil du moteur (lectures natives des listes de pistes). */
    private fun postAutoSelect() {
        if (released || !autoSelectPending.compareAndSet(false, true)) return
        commands.post {
            autoSelectPending.set(false)
            if (!released) { autoSelectTracks(); refreshNow() }
        }
    }

    private fun applySavedDelay() { if (config.subtitleStyle.delayMs != 0) setSubtitleDelay(config.subtitleStyle.delayMs) }

    /** LibVLC remet le décalage à zéro à chaque média : réappliqué après chaque ouverture. */
    private fun applySavedAudioDelay() { if (audioDelayMs != 0) postAudioDelay() }

    private fun postAudioDelay() { commands.post { if (!released) mp.setAudioDelay(audioDelayMs * 1000L) } }

    /** Positif : le son arrive plus tard (même convention que LibVLC). */
    override fun setAudioDelay(ms: Int): Boolean {
        audioDelayMs = com.ultratv.tv.nativeapp.data.player.AudioDelay.clamp(ms, config.isLive)
        postAudioDelay()
        return true
    }

    override fun setVoiceBoost(v: com.ultratv.tv.nativeapp.data.player.VoiceBoost): Boolean {
        if (voice == v) return true
        voice = v
        commands.post { applyVoice() }
        return true
    }

    /** Fil du moteur seulement. « Non » : aucun égaliseur. */
    private fun applyVoice() {
        if (released) return
        val level = voice
        if (level == com.ultratv.tv.nativeapp.data.player.VoiceBoost.OFF) { mp.setEqualizer(null); return }
        val eq = MediaPlayer.Equalizer.create()
        eq.setPreAmp(VlcVoiceEq.preAmp(level))
        for (i in 0 until MediaPlayer.Equalizer.getBandCount()) eq.setAmp(i, VlcVoiceEq.amp(level, MediaPlayer.Equalizer.getBandFrequency(i)))
        mp.setEqualizer(eq)
    }

    /** Les options `--freetype-*` se fixent à la création de LibVLC : appliquées au prochain démarrage du moteur. */
    override fun applySubtitleStyle(style: com.ultratv.tv.nativeapp.data.subtitles.SubtitleStyle): Boolean = false
    override fun setSubtitleDelay(ms: Int): Boolean { commands.post { if (!released) mp.setSpuDelay(ms * 1000L) }; return true }
    override fun addExternalSubtitle(path: String): Boolean {
        textManual = true
        commands.post { if (!released) mp.addSlave(org.videolan.libvlc.interfaces.IMedia.Slave.Type.Subtitle, Uri.fromFile(java.io.File(path)), true) }
        return true
    }

    /** Zapping : le MÊME LibVLC / MediaPlayer enchaîne le média suivant (options de cache posées par média). */
    override val reusable: Boolean get() = true

    override fun load(url: String, startPositionMs: Long) {
        if (released) return
        firstFrame = false
        audioManual = false; textManual = false; textOffDone = false; lastAutoAudio = null; lastAutoText = null
        val height = maxHeight
        val bitrate = maxBitrateBps
        cache.onLoad()
        // Sur le fil du moteur : stop() attend la sortie vidéo de LibVLC (ANR nativeStop au zapping sur le fil principal).
        commands.postLatest { isCurrent ->
            if (released || !isCurrent()) return@postLatest
            try {
                // Flux précédent arrêté AVANT d'ouvrir le suivant (connexion unique du fournisseur).
                if (mp.media != null) runCatching { mp.stop() }
                if (released || !isCurrent()) return@postLatest
                val media = Media(libVlc, Uri.parse(url))
                try {
                    when (config.decoder) {
                        DecoderMode.HARDWARE -> media.setHWDecoderEnabled(true, true)
                        DecoderMode.SOFTWARE -> media.setHWDecoderEnabled(false, false)
                        DecoderMode.AUTO -> media.setHWDecoderEnabled(true, false)
                    }
                    // Direct entrelacé (1080i) : avec le rendu direct, MediaCodec livre des images opaques marquées
                    // « progressives » (VLC 3, mediacodec.c) et rien n'est désentrelacé. Sans rendu direct, les images
                    // décodées par la puce passent par le filtre de VLC : yadif2x (une image par trame, 60 i/s, net en mouvement).
                    if (config.deinterlace) {
                        if (config.decoder != DecoderMode.SOFTWARE) { media.addOption(":no-mediacodec-dr"); media.addOption(":no-omxil-dr") }
                        media.addOption(":deinterlace=1")
                        media.addOption(":deinterlace-mode=yadif2x")
                    }
                    media.addOption(":network-caching=$networkCachingMs")
                    media.addOption(":live-caching=${config.buffer.vlcLiveCachingMs}")
                    media.addOption(":file-caching=${config.buffer.vlcFileCachingMs}")
                    if (height != Int.MAX_VALUE) media.addOption(":preferred-resolution=${height.coerceAtLeast(240)}")
                    bitrate?.let { media.addOption(":adaptive-maxbitrate=$it") }
                    if (startPositionMs > 5_000) media.addOption(":start-time=${startPositionMs / 1000}")
                    mp.media = media
                } finally {
                    media.release()
                }
                if (!released && isCurrent()) mp.play()
            } catch (e: Exception) {
                // Ne jamais inclure l'URL (elle peut contenir les identifiants du fournisseur).
                android.util.Log.w("UltraPlay", "Impossible de démarrer LibVLC: ${e.javaClass.simpleName}")
                if (!released && isCurrent()) _events.tryEmit(EngineEvent.Error(PlayErrorKind.UNKNOWN))
            }
        }
    }

    // Même fil que load() : jamais appliqués à l'ancien média pendant qu'un zapping est en cours.
    override fun play() { commands.post { if (!released) mp.play() } }
    override fun pause() { commands.post { if (!released) mp.pause() } }
    override fun seekTo(ms: Long) { cache.onSeek(ms); commands.post { if (!released) mp.time = ms } }
    // Lus par les boucles du lecteur (500 ms, 10 s) et la MediaSession, sur le fil principal : valeurs en cache, tenues à
    // jour par les événements de LibVLC (avant : appels natifs, ANR getLength / getTime quand la sortie vidéo traîne).
    override val isPlaying get() = !released && cache.playing
    override val positionMs get() = if (released) 0L else cache.timeMs
    override val durationMs get() = if (released) -1L else cache.lengthMs

    private fun vlcTracks(t: VlcStateCache.Tracks): List<TrackInfo> {
        val tc = com.ultratv.tv.nativeapp.data.subtitles.TrackChoice
        val ui = java.util.Locale(config.uiLanguage)
        // L'entrée « Désactiver » (id -1) est déjà retirée : le panneau propose son propre « Désactivés ».
        return t.list.mapIndexed { i, (id, name) ->
            TrackInfo(id.toString(), tc.humanLabel(null, name, null, 0, false, i + 1, ui), id == t.selected, tc.languageFromLabel(name))
        }
    }
    // Panneaux interrogés chaque seconde : dernière liste connue, relue en arrière-plan pour l'appel suivant.
    override fun audioTracks(): List<TrackInfo> = if (released) emptyList() else vlcTracks(cache.audio).also { requestRefresh() }
    override fun subtitleTracks(): List<TrackInfo> = if (released) emptyList() else vlcTracks(cache.text).also { requestRefresh() }
    override fun selectAudio(id: String) {
        audioManual = true
        val t = id.toInt()
        cache.audio = cache.audio.copy(selected = t)
        commands.post { if (!released) mp.audioTrack = t }
        requestRefresh()
    }
    override fun selectSubtitle(id: String?) {
        textManual = true
        val t = id?.toInt() ?: -1
        cache.text = cache.text.copy(selected = t)
        commands.post { if (!released) mp.spuTrack = t }
        requestRefresh()
    }

    override fun setAspect(mode: AspectMode) {
        // FIT_SCREEN ne rogne que les différences de format. Un flux 16:9 peut contenir ses propres bandes noires :
        // agrandir également la vue permet au mode Zoom de les rogner, même sur un écran lui aussi en 16:9.
        applyVlcViewZoom(layout, mode)
        // FIL PRINCIPAL : videoScale passe par VideoHelper.updateVideoSurfaces de LibVLC, qui modifie des View
        // (setLayoutParams, invalidate). Appelé depuis le fil du moteur, la mise en page de Compose était corrompue hors du
        // fil principal (exception avalée) : l'écran ne se redessinait plus, la télécommande « ne faisait plus rien ».
        mainHandler.post {
            if (released) return@post
            runCatching { applyScale(mode) }.onFailure { com.ultratv.tv.nativeapp.RemoteLog.warn("vlc", "aspect failed: ${it.javaClass.simpleName}") }
        }
    }
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private fun applyScale(mode: AspectMode) {
            mp.setAspectRatio(null)
            when (mode) {
                AspectMode.FIT -> mp.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                AspectMode.FILL -> mp.videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                AspectMode.ZOOM -> mp.videoScale = MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                AspectMode.R16_9 -> { mp.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT; mp.setAspectRatio("16:9") }
                AspectMode.R4_3 -> { mp.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT; mp.setAspectRatio("4:3") }
            }
    }
    override fun setSpeed(speed: Float) { commands.post { if (!released) mp.rate = speed } }
    override fun setMuted(muted: Boolean) { commands.post { if (!released) mp.setVolume(if (muted) 0 else 100) } }

    /**
     * Changement de parent de la vue (aperçu ↔ plein écran) : la sortie vidéo est coupée AVANT la destruction de la
     * surface, puis relancée sur la nouvelle (méthode de VLC lui-même pour l'arrière-plan). Le flux, lui, continue :
     * aucune reconnexion au fournisseur. Les vues restent attachées (même VLCVideoLayout, mêmes SurfaceView/TextureView).
     */
    @Volatile private var videoCut = false
    override fun onVideoDetaching() {
        if (released || videoCut) return
        videoCut = true
        // setVideoTrack attend la sortie vidéo (ANR nativeSetVideoTrack) : fil du moteur. Attente bornée pour couper, en temps
        // normal, avant la destruction de la surface, sans jamais bloquer le fil principal plus de 300 ms.
        commands.postAndWait(VIDEO_CUT_WAIT_MS) { if (!released) mp.setVideoTrackEnabled(false) }
    }
    override fun onVideoReattached() {
        if (released) return
        // Surface détruite sans préavis (vue retirée avant l'appel) : on coupe quand même pour recréer la sortie vidéo.
        val cutFirst = !videoCut
        videoCut = false
        commands.post {
            if (released) return@post
            if (cutFirst) runCatching { mp.setVideoTrackEnabled(false) }
            runCatching { mp.setVideoTrackEnabled(true) }
            // updateVideoSurfaces modifie des View : fil principal (voir setAspect).
            mainHandler.post { if (!released) runCatching { mp.updateVideoSurfaces() } }
        }
    }
    // Piste vidéo annoncée (relue sur le fil du moteur) ou sortie vidéo ouverte ; tant que non, relue à la demande.
    override val hasVideo: Boolean get() {
        if (released) return false
        val has = cache.videoTracks > 0
        if (!has) requestRefresh()
        return has
    }
    private var maxHeight = Int.MAX_VALUE
    private var maxBitrateBps: Int? = null

    /** LibVLC n'a pas de plafond dur : on borne la variante HLS/DASH choisie (pris en compte au prochain [load]). */
    override fun limitQuality(maxHeight: Int, maxBitrateBps: Int?) { this.maxHeight = maxHeight; this.maxBitrateBps = maxBitrateBps }

    /** Nombre de canaux de la première piste audio du média (LibVLC ne l'expose que par la liste des pistes). */
    private fun audioChannels(): Int? = runCatching {
        val m = mp.media ?: return@runCatching null
        (0 until m.trackCount).map { m.getTrack(it) }.filterIsInstance<org.videolan.libvlc.interfaces.IMedia.AudioTrack>().firstOrNull { it.channels > 0 }?.channels
    }.getOrNull()

    /** Dernières statistiques relues sur le fil du moteur (panneaux interrogés chaque seconde). */
    override fun stats(): EngineStats {
        if (released) return EngineStats()
        requestRefresh()
        return cache.stats
    }

    /** Relevé du direct (journal) : images décodées, affichées, perdues ; désentrelacement demandé. Jamais d'adresse. */
    override fun colorDebug(): String? = runCatching {
        val s = mp.media?.stats
        val v = mp.currentVideoTrack
        "vlc codec=${v?.codec} orig=${v?.originalCodec} size=${v?.width}x${v?.height} deint=${config.deinterlace} decoded=${s?.decodedVideo} displayed=${s?.displayedPictures} lost=${s?.lostPictures}" +
            // Son : pistes audio (codec, canaux, fréquence), tampons joués / perdus (diagnostic « le son sort mal », 12 déc.).
            (mp.media?.let { m -> (0 until m.trackCount).mapNotNull { m.getTrack(it) as? org.videolan.libvlc.interfaces.IMedia.AudioTrack }
                .joinToString(prefix = " audio=[", postfix = "]") { a -> "${a.codec}/${a.channels}ch/${a.rate}Hz/${a.language}" } } ?: "") +
            " adecoded=${s?.decodedAudio} aplayed=${s?.playedAbuffers} alost=${s?.lostAbuffers} atrack=${cache.audio.selected}"
    }.getOrNull()

    private fun readStats(): EngineStats {
        val v = mp.currentVideoTrack
        val s = mp.media?.stats
        return EngineStats(
            resolution = v?.let { "${it.width}×${it.height}" }, videoCodec = v?.codec,
            frameRate = v?.frameRateNum?.takeIf { it > 0 && v.frameRateDen > 0 }?.let { it.toFloat() / v.frameRateDen },
            videoBitrateKbps = s?.inputBitrate?.let { (it * 8000).toInt() }, audioCodec = null, audioChannels = audioChannels(),
            bufferedSeconds = null, droppedFrames = s?.lostPictures, hardwareDecoding = config.decoder != DecoderMode.SOFTWARE,
        )
    }

    override fun release() {
        if (released) return
        // Sortie vidéo coupée AVANT que la vue soit retirée : sinon LibVLC la coupe lui-même, sur le fil principal, à la
        // destruction de la surface (ANR nativeSetVideoTrack depuis AWindow.onSurfacesDestroyed). Attente bornée.
        if (voutCount > 0 && !videoCut) commands.postAndWait(VIDEO_CUT_WAIT_MS) { mp.setVideoTrackEnabled(false) }
        released = true
        // Arrêt / détachement / libération NATIFS hors du fil principal : avec l'affichage direct MediaCodec (gardé en
        // 1.2.48), mp.stop() et detachViews() attendent le fil de sortie vidéo de LibVLC, parfois plusieurs secondes —
        // le fil principal bloqué, l'écran suivant restait sur « chargement » et la relance de l'appli ne répondait plus.
        // C'est la pratique de VLC lui-même (libération dans un fil dédié). Sur le fil du moteur, APRÈS les commandes en
        // attente (un load en cours ne touche jamais un lecteur libéré), puis le fil s'arrête.
        commands.close {
            // setEventListener est synchronisé sur l'objet LibVLC : il peut lui aussi attendre une opération native.
            // Les événements déjà postés sont ignorés grâce à `released` en attendant ce nettoyage.
            runCatching { mp.setEventListener(null) }
            runCatching { mp.stop() }
            runCatching { mp.detachViews() }
            runCatching { mp.release() }
            runCatching { libVlc.release() }
        }
    }

    private companion object {
        const val VIDEO_CUT_WAIT_MS = 300L
    }
}

/** Égaliseur « voix plus fortes » de LibVLC (pur, testé) : bandes de la voix montées, le reste un peu baissé. */
internal object VlcVoiceEq {
    /** Gain neutre de l'égaliseur de VLC (préréglage « flat ») : son filtre divise l'entrée par 4, 0 dB baisserait tout de 12 dB. */
    const val NEUTRAL_DB = 12f

    fun preAmp(level: com.ultratv.tv.nativeapp.data.player.VoiceBoost): Float = when (level) {
        com.ultratv.tv.nativeapp.data.player.VoiceBoost.OFF -> NEUTRAL_DB
        com.ultratv.tv.nativeapp.data.player.VoiceBoost.LIGHT -> NEUTRAL_DB - 1f
        com.ultratv.tv.nativeapp.data.player.VoiceBoost.STRONG -> NEUTRAL_DB - 6f
    }

    /** Gain de la bande centrée sur [hz] (s'ajoute à [preAmp]). */
    fun amp(level: com.ultratv.tv.nativeapp.data.player.VoiceBoost, hz: Float): Float = if (hz < 300f || hz > 6_000f) 0f else when (level) {
        com.ultratv.tv.nativeapp.data.player.VoiceBoost.OFF -> 0f
        com.ultratv.tv.nativeapp.data.player.VoiceBoost.LIGHT -> 4f
        com.ultratv.tv.nativeapp.data.player.VoiceBoost.STRONG -> 15f
    }
}
