package com.ultratv.tv.nativeapp.data.sport

import com.ultratv.tv.nativeapp.data.db.ChannelEntity

/** Zone d'un classement (liseré de couleur de la maquette). */
enum class Zone { NONE, QUALIFIED, EUROPA, RELEGATION }

/** Zones d'un classement par ligue (football européen) : Ligue des champions, Ligue Europa, relégation. Fonctions pures. */
object StandingZones {
    private data class Spec(val qualified: Int, val europa: Int, val relegated: Int)

    // Places qualificatives (Ligue des champions), puis Europa, et nombre de derniers relégués.
    private val SPECS = mapOf(
        "ligue1" to Spec(3, 1, 3), "premier" to Spec(4, 1, 3), "liga" to Spec(4, 1, 3),
        "seriea" to Spec(4, 1, 3), "bundesliga" to Spec(4, 1, 2), "botola" to Spec(0, 0, 2),
    )

    fun of(leagueKey: String?, rank: Int?, size: Int, grouped: Boolean = false): Zone {
        val s = SPECS[leagueKey] ?: return Zone.NONE
        if (rank == null || grouped || size < 8) return Zone.NONE
        return when {
            rank <= s.qualified -> Zone.QUALIFIED
            rank <= s.qualified + s.europa -> Zone.EUROPA
            s.relegated > 0 && rank > size - s.relegated -> Zone.RELEGATION
            else -> Zone.NONE
        }
    }

    /** La ligue a-t-elle des places européennes (légende « Ligue des champions / Europa ») ? */
    fun hasEurope(leagueKey: String?): Boolean = (SPECS[leagueKey]?.qualified ?: 0) > 0
    fun hasZones(leagueKey: String?): Boolean = SPECS.containsKey(leagueKey)
}

/** Forme récente d'une équipe : les 5 derniers résultats, V/N/D normalisés en W/D/L. */
object FormLogic {
    fun parse(form: String?): List<Char> = form.orEmpty().uppercase().mapNotNull {
        when (it) { 'W', 'V', 'G' -> 'W'; 'D', 'N' -> 'D'; 'L', 'P' -> 'L'; else -> null }
    }.takeLast(5)
}

/** Carte « En direct » : un match (avec ou sans score) et les chaînes de l'utilisateur qui le diffusent. */
data class LiveCardModel(
    val key: String,
    val league: String,
    val minute: String?,
    val home: String?,
    val away: String?,
    val title: String,
    val homeScore: Int?,
    val awayScore: Int?,
    val match: LeagueMatch?,
    /** Chaînes, meilleure qualité d'abord (la première lance la lecture). */
    val channels: List<SportEntry>,
    /** Avancement 0..1 si connu (programme du guide, sinon minute de jeu). */
    val progress: Float?,
)

object SportHubLogic {
    /** Clé de compétition du guide (SportMatching.competitionOf) pour chaque ligue du catalogue. */
    private val COMPETITION = mapOf(
        "ligue1" to "ligue1", "premier" to "epl", "liga" to "laliga", "seriea" to "seriea", "bundesliga" to "bundesliga",
        "ucl" to "ucl", "botola" to "botola", "nba" to "nba", "nfl" to "nfl", "nhl" to "nhl", "f1" to "f1", "ufc" to "ufc",
    )

    fun entryKey(e: SportEntry) = "${e.channel.id}-${e.prog.startMs}"

    /**
     * Match « du guide » d'une carte sans score relié (compétition non couverte par la source de scores, titre non
     * reconnu) : la feuille s'ouvre quand même, avec les équipes du titre et le choix de la chaîne.
     */
    fun guideMatch(c: LiveCardModel): LeagueMatch = LeagueMatch(
        id = c.key, startMs = c.channels.firstOrNull()?.prog?.startMs, name = c.title, home = c.home, away = c.away,
        homeBadge = null, awayBadge = null, homeScore = null, awayScore = null, state = MatchState.LIVE, progress = null, round = null,
    )

    /** Qualité d'une chaîne pour les puces : « 4K », « HD » (HD et FHD), « SD », ou vide si inconnue. */
    fun qualityOf(c: ChannelEntity): String = when (c.quality) { 4 -> "4K"; 3, 2 -> "HD"; 1 -> "SD"; else -> "" }

