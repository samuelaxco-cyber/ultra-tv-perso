package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Context
import android.widget.FrameLayout
import androidx.media3.common.util.UnstableApi
import com.ultratv.tv.nativeapp.adaptive.NetworkMonitor
import com.ultratv.tv.nativeapp.adaptive.PlaybackAdapter
import com.ultratv.tv.nativeapp.adaptive.ResolvedPlayback
import com.ultratv.tv.nativeapp.data.stalker.StalkerLink
import com.ultratv.tv.nativeapp.data.stalker.StalkerPlayLog
import com.ultratv.tv.nativeapp.data.stalker.StreamOpen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.ultratv.tv.nativeapp.ui.player.StreamDiagnostic

enum class Phase { LOADING, PLAYING, ENDED, ERROR }

/** Avis discret à l'utilisateur (toast) ; le texte est localisé par l'interface. */
enum class Notice { USING_EXO, USING_VLC, USING_SOFTWARE, RETRYING, NO_SOUND, SOUND_OFFSET }

data class SessionState(
    val phase: Phase = Phase.LOADING,
    val error: PlayErrorKind? = null,
    val combo: Combo = Combo(EngineKind.EXO, DecoderMode.AUTO),
    val bufferPreset: BufferPreset = BufferPreset.AUTO,
    val hasPicture: Boolean = false,
    /** Flux protégé (Widevine / ClearKey) : Media3 seul, aucun repli ; le choix VLC et le lecteur externe ne sont pas proposés. */
    val isProtected: Boolean = false,
    /** Type HDR détecté par le moteur pour le flux en cours (« hdr10 », « hlg », « dv ») ; null = SDR ou pas encore connu. */
    val hdr: String? = null,
    /** Remise en mémoire tampon en cours (après la première image) : sert à proposer « Recharger ». */
    val buffering: Boolean = false,
    /** Dernier code HTTP reçu avant l'erreur (null si le serveur n'a pas répondu) : précise le message affiché. */
    val errorHttp: Int? = null,
    /** Flux sans piste vidéo (radio) : le moteur est prêt mais aucune image ne viendra ; le son suffit à « montrer » le flux. */
    val audioOnly: Boolean = false,
) {
    /** Le flux est présenté à l'utilisateur : image affichée (en lecture) ou flux audio seul prêt. */
    val showsMedia: Boolean get() = (phase == Phase.PLAYING && hasPicture) || audioOnly
}

/**
 * Une session de lecture : UN seul moteur vivant à la fois (connexion unique du fournisseur : `release()`
 * précède toujours l'ouverture suivante). Gère le repli automatique moteur/décodage, la mémorisation par
 * chaîne, la nouvelle tentative après un 403 et l'adaptation du débit pendant la lecture.
 */
/**
 * « Audio seul » (radio) n'est confirmé que si, ce délai après « prêt », le flux n'a toujours ni piste vidéo ni image : avec VLC,
 * « prêt » (Playing) peut précéder l'ajout de la piste vidéo (HLS, TS) ; conclure tout de suite ferait entendre le son avant l'image.
 */
internal const val AUDIO_ONLY_CONFIRM_MS = 1_500L

/** Direct bloqué en chargement après avoir joué : délai avant reconnexion. */
private const val STALL_MS = 12_000L
/** Pendant un chargement signalé : intervalle des relevés de progression réelle (images, position). */
internal const val BUFFERING_PROBE_MS = 1_000L
/** Aperçu : délai laissé au décodeur pour rendre sa première image après l'arrivée tardive de la surface. */
internal const val PICTURE_AFTER_SURFACE_MS = 5_000L

/**
 * Filet de sécurité de la surface : la vue vidéo est à l'écran dans l'hôte courant, le son avance, et toujours aucune image
 * au bout de ce délai → la sortie vidéo est rebranchée sur la surface affichée (une fois par hôte et par flux ; jamais
 * de repli de décodeur ici, le contrôle « aucune image » de 8 s reste en place).
 */
internal const val SURFACE_REATTACH_MS = 2_000L
/** Relevés de la surface de l'hôte courant tant qu'aucune image n'est arrivée. */
internal const val SURFACE_POLL_MS = 250L
/** Reconnexion (en 2 min) à partir de laquelle une autre copie de la chaîne est essayée. */
private const val COPY_ATTEMPT = 4
/** Durée maximale de la surveillance de la surface d'un même lancement. */
internal const val SURFACE_WATCH_MAX_MS = 30_000L

/**
 * Démarrage figé : délai sans première image ni progrès de chargement avant de traiter le lancement comme une erreur
 * (repli vers la combinaison suivante, puis panneau d'erreur). Plus long avec le tampon « Stable » (démarrage plus large).
 */
private const val STARTUP_MS = 15_000L
private const val STARTUP_SLOW_MS = 25_000L
/** Plafond absolu d'un démarrage qui progresse (VOD lente) : au-delà, même vivant, il est jugé figé. */
private const val STARTUP_MAX_MS = 90_000L

/**
 * Plafond de la DEMANDE DE LIEN (portail Stalker : poignée de main + create_link ; serveur multimédia ; NAS) depuis l'appui :
 * direct 12 s, film ou épisode 20 s (un épisode Stalker peut demander deux modules, `vod` puis `series`, 10 s chacun).
 * Global pour l'appui tant qu'aucun lien n'a été obtenu (une nouvelle tentative après un refus rapide ne rouvre pas 12 s
 * de plus) ; ensuite, par appel (repli de moteur, reconnexion du direct). La phase moteur garde son propre délai
 * ([STARTUP_MS], prolongé tant que le chargement progresse) : un flux 4K lent à démarrer n'est pas coupé par ce plafond.
 */
internal const val OPEN_LIVE_MS = 12_000L
internal const val OPEN_VOD_MS = 20_000L

/** Après l'abandon : nouvel essai du direct toutes les 30 s (l'appli étant à l'écran), et contrôle du retour du réseau. */
internal const val COMEBACK_MS = 30_000L
internal const val COMEBACK_POLL_MS = 2_000L
/** Essais périodiques de plus en plus espacés ([comebackDelayMs]), 12 au plus (~50 min) : une chaîne morte n'est pas sollicitée toute la nuit. */
internal const val COMEBACK_MAX = 12
/** Refus du fournisseur (abonnement à une seule connexion pris par un autre appareil…) : insister couperait l'autre écran. */
internal const val COMEBACK_MAX_REFUSED = 2
private const val COMEBACK_SLOWEST_MS = 300_000L
/** Lecture tenue si longtemps après une relance : la panne suivante est une nouvelle panne, les essais repartent de zéro. */
private const val COMEBACK_HELD_MS = 600_000L

/** Attente avant l'essai périodique n° [tries] + 1 : 30 s, 1 min, 2 min, 4 min, puis 5 min. */
internal fun comebackDelayMs(tries: Int): Long = (COMEBACK_MS shl tries.coerceIn(0, 4)).coerceAtMost(COMEBACK_SLOWEST_MS)

/** Refus du serveur (401, 403, 404 exclu, 456…) et non panne : 408 (délai) et 404 / 410 (serveur qui redémarre) sont des pannes. */
internal fun refusedByServer(kind: PlayErrorKind, http: Int?): Boolean =
    kind == PlayErrorKind.REFUSED || kind == PlayErrorKind.PORTAL_REFUSED || (http != null && http in 400..499 && http != 404 && http != 408 && http != 410)

/**
 * Direct en chargement alors que la première image est là : est-ce la piste audio qui ne reçoit rien (vrai), ou le réseau qui
 * ne livre pas (faux) ? Les octets reçus depuis l'image ([bytes], -1 = inconnu) disent que le réseau, lui, livre.
 */
internal fun silentLoading(loadingMs: Long, bytes: Long): Boolean =
    loadingMs >= 4_000 && (bytes < 0 || bytes >= 3_000_000 || (loadingMs >= 8_000 && bytes >= 500_000))

