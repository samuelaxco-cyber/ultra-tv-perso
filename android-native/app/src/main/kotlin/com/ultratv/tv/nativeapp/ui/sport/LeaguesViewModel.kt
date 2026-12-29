package com.ultratv.tv.nativeapp.ui.sport

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultratv.tv.nativeapp.data.profile.ProfileRepository
import com.ultratv.tv.nativeapp.data.sport.League
import com.ultratv.tv.nativeapp.data.sport.LeagueCatalog
import com.ultratv.tv.nativeapp.data.sport.SportFocus
import com.ultratv.tv.nativeapp.data.sport.LeagueLogic
import com.ultratv.tv.nativeapp.data.sport.LeagueMatch
import com.ultratv.tv.nativeapp.data.sport.LeagueRepository
import com.ultratv.tv.nativeapp.data.sport.LeagueResult
import com.ultratv.tv.nativeapp.data.sport.MatchSheet
import com.ultratv.tv.nativeapp.data.sport.MatchState
import com.ultratv.tv.nativeapp.data.sport.LiveCardModel
import com.ultratv.tv.nativeapp.data.sport.SportEntry
import com.ultratv.tv.nativeapp.data.sport.SportHubLogic
import com.ultratv.tv.nativeapp.data.sport.StandingRow
import com.ultratv.tv.nativeapp.data.sport.MyTeamLogic
import com.ultratv.tv.nativeapp.data.sport.TeamGames
import com.ultratv.tv.nativeapp.data.sport.TeamSheet
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LeagueStatus { LOADING, OK, UNAVAILABLE, NOT_PAIRED }

/** Feuille de match ouverte : chargement, puis contenu (null = indisponible). */
@Immutable
data class SheetState(
    val match: LeagueMatch,
    val loading: Boolean = true,
    val sheet: MatchSheet? = null,
    /** Nom de la compétition affiché dans le bandeau. */
    val league: String? = null,
    /** Chaînes déjà trouvées par l'accueil (meilleure qualité d'abord), complétées par celles du match. */
    val channels: List<SportEntry> = emptyList(),
    /** Programme du guide quand aucun match de la source de scores n'est relié (feuille « programme »). */
    val programme: SportEntry? = null,
)

/** Fiche d'une équipe de la LNH ouverte : classement, fiche et statistiques, derniers et prochains matchs. */
@Immutable
data class TeamState(
    val name: String,
    val badge: String? = null,
    /** Ligne du classement (rang, conférence, bilan) ; null si le classement est indisponible. */
    val row: StandingRow? = null,
    val sheet: TeamSheet? = null,
    val loadingSheet: Boolean = true,
    val games: TeamGames? = null,
    val loadingGames: Boolean = true,
)

@Immutable
data class LeaguesState(
    val noSpoiler: Boolean = false,
    val selected: String? = null,
    val status: LeagueStatus = LeagueStatus.LOADING,
    val stale: Boolean = false,
    val matches: List<LeagueMatch> = emptyList(),
    val table: List<StandingRow>? = null,
    val revealed: Set<String> = emptySet(),
    val revealedTables: Set<String> = emptySet(),
    /** Matchs en direct de la LNH et de l'UFC (cartes « En direct » du filtre « Tout »), par clé de ligue. */
    val liveAll: Map<String, List<LeagueMatch>> = emptyMap(),
    /** Matchs de la LNH et de l'UFC réunis (« À venir » du filtre « Tout »). */
    val allMatches: List<LeagueMatch> = emptyList(),
    /** Ligues dont le calendrier est indisponible (source en panne, app non associée) : le guide prend le relais. */
    val noScores: Set<String> = emptySet(),
) {
    /** L'onglet Sport ne montre que la LNH et l'UFC. */
    val visible: List<League> get() = LeagueCatalog.shown
}

/** Ce que la rangée de l'accueil sait des ligues : matchs en direct, mode sans spoiler, ligues sans calendrier. */
@Immutable
data class LiveLeagues(val noSpoiler: Boolean = false, val live: Map<String, List<LeagueMatch>> = emptyMap(), val noScores: Set<String> = emptySet())