    /**
     * Temps de jeu d'un match : « 67' » (football), code de [HockeyClock] (traduit à l'écran) ou texte de la source tel
     * quel ; null si elle n'en donne pas. Seul un nombre seul (ou « 45+2 ») est une minute.
     */
    fun minuteOf(m: LeagueMatch): String? = m.progress?.trim()?.takeIf { it.isNotEmpty() }?.let { if (FOOTBALL_MINUTE.matches(it)) "$it'" else it }

    private val FOOTBALL_MINUTE = Regex("\\d{1,3}'?(\\+\\d{1,2})?")

    private fun minuteFraction(m: LeagueMatch, kind: SportKind?): Float? {
        if (kind != SportKind.FOOTBALL) return null
        val n = m.progress?.filter { it.isDigit() }?.toIntOrNull() ?: return null
        return (n / 90f).coerceIn(0f, 1f)
    }

    private fun progressOf(m: LeagueMatch?, channels: List<SportEntry>, kind: SportKind?, nowMs: Long): Float? {
        channels.firstOrNull()?.let { return SportLogic.progress(it.prog.startMs, it.prog.endMs, nowMs) }
        return m?.let { minuteFraction(it, kind) }
    }

    /**
     * Cartes « En direct ». LNH, UFC ou « Tout » : les directs du guide, enrichis du match en direct correspondant (une
     * seule carte par match, avec toutes ses chaînes), puis les matchs LNH / UFC en direct sans programme reconnu.
     * Une autre ligue choisie : ses matchs en direct reliés aux chaînes du guide.
     */
    fun liveCards(
        leagueKey: String?, leagueName: String?, kind: SportKind?, matches: List<LeagueMatch>,
        guideLive: List<SportEntry>, entries: List<SportEntry>, alsoOn: Map<Pair<Long, Long>, List<SportEntry>>,
        nowMs: Long, liveByLeague: Map<String, List<LeagueMatch>> = emptyMap(),
        /** Chaînes confirmées par match ([HockeyLinks]) : en plus de celles que le guide relie lui-même. */
        linked: Map<String, List<SportEntry>> = emptyMap(), programmeLabel: (SportEntry) -> String,
    ): List<LiveCardModel> {
        // LNH et UFC se comportent comme « Tout », réduit à cette ligue.
        val focus = leagueKey?.takeIf { it in SportFocus.KEYS }
        val liveMatches = LeagueLogic.live(matches).distinctBy { it.id } // l'identifiant sert de clé de liste
            .filter { focus == null || SportFocus.leagueOf(it) == focus }
        if (leagueKey != null && focus == null) {
            return liveMatches.map { m ->
                val ch = LeagueChannels.channelsFor(m, entries)
                LiveCardModel(
                    "m${m.id}", leagueName.orEmpty(), minuteOf(m), m.home, m.away, m.title, m.homeScore, m.awayScore, m, ch,
                    progressOf(m, ch, kind, nowMs),
                )
            }
        }
        // « Tout » : le guide mélange toutes les compétitions, donc on rattache les scores des directs de TOUTES les ligues
        // (pas seulement celle chargée pour le classement), chaque match gardant le nom de sa ligue.
        val byEntry = HashMap<String, Pair<LeagueMatch, String>>()
        val byChannel = HashMap<Long, Pair<LeagueMatch, String>>()
        fun attach(m: LeagueMatch, name: String) {
            if (m.state != MatchState.LIVE) return
            for (e in channelsOf(m, entries, linked)) byEntry.putIfAbsent(entryKey(e), m to name)
            for (e in linked[m.id].orEmpty()) byChannel.putIfAbsent(e.channel.id, m to name)
        }
        fun nameOf(m: LeagueMatch) = SportFocus.leagueOf(m)?.let { LeagueCatalog.of(it)?.name } ?: leagueName.orEmpty()
        for (m in liveMatches) attach(m, nameOf(m))
        for ((k, list) in liveByLeague) {
            if (focus != null && k != focus) continue
            val n = LeagueCatalog.of(k)?.name.orEmpty(); for (m in list) attach(m, n)
        }
        val shown = HashSet<String>()
        val cards = guideLive.filter { focus == null || SportFocus.leagueOf(it) == focus }.mapNotNull { e ->
            // Programme au titre général (« Hockey ») sur une chaîne déjà reliée à un match : même carte.
            val hit = byEntry[entryKey(e)] ?: byChannel[e.channel.id]?.takeIf { sameGame(it.first, e) }
            val m = hit?.first
            if (m != null && !shown.add(m.id)) return@mapNotNull null // ses chaînes sont déjà sur la première carte
            val league = m?.let(SportFocus::leagueOf) ?: SportFocus.leagueOf(e)
            val lgName = hit?.second?.ifEmpty { null } ?: league?.let { LeagueCatalog.of(it)?.name }
            val line = matchLineOf(e.prog.title)
            val others = alsoOn[SportMatching.entryKey(e)].orEmpty()
            val same = m?.let { channelsOf(it, entries, linked) }.orEmpty()
            val ch = SportMatching.orderChannels((listOf(e) + others + same).distinctBy { it.channel.id })
            // UFC : un événement, pas deux équipes (ni « vs » ni score vides).
            val ufc = league == SportFocus.UFC
            LiveCardModel(
                "g${entryKey(e)}", lgName ?: line.competition ?: programmeLabel(e),
                m?.let(::minuteOf), if (ufc) null else m?.home ?: line.home, if (ufc) null else m?.away ?: line.away,
                if (ufc) m?.name ?: e.prog.title else line.title, m?.homeScore, m?.awayScore, m, ch,
                SportLogic.progress(e.prog.startMs, e.prog.endMs, nowMs),
            )
        }
        // Matchs LNH / UFC en direct qu'aucun programme du guide n'a rattachés : ils restent ouvrables (feuille du match).
        val alone = (liveMatches + liveByLeague.filterKeys { focus == null || it == focus }.values.flatten().filter { it.state == MatchState.LIVE })
            .filter { SportFocus.leagueOf(it) != null && it.id !in shown }
            .distinctBy { it.id }
            .map { m ->
                val found = channelsOf(m, entries, linked)
                val ch = if (linked[m.id].isNullOrEmpty()) found else SportMatching.orderChannels(found)
                LiveCardModel("m${m.id}", nameOf(m), minuteOf(m), m.home, m.away, m.title, m.homeScore, m.awayScore, m, ch, progressOf(m, ch, null, nowMs))
            }
        return cards + alone
    }

