package com.ultratv.tv.nativeapp.ui.sport

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultratv.tv.nativeapp.data.profile.ProfileRepository
import com.ultratv.tv.nativeapp.data.sport.FavoriteTeam
import com.ultratv.tv.nativeapp.data.sport.LeagueLogic
import com.ultratv.tv.nativeapp.data.sport.LeagueMatch
import com.ultratv.tv.nativeapp.data.sport.LeagueRepository
import com.ultratv.tv.nativeapp.data.sport.LeagueResult
import com.ultratv.tv.nativeapp.data.sport.MyTeamLogic
import com.ultratv.tv.nativeapp.data.sport.MyTeamSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Carte « Mon équipe » de l'accueil : l'équipe préférée du profil, son calendrier (direct fusionné) et son classement,
 * relus toutes les 60 s pendant un match, toutes les 10 min sinon. Sans équipe choisie : rien n'est demandé.
 */
/** Ligue affichée par le sélecteur d'équipe et ses équipes (nom, écusson) ; liste null = chargement. */
typealias PickState = Pair<String?, List<Pair<String, String?>>?>

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MyTeamViewModel @Inject constructor(
    private val repo: LeagueRepository,
    private val profiles: ProfileRepository,
    private val alerts: com.ultratv.tv.nativeapp.data.sport.TeamAlerts,
) : ViewModel() {
    /** « M'avertir quand mon équipe joue » (réglage de l'appareil). */
    val alertOn: StateFlow<Boolean> = alerts.enabled
    fun setAlert(on: Boolean) = alerts.setEnabled(on)

    val team: StateFlow<FavoriteTeam?> = profiles.currentSportTeam.map(FavoriteTeam::decode).distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val noSpoiler: StateFlow<Boolean> = profiles.currentSportNoSpoiler
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val summary: StateFlow<MyTeamSummary?> = team.flatMapLatest { t ->
        if (t == null) flowOf<MyTeamSummary?>(null)
        else flow<MyTeamSummary?> {
            emit(MyTeamSummary(t, null, null, null, null, null, null))
            var schedule: List<LeagueMatch> = emptyList()
            var live: List<LeagueMatch> = emptyList()
            while (true) {
                val now = System.currentTimeMillis()
                (repo.teamSchedule(t.league, now) as? LeagueResult.Ok)?.let { schedule = it.value }
                val mine = schedule.filter { MyTeamLogic.plays(it, t.name) }
                live = if (LeagueLogic.mayBeLive(mine + live, now)) (repo.live(t.league, now) as? LeagueResult.Ok)?.value.orEmpty() else emptyList()
                val table = (repo.table(t.league, now) as? LeagueResult.Ok)?.value
                val s = MyTeamLogic.summary(t, LeagueLogic.merge(schedule, live), table, now)
                emit(s)
                delay(if (s.live != null || LeagueLogic.mayBeLive(mine, System.currentTimeMillis())) LeagueRepository.LIVE_MS else IDLE_MS)
            }
        }.flowOn(kotlinx.coroutines.Dispatchers.Default)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setTeam(t: FavoriteTeam?) { viewModelScope.launch { profiles.setSportTeam(t?.encode()) } }

    /** Choix de l'équipe : ligue affichée dans le sélecteur (null = sélecteur fermé). */
    private val pickLeague = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** Sélecteur : ligue affichée et ses équipes (nom, écusson) ; liste null = chargement, vide = indisponible. */
    val pick: StateFlow<PickState> = pickLeague.flatMapLatest { k ->
        if (k == null) flowOf<PickState>(null to null)
        else flow<PickState> {
            emit(k to null)
            val now = System.currentTimeMillis()
            val sched = (repo.schedule(k, now) as? LeagueResult.Ok)?.value.orEmpty()
            val table = (repo.table(k, now) as? LeagueResult.Ok)?.value
            emit(k to MyTeamLogic.candidates(table, sched))
        }.flowOn(kotlinx.coroutines.Dispatchers.Default)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null to null)

    fun showPicker(league: String) { pickLeague.value = league }
    fun closePicker() { pickLeague.value = null }

    private companion object {
        const val IDLE_MS = 10 * 60_000L
    }
}
