package com.ultratv.tv.nativeapp.data.sport

import androidx.sqlite.db.SimpleSQLiteQuery
import com.ultratv.tv.nativeapp.data.db.CategoryDao
import com.ultratv.tv.nativeapp.data.db.ChannelDao
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Résultat de la rubrique Sport : candidats (programmes de la fenêtre now..now+48 h), chaînes de sport, présence d'un guide. */
data class SportData(val entries: List<SportEntry>, val channels: List<ChannelEntity>, val hasGuide: Boolean)

/**
 * Données de la rubrique Sport, calculées UNIQUEMENT à partir de la base (guide + chaînes de la source). Aucune requête
 * réseau. Pensé pour une box d'entrée de gamme :
 *  - les chaînes de sport sont détectées une fois (catégories par nom, puis noms de chaînes pré-filtrés en SQL) et gardées
 *    jusqu'à la prochaine synchro ([invalidate]) ;
 *  - les programmes sont lus par fenêtre de temps (maintenant .. +48 h) sur l'index (channelId, startMs) pour ces chaînes,
 *    et par un pré-filtre LIKE borné (800 lignes) pour les autres ; le filtre exact tourne ensuite sur cet ensemble borné ;
 *  - tout est mis en cache [CACHE_MS] : ouvrir l'écran ou recomposer ne relit rien.
 */