    /**
     * L'écran ne montre que de VRAIS matchs (ou galas), une carte chacun : une émission du guide sans match relié
     * (reprise, magazine, avant-match) disparaît. Seule exception, une ligue sans calendrier disponible ([noScores]) :
     * le guide la remplace, pour ses affiches à deux équipes et ses galas UFC. Les matchs qu'on peut regarder d'abord.
     */
    fun onlyMatches(cards: List<LiveCardModel>, noScores: Set<String>): List<LiveCardModel> = cards.filter { c ->
        if (c.match != null) return@filter true
        val league = c.channels.firstOrNull()?.let(SportFocus::leagueOf)
        fromGuide(league, c.home != null && c.away != null, noScores)
    }.sortedBy { it.channels.isEmpty() }

    private fun fromGuide(league: String?, twoTeams: Boolean, noScores: Set<String>): Boolean =
        (league == null || league in noScores) && (twoTeams || league == SportFocus.UFC)

    /** « À venir » d'une ligue sans calendrier disponible : ses affiches annoncées par le guide (même règle que [onlyMatches]). */
    fun guideGames(days: List<SportDay>, noScores: Set<String>): List<SportDay> = days.map { d ->
        SportDay(d.dayStartMs, d.entries.filter { e -> fromGuide(SportFocus.leagueOf(e), matchLineOf(e.prog.title).let { it.home != null && it.away != null }, noScores) })
    }.filter { it.entries.isNotEmpty() }

    /** Chaînes à afficher (sans doublon de nom et de qualité) et nombre de celles qui restent : au plus [max] lignes. */
    fun shownChannels(channels: List<SportEntry>, max: Int = 3): Pair<List<SportEntry>, Int> {
        val all = channels.distinctBy { it.channel.title to qualityOf(it.channel) }
        return if (all.size <= max) all to 0 else all.take(max - 1) to all.size - (max - 1)
    }

    /** Chaînes d'un match : celles dont le guide annonce l'affiche, puis les chaînes confirmées par [HockeyLinks]. */
    fun channelsOf(m: LeagueMatch, entries: List<SportEntry>, linked: Map<String, List<SportEntry>>): List<SportEntry> {
        val direct = LeagueChannels.channelsFor(m, entries)
        val more = linked[m.id].orEmpty()
        return if (more.isEmpty()) direct else (direct + more).distinctBy { it.channel.id }
    }