/**
 * Espace « Compétitions » : la LNH et l'UFC (quelques appels seulement, tous mémorisés par le dépôt). Le direct n'est
 * relu qu'à la minute, seulement tant que l'écran est affiché ET qu'un match est (ou va être) en cours.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LeaguesViewModel @Inject constructor(
    private val repo: LeagueRepository,
    private val profiles: ProfileRepository,
) : ViewModel() {
    private val selected = MutableStateFlow<String?>(null)
    private val revealed = MutableStateFlow(emptySet<String>())
    private val revealedTables = MutableStateFlow(emptySet<String>())

    private val noSpoiler = profiles.currentSportNoSpoiler

    /** Ligue affichée : le choix, sinon la LNH. */
    private val effective = selected.map { s -> s?.takeIf { it in SportFocus.KEYS } ?: SportFocus.NHL }.distinctUntilChanged()

    private data class Data(val status: LeagueStatus = LeagueStatus.LOADING, val stale: Boolean = false, val matches: List<LeagueMatch> = emptyList())

    private class Loaded {
        var schedule: List<LeagueMatch> = emptyList()
        var live: List<LeagueMatch> = emptyList()
        var data = Data()
    }

    private suspend fun refresh(key: String, l: Loaded) {
        val now = System.currentTimeMillis()
        var status = l.data.status
        var stale = l.data.stale
        when (val s = repo.schedule(key, now)) {
            is LeagueResult.Ok -> { l.schedule = s.value; stale = s.stale; status = LeagueStatus.OK }
            LeagueResult.NotPaired -> status = LeagueStatus.NOT_PAIRED
            LeagueResult.Unavailable -> status = if (l.schedule.isEmpty()) LeagueStatus.UNAVAILABLE else status
        }
        if (status == LeagueStatus.OK && LeagueLogic.mayBeLive(l.schedule + l.live, now)) {
            (repo.live(key, now) as? LeagueResult.Ok)?.let { l.live = it.value }
        } else if (status == LeagueStatus.OK) l.live = emptyList()
        l.data = Data(status, stale, LeagueLogic.merge(l.schedule, l.live))
    }

    private val data: StateFlow<Map<String, Data>> = flow {
        val loaded = SportFocus.KEYS.associateWith { Loaded() }
        while (true) {
            // Une ligue lente ou en échec ne retient pas l'autre : chacune publie dès qu'elle répond.
            coroutineScope {
                val jobs = loaded.map { (k, l) -> async { refresh(k, l) } }
                jobs.forEach { it.await(); emit(loaded.mapValues { e -> e.value.data }) }
            }
            val now = System.currentTimeMillis()
            delay(
                when {
                    loaded.values.any { it.data.status != LeagueStatus.OK } -> Tuning.RETRY_MS
                    loaded.values.any { LeagueLogic.mayBeLive(it.schedule + it.live, now) } -> LeagueRepository.LIVE_MS
                    else -> Tuning.IDLE_MS
                },
            )
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private fun liveOf(all: Map<String, Data>) = all.mapValues { LeagueLogic.live(it.value.matches) }.filterValues { it.isNotEmpty() }
    private fun noScoresOf(all: Map<String, Data>) = all.filterValues { it.status == LeagueStatus.UNAVAILABLE || it.status == LeagueStatus.NOT_PAIRED }.keys.toSet()

    /** Directs pour l'accueil, sans lire le classement. */
    val live: kotlinx.coroutines.flow.Flow<LiveLeagues> = combine(noSpoiler, data) { ns, all -> LiveLeagues(ns, liveOf(all), noScoresOf(all)) }.distinctUntilChanged()

    /** Classement de la ligue affichée : lu (mémorisé 6 h) sauf, en mode sans spoiler, tant qu'on ne l'a pas affiché. */
    private val table = combine(effective, noSpoiler, revealedTables) { key, ns, rt -> Triple(key, ns, rt) }
        .distinctUntilChanged()
        .flatMapLatest { (key, ns, rt) ->
            flow {
                if (key == SportFocus.UFC || (ns && key !in rt)) { emit(key to null); return@flow }
                emit(key to null)
                emit(key to (repo.table(key) as? LeagueResult.Ok)?.value)
            }
        }

    val state: StateFlow<LeaguesState> = combine(effective, noSpoiler, data, table) { key, ns, all, tb ->
        val d = all[key] ?: Data()
        LeaguesState(
            ns, key, d.status, d.stale, d.matches, tb.second.takeIf { tb.first == key },
            liveAll = liveOf(all), noScores = noScoresOf(all),
            allMatches = all.values.flatMap { it.matches }.sortedBy { it.startMs ?: Long.MAX_VALUE },
        )
    }.combine(revealed) { s, r -> s.copy(revealed = r) }
        .combine(revealedTables) { s, r -> s.copy(revealedTables = r) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LeaguesState())

    private val _sheet = MutableStateFlow<SheetState?>(null)
    val sheet: StateFlow<SheetState?> = _sheet

    fun select(key: String) { selected.value = key }

    fun reveal(id: String) = revealed.update { it + id }
    fun revealTable(key: String) = revealedTables.update { it + key }
    /** « Afficher les résultats » : révèle les scores de tous les matchs de la ligue affichée. */
    fun revealAll(matches: List<LeagueMatch>) = revealed.update { it + matches.map { m -> m.id } }

    fun setNoSpoiler(on: Boolean) {
        viewModelScope.launch { profiles.setSportNoSpoiler(on) }
        if (on) { revealed.value = emptySet(); revealedTables.value = emptySet() }
    }

    /** OK sur une carte « En direct » : feuille du match relié, sinon feuille du programme avec le choix de la chaîne. */
    fun openCard(c: LiveCardModel) {
        val m = c.match
        if (m != null) openMatch(m, c.league.ifEmpty { null }, c.channels)
        else _sheet.value = SheetState(SportHubLogic.guideMatch(c), loading = false, league = c.league.ifEmpty { null }, channels = c.channels, programme = c.channels.firstOrNull())
    }

    private val _team = MutableStateFlow<TeamState?>(null)
    val team: StateFlow<TeamState?> = _team
    private var teamJob: kotlinx.coroutines.Job? = null

    /** Fiche d'une équipe de la LNH : rien n'est lu avant l'ouverture. */
    fun openTeam(name: String, teamId: String? = null, badge: String? = null) {
        // Fiche déjà ouverte sous la feuille de match : on referme la feuille pour la retrouver.
        if (_team.value?.name == name && _sheet.value != null) { closeMatch(); return }
        _team.value = TeamState(name, badge)
        fun change(f: (TeamState) -> TeamState) = _team.update { cur -> if (cur?.name == name) f(cur) else cur }
        teamJob?.cancel()
        teamJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val rows = (repo.table(SportFocus.NHL) as? LeagueResult.Ok)?.value.orEmpty()
            val row = rows.firstOrNull { teamId != null && it.teamId == teamId } ?: rows.firstOrNull { MyTeamLogic.isTeam(name, it.team) }
            val id = teamId ?: row?.teamId
            change { it.copy(row = row, badge = badge ?: row?.badge) }
            suspend fun loadSheet(id: String) {
                val r = repo.nhlTeam(id)
                change { it.copy(sheet = (r as? LeagueResult.Ok)?.value, loadingSheet = false) }
            }
            if (id != null) loadSheet(id)
            val games = (repo.nhlTeamGames(name, id) as? LeagueResult.Ok)?.value
            change { it.copy(games = games, loadingGames = false) }
            if (id == null) {
                // Classement sans identifiant : il est porté par les matchs.
                val found = (games?.recent.orEmpty() + games?.next.orEmpty()).firstNotNullOfOrNull { m ->
                    if (m.home != null && MyTeamLogic.isTeam(name, m.home)) m.homeId else m.awayId
                }
                if (found != null) loadSheet(found) else change { it.copy(loadingSheet = false) }
            }
        }
    }

    /** Feuille de match ouverte AVANT qu'on en ouvre une autre depuis la fiche : elle revient à la fermeture de la fiche. */
    private var under: SheetState? = null

    fun closeTeam() {
        teamJob?.cancel(); _team.value = null
        under?.let { _sheet.value = it }
        under = null
    }

    /** Tout refermer (lecture d'une chaîne). */
    fun closeAll() { under = null; closeMatch(); closeTeam() }

    fun openMatch(m: LeagueMatch, league: String? = null, channels: List<SportEntry> = emptyList()) {
        if (_team.value != null) {
            val current = _sheet.value
            // Ce match est déjà ouvert sous la fiche : on referme la fiche.
            if (current?.match?.id == m.id) { under = null; teamJob?.cancel(); _team.value = null; return }
            if (current != null && under == null) under = current
        }
        _sheet.value = SheetState(m, league = league, channels = channels)
        viewModelScope.launch {
            val r = repo.sheet(m.id, finished = m.state == MatchState.POST)
            _sheet.update { cur -> if (cur?.match?.id == m.id) cur.copy(loading = false, sheet = (r as? LeagueResult.Ok)?.value) else cur }
        }
    }
    fun closeMatch() { _sheet.value = null }

    private object Tuning {
        const val IDLE_MS = 10 * 60_000L
        const val RETRY_MS = 60_000L
    }
}