@Singleton
class SportRepository @Inject constructor(
    private val channelDao: ChannelDao,
    private val epgDao: EpgDao,
    private val categoryDao: CategoryDao,
) {
    private class ChannelsCache(val pid: Long, val epoch: Int, val channels: List<ChannelEntity>)
    private class DataCache(val pid: Long, val epoch: Int, val atMs: Long, val data: SportData)

    private val mutex = Mutex()
    @Volatile private var epoch = 0
    private var channelsCache: ChannelsCache? = null
    private var dataCache: DataCache? = null

    /** À appeler quand une synchro (chaînes ou guide) se termine : les détections et les programmes sont relus. */
    fun invalidate() { epoch++ }

    private class HockeyKey(val pid: Long, val id: String, val startMs: Long, val home: String?, val away: String?, val epoch: Int) {
        private val all = listOf(pid, id, startMs, home, away, epoch)
        override fun equals(other: Any?) = other is HockeyKey && other.all == all
        override fun hashCode() = all.hashCode()
    }

    private val hockeyCache = object : LinkedHashMap<HockeyKey, Pair<Long, HockeyChannels>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<HockeyKey, Pair<Long, HockeyChannels>>?) = size > 8
    }

    /**
     * Chaînes d'un match de la LNH : lues dans toute la source (noms de chaînes, titres et descriptions du guide à
     * l'heure du match), puis triées par [HockeySuggestions]. Gardées [CACHE_MS].
     */
    suspend fun hockeyChannels(pid: Long, m: LeagueMatch): HockeyChannels = withContext(Dispatchers.IO) {
        val start = m.startMs
        val home = NhlTeams.find(m.home)
        val away = NhlTeams.find(m.away)
        if (m.state == MatchState.POST || start == null || home == null || away == null) return@withContext HockeyChannels()
        val key = HockeyKey(pid, m.id, start, m.home, m.away, epoch)
        val now = System.currentTimeMillis()
        synchronized(hockeyCache) { hockeyCache[key] }?.let { (at, r) -> if (now - at in 0 until CACHE_MS) return@withContext r }

        val (named, entries) = hockeyCandidates(pid, listOf(home to away), start, start, MAX_OTHER_ROWS)
        HockeySuggestions.channels(m, named, entries).also { r -> synchronized(hockeyCache) { hockeyCache[key] = now to r } }
    }

    private class LinkCache(val pid: Long, val epoch: Int) { val byMatch = HashMap<HockeyKey, List<SportEntry>>() }
    private val linkMutex = Mutex()
    private var linkCache: LinkCache? = null

    /**
     * Chaînes CONFIRMÉES de tous les matchs de la LNH en direct ou à venir aujourd'hui, par identifiant de match : les
     * candidates sont lues UNE fois en base pour tous les matchs. Gardé jusqu'à la prochaine synchro ([invalidate]) ;
     * seuls les matchs nouveaux sont calculés.
     */
    suspend fun hockeyForMatches(pid: Long, matches: List<LeagueMatch>, nowMs: Long): Map<String, List<SportEntry>> = linkMutex.withLock {
        withContext(Dispatchers.IO) {
            val wanted = HockeyLinks.wanted(matches, nowMs)
            val ep = epoch
            val cache = linkCache?.takeIf { it.pid == pid && it.epoch == ep } ?: LinkCache(pid, ep).also { linkCache = it }
            fun keyOf(m: LeagueMatch) = HockeyKey(pid, m.id, m.startMs ?: 0L, m.home, m.away, ep)
            val missing = wanted.filter { keyOf(it) !in cache.byMatch }
            if (missing.isNotEmpty()) {
                val pairs = missing.mapNotNull { m -> NhlTeams.find(m.home)?.let { h -> NhlTeams.find(m.away)?.let { a -> h to a } } }
                val starts = missing.mapNotNull { it.startMs }
                val rows = (MAX_OTHER_ROWS * missing.size).coerceAtMost(MAX_LINK_ROWS)
                val (named, entries) = hockeyCandidates(pid, pairs, starts.min(), starts.max(), rows)
                for (m in missing) {
                    cache.byMatch[keyOf(m)] = HockeyLinks.entriesFor(m, HockeySuggestions.channels(m, named, entries), entries)
                }
                com.ultratv.tv.nativeapp.UtvLog.i(
                    com.ultratv.tv.nativeapp.UtvLog.SPORT,
                    "chaînes des matchs: matchs=${missing.size} reliés=${missing.count { !cache.byMatch[keyOf(it)].isNullOrEmpty() }} candidates=${named.size} programmes=${entries.size}",
                )
            }
            wanted.mapNotNull { m -> cache.byMatch[keyOf(m)]?.takeIf { it.isNotEmpty() }?.let { m.id to it } }.toMap()
        }
    }

    /** Candidates d'un ou plusieurs matchs : chaînes nommées d'après les équipes, et programmes du guide à ces heures. */
    private suspend fun hockeyCandidates(
        pid: Long, pairs: List<Pair<NhlTeam, NhlTeam>>, firstStart: Long, lastStart: Long, maxRows: Int,
    ): Pair<List<ChannelEntity>, List<SportEntry>> {
        val teams = pairs.flatMap { listOf(it.first, it.second) }.distinctBy { it.abbr }
        val nicks = teams.flatMap { it.nicknames }.map(::likeOf).distinct()
        // « St. Louis », « Saint-Louis », « St Louis » : un seul motif.
        val words = (nicks + teams.flatMap { it.cities }.map { if (it.endsWith("Louis")) "%Louis%" else likeOf(it) }).distinct()
        val sigles = pairs.flatMap { listOf("*${it.first.abbr}*", "*${it.second.abbr}*") }
        fun siglePairs(column: String) = pairs.joinToString("") { " OR ($column GLOB ? AND $column GLOB ?)" }
        val time = listOf<Any?>(firstStart + HockeySuggestions.MIN_COVER, lastStart + HockeySuggestions.START_SLACK)

        val nameSql = "SELECT * FROM channel WHERE providerId = ? AND junk = 0 AND isSeparator = 0 AND ${com.ultratv.tv.nativeapp.data.db.Hid.T} AND (" +
            words.joinToString(" OR ") { "name LIKE ?" } + siglePairs("name") + ") LIMIT $MAX_HOCKEY_NAMES"
        val named = channelDao.channelsRaw(SimpleSQLiteQuery(nameSql, (listOf<Any?>(pid) + words + sigles).toTypedArray()))

        // Les titres qui portent un surnom passent devant si la borne est atteinte.
        val guideSql = "SELECT $HOCKEY_COLUMNS FROM epg e JOIN channel c ON c.id = e.channelId " +
            "WHERE c.providerId = ? AND c.junk = 0 AND c.isSeparator = 0 AND ${com.ultratv.tv.nativeapp.data.db.Hid.C} AND e.endMs BETWEEN ? AND ? AND e.startMs <= ? AND (" +
            words.joinToString(" OR ") { "e.title LIKE ? OR e.description LIKE ?" } + siglePairs("e.title") + ") " +
            "ORDER BY CASE WHEN " + nicks.joinToString(" OR ") { "e.title LIKE ?" } + " THEN 0 ELSE 1 END, e.startMs LIMIT $maxRows"
        // Fin bornée des deux côtés : la requête suit l'index des fins au lieu de parcourir tout le guide.
        val guideArgs = listOf<Any?>(pid, time[0], lastStart + MAX_PROGRAMME, time[1]) + words.flatMap { listOf(it, it) } + sigles + nicks
        val found = epgDao.epgRaw(SimpleSQLiteQuery(guideSql, guideArgs.toTypedArray()))

        // Le programme des chaînes trouvées par leur nom : il peut démentir le nom.
        val onNamed = named.map { it.id }.chunked(CHUNK).flatMap { ids ->
            val sql = "SELECT $HOCKEY_COLUMNS FROM epg e WHERE e.channelId IN (" + ids.joinToString(",") { "?" } + ") AND e.endMs >= ? AND e.startMs <= ?"
            epgDao.epgRaw(SimpleSQLiteQuery(sql, (ids + time).toTypedArray()))
        }
        val programmes = (found + onNamed).distinctBy { it.id }
        val byId = named.associateBy { it.id } +
            programmes.map { it.channelId }.distinct().chunked(CHUNK).flatMap { channelDao.byIds(it) }.associateBy { it.id }
        val entries = programmes.mapNotNull { p -> byId[p.channelId]?.let { c -> SportEntry(c, p, SportDetector.isSportChannel(c.name, null), true) } }
        return named to entries
    }

    /** Motif LIKE d'un nom : LIKE ne plie pas les accents, toute lettre accentuée devient « _ » (« Montr_al »). */
    private fun likeOf(word: String): String = "%" + word.map { if (it.code > 127) '_' else it }.joinToString("") + "%"

    suspend fun load(pid: Long, nowMs: Long): SportData = mutex.withLock {
        val ep = epoch
        dataCache?.let { if (it.pid == pid && it.epoch == ep && (nowMs - it.atMs).let { d -> d >= 0 && d < CACHE_MS }) return@withLock it.data }
        withContext(Dispatchers.IO) {
            val sport = sportChannels(pid, ep)
            val to = nowMs + SportLogic.UPCOMING_MS
            val hasGuide = (epgDao.lastEndForProvider(pid) ?: 0L) > nowMs
            val byId = sport.associateBy { it.id }
            // Chaînes de sport : tout leur guide de la fenêtre (bornées à MAX_PROG_CHANNELS pour la mémoire).
            val progIds = (sport.take(MAX_PROG_CHANNELS) + sport.filter { SportDetector.isHockeyNetwork(it.name) }.take(MAX_HOCKEY_CHANNELS))
                .distinctBy { it.id }.map { it.id }
            val onSport = progIds.chunked(CHUNK).flatMap { epgDao.sportRange(it, nowMs, to) }
                .mapNotNull { p -> byId[p.channelId]?.let { c -> SportEntry(c, p, true, SportDetector.isSportProgramme(p.title)) } }
            // Autres chaînes : pré-filtre LIKE sur le titre, puis filtre exact.
            val seen = progIds.toHashSet()
            val others = if (!hasGuide) emptyList() else otherCandidates(pid, nowMs, to).filter { it.channelId !in seen && SportDetector.isSportProgramme(it.title) }
            val otherChannels = others.map { it.channelId }.distinct().chunked(CHUNK).flatMap { channelDao.byIds(it) }.associateBy { it.id }
            val onOthers = others.mapNotNull { p -> otherChannels[p.channelId]?.let { c -> SportEntry(c, p, false, true) } }
            val data = SportData(entries = onSport + onOthers, channels = sport, hasGuide = hasGuide)
            com.ultratv.tv.nativeapp.UtvLog.i(com.ultratv.tv.nativeapp.UtvLog.SPORT, "rattachement guide: chaînesSport=${sport.size} programmesSport=${onSport.size} autres=${onOthers.size} guide=${hasGuide}")
            dataCache = DataCache(pid, ep, nowMs, data)
            data
        }
    }

    private suspend fun otherCandidates(pid: Long, nowMs: Long, toMs: Long): List<com.ultratv.tv.nativeapp.data.db.EpgEntity> {
        val like = SportDetector.TITLE_LIKE
        val sql = "SELECT e.id, e.channelId, e.title, NULL AS description, e.startMs, e.endMs FROM epg e JOIN channel c ON c.id = e.channelId " +
            "WHERE c.providerId = ? AND c.junk = 0 AND c.isSeparator = 0 AND ${com.ultratv.tv.nativeapp.data.db.Hid.C} AND e.endMs > ? AND e.startMs <= ? AND (" +
            like.joinToString(" OR ") { "e.title LIKE ?" } + ") ORDER BY e.startMs LIMIT $MAX_OTHER_ROWS"
        val args = (listOf<Any?>(pid, nowMs, toMs) + like).toTypedArray()
        return epgDao.epgRaw(SimpleSQLiteQuery(sql, args))
    }

    private suspend fun sportChannels(pid: Long, ep: Int): List<ChannelEntity> {
        channelsCache?.let { if (it.pid == pid && it.epoch == ep) return it.channels }
        val cats = categoryDao.observeForProviderKind(pid, "LIVE").first()
        val catIds = cats.filter { it.enabled && SportDetector.isSportChannel(null, it.name) }.map { it.remoteId }
        val byCat = catIds.chunked(CHUNK).flatMap { channelDao.byCategories(pid, it) }
        val like = SportDetector.CHANNEL_LIKE
        val sql = "SELECT * FROM channel WHERE providerId = ? AND junk = 0 AND isSeparator = 0 AND ${com.ultratv.tv.nativeapp.data.db.Hid.T} AND (" + like.joinToString(" OR ") { "name LIKE ?" } + ")"
        val byName = channelDao.channelsRaw(SimpleSQLiteQuery(sql, (listOf<Any?>(pid) + like).toTypedArray()))
            .filter { SportDetector.isSportChannel(it.name, null) }
        val candidates = byCat + byName
        val all = SportLogic.sportChannels(
            SportLogic.sportChannels(candidates, MAX_CHANNELS) + candidates.filter { SportDetector.isHockeyNetwork(it.name) }.take(MAX_HOCKEY_CHANNELS),
            MAX_CHANNELS + MAX_HOCKEY_CHANNELS,
        )
        channelsCache = ChannelsCache(pid, ep, all)
        return all
    }

    private companion object {
        const val CACHE_MS = 5 * 60_000L
        const val CHUNK = 400
        const val MAX_PROG_CHANNELS = 400
        const val MAX_HOCKEY_CHANNELS = 100
        const val MAX_CHANNELS = 800
        const val MAX_OTHER_ROWS = 800
        const val MAX_PROGRAMME = 24 * 3_600_000L
        const val MAX_HOCKEY_NAMES = 2000
        const val MAX_LINK_ROWS = 4000
        const val HOCKEY_COLUMNS = "e.id, e.channelId, e.title, substr(e.description,1,600) AS description, e.startMs, e.endMs"
    }
}
