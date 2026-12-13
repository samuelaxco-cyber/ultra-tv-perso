package com.ultratv.tv.nativeapp.data.sport

/** Équipe préférée d'un profil : clé de ligue du catalogue et nom tel que le donne la source de scores. */
data class FavoriteTeam(val league: String, val name: String) {
    /** Codage « ligue|Nom » de la préférence du profil. */
    fun encode(): String = "$league|$name"

    companion object {
        fun decode(raw: String?): FavoriteTeam? {
            val i = raw?.indexOf('|') ?: return null
            if (i <= 0) return null
            val league = raw.substring(0, i).trim()
            val name = raw.substring(i + 1).trim()
            if (LeagueCatalog.of(league) == null || name.isEmpty()) return null
            return FavoriteTeam(league, name)
        }
    }
}

/** Ce que la carte « Mon équipe » montre : direct, prochain match, dernier résultat, classement. */
data class MyTeamSummary(
    val team: FavoriteTeam,
    val badge: String?,
    val live: LeagueMatch?,
    val next: LeagueMatch?,
    val last: LeagueMatch?,
    val standing: StandingRow?,
    /** Nombre d'équipes du même groupe (conférence, division) que [standing], pour « 3e sur 16 ». */
    val groupSize: Int?,
    /** Cinq derniers résultats, du plus ancien au plus récent : « W », « L », « D » (FormBadges). */
    val form: String = "",
)

/** Résultat d'un match terminé du point de vue de l'équipe. */
enum class TeamOutcome { WIN, LOSS, DRAW }

/** Calculs de la carte « Mon équipe ». Fonctions pures. */
object MyTeamLogic {
    /** [name] (calendrier, classement) désigne-t-il l'équipe [team] ? Noms rapprochés comme pour le guide. */
    fun isTeam(name: String?, team: String): Boolean {
        if (name.isNullOrBlank()) return false
        val a = SportMatching.canonTeam(name)
        val b = SportMatching.canonTeam(team)
        return a.isNotEmpty() && b.isNotEmpty() && LeagueChannels.sameTeam(a, b)
    }

    fun plays(m: LeagueMatch, team: String): Boolean = isTeam(m.home, team) || isTeam(m.away, team)

    fun isHome(m: LeagueMatch, team: String): Boolean = isTeam(m.home, team)

    /** Adversaire de l'équipe dans [m]. */
    fun opponent(m: LeagueMatch, team: String): String? = if (isTeam(m.home, team)) m.away else m.home

    /** Score « nous – eux » d'un match qui en a un. */
    fun scoreFor(m: LeagueMatch, team: String): Pair<Int, Int>? {
        val h = m.homeScore ?: return null
        val a = m.awayScore ?: return null
        return if (isHome(m, team)) h to a else a to h
    }

    fun outcome(m: LeagueMatch, team: String): TeamOutcome? {
        if (m.state != MatchState.POST) return null
        val (us, them) = scoreFor(m, team) ?: return null
        return when { us > them -> TeamOutcome.WIN; us < them -> TeamOutcome.LOSS; else -> TeamOutcome.DRAW }
    }

    /**
     * Résumé à partir du calendrier [matches] (direct fusionné) et du classement [table] : direct en cours, prochain match
     * (pas encore commencé, le plus proche), dernier match terminé (le plus récent).
     */
    fun summary(team: FavoriteTeam, matches: List<LeagueMatch>, table: List<StandingRow>?, now: Long): MyTeamSummary {
        val mine = matches.filter { plays(it, team.name) }.distinctBy { it.id }
        val live = mine.firstOrNull { it.state == MatchState.LIVE }
        val next = mine.filter { it.state == MatchState.PRE && (it.startMs ?: Long.MAX_VALUE) > now - 3 * 3_600_000L }
            .minByOrNull { it.startMs ?: Long.MAX_VALUE }
        val last = mine.filter { it.state == MatchState.POST }.maxByOrNull { it.startMs ?: 0L }
        val row = table?.firstOrNull { isTeam(it.team, team.name) }
        val groupSize = row?.let { r -> table.count { it.group == r.group } }
        val badge = row?.badge ?: mine.firstNotNullOfOrNull { if (isHome(it, team.name)) it.homeBadge else it.awayBadge }
        val form = mine.filter { it.state == MatchState.POST }.sortedBy { it.startMs ?: 0L }.takeLast(5)
            .mapNotNull { m -> when (outcome(m, team.name)) { TeamOutcome.WIN -> 'W'; TeamOutcome.LOSS -> 'L'; TeamOutcome.DRAW -> 'D'; null -> null } }
            .joinToString("")
        return MyTeamSummary(team, badge, live, next, last, row, groupSize, form)
    }

    /** Fiche « V-D-DP » (hockey), « V-N-D » (football), « V-D » ou « V-D-N » (autres), ou null sans victoires ni défaites. */
    fun record(row: StandingRow, kind: SportKind?): String? {
        val w = row.win ?: return null
        val l = row.loss ?: return null
        val d = row.draw
        return when {
            kind == SportKind.FOOTBALL -> "$w-${d ?: 0}-$l"
            d != null -> "$w-$l-$d"
            else -> "$w-$l"
        }
    }

    /** Équipes proposées au choix : celles du classement, puis celles du calendrier, triées par nom, sans doublon. */
    fun candidates(table: List<StandingRow>?, matches: List<LeagueMatch>): List<Pair<String, String?>> {
        val out = LinkedHashMap<String, Pair<String, String?>>()
        fun add(name: String?, badge: String?) {
            if (name.isNullOrBlank()) return
            val k = SportMatching.canonTeam(name).ifEmpty { name.lowercase() }
            val cur = out[k]
            if (cur == null) out[k] = name to badge else if (cur.second == null && badge != null) out[k] = cur.first to badge
        }
        table?.forEach { add(it.team, it.badge) }
        for (m in matches) { add(m.home, m.homeBadge); add(m.away, m.awayBadge) }
        return out.values.sortedBy { SportDetector.fold(it.first) }
    }
}
