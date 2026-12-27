package com.ultratv.tv.nativeapp.data.sport

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ultratv.tv.nativeapp.data.db.CategoryDao
import com.ultratv.tv.nativeapp.data.profile.ProfileRepository
import com.ultratv.tv.nativeapp.data.profile.ProfileSourcesRules
import com.ultratv.tv.nativeapp.data.reminders.ReminderDao
import com.ultratv.tv.nativeapp.data.reminders.ReminderEntity
import com.ultratv.tv.nativeapp.data.reminders.RemindersScheduler
import com.ultratv.tv.nativeapp.data.repo.ProviderRepository
import com.ultratv.tv.nativeapp.data.repo.SyncStatusBus
import com.ultratv.tv.nativeapp.data.xmltv.EpgState
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Chaîne retenue pour annoncer un match. */
data class AlertChannel(val providerId: Long, val remoteId: String, val name: String)

/** Ce que le guide d'une source offre : programmes candidats, et ce que le profil ne veut pas voir. */
data class AlertGuide(
    val entries: List<SportEntry>,
    val hasGuide: Boolean,
    val disabledCategories: Set<String> = emptySet(),
    val hiddenKeys: Set<String> = emptySet(),
)

/**
 * Rappel suivi par « M'avertir quand mon équipe joue ». [manual] : rappel posé à la main pour ce match (jamais touché) ;
 * [refused] : la personne a annulé le rappel, il n'est pas reposé.
 */
data class TrackedAlert(
    val matchId: String,
    val team: String,
    val reminderId: Long,
    /** Heure du rappel (il sonne une minute avant). */
    val startMs: Long,
    /** Heure du match : l'entrée est oubliée ensuite. */
    val matchStartMs: Long,
    val manual: Boolean = false,
    val refused: Boolean = false,
)

/** Règles des alertes d'équipe. Fonctions pures. */
object TeamAlertLogic {
    const val HORIZON_MS = 48L * 3_600_000L
    /** Le rappel sonne une minute avant : en deçà, il a déjà sonné. */
    const val LEAD_MS = 60_000L
    /** Durée gardée au rappel : la source de scores ne donne pas de fin. */
    const val MATCH_MS = 3L * 3_600_000L
    /** Identifiant de « chaîne » d'un rappel sans chaîne trouvée (avec providerId = -1). */
    const val NO_CHANNEL_PREFIX = "team:"

    /** Matchs à venir de [team] dans les 48 h, ceux qui commencent dans moins d'une minute exclus. */
    fun candidates(matches: List<LeagueMatch>, team: String, nowMs: Long): List<LeagueMatch> = matches.filter { m ->
        val start = m.startMs
        m.state == MatchState.PRE && start != null && start > nowMs + LEAD_MS && start <= nowMs + HORIZON_MS && MyTeamLogic.plays(m, team)
    }.distinctBy { it.id }.sortedBy { it.startMs }

    /** Sans les catégories désactivées de la source ni celles masquées par le profil (les chaînes masquées le sont déjà en base). */
    fun openEntries(g: AlertGuide, providerId: Long): List<SportEntry> = g.entries.filter { e ->
        val c = e.channel.categoryId
        c == null || (c !in g.disabledCategories && "LIVE:$providerId:$c" !in g.hiddenKeys)
    }

    /** [title] (programme d'un rappel) désigne-t-il les deux équipes de [m] ? */
    fun sameMatch(title: String, m: LeagueMatch): Boolean {
        val h = m.home?.let { SportMatching.canonTeam(it) }?.takeIf { it.isNotEmpty() } ?: return false
        val a = m.away?.let { SportMatching.canonTeam(it) }?.takeIf { it.isNotEmpty() } ?: return false
        val p = SportMatching.parse(title)
        return p.isMatch && LeagueChannels.sameTeams(p.key, h, a)
    }

