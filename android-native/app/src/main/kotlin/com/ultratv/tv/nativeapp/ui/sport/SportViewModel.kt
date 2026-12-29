package com.ultratv.tv.nativeapp.ui.sport

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgEntity
import com.ultratv.tv.nativeapp.data.prefs.LockedChannelsStore
import com.ultratv.tv.nativeapp.data.recording.RecordingScheduler
import com.ultratv.tv.nativeapp.data.recording.ScheduleResult
import com.ultratv.tv.nativeapp.data.reminders.ReminderEntity
import com.ultratv.tv.nativeapp.data.reminders.RemindersScheduler
import com.ultratv.tv.nativeapp.data.repo.LiveZapContext
import com.ultratv.tv.nativeapp.data.repo.ProviderRepository
import com.ultratv.tv.nativeapp.data.repo.SyncStatusBus
import com.ultratv.tv.nativeapp.data.sport.HockeyChannels
import com.ultratv.tv.nativeapp.data.sport.HockeyOrigin
import com.ultratv.tv.nativeapp.data.sport.LeagueMatch
import com.ultratv.tv.nativeapp.data.sport.SportDay
import com.ultratv.tv.nativeapp.data.sport.SportEntry
import com.ultratv.tv.nativeapp.data.sport.SportLogic
import com.ultratv.tv.nativeapp.data.sport.SportRepository
import com.ultratv.tv.nativeapp.data.xmltv.EpgState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Écussons d'équipes connus (clé repliée du nom → URL), fournis par l'écran Sport et la rangée de l'accueil. */
val LocalTeamBadges = androidx.compose.runtime.compositionLocalOf<Map<String, String>> { emptyMap() }

/** Rubrique Sport activée (Réglages › Affichage) : lue par les menus (rail TV, onglet « Plus » et rail tactiles). Faux par défaut. */
val LocalSportEnabled = staticCompositionLocalOf { false }

/** Icône « coupe » de la rubrique Sport. */
object SportIcons {
    const val Trophy = "M8 21h8M12 17v4M7 4h10v5a5 5 0 0 1-10 0zM7 6H4v2a3 3 0 0 0 3 3M17 6h3v2a3 3 0 0 1-3 3"
}

/** État de l'écran Sport : listes déjà triées / regroupées (calculées hors du fil principal). */
@Immutable
data class SportState(
    val loading: Boolean = true,
    val hasSource: Boolean = true,
    val hasGuide: Boolean = true,
    val live: List<SportEntry> = emptyList(),
    val upcoming: List<SportDay> = emptyList(),
    val channels: List<ChannelEntity> = emptyList(),
    val allSportChannels: List<ChannelEntity> = emptyList(),
    /** « Aussi sur » : pour chaque programme (chaîne, début) dont l'événement passe ailleurs, les autres chaînes. */
    val alsoOn: Map<Pair<Long, Long>, List<SportEntry>> = emptyMap(),
    /** Programmes candidats (48 h) : l'espace Compétitions y cherche les chaînes qui diffusent un match. */
    val entries: List<SportEntry> = emptyList(),
)