    /** Le programme [e] peut-il être la diffusion de [m] ? Il couvre son début et son titre ne nomme aucune autre équipe. */
    private fun sameGame(m: LeagueMatch, e: SportEntry): Boolean {
        val start = m.startMs ?: return false
        if (!HockeySuggestions.covers(start, e.prog.startMs, e.prog.endMs)) return false
        val ours = listOfNotNull(NhlTeams.find(m.home), NhlTeams.find(m.away))
        return NhlTeams.mentioned(e.prog.title).all { it in ours }
    }

    /**
     * Programmes à venir pour la ligue choisie : ceux du guide qui diffusent un de ses matchs à venir ou en cours, ou dont le
     * titre annonce sa compétition. « Tout » (null) : tous les programmes reconnus, magazines et autres sports compris.
     */
    fun filterUpcoming(
        leagueKey: String?, matches: List<LeagueMatch>, entries: List<SportEntry>, days: List<SportDay>,
        linked: Map<String, List<SportEntry>> = emptyMap(),
    ): List<SportDay> {
        if (leagueKey == null) return days
        val covered = HashSet<String>()
        for (m in matches) if (m.state != MatchState.POST) for (e in channelsOf(m, entries, linked)) covered.add(entryKey(e))
        val comp = COMPETITION[leagueKey]
        return days.map { d ->
            SportDay(d.dayStartMs, d.entries.filter { e ->
                entryKey(e) in covered || if (leagueKey in SportFocus.KEYS) SportFocus.leagueOf(e) == leagueKey
                else comp != null && SportMatching.parse(e.prog.title).competition == comp
            })
        }.filter { it.entries.isNotEmpty() }
    }

    /** Matchs terminés de la LNH et de l'UFC, d'hier et d'aujourd'hui, les plus récents d'abord. */
    fun results(leagueKey: String?, matches: List<LeagueMatch>, nowMs: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): List<LeagueMatch> {
        // Minuit local d'hier (12 h avant minuit d'aujourd'hui tombe toujours la veille, heure d'été comprise).
        val from = SportLogic.dayStart(SportLogic.dayStart(nowMs, zone) - 12 * 3_600_000L, zone)
        return matches.filter { m ->
            val league = SportFocus.leagueOf(m)
            val start = m.startMs
            m.state == MatchState.POST && league != null && (leagueKey == null || league == leagueKey) && start != null && start in from..nowMs
        }.distinctBy { it.id }.sortedByDescending { it.startMs }
    }

    /**
     * Matchs à venir de la ligue choisie qu'aucun programme retenu dans [shown] ne diffuse : le calendrier de la ligue
     * fait foi, un match absent du guide apparaît quand même (sans chaîne confirmée). Seulement ceux qui commencent
     * avant [untilMs] (fin de « aujourd'hui et demain ») ; un match prévu mais pas encore commencé reste visible 3 h.
     */
    fun unlistedMatches(
        leagueKey: String?, matches: List<LeagueMatch>, entries: List<SportEntry>, shown: List<SportDay>, nowMs: Long, untilMs: Long,
        linked: Map<String, List<SportEntry>> = emptyMap(),
    ): List<LeagueMatch> {
        val shownKeys = HashSet<String>()
        for (d in shown) for (e in d.entries) shownKeys.add(entryKey(e))
        return matches.asSequence()
            // « Tout » (null) : les matchs des deux ligues affichées. Un gala UFC, plus rare, est annoncé des semaines d'avance.
            .filter { it.state == MatchState.PRE && (leagueKey != null || SportFocus.leagueOf(it) != null) }
            .filter { val t = it.startMs; t != null && (t < untilMs || SportFocus.leagueOf(it) == SportFocus.UFC) && t > nowMs - UNSTARTED_GRACE_MS }
            .filter { m -> channelsOf(m, entries, linked).none { entryKey(it) in shownKeys } }
            .distinctBy { it.id }
            .sortedBy { it.startMs }
            .toList()
    }

    private const val UNSTARTED_GRACE_MS = 3 * 3_600_000L

    /** Dernière journée jouée, pour le sous-titre du classement (« J14 »). */
    fun roundOf(rows: List<StandingRow>): Int? = rows.mapNotNull { it.played }.maxOrNull()?.takeIf { it > 0 }

    /** Part du premier sur le total, 0..100 (barres de statistiques) ; 50 si rien. */
    fun sharePercent(home: Int, away: Int): Int {
        val t = home + away
        return if (t <= 0) 50 else Math.round(home * 100f / t)
    }
}