@UnstableApi
class PlaybackSession(
    private val ctx: Context,
    private val scope: CoroutineScope,
    val container: FrameLayout,
    private val settings: () -> ResolvedPlayback,
    private val memory: ChannelPlaybackMemory,
    private val network: NetworkMonitor,
    private val isLive: Boolean,
    private val autoFrameRate: Boolean,
    private val userAgent: String,
    private val textureView: Boolean = false,
    /** Réglage utilisateur « Surface vidéo » (auto / texture / surface) : « auto » seulement autorise la bascule en SurfaceView pour le HDR. */
    private val videoSurfacePref: () -> String = { "auto" },
    /** Style des sous-titres et langues préférées au moment du lancement du moteur. */
    private val subtitles: () -> com.ultratv.tv.nativeapp.data.prefs.SubtitleSettings = { com.ultratv.tv.nativeapp.data.prefs.SubtitleSettings() },
    /** Langue de l'interface (ISO 639-1) : langue audio par défaut quand aucune préférence n'est réglée. */
    private val uiLanguage: () -> String = { java.util.Locale.getDefault().language },
    /** Propriétés de lecture (flux protégé) d'une chaîne « fournisseur:chaîne » ; null = aucune recherche (flux ordinaires seulement). */
    private val propsLookup: (suspend (String) -> com.ultratv.tv.nativeapp.data.m3u.StreamProps?)? = null,
    /** Contrôle d'un flux protégé avant d'ouvrir un lecteur (système pris en charge, propriétés complètes) ; null = lecture possible. */
    private val drmPrecheck: (com.ultratv.tv.nativeapp.data.m3u.StreamProps) -> PlayErrorKind? = { DrmMedia.precheck(it) },
    /**
     * Adresse stockée → flux prêt à ouvrir. Appelé avant CHAQUE ouverture d'une adresse `stalker://` (démarrage, nouvelle
     * tentative, reconnexion, changement de moteur) : le lien create_link d'un portail ne sert qu'une fois.
     */
    private val opener: suspend (String) -> StreamOpen = { StreamOpen(it) },
    /**
     * Signal de présence d'un boîtier MAG (watchdog du portail), appelé toutes les [presenceIntervalMs] tant qu'une adresse
     * `stalker://` est lue : arrêté à la fin de la lecture ou au changement de source ; jamais lancé pour une autre source.
     */
    private val presence: (suspend (String) -> Unit)? = null,
    private val presenceIntervalMs: Long = 120_000L,
    private val engineFactory: (EngineKind, EngineConfig) -> PlayerEngine = { k, c -> if (k == EngineKind.EXO) ExoEngine(ctx, c) else VlcEngine(ctx, c) },
    /** Horloge monotone (ms) du plafond de la demande de lien ; temps virtuel dans les tests. */
    private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    /** Chaînes passées sur VLC après des pannes ExoPlayer répétées (durée de vie de l'appli) ; voir [LiveRecoveryPolicy]. */
    private val liveEngineMemo: LiveEngineMemo = LiveEngineMemo.session,
    /**
     * Bibliothèques natives de VLC, chargées hors du fil principal avant la création d'un moteur VLC ([VlcNatives] dans
     * l'appli ; rien à attendre par défaut, moteurs factices des tests).
     */
    private val vlcNatives: NativeLibraryGate = NativeLibraryGate.Ready,
    /** Réglages du son (décalage, voix) donnés à chaque moteur créé. */
    private val audioTuning: (String?) -> com.ultratv.tv.nativeapp.data.player.AudioTuning.Values = { com.ultratv.tv.nativeapp.data.player.AudioTuning.Values() },
) {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()
    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 4)
    val notices: SharedFlow<Notice> = _notices.asSharedFlow()

    var engine: PlayerEngine? = null
        private set

    private var url = ""
    private var props: com.ultratv.tv.nativeapp.data.m3u.StreamProps? = null
    private val isProtected get() = props?.isProtected == true
    private var startJob: Job? = null
    private var key: String? = null
    /** Chaîne dont le décalage du son s'applique (direct seulement) ; null = réglage général (films, séries). */
    val tuningKey: String? get() = if (isLive) key else null
    private var resumeMs = 0L
    private var tried = mutableSetOf<Combo>()
    private var sameRetries = 0
    private var combo = Combo(EngineKind.EXO, DecoderMode.AUTO)
    private var presetOverride: BufferPreset? = null
    private var eventsJob: Job? = null
    private var watchdog: Job? = null
    /** Contrôle de l'image réelle après la première image (décodeur qui ne rend que du noir). */
    private var blackJob: Job? = null
    private var rememberJob: Job? = null
    private val adapter = PlaybackAdapter()
    private var firstFrame = false
    /** Confirmation différée de « audio seul » ([AUDIO_ONLY_CONFIRM_MS]) : annulée à chaque nouveau flux, à l'image, à l'arrêt. */
    private var audioOnlyJob: Job? = null
    private var adaptJob: Job? = null
    private var manualSwitch = false
    private var launchedAtNs = 0L
    // Reconnexion automatique du direct (serveurs qui ferment la session, flux gelé).
    /** Délais, plafond et bascule VLC des reconnexions du direct (remis à zéro au changement de chaîne et par « Réessayer »). */
    private val recovery = LiveRecoveryPolicy()
    /** Moteur VLC choisi par [recovery] ou par [liveEngineMemo] : jamais retenu durablement pour la chaîne (session seulement). */
    private var vlcBySession = false
    private var everPlayed = false
    /** L'élément en cours a déjà donné une image (« Réessayer » ne l'oublie pas) : une panne ultérieure est passagère. */
    private var playedThisItem = false
    /** Relance automatique après l'écran d'erreur (réseau revenu, serveur rétabli) : voir [armComeback]. */
    private var comebackJob: Job? = null
    private var comebacks = 0
    /** Relance automatique en cours, sans image encore : un seul essai, sans repli de moteur (VLC serait sinon retenu pour la chaîne). */
    private var comebackTry = false
    /** Image revenue grâce à une relance automatique (0 = non). */
    private var comebackPlayedAt = 0L
    /** Appli quittée pendant un direct ([suspendLive]) : rien ne s'ouvre avant le retour. */
    private var suspended = false
    /** Ouverture demandée mais pas encore commencée (propriétés du flux en lecture, appli quittée) : reprise par [resumeLive]. */
    private var pendingStart: (() -> Unit)? = null
    /** Erreurs de format survenues APRÈS lecture : les deux premières sont traitées comme une coupure. */
    private var formatAfterPlay = 0
    private var reconnectJob: Job? = null
    private var stallJob: Job? = null
    /** Chargement signalé après la première image : vérifie que la lecture n'avance pas (voir [BufferingProgress]). */
    private var bufferingWatchJob: Job? = null
    /** Direct figé en lecture (position ou images bloquées sans erreur) : voir [FrozenLiveDetector]. */
    private var frozenJob: Job? = null
    /** Délai de démarrage : armé à chaque lancement de moteur, levé par la première image (ou Ready, relais du contrôle d'image). */
    private var startupJob: Job? = null
    /** Nouvelle tentative / repli programmés par [onError] : annulés par un zap ou un nouveau moteur (double connexion sinon). */
    private var errorJob: Job? = null
    /** Demande de lien (adresse `stalker://`) en cours, et en-têtes du flux chargé dans le moteur en place. */
    private var openJob: Job? = null
    private var launchedHeaders: Map<String, String> = emptyMap()
    private var launchedUa: String = userAgent
    private var presenceJob: Job? = null
    /** Dernier code HTTP vu et début de la lecture en cours : journal des reconnexions Stalker. */
    private var lastHttp: Int? = null
    private var playedSinceMs = 0L
    /** Échéance de la demande de lien de l'appui en cours ([OPEN_LIVE_MS] / [OPEN_VOD_MS]) ; 0 = un lien a été obtenu. */
    private var openDeadlineMs = 0L
    private val openBudgetMs get() = if (isLive) OPEN_LIVE_MS else OPEN_VOD_MS

    /** Appui (lancement, « Réessayer », choix manuel) : le plafond de la demande de lien repart de maintenant. */
    private fun armOpenDeadline() { openDeadlineMs = if (needsOpener) nowMs() + openBudgetMs else 0L }

    // Diagnostic du flux (Réglages du lecteur › Statistiques) : mesures du flux en cours, remises à zéro à chaque ouverture.
    private var diagStartMs = 0L
    private var diagFirstFrameMs: Long? = null
    private var diagRebuffers = 0
    private var diagRebufferTotalMs = 0L
    private var diagBufferingSinceMs = 0L
    private val diagErrors = ArrayList<StreamDiagnostic.ErrorEvent>()

    private fun diagEndBuffering() {
        if (diagBufferingSinceMs != 0L) { diagRebufferTotalMs += System.currentTimeMillis() - diagBufferingSinceMs; diagBufferingSinceMs = 0L }
    }

    /** Mesures du flux en cours pour [StreamDiagnostic] ; le moteur fournit débit, variantes et images perdues. */
    fun diagnosticInput(): StreamDiagnostic.Input {
        val e = engine
        val st = runCatching { e?.stats() }.getOrNull()
        val now = System.currentTimeMillis()
        return StreamDiagnostic.Input(
            engine = (if (combo.engine == EngineKind.EXO) "ExoPlayer" else "VLC") + "/" + combo.decoder.name.lowercase(),
            fellBack = tried.size > 1,
            firstFrameMs = diagFirstFrameMs,
            rebufferCount = diagRebuffers,
            rebufferTotalMs = diagRebufferTotalMs + if (diagBufferingSinceMs != 0L) now - diagBufferingSinceMs else 0L,
            droppedFrames = st?.droppedFrames,
            renderedFrames = e?.renderedFrames() ?: -1L,
            errors = diagErrors.toList(),
            playing = _state.value.phase == Phase.PLAYING,
            resolution = st?.resolution,
            currentKbps = st?.videoBitrateKbps,
            bandwidthKbps = st?.bandwidthKbps,
            variants = st?.variants.orEmpty(),
        )
    }
    /** Surface effective du prochain moteur : [textureView], ou SurfaceView imposée pour un contenu HDR (cet élément seulement). */
    private var textureNow = textureView
    /** Type de HDR de l'élément en cours (null = SDR / inconnu) ; bascule SurfaceView déjà tentée ; essai de SurfaceView en cours. */
    private var hdrKind: String? = null
    private var hdrSwitched = false
    private var hdrSurfaceTrial = false

    /**
     * Reconnexion automatique autorisée pour la lecture en cours : VRAI direct seulement. Un replay (« Depuis le
     * début ») ou le relais du différé ont une FIN normale — les relancer en boucle n'aurait pas de sens.
     * Fixé par le lecteur avant chaque [start].
     */
    var liveReconnect: Boolean = true
    /**
     * Le nom de la chaîne annonce du HDR (« HDR », « HDR10 », « HDR10+ ») : sur un écran HDR avec le réglage « auto », la
     * lecture démarre directement en SurfaceView, sans attendre que le flux le signale (certains flux HDR10 ne le
     * signalent jamais et restaient en SDR). Fixé par le lecteur avant chaque [start].
     */
    var hdrHint: Boolean = false
    /**
     * Aperçu (Guide, Direct) : une absence d'image ou un échec n'enchaîne pas les replis du plein écran (autre décodeur, autre
     * moteur, nouvel essai) — un seul essai, puis l'état d'erreur (l'encadré garde le logo) ; la relance vient du changement de
     * chaîne ou du retour du focus. Pas d'image tant que la vidéo n'est pas affichée (vue absente de l'écran) : ce n'est pas
     * une panne. Fixé par [SharedLiveSession] (vrai pour l'aperçu, faux dès que le plein écran reprend la session).
     */
    var previewMode: Boolean = false
    /**
     * Session affichée dans un APERÇU (Direct comme Guide) : « aucune image » n'est jugé qu'une fois la vidéo dotée d'une
     * surface à l'écran, et un repli trouvé ici n'est pas retenu pour la chaîne. Indépendant de [previewMode] : le Direct garde
     * ses replis. Fixé par [SharedLiveSession] (vrai en aperçu, faux en plein écran).
     */
    var waitForSurface: Boolean = false
    private var hdrDiagJob: Job? = null
    private var vodDiagJob: Job? = null
    private val reconnectAllowed get() = isLive && liveReconnect
    /**
     * Autre copie de la même chaîne (plein écran seulement, fixé par le lecteur) : vrai si une copie a été trouvée, le lecteur
     * lance alors son adresse par un nouveau [start]. Null (aperçu, tests) : comportement d'avant.
     */
    var otherCopy: (suspend () -> Boolean)? = null

    /**
     * Changer de copie a-t-il un sens ? Pas en aperçu, en différé, en flux protégé, sans réseau, appli quittée, ni après un
     * refus du fournisseur (connexion unique déjà prise, trop de demandes) : insister couperait l'autre écran.
     */
    private fun copyUseful(kind: PlayErrorKind): Boolean = otherCopy != null && reconnectAllowed && !previewMode && !waitForSurface && !isProtected &&
        com.ultratv.tv.nativeapp.ui.common.AppForeground.visible && !refusedByServer(kind, lastHttp) &&
        network.sample.value.type != com.ultratv.tv.nativeapp.adaptive.NetType.NONE

    /** Demande une autre copie au lecteur ; vrai = trouvée, plus rien à faire ici. */
    private suspend fun toOtherCopy(kind: PlayErrorKind, why: String): Boolean {
        if (!copyUseful(kind)) return false
        val found = try { otherCopy?.invoke() == true } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (t: Throwable) { false }
        com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live copy failed ($why) engine=${combo.engine.name} http=${lastHttp ?: "-"} -> ${if (found) "other copy" else "no other copy"}")
        return found
    }

    /** Panne d'un direct qui jouait : une autre copie d'abord, sinon [otherwise] (sans délai si aucune copie n'est possible). */
    private fun otherCopyOr(why: String, otherwise: () -> Unit) {
        if (!copyUseful(PlayErrorKind.NETWORK)) { otherwise(); return }
        reconnectJob = scope.launch { if (!toOtherCopy(PlayErrorKind.NETWORK, why)) otherwise() }
    }

    /** Son coupé (aperçu du Direct) : appliqué au moteur en place ET à chaque moteur recréé (repli, nouvelle tentative). */
    var muted: Boolean = false
        set(v) { field = v; engine?.setMuted(v) }

    /**
     * Vue vidéo à placer dans un nouvel hôte (AndroidView de l'aperçu ou du plein écran). Retirée de l'ancien parent
     * en prévenant le moteur (LibVLC coupe sa sortie vidéo avant la destruction de la surface), puis relancée une fois
     * rattachée — sans recharger le flux.
     */
    fun takeVideoView(host: String = "?"): android.view.View {
        val old = container.parent as? android.view.ViewGroup
        // Hôte précédent (accueil, plein écran, Guide…) encore attaché ou non : la vue le quitte ici, explicitement, et
        // la surface ne compte plus que dans le nouvel hôte (voir [FrameProbe.surfaceReady]).
        android.util.Log.i("UltraPlay", "surface host=$host take previous=$hostName")
        if (old != null) android.util.Log.i("UltraPlay", "surface detach host=$hostName (view moved)")
        hostName = host
        hostGeneration++
        // Nouvel hôte avant toute image : nouveau délai du filet de sécurité, compté depuis la surface de CET hôte.
        engine?.let { if (!firstFrame) armSurfaceWatch(it) }
        // Premier hôte : rien à prévenir. Ensuite, la vue a déjà été affichée ailleurs (même si son ancien hôte a déjà
        // quitté l'écran) : la surface a été ou va être détruite.
        if (!hostedOnce) old?.removeView(container)
        else {
            engine?.onVideoDetaching()
            old?.removeView(container)
            container.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: android.view.View) {
                    v.removeOnAttachStateChangeListener(this)
                    // Après la passe de mise en page qui crée la nouvelle surface.
                    v.post { engine?.onVideoReattached() }
                }
                override fun onViewDetachedFromWindow(v: android.view.View) {}
            })
        }
        hostedOnce = true
        container.visibility = android.view.View.VISIBLE
        return container
    }
    private var hostedOnce = false

    /** Hôte qui affiche la vue vidéo (« direct », « guide », « player »…) : journal seulement. */
    var hostName: String = "none"
        private set
    /** Incrémenté à chaque changement d'hôte ([takeVideoView]). */
    private var hostGeneration = 0
    /** Filet de sécurité de la surface ([armSurfaceWatch]). */
    private var surfaceWatchJob: Job? = null
    /** Rebranchements de la surface faits par le filet de sécurité (diagnostic, tests). */
    var surfaceReattaches = 0
        private set
    private var surfaceLog: Pair<android.view.SurfaceView, android.view.SurfaceHolder.Callback>? = null

    /**
     * Tant qu'aucune image n'est arrivée : dès que la surface de l'hôte courant est à l'écran et que le son avance, laisse
     * [SURFACE_REATTACH_MS] au décodeur, puis rebranche la sortie vidéo sur cette surface (une fois par hôte). Un changement
     * d'hôte pendant l'attente repart de zéro.
     */
    private fun armSurfaceWatch(e: PlayerEngine) {
        surfaceWatchJob?.cancel()
        surfaceWatchJob = scope.launch {
            var reattachedGen = -1
            var elapsed = 0L
            while (elapsed < SURFACE_WATCH_MAX_MS) {
                if (engine !== e || firstFrame || _state.value.audioOnly) return@launch
                if (!e.surfaceReady || reattachedGen == hostGeneration) { delay(SURFACE_POLL_MS); elapsed += SURFACE_POLL_MS; continue }
                val gen = hostGeneration
                delay(SURFACE_REATTACH_MS); elapsed += SURFACE_REATTACH_MS
                if (engine !== e || firstFrame) return@launch
                if (SurfaceWatch.shouldReattach(gen == hostGeneration, e.surfaceReady, e.hasVideo, e.isPlaying, firstFrame)) {
                    android.util.Log.i("UltraPlay", "surface reattach host=$hostName reason=no-picture engine=${combo.engine}")
                    surfaceReattaches++
                    e.refreshVideoSurface()
                    reattachedGen = gen
                }
            }
        }
    }

    /** Journal des surfaces de la vue vidéo (SurfaceView) : création et destruction, avec l'hôte courant. Aucune adresse. */
    private fun watchSurfaceLog(e: PlayerEngine) {
        unwatchSurfaceLog()
        val sv = FrameProbe.videoView(e.view) as? android.view.SurfaceView ?: return
        val cb = object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                android.util.Log.i("UltraPlay", "surface attach host=$hostName id=${Integer.toHexString(System.identityHashCode(holder.surface))} shown=${FrameProbe.shownIn(sv)}")
            }
            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                android.util.Log.i("UltraPlay", "surface detach host=$hostName id=${Integer.toHexString(System.identityHashCode(holder.surface))}")
            }
        }
        sv.holder.addCallback(cb)
        surfaceLog = sv to cb
    }

    private fun unwatchSurfaceLog() {
        surfaceLog?.let { (sv, cb) -> runCatching { sv.holder.removeCallback(cb) } }
        surfaceLog = null
    }

    /** Ouvre [url]. [channelKey] = « fournisseur:chaîne » pour la mémoire par chaîne (null = pas de mémoire). */
    fun start(url: String, channelKey: String?, resumeMs: Long = 0, props: com.ultratv.tv.nativeapp.data.m3u.StreamProps? = null) {
        startJob?.cancel()
        pendingStart = { start(url, channelKey, resumeMs, props) }
        // Accueil appuyé pendant l'ouverture : le direct démarrait en arrière-plan, avec le son.
        if (suspended && !com.ultratv.tv.nativeapp.ui.common.AppForeground.visible) return
        suspended = false
        val lookup = propsLookup
        if (props == null && lookup != null && channelKey != null) {
            // Les propriétés d'un flux protégé sont lues dans la base (jamais dans l'URL) avant d'ouvrir le moteur. Pendant cette
            // lecture (asynchrone, longue sur une box chargée), l'état du flux PRÉCÉDENT ne doit plus passer pour celui du nouveau :
            // retour au chargement, sans image (l'écran qui coupe le son tant qu'il n'y a pas d'image le lit).
            val st = _state.value
            // Une erreur reste une erreur : [begin] n'enchaîne pas sur le moteur en place après elle.
            if (st.phase == Phase.PLAYING || st.phase == Phase.ENDED || st.audioOnly) {
                _state.value = st.copy(phase = Phase.LOADING, error = null, errorHttp = null, hasPicture = false, buffering = false, audioOnly = false)
            }
            audioOnlyJob?.cancel()
            startJob = scope.launch {
                val found = runCatching { lookup(channelKey) }.getOrNull()
                // runCatching avale aussi l'annulation : sans cela, un zap ou Accueil ouvrait quand même l'ancienne demande.
                ensureActive()
                begin(url, channelKey, resumeMs, found)
            }
        } else begin(url, channelKey, resumeMs, props)
    }

    private fun begin(url: String, channelKey: String?, resumeMs: Long, found: com.ultratv.tv.nativeapp.data.m3u.StreamProps?) {
        pendingStart = null
        this.url = url; this.key = channelKey; this.resumeMs = resumeMs
        armOpenDeadline()
        this.props = found?.takeIf { it.isProtected }
        tried = mutableSetOf(); sameRetries = 0; manualSwitch = false; vlcBySession = false
        hdrKind = null; hdrSwitched = false; hdrSurfaceTrial = false; hdrDiagJob?.cancel(); vodDiagJob?.cancel()
        val hintSurface = hdrHint && videoSurfacePref() == "auto" && textureView && HdrOutput.displayHdrCapable(ctx) && !HdrOutput.surfaceKnownBad(ctx)
        val wantTexture = if (hintSurface) false else textureView
        syncPresence(); lastHttp = null; playedSinceMs = 0L
        diagStartMs = System.currentTimeMillis(); diagFirstFrameMs = null; diagRebuffers = 0; diagRebufferTotalMs = 0L; diagBufferingSinceMs = 0L; diagErrors.clear()
        playedThisItem = false; comebacks = 0; comebackTry = false; comebackPlayedAt = 0L; formatAfterPlay = 0; comebackJob?.cancel()
        recovery.reset(); everPlayed = false; reconnectJob?.cancel(); stallJob?.cancel(); bufferingWatchJob?.cancel(); frozenJob?.cancel(); startupJob?.cancel(); errorJob?.cancel(); openJob?.cancel(); audioOnlyJob?.cancel()
        val s = settings()
        presetOverride = channelKey?.let { memory.bufferPreset(it) }
        val protectedNow = isProtected
        val remembered = if (protectedNow) null else channelKey?.let { PlaybackPlanner.ignoreRememberedSoftware(s.decoder, memory.combo(it)) }
        val next0 = LiveHardwareFreeze.initial(isLive, s.decoder, LiveHardwareFreeze.knownBad(ctx), PlaybackPlanner.initial(s.engine, s.decoder, remembered, protectedNow), protectedNow)
        // N'applique pas une ancienne mémoire VLC si ce moteur n'est plus admis automatiquement pour cet appareil ou ce flux.
        val next1 = if (next0.engine == EngineKind.VLC && !vlcAllowedFor(s.engine, protectedNow)) Combo(EngineKind.EXO, next0.decoder) else next0
        // Chaîne passée sur VLC plus tôt dans cette session après des pannes ExoPlayer répétées : on y reste.
        val next2 = if (isLive && next1.engine == EngineKind.EXO && channelKey != null && liveEngineMemo.prefersVlc(channelKey) && vlcAllowedFor(s.engine, protectedNow)) {
            android.util.Log.i("UltraPlay", "live engine memo -> VLC (session)")
            vlcBySession = true; Combo(EngineKind.VLC, next1.decoder)
        } else next1
        // Chaîne entrelacée déjà repérée : VLC d'emblée (une seule ouverture du flux), en plein écran seulement.
        val next = if (isLive && next2.engine == EngineKind.EXO && channelKey != null && memory.interlaced(channelKey) && !previewMode && !waitForSurface && interlacedToVlcAllowed()) {
            com.ultratv.tv.nativeapp.RemoteLog.info("play", "live interlaced memo -> VLC")
            vlcBySession = true; Combo(EngineKind.VLC, next2.decoder)
        } else next2
        props?.let(drmPrecheck)?.let { bad ->
            // Appareil sans le système demandé ou propriétés incomplètes : erreur claire, AUCUN moteur (et jamais VLC).
            watchdog?.cancel(); blackJob?.cancel(); rememberJob?.cancel(); eventsJob?.cancel(); adaptJob?.cancel(); startupJob?.cancel()
            releaseEngine(); combo = next
            _state.value = SessionState(Phase.ERROR, bad, next, presetOverride ?: s.bufferPreset, false, true)
            return
        }
        val e = engine
        // Zapping : même moteur, même décodage, même tampon → on enchaîne le flux sur le moteur EN PLACE au lieu de le
        // détruire et d'en recréer un (lecteur, vue, décodeurs : plusieurs centaines de ms sur une box modeste).
        // Réglages de sous-titres changés depuis la création du moteur : on le recrée (ils sont fixés à sa création).
        if (isLive && e != null && e.reusable && next == combo && bufferFor(s) == launchedBuffer && subtitles() == launchedSubs && textureNow == wantTexture && sameAudioMode(e, channelKey) && _state.value.phase != Phase.ERROR && (isStalkerUrl || launchedHeaders.isEmpty())) {
            watchdog?.cancel(); blackJob?.cancel(); rememberJob?.cancel()
            tried = mutableSetOf(combo); firstFrame = false; launchedAtNs = System.nanoTime()
            _state.value = SessionState(Phase.LOADING, null, combo, presetOverride ?: s.bufferPreset, false, protectedNow)
            armSurfaceWatch(e)
            applyAudioTuning()
            if (!isStalkerUrl) { loadOn(e); armStartup(e) }
            else openJob = scope.launch {
                // Lien frais à chaque ouverture ; en-têtes d'un autre portail (zap entre sources) : moteur recréé.
                val o = openNow() ?: return@launch
                if (engine === e && o.headers == launchedHeaders && (o.userAgent ?: userAgent) == launchedUa) { e.load(o.url, resumeMs); armStartup(e) } else launch(combo, o)
            }
        } else {
            combo = next
            textureNow = wantTexture   // un élément précédent en SurfaceView (HDR) ne dicte pas la surface du suivant
            if (hintSurface) { hdrSwitched = true; hdrSurfaceTrial = true; android.util.Log.i("UltraPlay", "hdr hint (name) -> surface") }
            launch(combo)
        }
        adaptJob?.cancel()
        adaptJob = scope.launch { while (true) { delay(5_000); rememberPosition(); applyQualityLimit(adapter.tick(System.currentTimeMillis())) } }
    }

    /**
     * Film, épisode : la position atteinte devient le point de reprise. Sans cela, une coupure ou un changement de moteur
     * relançait à la position d'OUVERTURE (souvent le tout début). VLC annonce 0 après une erreur : ce zéro est ignoré.
     */
    private fun rememberPosition() {
        if (isLive || !firstFrame) return
        runCatching { engine?.positionMs }.getOrNull()?.takeIf { it > 0 }?.let { resumeMs = it }
    }

    /** Le moteur en place a-t-il été créé avec les choix audio de cette chaîne ? (sinon la chaîne d'après une chaîne muette l'était aussi) */
    private fun sameAudioMode(e: PlayerEngine, channelKey: String?): Boolean =
        e.config.audioOff == (channelKey?.let { liveEngineMemo.prefersVideoOnly(it) } == true) &&
            e.config.platformAudioFirst == (channelKey?.let { liveEngineMemo.prefersPlatformAudio(it) } == true)

    private val isStalkerUrl get() = StalkerLink.isStalker(url)

    /** Adresse à résoudre avant ouverture : portail Stalker (lien frais) ou serveur Jellyfin / Emby (adresse directe + jeton en en-tête). */
    private val needsOpener get() = isStalkerUrl || com.ultratv.tv.nativeapp.data.mediaserver.MediaLink.isMedia(url) || com.ultratv.tv.nativeapp.data.nas.Nas.NasLink.isNas(url)

    /** (Re)lance ou arrête la boucle de présence selon l'adresse courante. */
    private fun syncPresence() {
        presenceJob?.cancel(); presenceJob = null
        val p = presence ?: return
        if (!isStalkerUrl) return
        val raw = url
        presenceJob = scope.launch {
            while (true) {
                try { p(raw) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) { /* le prochain passage réessaie */ }
                delay(presenceIntervalMs)
            }
        }
    }

    /**
     * Ouvre l'adresse courante : lien create_link frais pour `stalker://` (échec journalisé sans MAC ni hôte, puis classé
     * comme une erreur de lecture), l'adresse telle quelle sinon. Null = échec déjà traité.
     */
    private suspend fun openNow(reconnecting: Boolean = false): StreamOpen? {
        if (!needsOpener) return StreamOpen(url)
        // Plafond (voir OPEN_LIVE_MS) : reste de l'échéance de l'appui tant qu'aucun lien n'a été obtenu, sinon par appel.
        val budget = if (!reconnecting && openDeadlineMs > 0L) minOf(openDeadlineMs - nowMs(), openBudgetMs) else openBudgetMs
        // La demande tourne À CÔTÉ de l'attente : un appel réseau bloquant (OkHttp) n'est pas interruptible, l'attente si.
        // Elle est annulée en sortie (délai, zap, fermeture) ; son résultat tardif est ignoré.
        val holder = kotlinx.coroutines.SupervisorJob()
        val pending = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.currentCoroutineContext().minusKey(Job) + holder).async { opener(url) }
        return try {
            val o = (if (budget > 0L) kotlinx.coroutines.withTimeoutOrNull(budget) { pending.await() } else null)
                ?: return openTimedOut(budget.coerceAtLeast(0L), reconnecting)
            // Jamais d'adresse stalker:// au moteur (il ne sait pas l'ouvrir → « problème réseau ») : un opener qui la rend telle quelle est un échec.
            o.also { if (StalkerLink.isStalker(it.url)) throw com.ultratv.tv.nativeapp.data.stalker.StalkerLinkException("unresolved") }
                .also { openDeadlineMs = 0L }
        } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (t: Throwable) {
            if (isStalkerUrl) {
                android.util.Log.i("UltraPlay", StalkerPlayLog.openFailed(t))
                com.ultratv.tv.nativeapp.RemoteLog.info("StalkerPlay", StalkerPlayLog.openFailed(t))
            }
            if (reconnecting) reconnectJob = null   // sinon onError → reconnectLive croit la reconnexion en cours et ne fait rien
            onError(
                when {
                    t is com.ultratv.tv.nativeapp.data.stalker.StalkerLinkException -> PlayErrorKind.NO_LINK   // pas de nouvel essai : le portail n'a rien donné
                    StalkerPlayLog.isPortalRefusal(StalkerPlayLog.httpOf(t)) -> PlayErrorKind.REFUSED
                    else -> PlayErrorKind.NETWORK
                }, StalkerPlayLog.httpOf(t), logged = true,
            )
            null
        } finally {
            holder.cancel()
        }
    }

    /**
     * Demande de lien sans réponse dans le plafond. Direct qui jouait (reconnexion) : compte comme un essai de reconnexion
     * raté, la reconnexion bornée continue. Sinon : écran d'erreur « le flux ne démarre pas » TOUT DE SUITE, sans nouvelle
     * tentative ni repli (chacun rouvrirait une attente). Journal sans adresse ni identifiant.
     */
    private fun openTimedOut(budget: Long, reconnecting: Boolean): StreamOpen? {
        val line = "open timeout ms=$budget live=$isLive stalker=$isStalkerUrl reconnect=${reconnecting || (reconnectAllowed && everPlayed)}"
        android.util.Log.i("UltraPlay", line)
        com.ultratv.tv.nativeapp.RemoteLog.warn("play", line)
        if (reconnecting || (reconnectAllowed && everPlayed)) {
            if (reconnecting) reconnectJob = null   // sinon reconnectLive croit la reconnexion en cours et ne fait rien
            onError(PlayErrorKind.NETWORK, null, logged = true)
            return null
        }
        network.onError()
        startupJob?.cancel(); errorJob?.cancel()
        releaseEngine()
        presenceJob?.cancel()
        if (diagErrors.size < 20) diagErrors += StreamDiagnostic.ErrorEvent(PlayErrorKind.START_TIMEOUT, null)
        _state.value = _state.value.copy(phase = Phase.ERROR, error = PlayErrorKind.START_TIMEOUT, errorHttp = null, buffering = false)
        armComeback(refused = false)
        return null
    }

    /** « Réessayer » / retour sur l'appli : tout repart de zéro (sinon, compteur à 8 = écran d'erreur à la 1re coupure). */
    fun retry() { suspended = false; comebackTry = false; rememberPosition(); if (presenceJob?.isActive != true) syncPresence(); tried = mutableSetOf(); sameRetries = 0; recovery.reset(); everPlayed = false; armOpenDeadline(); launch(combo) }

    /** « Réessayer » appuyé par l'utilisateur : le son mis de côté sur cette chaîne est retenté aussi. */
    fun retryByUser() { key?.let { liveEngineMemo.forgetVideoOnly(it) }; comebacks = 0; retry() }

    /**
     * Appli quittée pendant un direct : le flux est coupé (en pause, il gardait la connexion du fournisseur, souvent unique,
     * et la deuxième télé était refusée). [retry] le rouvre au retour.
     */
    fun suspendLive() {
        suspended = true
        startJob?.cancel()
        if (url.isEmpty()) return
        eventsJob?.cancel(); watchdog?.cancel(); blackJob?.cancel(); rememberJob?.cancel(); comebackJob?.cancel(); presenceJob?.cancel()
        reconnectJob?.cancel(); stallJob?.cancel(); bufferingWatchJob?.cancel(); frozenJob?.cancel(); startupJob?.cancel(); errorJob?.cancel(); openJob?.cancel(); audioOnlyJob?.cancel()
        releaseEngine()
        _state.value = _state.value.copy(phase = Phase.LOADING, error = null, errorHttp = null, hasPicture = false, buffering = false)
    }

    /** Retour sur l'appli après [suspendLive] : la chaîne demandée juste avant de partir, sinon celle qui jouait. */
    fun resumeLive() {
        suspended = false
        val asked = pendingStart
        if (asked != null) asked() else if (url.isNotEmpty()) retry()
    }

    /**
     * Écran d'erreur après une panne passagère d'un élément qui JOUAIT : on n'attend pas que l'utilisateur appuie. Dès que le
     * réseau revient, relance ; pour un direct, aussi des essais espacés ([comebackDelayMs]). Jamais en arrière-plan ni en
     * aperçu. [refused] : le fournisseur a répondu non, on n'insiste pas.
     */
    private fun armComeback(refused: Boolean) {
        comebackJob?.cancel()
        comebackTry = false
        if (!playedThisItem || previewMode || waitForSurface || isProtected) return
        if (comebackPlayedAt > 0 && System.currentTimeMillis() - comebackPlayedAt >= COMEBACK_HELD_MS) comebacks = 0
        comebackPlayedAt = 0L
        val most = if (refused) COMEBACK_MAX_REFUSED else COMEBACK_MAX
        comebackJob = scope.launch {
            var offline = network.sample.value.type == com.ultratv.tv.nativeapp.adaptive.NetType.NONE
            var waited = 0L
            while (true) {
                delay(COMEBACK_POLL_MS); waited += COMEBACK_POLL_MS
                if (!com.ultratv.tv.nativeapp.ui.common.AppForeground.visible) continue
                val now = network.sample.value.type == com.ultratv.tv.nativeapp.adaptive.NetType.NONE
                val back = offline && !now
                offline = now
                if (back || (!now && reconnectAllowed && comebacks < most && waited >= comebackDelayMs(comebacks))) {
                    if (!back) comebacks++
                    com.ultratv.tv.nativeapp.RemoteLog.info("play", "comeback after error networkBack=$back live=$isLive refused=$refused try=$comebacks")
                    retry(); comebackTry = true; return@launch
                }
            }
        }
    }

    /** « Recharger » pendant une mise en mémoire tampon : relance le même flux (VOD : à la position courante, direct : même chaîne). */
    fun reload() {
        engine?.let { if (!isLive && it.positionMs > 0) resumeMs = it.positionMs }
        _state.value = _state.value.copy(buffering = false)
        retryByUser()
    }

    /** Changement manuel : mémorisé seulement si la lecture tient après la première image. */
    fun switchTo(c0: Combo) {
        val c = PlaybackPlanner.manualCombo(c0, isProtected)   // flux protégé : le choix VLC est ignoré
        rememberPosition(); key?.let { liveEngineMemo.forgetVideoOnly(it) }
        comebackTry = false   // choix de l'utilisateur : essai normal, repli de moteur compris
        manualSwitch = true; vlcBySession = false; tried = mutableSetOf(); combo = c; armOpenDeadline(); launch(c)
    }

    /** Choix manuel de la piste audio : appliqué, puis sa langue est retenue pour ce titre (jamais l'identifiant de piste). */
    fun selectAudio(id: String) {
        val e = engine ?: return
        val lang = e.audioTracks().firstOrNull { it.id == id }?.language
        e.selectAudio(id)
        if (lang != null) key?.let { memory.rememberAudioLang(it, lang) }
    }

    fun setBufferPreset(p: BufferPreset) { comebackTry = false; rememberPosition(); presetOverride = p; key?.let { memory.remember(it, null, p) }; armOpenDeadline(); launch(combo) }

    /** Ouvre [u] sur [e] : en flux protégé, avec ses propriétés de licence. */
    private fun loadOn(e: PlayerEngine, u: String = url, resume: Long = resumeMs) {
        val p = props
        if (p != null && p.isProtected) e.loadProtected(u, resume, p) else e.load(u, resume)
    }

    private fun launch(c0: Combo, pre: StreamOpen? = null) {
        val c = PlaybackPlanner.manualCombo(c0, isProtected)
        eventsJob?.cancel(); watchdog?.cancel(); blackJob?.cancel(); rememberJob?.cancel()
        // Nouveau moteur : une reconnexion ou une nouvelle tentative encore en attente rechargerait un flux qui joue.
        reconnectJob?.cancel(); stallJob?.cancel(); bufferingWatchJob?.cancel(); frozenJob?.cancel(); startupJob?.cancel(); errorJob?.cancel(); openJob?.cancel(); audioOnlyJob?.cancel(); comebackJob?.cancel()
        releaseEngine()
        combo = c; tried += c; firstFrame = false; launchedAtNs = System.nanoTime()
        val s = settings()
        val buffer = bufferFor(s)
        launchedBuffer = buffer
        _state.value = SessionState(Phase.LOADING, null, c, presetOverride ?: s.bufferPreset, false, isProtected)
        // Box basse : on libère les images en mémoire avant que le décodeur ne réclame la sienne.
        if (s.lowRam) runCatching { coil3.SingletonImageLoader.get(ctx).memoryCache?.clear() }
        // Adresse stalker:// : le lien (à usage unique) est demandé à CHAQUE lancement de moteur, avant sa création.
        // Moteur VLC dont les bibliothèques natives ne sont pas encore chargées : chargement sur un fil dédié, puis création
        // (le chargement dans le constructeur de LibVLC bloquait le fil principal plusieurs secondes : ANR nativeLoad).
        val needOpen = pre == null && needsOpener
        val needNatives = c.engine == EngineKind.VLC && !vlcNatives.ready
        if (needOpen || needNatives) openJob = scope.launch {
            if (needNatives) vlcNatives.await()
            val o = if (needOpen) openNow() else pre ?: StreamOpen(url)
            o?.let { launchEngine(c, s, buffer, it) }
        }
        else launchEngine(c, s, buffer, pre ?: StreamOpen(url))
    }

    private fun launchEngine(c: Combo, s: ResolvedPlayback, buffer: BufferParams, o: StreamOpen) {
        launchedHeaders = o.headers; launchedUa = o.userAgent ?: userAgent
        val sub = subtitles()
        launchedSubs = sub
        // Sous-titres : jamais activés d'office ; seulement si l'utilisateur les avait activés la dernière fois.
        // Langue audio : choix manuel mémorisé pour ce titre > réglage Langues > langue de l'interface (jamais « la première piste »).
        val ui = uiLanguage()
        val tc = com.ultratv.tv.nativeapp.data.subtitles.TrackChoice
        val audioPref = tc.effectivePreferred(sub.languages.audio, key?.let { memory.audioLang(it) }, ui)
        val textPref = if (sub.autoOn) tc.effectivePreferred(sub.languages.text, null, ui) else emptyList()
        val cfg = EngineConfig(c.decoder, buffer, isLive, autoFrameRate, launchedUa, sub.style, audioPref, textPref, textOff = !sub.autoOn, uiLanguage = ui, textureView = textureNow, headers = o.headers,
            maxQuality = s.maxQuality, maxVideoHeight = s.maxVideoHeight, maxVideoBitrateBps = PlaybackAdapter.scaleBitrate(s.maxVideoBitrateBps, adapter.level), tunneling = s.tunneling,
            deinterlace = isLive && key?.let { memory.interlaced(it) } == true,
            platformAudioFirst = isLive && key?.let { liveEngineMemo.prefersPlatformAudio(it) } == true,
            audioOff = isLive && key?.let { liveEngineMemo.prefersVideoOnly(it) } == true,
            audioDelayMs = audioTuning(tuningKey).delayMs, voiceBoost = audioTuning(tuningKey).voice)
        val e = runCatching { engineFactory(c.engine, cfg) }.getOrElse { onError(PlayErrorKind.UNKNOWN); return }
        if (isProtected && !e.supportsProtected) {
            runCatching { e.release() }
            _state.value = _state.value.copy(phase = Phase.ERROR, error = PlayErrorKind.DRM_UNSUPPORTED)
            return
        }
        engine = e
        container.removeAllViews(); container.addView(e.view, FrameLayout.LayoutParams(-1, -1))
        // Vue vidéo jamais focalisable (voir VlcEngine) ; nouvelles touches tracées après un changement de moteur.
        container.isFocusable = false; container.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        com.ultratv.tv.nativeapp.perf.KeyTrace.rearm("engine=${c.engine}")
        watchSurfaceLog(e)
        armSurfaceWatch(e)
        if (muted) e.setMuted(true)
        // Masqué en quittant le lecteur (couche vidéo retirée tout de suite) : toujours réaffiché au lancement suivant.
        container.visibility = android.view.View.VISIBLE
        e.limitQuality(s.maxVideoHeight, if (s.maxQuality) null else PlaybackAdapter.scaleBitrate(s.maxVideoBitrateBps, adapter.level))
        eventsJob = scope.launch { e.events.collect { onEvent(it, e) } }
        if (cfg.audioOff && !previewMode && !waitForSurface) _notices.tryEmit(Notice.NO_SOUND)
        loadOn(e, o.url)
        armStartup(e)
    }

    /** Tampon effectif du moteur lancé : un zap ne réutilise le moteur que si ce tampon n'a pas changé. */
    private var launchedBuffer: BufferParams? = null
    private var launchedSubs: com.ultratv.tv.nativeapp.data.prefs.SubtitleSettings? = null

    private fun bufferFor(s: ResolvedPlayback): BufferParams {
        val preset = presetOverride
        val b = if (preset != null) BufferPlanner.resolve(preset, CustomBuffer(), s.heapClassMb, s.lowRam) else s.buffer
        // Film, épisode : débit d'un film 4K, sans l'exigence de réactivité du zapping. Un tampon choisi à la main n'est pas touché.
        return if (!isLive && preset == null && !s.manualBuffer) BufferPlanner.forFilm(b, s.heapClassMb, s.lowRam) else b
    }

    /** Réglages du son changés (ou moteur réutilisé) : appliqués au moteur en place, sans relancer la lecture. */
    fun applyAudioTuning() {
        val e = engine ?: return
        val t = audioTuning(tuningKey)
        e.setAudioDelay(t.delayMs)
        e.setVoiceBoost(t.voice)
    }

    private fun applyQualityLimit(level: Int) {
        val s = settings()
        engine?.limitQuality(s.maxVideoHeight, if (s.maxQuality) null else PlaybackAdapter.scaleBitrate(s.maxVideoBitrateBps, level))
    }

    /**
     * Au « prêt » : une piste vidéo connue ou une image annule toute marque audio seul ; sans l'une ni l'autre, le flux n'est
     * déclaré audio seul qu'après [AUDIO_ONLY_CONFIRM_MS] (et seulement s'il est toujours sans vidéo, sur le même moteur).
     */
    private fun confirmAudioOnly(e: PlayerEngine) {
        if (e.hasVideo || firstFrame) {
            audioOnlyJob?.cancel()
            if (_state.value.audioOnly) _state.value = _state.value.copy(audioOnly = false)
            return
        }
        if (_state.value.audioOnly || audioOnlyJob?.isActive == true) return
        audioOnlyJob = scope.launch {
            delay(AUDIO_ONLY_CONFIRM_MS)
            if (engine === e && !firstFrame && !e.hasVideo && _state.value.phase != Phase.ERROR) _state.value = _state.value.copy(audioOnly = true)
        }
    }

    private fun onEvent(ev: EngineEvent, e: PlayerEngine) {
        when (ev) {
            EngineEvent.Buffering -> if (firstFrame) {
                if (!_state.value.buffering) { _state.value = _state.value.copy(buffering = true); diagRebuffers++; diagBufferingSinceMs = System.currentTimeMillis() }
                android.util.Log.i("UltraPlay", "rebuffer engine=${combo.engine}"); network.onRebuffer(); applyQualityLimit(adapter.onRebuffer(System.currentTimeMillis()))
                // Direct figé en chargement (serveur qui ne renvoie plus rien sans fermer) : reconnexion au bout de 12 s.
                armStall()
                if (bufferingWatchJob?.isActive != true) armBufferingWatch(e)
            } else if (e.hasVideo && startupJob?.isActive != true) armStartup(e)   // rechargement avant toute image (après Ready) : même garde-fou
            EngineEvent.Ready -> { bufferingWatchJob?.cancel(); diagEndBuffering(); if (_state.value.buffering) _state.value = _state.value.copy(buffering = false); confirmAudioOnly(e); stallJob?.cancel(); startupJob?.cancel(); if (!firstFrame && watchdog?.isActive != true) armPictureWatchdog(e) }
            EngineEvent.FirstFrame -> {
                // Déjà vue pour ce lancement : le moteur la resignale quand sa surface change (aperçu → plein écran) ;
                // la durée depuis le lancement n'aurait plus de sens (41 s affichées pour 1,7 s réelles).
                val again = firstFrame
                diagEndBuffering()
                if (diagFirstFrameMs == null) diagFirstFrameMs = System.currentTimeMillis() - diagStartMs
                firstFrame = true; audioOnlyJob?.cancel(); watchdog?.cancel(); blackJob?.cancel(); stallJob?.cancel(); bufferingWatchJob?.cancel(); startupJob?.cancel()
                everPlayed = true; playedThisItem = true
                if (comebackTry) { comebackTry = false; comebackPlayedAt = System.currentTimeMillis() }
                if (!again) checkInterlaced(e)
                if (playedSinceMs == 0L) playedSinceMs = System.currentTimeMillis()
                // Le compteur de reconnexions n'est plus remis à zéro après 30 s : il compte sur une fenêtre glissante
                // (voir [LiveRecoveryPolicy]), sinon un flux qui gèle toutes les 35 s se reconnecte sans fin.
                // Mesure (jamais d'URL) : moteur, décodage et délai jusqu'à la première image.
                if (again) android.util.Log.i("UltraPlay", "picture again (surface changed) engine=${combo.engine}")
                else android.util.Log.i("UltraPlay", "firstFrame engine=${combo.engine} decoder=${combo.decoder} ms=${(System.nanoTime() - launchedAtNs) / 1_000_000}")
                if (reconnectAllowed && frozenJob?.isActive != true) armFrozenWatch(e)
                // Direct Exo : image rendue mais la piste audio choisie ne sort rien au bout de 4 s → piste suivante du flux (avant le gel).
                if (isLive && !again && e.kind == EngineKind.EXO) {
                    silentAudioJob?.cancel()
                    silentAudioJob = scope.launch {
                        repeat(3) {
                            val from = e.bytesReceived()
                            var loading = 4_000L
                            delay(loading)
                            // Pause, appel, annonce : aucun son n'est attendu. En chargement : une piste audio qui ne reçoit rien y
                            // laisse le lecteur pour toujours, il faut donc trancher (voir [silentLoading]).
                            while (engine === e && !e.isPlaying) {
                                if (e.playHeld) loading = 0L
                                else if (silentLoading(loading, e.bytesReceived().let { if (it < 0) -1L else it - from })) break
                                delay(1_000); loading += 1_000
                            }
                            if (engine === e && leaveOffsetSource(e)) return@launch
                            if (engine !== e || !e.audioNeverStarted()) return@launch
                            val switched = e.tryNextAudioTrack()
                            com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live audio silent -> next track switched=$switched loading=${!e.isPlaying}")
                            // La piste suivante a droit à son propre délai avant d'être jugée bloquée.
                            if (switched) {
                                if (stallJob?.isActive == true) { stallJob?.cancel(); armStall() }
                                if (frozenJob?.isActive == true) armFrozenWatch(e)
                            }
                            // Aucune autre piste : audio du système, puis image seule, sans attendre que le lecteur se déclare bloqué.
                            if (!switched) {
                                while (engine === e && (previewMode || waitForSurface)) delay(2_000)   // jamais depuis un aperçu
                                if (engine === e && e.audioNeverStarted()) nextSilentStep()
                                return@launch
                            }
                        }
                    }
                }
                // Nom « HDR » mais aucun HDR signalé par le flux au bout de 10 s : signalisation couleur brute au journal (diagnostic).
                if (hdrHint && !again && hdrDiagJob?.isActive != true) hdrDiagJob = scope.launch {
                    delay(10_000)
                    if (engine === e && hdrKind == null) com.ultratv.tv.nativeapp.RemoteLog.warn("play", "hdr named but not signalled engine=${combo.engine.name} surface=${if (textureNow) "texture" else "surface"} ${e.colorDebug() ?: "-"}")
                }
                // La lecture a repris : un code HTTP d'une tentative précédente (503 au démarrage, puis succès) ne doit
                // pas qualifier une erreur ultérieure sans réponse du serveur (Wi-Fi coupé une heure plus tard).
                lastHttp = null
                _state.value = _state.value.copy(phase = Phase.PLAYING, error = null, errorHttp = null, hasPicture = true, buffering = false)
                armBlackPictureCheck(e)
                // LibVLC + contenu HDR : fenêtre en mode couleur HDR (voir HdrOutput.setWindowHdr) ; autre moteur : remise par défaut.
                if (!again) {
                    val vlcHdr = combo.engine == EngineKind.VLC && (hdrKind != null || hdrHint) && HdrOutput.displayHdrCapable(ctx)
                    if (HdrOutput.setWindowHdr(ctx, vlcHdr) && vlcHdr) com.ultratv.tv.nativeapp.RemoteLog.warn("play", "vlc hdr window colormode on kind=$hdrKind hint=$hdrHint")
                }
                // Film / épisode : relevé de l'image (codec, HDR / Dolby Vision, décodeur, images rendues) à 5 s puis 15 s, envoyé
                // aussitôt. Jusqu'ici seul le direct écrivait un relevé : un film noir sous Exo ne laissait AUCUNE trace.
                if (!isLive && !again) {
                    vodDiagJob?.cancel()
                    vodDiagJob = scope.launch {
                        for (wait in longArrayOf(5_000, 10_000)) {
                            delay(wait)
                            if (engine !== e) return@launch
                            val shown = e.hasVideo && e.view.isShown
                            com.ultratv.tv.nativeapp.RemoteLog.warn("play", "vod health engine=${combo.engine} decoder=${combo.decoder} mode=${settings().engine} surface=${if (textureNow) "texture" else "surface"} hdrKind=$hdrKind displayHdr=${HdrOutput.displayHdrCapable(ctx)} shown=$shown playing=${e.isPlaying} displayed=${e.displayedFrames()} out=${e.renderedFrames()} ${runCatching { e.colorDebug() }.getOrNull() ?: ""}")
                            com.ultratv.tv.nativeapp.RemoteLog.flushNow()
                        }
                    }
                }
                // Un direct qui gèle après 10–12 s ne doit pas être retenu comme combinaison fonctionnelle.
                rememberJob?.cancel()
                // Jamais depuis un aperçu (Direct, Guide) : vidéo dans un petit encadré, surface tardive ou partagée — un repli
                // trouvé là n'est pas un défaut de la chaîne (constat box : VLC retenu, image noire ensuite sur la chaîne).
                val fromPreview = waitForSurface || previewMode
                rememberJob = scope.launch { delay(if (isLive) 20_000 else 5_000); if (!isProtected && !_state.value.buffering && (tried.size > 1 || manualSwitch) && !vlcBySession && !fromPreview) key?.let { memory.remember(it, combo, null) } }
                sameRetries = 0
            }
            // Direct : une « fin » est une session fermée par le serveur, pas la fin du programme → on se reconnecte.
            is EngineEvent.HdrDetected -> onHdr(ev.kind, e)
            EngineEvent.Ended -> if (reconnectAllowed) reconnectLive(LiveRecoveryPolicy.Cause.ENDED) else _state.value = _state.value.copy(phase = Phase.ENDED)
            is EngineEvent.Error -> onError(ev.kind, ev.httpStatus)
        }
    }

    /**
     * Contenu HDR : une TextureView le rend en SDR (image terne). Sur un écran HDR, avec le réglage « auto », on relance
     * UNE fois cet élément en SurfaceView (VOD : à la position courante ; direct : simple reconnexion). Si la SurfaceView ne
     * montre aucune image (Shield, issue #7), [onError] revient à la TextureView et le mémorise pour l'appareil.
     */
    private fun onHdr(kind: String, e: PlayerEngine) {
        if (engine !== e) return
        hdrKind = kind
        _state.value = _state.value.copy(hdr = kind)
        val displayHdr = HdrOutput.displayHdrCapable(ctx)
        val texture = e.config.textureView
        val line = HdrOutput.describe(kind, displayHdr, texture, e.kind)
        android.util.Log.i("UltraPlay", line)
        com.ultratv.tv.nativeapp.RemoteLog.warn("play", line)
        val switch = HdrOutput.shouldSwitchToSurface(
            contentHdr = true, displayHdr = displayHdr, currentlyTexture = texture, userPref = videoSurfacePref(),
            alreadySwitched = hdrSwitched, surfaceKnownBad = HdrOutput.surfaceKnownBad(ctx),
        )
        if (!switch) return
        hdrSwitched = true; hdrSurfaceTrial = true; textureNow = false
        if (!isLive && e.positionMs > 0) resumeMs = e.positionMs
        android.util.Log.i("UltraPlay", "hdr -> surface relaunch engine=${combo.engine}")
        launch(combo)
    }

    /**
     * Direct en lecture dont la position ou les images ne bougent plus depuis 10 s, sans erreur ni chargement : on se
     * reconnecte (mêmes délais et même plafond que pour une coupure). Le journal dit ce qui a figé, jamais l'adresse.
     */
    private fun armFrozenWatch(e: PlayerEngine) {
        frozenJob?.cancel()
        val detector = FrozenLiveDetector()
        var stallIgnoredLogged = false
        var ticks = 0
        frozenJob = scope.launch {
            while (true) {
                delay(2_000)
                if (engine !== e || !reconnectAllowed) return@launch
                val now = System.currentTimeMillis()
                // Relevé de santé du direct (diagnostic Fire Stick) : à ~16 s puis toutes les ~60 s, 6 au plus par lancement.
                ticks++
                if ((ticks == 8 || (ticks > 8 && (ticks - 8) % 30 == 0)) && ticks <= 158) {
                    val shown = e.hasVideo && e.view.isShown
                    com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live health engine=${combo.engine} decoder=${combo.decoder} preview=$previewMode shown=$shown playing=${e.isPlaying} displayed=${e.displayedFrames()} out=${e.renderedFrames()} ${runCatching { e.colorDebug() }.getOrNull() ?: ""}")
                }
                val checkFrames = e.hasVideo && e.view.isShown
                if (detector.feed(now, firstFrame && e.isPlaying && !e.audioDelaySettling(), e.positionMs, e.displayedFrames(), checkFrames, e.bytesReceived(), e.timestampJumps())) {
                    val stats = runCatching { e.stats() }.getOrNull()
                    val line = "live frozen (${detector.reason(now)}) engine=${combo.engine} decoder=${combo.decoder} played=${if (playedSinceMs == 0L) 0 else (now - playedSinceMs) / 1000}s res=${stats?.resolution ?: "unknown"} fps=${stats?.frameRate ?: "unknown"} hw=${stats?.hardwareDecoding ?: "unknown"} dropped=${stats?.droppedFrames ?: -1} buffer=${stats?.bufferedSeconds ?: -1} ${runCatching { e.colorDebug() }.getOrNull() ?: ""}"
                    android.util.Log.i("UltraPlay", line); com.ultratv.tv.nativeapp.RemoteLog.warn("play", line); com.ultratv.tv.nativeapp.RemoteLog.flushNow()
                    // Images figées en matériel sur un direct (Fire Stick) : le logiciel lit bien → direct en logiciel, mémorisé.
                    if (detector.lastReason == "frames" && LiveHardwareFreeze.shouldSwitch(isLive, settings().decoder, manualSwitch && combo.decoder != DecoderMode.AUTO, combo, isProtected)) {
                        LiveHardwareFreeze.remember(ctx)
                        val target = Combo(combo.engine, DecoderMode.SOFTWARE)
                        com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live hardware frozen -> software (device) engine=${combo.engine}")
                        stallJob?.cancel(); bufferingWatchJob?.cancel(); startupJob?.cancel()
                        _notices.tryEmit(Notice.USING_SOFTWARE)
                        tried += combo
                        reconnectJob?.cancel()
                        reconnectJob = scope.launch { delay(500); launch(target) }
                        return@launch
                    }
                    // Un gel, même précoce, ne prouve pas une erreur de décodeur : reconnecter avec le même moteur.
                    // Une erreur effective du décodeur garde sa propre voie de repli dans onError.
                    reconnectLive(LiveRecoveryPolicy.Cause.FROZEN); return@launch
                }
                // Position immobile mais images, octets ou saut d'horodatage qui prouvent que la lecture continue : pas
                // de reconnexion (elle rejouait le flux en arrière, en boucle). Une ligne par épisode.
                if (detector.positionStallIgnored && !stallIgnoredLogged) {
                    stallIgnoredLogged = true
                    android.util.Log.i("UltraPlay", "live position stalled but stream alive (frames/bytes/timestamp jump) -> no reconnect engine=${combo.engine}")
                } else if (!detector.positionStallIgnored) stallIgnoredLogged = false
            }
        }
    }

    private fun armStall() {
        if (reconnectAllowed && stallJob?.isActive != true) stallJob = scope.launch { delay(STALL_MS + kotlin.math.abs(audioTuning(tuningKey).delayMs)); reconnectLive(LiveRecoveryPolicy.Cause.STALL) }
    }

    /**
     * Relevé de progression réelle du moteur en place (null sans moteur). Images AFFICHÉES seulement : un direct rouvert avec
     * une horloge en retard sort des images aussitôt jetées ; les compter faisait croire à une lecture qui avance (RDS, 29 déc.).
     */
    fun progressMark(): ProgressMark? = engine?.let { e -> runCatching { ProgressMark(e.displayedFrames(), e.positionMs) }.getOrNull() }

    /**
     * Chargement signalé par le moteur après la première image : l'état « buffering » ne reste vrai que si la lecture
     * n'avance pas. Images rendues ou position qui bouge (recul d'horodatage compris) : « buffering » repasse à faux et le
     * délai de reconnexion est levé ; plus aucune progression alors que le moteur n'a toujours pas dit « prêt » : l'état
     * redevient vrai et le délai de reconnexion repart. S'arrête à « prêt », à l'image suivante ou au changement de moteur.
     */
    private fun armBufferingWatch(e: PlayerEngine) {
        bufferingWatchJob?.cancel()
        bufferingWatchJob = scope.launch {
            var prev = progressMark()
            var logged = false
            while (true) {
                delay(BUFFERING_PROBE_MS)
                if (engine !== e || !firstFrame) return@launch
                val now = progressMark()
                val moving = BufferingProgress.moved(prev, now)
                prev = now
                val st = _state.value
                if (moving) {
                    stallJob?.cancel()
                    if (st.buffering) {
                        diagEndBuffering()
                        _state.value = st.copy(buffering = false)
                        if (!logged) { logged = true; android.util.Log.i("UltraPlay", "buffering signalled but playback progressing -> no reload offer engine=${combo.engine}") }
                    }
                } else if (!st.buffering && st.phase == Phase.PLAYING) {
                    _state.value = st.copy(buffering = true); diagBufferingSinceMs = System.currentTimeMillis()
                    armStall()
                }
            }
        }
    }

    /** Le son passe mais aucune image au bout de 8 s alors que le flux a une piste vidéo : on change de décodeur/moteur. */
    private fun armPictureWatchdog(e: PlayerEngine) {
        watchdog = scope.launch {
            delay(8_000)
            // Sans surface, aucune image ne peut sortir : ce n'est pas une panne du décodeur, y compris en plein écran.
            // En plein écran, borner l'attente et signaler un délai de démarrage (qui ne force pas le logiciel).
            var waited = false
            var surfaceWaitMs = 0L
            while ((isLive || previewMode || waitForSurface) && !firstFrame && e.hasVideo && !e.surfaceReady && engine === e) {
                waited = true
                if (isLive && !previewMode && !waitForSurface && surfaceWaitMs >= SURFACE_WATCH_MAX_MS) {
                    com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live surface unavailable -> startup timeout engine=${combo.engine.name}")
                    onError(PlayErrorKind.START_TIMEOUT)
                    return@launch
                }
                delay(2_000); surfaceWaitMs += 2_000
            }
            if (waited) delay(PICTURE_AFTER_SURFACE_MS)
            if (engine === e && !firstFrame && e.hasVideo) onError(PlayErrorKind.NO_PICTURE)
        }
    }

    /**
     * Délai de démarrage : sans première image ni progrès de chargement (position tamponnée du moteur, quand il l'expose)
     * dans le délai, le lancement est traité comme une erreur de démarrage (repli, puis panneau d'erreur) au lieu de
     * charger sans fin. Un démarrage qui progresse (VOD lente) prolonge le délai, jusqu'à [STARTUP_MAX_MS].
     */
    private fun armStartup(e: PlayerEngine) {
        startupJob?.cancel()
        val step = if ((presetOverride ?: settings().bufferPreset) == BufferPreset.STABLE) STARTUP_SLOW_MS else STARTUP_MS
        startupJob = scope.launch {
            var last = e.loadProgress()
            var waited = 0L
            // Direct qui jouait déjà : des données sans aucune image ne valent pas une longue attente, on rouvre plus tôt.
            val max = if (reconnectAllowed && playedThisItem) minOf(2 * step, STARTUP_MAX_MS) else STARTUP_MAX_MS
            while (true) {
                delay(step); waited += step
                if (firstFrame || engine !== e) return@launch
                val p = e.loadProgress()
                if (p > last && waited < max) { last = p; continue }
                break
            }
            // Direct qui jouait puis rechargé après une coupure : on retente la reconnexion (bornée), pas de changement de moteur.
            if (reconnectAllowed && everPlayed) {
                android.util.Log.i("UltraPlay", "startup stall engine=${combo.engine} ms=$waited -> reconnect")
                reconnectLive(LiveRecoveryPolicy.Cause.STALL); return@launch
            }
            val next = fallbackAfter(PlayErrorKind.START_TIMEOUT)
            android.util.Log.i("UltraPlay", "startup stall engine=${combo.engine} ms=$waited -> " + (next?.let { "fallback ${it.engine}" } ?: "error"))
            onError(PlayErrorKind.START_TIMEOUT)
        }
    }

    /**
     * Combinaison de repli après [kind], ou null (aucun repli : flux protégé, moteur imposé, VLC exclu pour Stalker).
     * Un démarrage figé n'est pas un souci de décodeur : les combinaisons en décodage logiciel sont sautées (elles ne changent rien à un flux qui n'arrive pas).
     */
    private fun fallbackAfter(kind: PlayErrorKind): Combo? {
        if (!PlaybackPlanner.shouldFallBack(kind, isProtected)) return null
        val s = settings()
        val choice = s.engine
        val skipVlc = if (!vlcAllowedFor(choice, isProtected)) DecoderMode.entries.map { Combo(EngineKind.VLC, it) }.toSet() else emptySet()
        val skipSame = if (kind == PlayErrorKind.START_TIMEOUT) setOf(Combo(EngineKind.EXO, DecoderMode.SOFTWARE), Combo(EngineKind.VLC, DecoderMode.SOFTWARE)) else emptySet()
        val decoderPreference = if (manualSwitch) combo.decoder else s.decoder
        val skipSoftware = if (!isLive && PlaybackPlanner.skipSoftwareFallback(decoderPreference, manualSwitch, hardwareForCurrentCodec()))
            setOf(Combo(EngineKind.EXO, DecoderMode.SOFTWARE), Combo(EngineKind.VLC, DecoderMode.SOFTWARE)) else emptySet()
        softwareSkipped = skipSoftware.isNotEmpty()
        return PlaybackPlanner.next(choice, tried + skipVlc + skipSame + skipSoftware, isProtected, hdr = hdrKind != null, decoderPreference = decoderPreference)
    }

    /** Repli logiciel écarté au dernier [fallbackAfter] (décodeur matériel disponible) : une relance du même décodeur d'abord. */
    private var softwareSkipped = false

    /** Un décodeur matériel lit-il le codec vidéo en cours ? null = inconnu (pas encore de format, ou moteur VLC). */
    private fun hardwareForCurrentCodec(): Boolean? {
        val e = engine ?: return null
        if (e.kind != EngineKind.EXO) return null
        val codec = runCatching { e.stats()?.videoCodec }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos("video/$codec", false, false).any { !it.softwareOnly }
        }.getOrNull()
    }

    /**
     * Le décodeur dit avoir rendu une image, mais l'écran peut rester noir (HEVC 10 bits sur certains Exynos, son seul) :
     * trois vignettes entièrement noires sur ~6 s au démarrage → même traitement que « aucune image » (décodeur suivant).
     * Une copie impossible (surface pas prête) ne conclut rien.
     */
    private fun armBlackPictureCheck(e: PlayerEngine) {
        blackJob = scope.launch {
            delay(3_000)
            // Bascule de fréquence de l'écran en cours (HDMI noir 1 à 3 s) : on attend qu'elle soit finie avant de juger.
            var waits = 0
            while (DisplayModeGate.settling() && waits++ < 3) delay(DisplayModeGate.SETTLE_MS / 2)
            // Film : introductions noires fréquentes (fondu, logos) → 5 relevés sur ~11 s avant de conclure ; direct : 3 sur ~6 s.
            val samples = if (isLive) 3 else 5
            val gap = if (isLive) 1_500L else 2_000L
            repeat(samples) { i ->
                val px = FrameProbe.sample(e.view, ctx, hdr = hdrKind != null) ?: return@launch
                if (!FrameProbe.isBlack(px)) return@launch
                if (DisplayModeGate.settling()) return@launch   // noir dû à une bascule survenue pendant la mesure : pas une panne
                if (i < samples - 1) delay(gap)
            }
            if (engine === e && e.hasVideo) {
                android.util.Log.i("UltraPlay", "black picture engine=${combo.engine} decoder=${combo.decoder}")
                onError(PlayErrorKind.NO_PICTURE)
            }
        }
    }

    private fun onError(kind0: PlayErrorKind, http: Int? = null, logged: Boolean = false) {
        rememberPosition()
        // Flux protégé : décodeur sécurisé absent ou image noire = niveau de sécurité de l'appareil insuffisant.
        val kind = if (isProtected && (kind0 == PlayErrorKind.DECODER || kind0 == PlayErrorKind.NO_PICTURE)) PlayErrorKind.DRM_UNSUPPORTED else kind0
        android.util.Log.i("UltraPlay", "error kind=$kind engine=${combo.engine} decoder=${combo.decoder}")
        // SurfaceView essayée pour le HDR mais sans image : retour à la TextureView pour cet élément, mémorisé pour l'appareil.
        if (hdrSurfaceTrial && kind == PlayErrorKind.NO_PICTURE) {
            hdrSurfaceTrial = false; textureNow = true
            HdrOutput.rememberSurfaceBad(ctx)
            com.ultratv.tv.nativeapp.RemoteLog.warn("play", "hdr surface without picture -> texture engine=${combo.engine.name}")
            startupJob?.cancel(); errorJob?.cancel()
            errorJob = scope.launch { launch(combo) }
            return
        }
        if (http != null) lastHttp = http
        if (diagErrors.size < 20) diagErrors += StreamDiagnostic.ErrorEvent(kind, http)
        // Direct Stalker : code HTTP et type d'erreur (sans MAC ni hôte) pour diagnostiquer les retours.
        if (isStalkerUrl && !logged) StalkerPlayLog.playerError(kind.name, http, combo.engine.name).let { android.util.Log.i("UltraPlay", it); com.ultratv.tv.nativeapp.RemoteLog.info("StalkerPlay", it) }
        // Direct qui jouait : coupure du serveur ou du réseau → reconnexion, pas de changement de moteur.
        // VLC ne donne pas de code : après un rechargement, une coupure serveur arrive classée FORMAT ; si le flux a déjà
        // joué, c'est une coupure, pas un format illisible.
        // Un 404 / 410 en pleine lecture (serveur qui redémarre, lien renouvelé) ou une erreur de lecture du flux après des heures
        // d'image sont aussi des coupures ; au-delà de deux erreurs de format, les replis habituels reprennent la main.
        val k = if (reconnectAllowed && everPlayed && (kind == PlayErrorKind.NOT_FOUND ||
                (kind == PlayErrorKind.FORMAT && (combo.engine == EngineKind.VLC || ++formatAfterPlay <= 2)))) PlayErrorKind.NETWORK else kind
        if (reconnectAllowed && everPlayed && PlaybackPlanner.shouldReconnectLive(k)) { stuckError = k == PlayErrorKind.UNKNOWN; reconnectLive(LiveRecoveryPolicy.Cause.ERROR); return }
        network.onError()
        startupJob?.cancel()
        errorJob?.cancel()
        errorJob = scope.launch {
            if (previewMode) {
                // Aperçu : un seul essai, aucun repli de décodeur ni de moteur (connexion unique, petite box) ; état d'erreur muet.
                com.ultratv.tv.nativeapp.RemoteLog.warn("play", "preview error kind=$kind engine=${combo.engine} decoder=${combo.decoder} (no fallback)")
                releaseEngine()
                presenceJob?.cancel()
                _state.value = _state.value.copy(phase = Phase.ERROR, error = kind, errorHttp = lastHttp)
                return@launch
            }
            if (comebackTry && comesBack(kind)) {
                // Relance automatique ratée : retour à l'écran d'erreur, l'essai suivant viendra plus tard.
                releaseEngine()
                presenceJob?.cancel()
                _state.value = _state.value.copy(phase = Phase.ERROR, error = if (isStalkerUrl && kind == PlayErrorKind.REFUSED) PlayErrorKind.PORTAL_REFUSED else kind, errorHttp = lastHttp, buffering = false)
                armComeback(refusedByServer(kind, lastHttp))
                return@launch
            }
            if (PlaybackPlanner.shouldRetrySame(kind) && sameRetries < 1) {
                sameRetries++
                _notices.tryEmit(Notice.RETRYING)
                releaseEngine()          // libère la connexion AVANT de rouvrir (connexion unique)
                delay(1_500)
                launch(combo)
                return@launch
            }
            // Flux qui n'arrive pas : une autre copie vaut mieux qu'un autre moteur sur la même source muette.
            if (kind == PlayErrorKind.START_TIMEOUT && toOtherCopy(kind, "start timeout")) return@launch
            val next = fallbackAfter(kind)
            // Décodeur matériel disponible : on le relance une fois au lieu de passer en logiciel (Fire Stick).
            if (next == null && softwareSkipped && sameRetries < 1 && (kind == PlayErrorKind.DECODER || kind == PlayErrorKind.NO_PICTURE)) {
                sameRetries++
                com.ultratv.tv.nativeapp.RemoteLog.warn("play", "decoder error kind=$kind engine=${combo.engine} decoder=${combo.decoder} -> same hardware retry (no software fallback)")
                _notices.tryEmit(Notice.RETRYING)
                releaseEngine()
                delay(1_500)
                launch(combo)
                return@launch
            }
            // Journal serveur (appareil appairé, télémétrie active) : anomalies de lecture jamais signalées par les
            // utilisateurs (bascule de moteur, échec final). Aucune adresse, seulement type, moteur, format.
            val st = runCatching { engine?.stats() }.getOrNull()
            val line = PlayAnomaly.describe(kind, lastHttp, combo, next, isLive, st?.resolution, st?.videoCodec)
            if (next != null) com.ultratv.tv.nativeapp.RemoteLog.warn("play", line) else com.ultratv.tv.nativeapp.RemoteLog.error("play", line)
            if (next != null) {
                _notices.tryEmit(if (next.engine == EngineKind.VLC) Notice.USING_VLC else if (next.decoder == DecoderMode.SOFTWARE) Notice.USING_SOFTWARE else Notice.USING_EXO)
                launch(next)
                return@launch
            }
            if (kind != PlayErrorKind.START_TIMEOUT && toOtherCopy(kind, kind.name.lowercase())) return@launch
            releaseEngine()
            // Portail Stalker qui refuse la lecture : message dédié (MAC peut-être utilisée sur un autre appareil).
            presenceJob?.cancel()
            _state.value = _state.value.copy(phase = Phase.ERROR, error = if (isStalkerUrl && kind == PlayErrorKind.REFUSED) PlayErrorKind.PORTAL_REFUSED else kind, errorHttp = lastHttp)
            if (comesBack(kind)) armComeback(refusedByServer(kind, lastHttp))
        }
    }

    /** Panne qui peut passer toute seule : une relance automatique a un sens (voir [armComeback]). */
    private fun comesBack(kind: PlayErrorKind) = kind == PlayErrorKind.NETWORK || kind == PlayErrorKind.START_TIMEOUT ||
        (isLive && (kind == PlayErrorKind.NOT_FOUND || kind == PlayErrorKind.REFUSED))

    /**
     * Direct dont le son ne démarre jamais alors que l'image est là : l'audio du système d'abord (il lit parfois ce que FFmpeg
     * ne lit pas), l'image seule ensuite. Faux si les deux ont déjà été essayés pour cette chaîne.
     */
    private suspend fun nextSilentStep(): Boolean {
        val k = key ?: return false
        if (combo.engine != EngineKind.EXO) return false
        // Son introuvable même par l'audio du système : une autre copie avant de se résoudre à l'image sans le son.
        if (liveEngineMemo.prefersPlatformAudio(k) && !liveEngineMemo.prefersVideoOnly(k) && toOtherCopy(PlayErrorKind.UNKNOWN, "no sound")) return true
        val step = when {
            !liveEngineMemo.prefersPlatformAudio(k) -> { liveEngineMemo.preferPlatformAudio(k); "platform audio first" }
            // Son présent mais mal daté dans le signal : l'image seule n'arrangerait rien et rendrait la chaîne muette.
            offsetUrl == url -> return false
            !liveEngineMemo.prefersVideoOnly(k) -> { liveEngineMemo.preferVideoOnly(k); "video only (no audio track)" }
            else -> return false
        }
        com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live audio never started -> $step, rebuild engine=${combo.engine.name}")
        launch(combo)
        return true
    }

    /**
     * Son et image décalés dans le signal lui-même (voir [AudioOffset]) : ni un autre décodeur ni le réglage du décalage n'y
     * peuvent rien, une autre copie de la chaîne est prise. Sans autre copie, la lecture continue et un avis le dit.
     * Vrai = cas traité (rien d'autre à essayer pour le son).
     */
    private suspend fun leaveOffsetSource(e: PlayerEngine): Boolean {
        val ms = e.audioOffsetMs()
        if (ms <= 0L) return false
        offsetUrl = url
        com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live audio offset in stream skipped=${ms}ms engine=${combo.engine.name}")
        while (engine === e && (previewMode || waitForSurface)) delay(2_000)   // jamais depuis un aperçu
        if (engine !== e) return true
        if (!toOtherCopy(PlayErrorKind.UNKNOWN, "audio offset") && engine === e) _notices.tryEmit(Notice.SOUND_OFFSET)
        return true
    }

    /** VLC permis pour cette lecture : ni flux protégé, ni ExoPlayer imposé, ni portail Stalker / serveur à jeton (sauf VLC choisi). */
    /**
     * Direct ENTRELACÉ (1080i, courant en sport : RDS, TVA Sports…) : ExoPlayer ne désentrelace pas (contours qui tremblent
     * et bavent en mouvement), VLC oui — comme l'application VLC. Moteur « Automatique » seulement (un choix explicite
     * d'ExoPlayer est respecté), jamais en flux protégé ni à ouvreur (Stalker, serveur média).
     */
    private fun interlacedToVlcAllowed(): Boolean = isLive && !isProtected && !needsOpener && settings().engine == EngineChoice.AUTO
    private var interlaceJob: Job? = null

    private fun checkInterlaced(e: PlayerEngine) {
        if (!isLive || e.kind != EngineKind.EXO) return
        interlaceJob?.cancel()
        interlaceJob = scope.launch {
            delay(800)
            if (engine !== e) return@launch
            // VLC déjà essayé pour cette lecture et en échec : y retourner ferait une boucle VLC → Exo → VLC.
            if (tried.any { it.engine == EngineKind.VLC }) return@launch
            val il = e.interlaced() ?: return@launch
            com.ultratv.tv.nativeapp.RemoteLog.info("play", "live scan interlaced=$il preview=$previewMode ${e.colorDebug()?.substringAfter("dec=")?.substringBefore(" fr=") ?: ""}")
            if (!il) return@launch
            key?.let { memory.rememberInterlaced(it) }
            if (!previewMode && !waitForSurface && interlacedToVlcAllowed()) toVlcForInterlace()
        }
    }

    private fun toVlcForInterlace() {
        android.util.Log.i("UltraPlay", "live interlaced -> VLC")
        com.ultratv.tv.nativeapp.RemoteLog.info("play", "live interlaced -> VLC (deinterlace)")
        vlcBySession = true
        combo = Combo(EngineKind.VLC, settings().decoder)
        armOpenDeadline(); launch(combo)
    }

    /** Aperçu devenu plein écran sans rechargement : une chaîne entrelacée repérée passe sur VLC (une reconnexion). */
    fun onFullscreen() {
        val e = engine ?: return
        if (isLive && e.kind == EngineKind.EXO && key?.let { memory.interlaced(it) } == true && interlacedToVlcAllowed()) toVlcForInterlace()
    }

    private fun vlcAllowedFor(choice: EngineChoice, protectedNow: Boolean): Boolean =
        !protectedNow && PlaybackPlanner.allowVlcFallback(choice, android.os.Build.MODEL.orEmpty()) && !(needsOpener && choice != EngineChoice.VLC)

    /**
     * Reconnexion du direct sur la même adresse (délais croissants sur une fenêtre glissante, plafond, bascule VLC après
     * des pannes ExoPlayer répétées : voir [LiveRecoveryPolicy]) ; au-delà du plafond, écran d'erreur. Une reconnexion
     * rouvre l'adresse du direct : le serveur renvoie le point de direct, rien n'est rejoué depuis le tampon.
     */
    /** Dernière erreur « inconnue » (ExoPlayer bloqué sans erreur réseau) : déclenche l'essai de l'audio du système. */
    private var stuckError = false
    private var silentAudioJob: Job? = null
    /** Dernière source dont le son est mal daté (voir [leaveOffsetSource]) : jamais mise en image seule. */
    private var offsetUrl: String? = null

    private fun reconnectLive(cause: LiveRecoveryPolicy.Cause) {
        val stuck = stuckError; stuckError = false
        stallJob?.cancel(); bufferingWatchJob?.cancel(); frozenJob?.cancel(); startupJob?.cancel()
        if (reconnectJob?.isActive == true) return
        // Appli en arrière-plan (lecteur en pause) : surtout pas de rechargement — le son repartirait. Le retour sur
        // l'appli relance la lecture (retry) de toute façon.
        if (!com.ultratv.tv.nativeapp.ui.common.AppForeground.visible) return
        val now = System.currentTimeMillis()
        val wait = when (val d = recovery.onFailure(now, combo.engine, cause, vlcAllowedFor(settings().engine, isProtected))) {
            LiveRecoveryPolicy.Decision.GiveUp -> {
                android.util.Log.i("UltraPlay", "live reconnect limit reached engine=${combo.engine} -> error")
                com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live reconnect limit reached engine=${combo.engine.name} cause=${cause.name.lowercase()}")
                otherCopyOr("reconnect limit") {
                    releaseEngine()
                    _state.value = _state.value.copy(phase = Phase.ERROR, error = PlayErrorKind.NETWORK, errorHttp = lastHttp)
                    armComeback(refusedByServer(PlayErrorKind.NETWORK, lastHttp))
                }
                return
            }
            LiveRecoveryPolicy.Decision.SwitchToVlc -> { otherCopyOr("exo failures ${cause.name.lowercase()}") {
                val line = "live exo failures repeated cause=${cause.name.lowercase()} -> VLC (session)"
                android.util.Log.i("UltraPlay", line); com.ultratv.tv.nativeapp.RemoteLog.warn("play", line)
                key?.let { liveEngineMemo.preferVlc(it) }
                _notices.tryEmit(Notice.USING_VLC)
                vlcBySession = true; val target = Combo(EngineKind.VLC, combo.decoder)
                reconnectJob = scope.launch { delay(500); launch(target) }
            }; return }
            is LiveRecoveryPolicy.Decision.Reconnect -> d
        }
        // VLC pas permis (Stalker, moteur imposé) ou déjà en place : à la 4e panne en 2 min, une autre copie avant d'insister.
        if (wait.attempt == COPY_ATTEMPT && cause != LiveRecoveryPolicy.Cause.ENDED) otherCopyOr("repeated ${cause.name.lowercase()}") { reconnectAfter(cause, stuck, wait) }
        else reconnectAfter(cause, stuck, wait)
    }

    /** Recharge la même adresse après le délai de [wait] (suite de [reconnectLive]). */
    private fun reconnectAfter(cause: LiveRecoveryPolicy.Cause, stuck: Boolean, wait: LiveRecoveryPolicy.Decision.Reconnect) {
        val reconnects = wait.attempt
        if (isStalkerUrl) {
            val line = StalkerPlayLog.reconnect(reconnects, lastHttp, if (playedSinceMs == 0L) 0L else System.currentTimeMillis() - playedSinceMs)
            android.util.Log.i("UltraPlay", line); com.ultratv.tv.nativeapp.RemoteLog.info("StalkerPlay", line)
            lastHttp = null; playedSinceMs = 0L
        }
        android.util.Log.i("UltraPlay", "live reconnect #$reconnects in ${wait.delayMs}ms engine=${combo.engine} cause=${cause.name.lowercase()}")
        com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live reconnect #$reconnects cause=${cause.name.lowercase()} engine=${combo.engine.name} http=${lastHttp ?: "-"} played=${if (playedSinceMs == 0L) 0 else (System.currentTimeMillis() - playedSinceMs) / 1000}s")
        _notices.tryEmit(Notice.RETRYING)
        reconnectJob = scope.launch {
            delay(wait.delayMs)
            firstFrame = false; launchedAtNs = System.nanoTime(); watchdog?.cancel(); blackJob?.cancel()
            val e = engine
            val platformKey = key
            val silent = stuck && combo.engine == EngineKind.EXO && e?.audioNeverStarted() == true
            if (silent && LiveRecoveryPolicy.silentStep(cause, combo.engine) && nextSilentStep()) {
                // relancé avec un autre choix audio
            } else if (stuck && platformKey != null && LiveRecoveryPolicy.tryPlatformAudio(cause, combo.engine, reconnects, liveEngineMemo.prefersPlatformAudio(platformKey))) {
                liveEngineMemo.preferPlatformAudio(platformKey)
                com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live repeated failure -> platform audio first, rebuild engine=${combo.engine.name} attempt=$reconnects")
                launch(combo)
            } else if (LiveRecoveryPolicy.rebuildEngine(cause, combo.engine, reconnects)) {
                com.ultratv.tv.nativeapp.RemoteLog.warn("play", "live repeated freeze -> rebuild engine=${combo.engine.name} attempt=$reconnects")
                launch(combo)
            } else if (e != null && e.reusable) {
                if (!isStalkerUrl) { loadOn(e, url, 0); armStartup(e) }
                else {
                    // Direct Stalker : nouveau lien (l'ancien est à usage unique) ; en-têtes inchangés → même moteur.
                    val o = openNow(reconnecting = true) ?: return@launch
                    if (engine === e && o.headers == launchedHeaders && (o.userAgent ?: userAgent) == launchedUa) { e.load(o.url, 0); armStartup(e) } else launch(combo, o)
                }
            } else launch(combo)
        }
    }

    private fun releaseEngine() {
        silentAudioJob?.cancel()
        audioOnlyJob?.cancel()
        surfaceWatchJob?.cancel()
        unwatchSurfaceLog()
        engine?.let { runCatching { it.release() } }
        engine = null
        launchedBuffer = null
        container.removeAllViews()
    }

    fun release() {
        // Session fermée : ni ancienne demande à rouvrir, ni relance en cours.
        pendingStart = null; comebackTry = false
        startJob?.cancel(); eventsJob?.cancel(); watchdog?.cancel(); blackJob?.cancel(); rememberJob?.cancel(); adaptJob?.cancel(); comebackJob?.cancel()
        reconnectJob?.cancel(); stallJob?.cancel(); bufferingWatchJob?.cancel(); frozenJob?.cancel(); startupJob?.cancel(); errorJob?.cancel(); openJob?.cancel(); presenceJob?.cancel()
        releaseEngine()
    }
}


/** Ligne de journal d'une anomalie de lecture (pure, testée). Jamais d'adresse ni d'identifiant de flux. */
internal object PlayAnomaly {
    fun describe(kind: PlayErrorKind, http: Int?, from: Combo, to: Combo?, live: Boolean, resolution: String?, codec: String?): String = buildString {
        append(if (to != null) "fallback" else "failed")
        append(" kind=").append(kind.name)
        if (http != null) append(" http=").append(http)
        append(" from=").append(from.engine.name).append('/').append(from.decoder.name)
        if (to != null) append(" to=").append(to.engine.name).append('/').append(to.decoder.name)
        append(" live=").append(live)
        if (!resolution.isNullOrBlank()) append(" res=").append(resolution)
        if (!codec.isNullOrBlank()) append(" codec=").append(codec.take(24))
    }
}