    /**
     * Rappel posé à la main qui couvre déjà [m] : même chaîne à la même heure (un second le remplacerait en base), ou
     * programme des deux mêmes équipes à 30 minutes près. [ownIds] : nos propres rappels.
     */
    fun manualFor(upcoming: List<ReminderEntity>, ownIds: Set<Long>, m: LeagueMatch, channel: AlertChannel?): ReminderEntity? {
        val start = m.startMs ?: return null
        return upcoming.firstOrNull { r ->
            r.id !in ownIds && (
                (channel != null && r.channelRemoteId == channel.remoteId && r.startMs == start) ||
                    (kotlin.math.abs(r.startMs - start) <= LeagueChannels.TOLERANCE_MS && sameMatch(r.programmeTitle, m))
                )
        }
    }

    fun encode(list: Collection<TrackedAlert>): String = JSONArray().apply {
        for (t in list) put(
            JSONObject().put("m", t.matchId).put("team", t.team).put("r", t.reminderId).put("s", t.startMs)
                .put("ms", t.matchStartMs).put("manual", t.manual).put("refused", t.refused),
        )
    }.toString()

    fun decode(raw: String?): Map<String, TrackedAlert> = runCatching {
        val a = JSONArray(raw ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.associate { o ->
            o.getString("m") to TrackedAlert(
                o.getString("m"), o.getString("team"), o.getLong("r"), o.getLong("s"), o.getLong("ms"),
                o.optBoolean("manual"), o.optBoolean("refused"),
            )
        }
    }.getOrDefault(emptyMap())
}

/** Ce que les alertes lisent de l'appli (remplaçable dans les tests). */
interface TeamAlertSources {
    /** Préférence d'équipe du profil courant ; « » sans équipe ; null si le profil n'est pas encore lu. */
    suspend fun team(): String?
    /** Sources actives visibles du profil, la source courante d'abord. */
    suspend fun providerIds(): List<Long>
    suspend fun schedule(league: String, nowMs: Long): LeagueResult<List<LeagueMatch>>
    suspend fun guide(providerId: Long, nowMs: Long): AlertGuide
    /** Profil, équipe ou sources changés. */
    val changes: Flow<Any>
    /** Une synchro (chaînes ou guide) vient de se terminer. */
    val guideSynced: Flow<Unit>
}

@Singleton
class RepoTeamAlertSources @Inject constructor(
    private val profiles: ProfileRepository,
    private val providers: ProviderRepository,
    private val leagues: LeagueRepository,
    private val sport: SportRepository,
    private val categoryDao: CategoryDao,
    private val syncBus: SyncStatusBus,
    private val userPrefs: com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore,
) : TeamAlertSources {
    /** Rubrique Sport désactivée : comme sans équipe. */
    override suspend fun team(): String? = withTimeoutOrNull(PROFILE_WAIT_MS) {
        if (userPrefs.flow.first().sportSection) profiles.currentSportTeam.first().orEmpty() else ""
    }

    override suspend fun providerIds(): List<Long> =
        ProfileSourcesRules.visible(providers.observeProviders().first(), profiles.currentSources.first())
            .sortedByDescending { it.active }.map { it.id }

    override suspend fun schedule(league: String, nowMs: Long) = leagues.teamSchedule(league, nowMs)

    override suspend fun guide(providerId: Long, nowMs: Long): AlertGuide {
        // Le cache de la rubrique Sport ne sait pas qu'un profil a changé ni qu'une synchro est passée.
        sport.invalidate()
        val d = sport.load(providerId, nowMs)
        return AlertGuide(d.entries, d.hasGuide, categoryDao.disabledIds(providerId, "LIVE").toSet(), profiles.hiddenCategoryKeys.first())
    }

    override val changes: Flow<Any>
        get() = combine(
            profiles.currentId, profiles.currentSportTeam, profiles.currentSources,
            providers.observeProviders().map { ps -> ps.map { it.id to it.active } },
            userPrefs.flow.map { it.sportSection }.distinctUntilChanged(),
        ) { id, team, sources, ps, sport -> listOf(id, team, sources, ps, sport) }.distinctUntilChanged()

    override val guideSynced: Flow<Unit>
        get() = flow {
            var was = false
            combine(syncBus.epg.map { it is EpgState.Loading }, syncBus.status.map { it != null }) { a, b -> a || b }
                .distinctUntilChanged()
                .collect { syncing -> if (was && !syncing) emit(Unit); was = syncing }
        }

    private companion object {
        const val PROFILE_WAIT_MS = 10_000L
    }
}

/**
 * « M'avertir quand mon équipe joue » : pose des rappels ordinaires (bannière et notification une minute avant) pour les
 * matchs des 48 h de l'équipe du profil courant, et les tient à jour. Sans équipe : aucun appel réseau.
 */
@Singleton
class TeamAlerts internal constructor(
    ctx: Context,
    private val dao: ReminderDao,
    private val scheduler: RemindersScheduler,
    private val sources: TeamAlertSources,
    private val clock: () -> Long,
    private val periodic: (Boolean) -> Unit,
) {
    @Inject constructor(
        @ApplicationContext ctx: Context,
        dao: ReminderDao,
        scheduler: RemindersScheduler,
        sources: RepoTeamAlertSources,
    ) : this(ctx, dao, scheduler, sources, { System.currentTimeMillis() }, { on -> TeamAlertWorker.apply(ctx, on) })

    private val prefs = ctx.getSharedPreferences("team_alerts", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val started = AtomicBoolean(false)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))
    /** Option de cet appareil, active par défaut. */
    val enabled: StateFlow<Boolean> = _enabled

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        _enabled.value = on
    }

    /** Passage immédiat, puis à chaque changement d'équipe, de profil, d'option, et après une synchro. */
    fun start(scope: CoroutineScope) {
        if (!started.compareAndSet(false, true)) return
        scope.launch { combine(sources.changes, enabled) { c, on -> c to on }.conflate().collect { refresh() } }
        scope.launch { sources.guideSynced.conflate().collect { refresh() } }
    }

    /** Un passage : ne lève jamais (un échec garde l'existant). */
    suspend fun refresh() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val tracked = TeamAlertLogic.decode(prefs.getString(KEY_TRACKED, null)).toMutableMap()
                try {
                    pass(tracked, clock())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.ultratv.tv.nativeapp.RemoteLog.warn("sport", "alertes d'équipe : ${e.javaClass.simpleName}")
                } finally {
                    prefs.edit().putString(KEY_TRACKED, TeamAlertLogic.encode(tracked.values)).apply()
                }
            }
        }
    }

    private suspend fun pass(tracked: MutableMap<String, TrackedAlert>, now: Long) {
        tracked.values.removeAll { it.matchStartMs < now }
        val raw = if (_enabled.value) sources.team() ?: return else ""
        val team = FavoriteTeam.decode(raw)
        val key = team?.encode()
        // Option coupée ou équipe changée : retrait sans attendre le réseau.
        for (t in tracked.values.filter { !it.refused && it.team != key }) retire(tracked, t, now)
        periodic(team != null)
        if (team == null || key == null) return
        val all = (sources.schedule(team.league, now) as? LeagueResult.Ok)?.value ?: return
        val matches = TeamAlertLogic.candidates(all, team.name, now)
        // Match reporté, annulé ou sorti des 48 h.
        val ids = matches.mapTo(HashSet()) { it.id }
        for (t in tracked.values.filter { !it.refused && it.matchId !in ids && it.matchStartMs - TeamAlertLogic.LEAD_MS > now }) {
            retire(tracked, t, now)
        }
        if (matches.isEmpty()) return
        val guides = sources.providerIds().map { it to sources.guide(it, now) }
        val hasGuide = guides.any { it.second.hasGuide }
        val entries = guides.map { (pid, g) -> TeamAlertLogic.openEntries(g, pid) }
        for (m in matches) {
            val start = m.startMs ?: continue
            val old = tracked[m.id]
            if (old?.refused == true) {
                tracked[m.id] = old.copy(matchStartMs = start)
                continue
            }
            val channel = entries.firstNotNullOfOrNull { list -> LeagueChannels.channelsFor(m, list).firstOrNull() }
                ?.channel?.let { AlertChannel(it.providerId, it.remoteId, it.name) }
            val ownIds = tracked.values.filter { !it.manual && !it.refused }.mapTo(HashSet()) { it.reminderId }
            val manual = TeamAlertLogic.manualFor(dao.upcoming(now), ownIds, m, channel)
            if (manual != null) {
                if (old != null && !old.manual && old.reminderId != manual.id) scheduler.cancel(old.reminderId)
                tracked[m.id] = TrackedAlert(m.id, key, manual.id, manual.startMs, start, manual = true)
                continue
            }
            val row = old?.let { dao.byId(it.reminderId) }
            if (old != null && row == null) {
                if (old.startMs - TeamAlertLogic.LEAD_MS > now) {
                    // Disparu avant d'avoir sonné : annulé par la personne.
                    tracked[m.id] = old.copy(refused = true, matchStartMs = start)
                    continue
                }
                // Déjà averti (sauf match déplacé depuis notre propre rappel).
                if (old.manual || old.startMs == start) continue
            }
            val own = row.takeIf { old?.manual == false }
            // Guide momentanément vide : la chaîne déjà trouvée reste.
            if (channel == null && !hasGuide && own != null && own.providerId >= 0 && own.startMs == start) continue
            val wanted = ReminderEntity(
                providerId = channel?.providerId ?: -1L,
                channelRemoteId = channel?.remoteId ?: (TeamAlertLogic.NO_CHANNEL_PREFIX + m.id),
                channelName = channel?.name.orEmpty(),
                programmeTitle = m.title,
                startMs = start,
                endMs = start + TeamAlertLogic.MATCH_MS,
            )
            if (own != null && own.copy(id = 0, createdAt = wanted.createdAt) == wanted) {
                tracked[m.id] = TrackedAlert(m.id, key, own.id, start, start)
                continue
            }
            // La base remplace sur (chaîne, heure) et l'identifiant change : l'ancienne alarme est annulée avant.
            if (own != null) scheduler.cancel(own.id)
            tracked[m.id] = TrackedAlert(m.id, key, scheduler.add(wanted), start, start)
        }
    }

    /** Retire notre rappel (jamais un rappel manuel) ; annulé par la personne, il reste mémorisé comme refusé. */
    private suspend fun retire(tracked: MutableMap<String, TrackedAlert>, t: TrackedAlert, now: Long) {
        if (!t.manual && dao.byId(t.reminderId) == null && t.startMs - TeamAlertLogic.LEAD_MS > now) {
            tracked[t.matchId] = t.copy(refused = true)
            return
        }
        if (!t.manual) scheduler.cancel(t.reminderId)
        tracked.remove(t.matchId)
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_TRACKED = "tracked"
    }
}

/** Passage toutes les 6 h (réseau requis) : appli fermée, les nouveaux matchs sont quand même annoncés. */
@HiltWorker
class TeamAlertWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val alerts: TeamAlerts,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        alerts.refresh()
        return Result.success()
    }

    companion object {
        const val UNIQUE = "team-alerts-6h"

        /** Sans équipe ou option coupée : la tâche est retirée. */
        fun apply(ctx: Context, on: Boolean) {
            val wm = runCatching { WorkManager.getInstance(ctx) }.getOrNull() ?: return
            if (!on) {
                wm.cancelUniqueWork(UNIQUE)
                return
            }
            val req = PeriodicWorkRequestBuilder<TeamAlertWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