/** Matchs en cours montrés sur l'accueil. */
@androidx.compose.runtime.Immutable
data class HomeMatches(val cards: List<com.ultratv.tv.nativeapp.data.sport.LiveCardModel> = emptyList(), val noSpoiler: Boolean = false)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SportViewModel @Inject constructor(
    provider: ProviderRepository,
    private val repo: SportRepository,
    syncBus: SyncStatusBus,
    private val liveZap: LiveZapContext,
    private val reminders: RemindersScheduler,
    private val recScheduler: RecordingScheduler,
    lockedStore: LockedChannelsStore,
    parentalLocks: com.ultratv.tv.nativeapp.data.parental.ParentalLocks,
    private val teamBadges: com.ultratv.tv.nativeapp.data.sport.TeamBadgeRepository,
) : ViewModel() {
    /** Source active (la première active, sinon la première) : même règle que l'accueil. */
    private val pid = provider.observeProviders().map { ps -> (ps.firstOrNull { it.active } ?: ps.firstOrNull())?.id }.distinctUntilChanged()

    /** Une synchro (chaînes ou guide) est en cours : à sa fin, le cache de la rubrique est jeté. */
    private val syncing = combine(syncBus.epg.map { it is EpgState.Loading }, syncBus.status.map { it != null }) { a, b -> a || b }.distinctUntilChanged()

    private val minuteTick = flow { while (true) { emit(Unit); delay(TICK_MS) } }

    val state: StateFlow<SportState> = pid.flatMapLatest { id ->
        if (id == null) flowOf(SportState(loading = false, hasSource = false))
        else {
            var wasSyncing: Boolean? = null
            // La liste filtrée est gardée tant que le dépôt rend la même (le minuteur repasse chaque minute).
            var lastSource: List<SportEntry>? = null
            var lastFiltered: List<SportEntry> = emptyList()
            combine(syncing, minuteTick) { s, _ ->
                if (wasSyncing == true && !s) repo.invalidate()
                wasSyncing = s
                s
            }.mapLatest { _ ->
                val now = System.currentTimeMillis()
                runCatching {
                    val loaded = repo.load(id, now)
                    withContext(Dispatchers.Default) {
                        // L'onglet et l'accueil ne montrent que la LNH et l'UFC (les alertes de l'équipe favorite gardent tout).
                        // Hors du fil principal : sur le Fire TV, ce tri figeait l'écran plusieurs secondes.
                        if (lastSource !== loaded.entries) {
                            lastFiltered = com.ultratv.tv.nativeapp.data.sport.SportFocus.filter(loaded.entries)
                            lastSource = loaded.entries
                        }
                        val d = loaded.copy(entries = lastFiltered)
                        SportState(
                            loading = false, hasSource = true, hasGuide = d.hasGuide,
                            live = SportLogic.liveNow(d.entries, now),
                            upcoming = SportLogic.upcoming(d.entries, now),
                            channels = d.channels.take(MAX_CHANNELS_SHOWN),
                            allSportChannels = d.channels,
                            alsoOn = com.ultratv.tv.nativeapp.data.sport.SportMatching.alsoOnMap(d.entries),
                            entries = d.entries,
                        )
                    }
                }.getOrElse { SportState(loading = false, hasSource = true, hasGuide = false) }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SportState())

    private val wanted = kotlinx.coroutines.flow.MutableStateFlow<List<LeagueMatch>>(emptyList())

    /** Matchs connus de l'écran : leurs chaînes sont cherchées en une fois ([linked]). */
    fun setMatches(matches: List<LeagueMatch>) { wanted.value = matches }

    /** Chaînes confirmées de chaque match de la LNH en direct ou d'aujourd'hui (par identifiant de match). */
    val linked: StateFlow<Map<String, List<SportEntry>>> = combine(
        pid,
        // Un score qui change ne relance rien : seuls les matchs, leurs heures et leur état comptent.
        wanted.distinctUntilChanged { a, b -> a.map(::linkKey) == b.map(::linkKey) },
        // Chaque minute : relu après une synchro ; sinon la réponse vient de la mémoire du dépôt.
        minuteTick,
    ) { id, matches, _ -> id to matches }
        .mapLatest { (id, matches) ->
            try {
                if (id == null || matches.isEmpty()) emptyMap() else repo.hockeyForMatches(id, matches, System.currentTimeMillis())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.ultratv.tv.nativeapp.UtvLog.w("sport", "chaînes des matchs illisibles: ${com.ultratv.tv.nativeapp.UtvLog.why(e)}")
                emptyMap()
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private fun linkKey(m: LeagueMatch) = listOf(m.id, m.startMs, m.home, m.away, m.state)

    private var home: StateFlow<HomeMatches>? = null

    /**
     * Rangée « Sport en direct » de l'accueil : une carte par match en cours avec ses chaînes, jamais une carte par chaîne.
     * Même durée de vie que cet écran (la rangée garde sa place au retour) ; calcul hors du fil principal.
     */
    fun homeMatches(leagues: kotlinx.coroutines.flow.Flow<LiveLeagues>): StateFlow<HomeMatches> = home ?: combine(
        state, leagues, linked,
    ) { st, lg, links ->
        setMatches(lg.live.values.flatten())
        if (!st.hasSource || st.loading) return@combine HomeMatches()
        val cards = com.ultratv.tv.nativeapp.data.sport.SportHubLogic.liveCards(
            null, null, null, emptyList(), st.live, st.entries, st.alsoOn, System.currentTimeMillis(), lg.live, links,
        ) { it.prog.title }
        // Sans avancement : la liste ne change (et l'accueil ne se recompose) que si un match, un score ou une chaîne change.
        HomeMatches(com.ultratv.tv.nativeapp.data.sport.SportHubLogic.onlyMatches(cards, lg.noScores).map { it.copy(progress = null) }, lg.noSpoiler)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeMatches())
        .also { home = it }

    /**
     * Écussons des équipes des directs et de « À venir » (TheSportsDB via le Worker) : d'abord ceux déjà connus (mémoire,
     * préférences 30 jours), puis les autres, 4 à la fois, au plus 40 noms. Seuls des noms d'équipes partent vers le Worker.
     */
    val badges: StateFlow<Map<String, String>> = state
        .map { st -> com.ultratv.tv.nativeapp.data.sport.TeamBadgeLogic.namesOf(st.live + st.upcoming.flatMap { it.entries }) }
        .distinctUntilChanged()
        .flatMapLatest { names ->
            flow {
                val now = System.currentTimeMillis()
                val known = names.mapNotNull { n ->
                    val k = com.ultratv.tv.nativeapp.data.sport.TeamBadgeLogic.keyOf(n) ?: return@mapNotNull null
                    teamBadges.cached(n, now)?.badge?.let { k to it }
                }.toMap()
                emit(known)
                if (names.isNotEmpty()) emit(known + runCatching { teamBadges.badges(names, now) }.getOrDefault(emptyMap()))
            }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val locked: StateFlow<Set<String>> = parentalLocks.effective.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Chaînes d'un match de la LNH de la source active ; vide en cas d'échec. */
    suspend fun hockeyChannels(m: LeagueMatch): HockeyChannels = try {
        pid.first()?.let { repo.hockeyChannels(it, m) } ?: HockeyChannels()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        com.ultratv.tv.nativeapp.UtvLog.w("sport", "chaînes du match illisibles: ${com.ultratv.tv.nativeapp.UtvLog.why(e)}")
        HockeyChannels()
    }

    /** Une ligne de diagnostic par ouverture de feuille : équipes, nombres par origine, quelques noms de chaînes. */
    fun logHockey(m: LeagueMatch, r: HockeyChannels) {
        val n = HockeyOrigin.entries.associateWith { o -> r.confirmed.count { r.origins[it.id] == o } }
        val names = (r.confirmed + r.possible).take(6).joinToString(" ; ") { it.name }
        runCatching {
            com.ultratv.tv.nativeapp.RemoteLog.info(
                "sport",
                "match ${m.away} @ ${m.home}: confirmées=${r.confirmed.size} (nom=${n[HockeyOrigin.NOM]} titre=${n[HockeyOrigin.TITRE]} " +
                    "description=${n[HockeyOrigin.DESCRIPTION]}) possibles=${r.possible.size} [$names]",
            )
        }
    }

    /** Contexte « LIVE » + file de zapping (comme le Direct et le Guide) AVANT d'ouvrir le lecteur. */
    fun play(c: ChannelEntity, then: () -> Unit) {
        liveZap.prepareImmediate(c)
        then()
        viewModelScope.launch { runCatching { liveZap.expandQueue(c) } }
    }

    fun addReminder(channel: ChannelEntity, prog: EpgEntity) {
        viewModelScope.launch {
            reminders.add(
                ReminderEntity(
                    providerId = channel.providerId, channelRemoteId = channel.remoteId, channelName = channel.name,
                    programmeTitle = prog.title, startMs = prog.startMs, endMs = prog.endMs,
                ),
            )
        }
    }

    fun record(channel: ChannelEntity, prog: EpgEntity, onResult: (ScheduleResult) -> Unit) {
        viewModelScope.launch { onResult(recScheduler.schedule(channel, prog, false)) }
    }

    private companion object {
        const val TICK_MS = 60_000L
        const val MAX_CHANNELS_SHOWN = 120
    }
}
