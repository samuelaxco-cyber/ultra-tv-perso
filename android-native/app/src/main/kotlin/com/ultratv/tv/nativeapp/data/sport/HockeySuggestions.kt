package com.ultratv.tv.nativeapp.data.sport

import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgEntity
import java.util.GregorianCalendar
import java.util.TimeZone

/** Où l'affiche (ou l'équipe) a été lue. */
enum class HockeyOrigin { NOM, TITRE, DESCRIPTION }

/** Chaînes d'un match de la LNH : [confirmed] portent les deux équipes, [possible] une seule, sans ambiguïté. */
data class HockeyChannels(
    val confirmed: List<ChannelEntity> = emptyList(),
    val possible: List<ChannelEntity> = emptyList(),
    /** Origine de chaque chaîne retenue (journal de diagnostic). */
    val origins: Map<Long, HockeyOrigin> = emptyMap(),
)

/** Relie les matchs de la LNH du jour à leurs chaînes CONFIRMÉES (cartes « En direct » et « À venir »). Fonctions pures. */
object HockeyLinks {
    private const val GRACE_MS = 3 * 3_600_000L
    private const val DAY = 86_400_000L
    private const val PROGRAMME = 3 * 3_600_000L
    private const val MAX_MATCHES = 20

    /** Matchs à relier : en direct, ou prévus d'ici la fin de la journée (et un retard de 3 h au plus). */
    fun wanted(matches: List<LeagueMatch>, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): List<LeagueMatch> {
        val tomorrow = SportLogic.dayStart(nowMs, zone) + DAY
        return matches.filter { m ->
            val start = m.startMs
            start != null && SportFocus.leagueOf(m) == SportFocus.NHL &&
                (m.state == MatchState.LIVE || (m.state == MatchState.PRE && start > nowMs - GRACE_MS && start < tomorrow)) &&
                NhlTeams.find(m.home) != null && NhlTeams.find(m.away) != null
        }.distinctBy { it.id }.sortedWith(compareBy<LeagueMatch> { if (it.state == MatchState.LIVE) 0 else 1 }.thenBy { it.startMs }).take(MAX_MATCHES)
    }

    /**
     * Une entrée par chaîne confirmée : le programme du guide qui nomme les deux équipes, sinon (chaîne reconnue par son
     * nom) une entrée faite d'après le match. Les chaînes « possibles » ne sont jamais reprises.
     */
    fun entriesFor(m: LeagueMatch, r: HockeyChannels, entries: List<SportEntry>): List<SportEntry> {
        if (r.confirmed.isEmpty()) return emptyList()
        val start = m.startMs ?: return emptyList()
        val ours = listOfNotNull(NhlTeams.find(m.home), NhlTeams.find(m.away)).map(NhlTeams::keysOf)
        val byChannel = entries.filter { HockeySuggestions.covers(start, it.prog.startMs, it.prog.endMs) }.groupBy { it.channel.id }
        return r.confirmed.map { c ->
            byChannel[c.id].orEmpty().firstOrNull { e ->
                val text = NhlTeams.norm("${e.prog.title} . ${e.prog.description.orEmpty()}")
                ours.all { k -> k.nickIn(text) || k.cityIn(text) }
            } ?: SportEntry(c, EpgEntity(channelId = c.id, title = m.title, description = null, startMs = start, endMs = start + PROGRAMME), true, true)
        }
    }
}

/**
 * Chaînes d'un match de la LNH, d'après les DEUX équipes lues dans le nom des chaînes et dans le titre et la description
 * des programmes du guide. Fonctions pures. Prudent : « hockey » seul, une ville seule ou un diffuseur sans guide ne
 * prouvent rien et ne sont jamais proposés.
 */
object HockeySuggestions {
    const val MAX_CONFIRMED = 10
    const val MAX_POSSIBLE = 5
    /** Le programme doit commencer au plus tard à [START_SLACK] après le match et durer au moins jusqu'à [MIN_COVER] après. */
    const val START_SLACK = 30L * 60_000L
    const val MIN_COVER = 60L * 60_000L
    private const val NAME_TOLERANCE = 3L * 3_600_000L
    private const val DAY = 86_400_000L

    private val hockey = Regex(" (?:hockey|nhl|lnh|l n h|n h l) ")
    private val otherSport = Regex(
        " (?:nba|wnba|nfl|cfl|mlb|mls|soccer|football|foot|basket|basketball|baseball|rugby|ahl|lah|echl|ohl|whl|junior|juniors|lhjmq|qmjhl|ncaa|pwhl|lphf" +
            // Équipes d'autres ligues : « Boston Celtics - Toronto Raptors » ne dit pas « NBA ».
            "|celtics|raptors|knicks|nets|76ers|cavaliers|pistons|pacers|bucks|hornets|wizards|nuggets|timberwolves|trail blazers|warriors|clippers|lakers|mavericks|rockets|grizzlies|pelicans|sacramento kings|utah jazz" +
            "|patriots|buffalo bills|dolphins|ravens|bengals|steelers|texans|colts|jaguars|broncos|raiders|chargers|cowboys|commanders|packers|vikings|falcons|buccaneers|seahawks|49ers|carolina panthers|new york jets" +
            "|red sox|white sox|blue jays|yankees|mets|orioles|guardians|astros|mariners|braves|marlins|phillies|brewers|dodgers|padres|rockies|diamondbacks|cardinals|texas rangers" +
            "|cf montreal|toronto fc|whitecaps) ",
    )
    private val rerun = Regex(" (?:replay|reprise|rediffusion|classique|classic|condensed|highlights|faits saillants|resume|encore) ")
    /** Matchs en plein air dont le nom contient « classique » : ce sont des directs. */
    private val outdoor = Regex(" (?:winter classic|heritage classic|classique hivernale|classique heritage) ")
    /** Surnoms qui sont aussi des mots courants : dans une description, ils demandent un autre indice. */
    private val common = setOf(" canadiens ", " canadien ", " sens ", " stars ", " wild ", " blues ", " capitals ", " caps ")
    private val ended = setOf(" end ", " ended ", " termine ")
    private val dmy = Regex("(?<!\\d)(\\d{1,2})[-/](\\d{1,2})[-/](20\\d{2})(?!\\d)")
    private val ymd = Regex("(?<!\\d)(20\\d{2})-(\\d{1,2})-(\\d{1,2})(?!\\d)")
    private val gmt = Regex("(?<!\\d)(\\d{1,2})[:h](\\d{2})\\s*\\(?\\s*(?:GMT|UTC)(?:\\s*([+-])\\s*(\\d{1,2}))?", RegexOption.IGNORE_CASE)

    private class Match(val start: Long, val a: NhlTeams.Keys, val b: NhlTeams.Keys) {
        val ours = listOf(a, b)

        fun cites(k: NhlTeams.Keys, n: String) = k.nickIn(n) || k.cityIn(n) || k.fullIn(n)
        fun sigles(raw: String) = a.sigleIn(raw) && b.sigleIn(raw)
        fun both(n: String, raw: String) = (cites(a, n) && cites(b, n)) || sigles(raw)
        fun otherTeam(n: String) = NhlTeams.keys.any { it.team !== a.team && it.team !== b.team && it.nickIn(n) }
        /** Une de nos équipes désignée sans ambiguïté : nom complet, ou surnom accompagné d'un mot de hockey. */
        fun oneTeam(n: String) = ours.any { it.fullIn(n) || (it.nickIn(n) && hockey.containsMatchIn(n)) }
    }

    fun channels(m: LeagueMatch, candidates: List<ChannelEntity>, entries: List<SportEntry>): HockeyChannels {
        if (m.state == MatchState.POST) return HockeyChannels()
        val start = m.startMs ?: return HockeyChannels()
        val home = NhlTeams.find(m.home) ?: return HockeyChannels()
        val away = NhlTeams.find(m.away) ?: return HockeyChannels()
        if (home === away) return HockeyChannels()
        val match = Match(start, NhlTeams.keysOf(home), NhlTeams.keysOf(away))

        val byChannel = entries.filter { covers(start, it.prog.startMs, it.prog.endMs) }.groupBy { it.channel.id }
        val confirmed = ArrayList<Pair<ChannelEntity, HockeyOrigin>>()
        val possible = ArrayList<Pair<ChannelEntity, HockeyOrigin>>()
        for (c in (candidates + byChannel.values.map { it.first().channel }).distinctBy { it.id }) {
            val programmes = byChannel[c.id].orEmpty()
            val name = fromName(match, c.name)
            val guide = programmes.mapNotNull { fromProgramme(match, c.name, it.prog.title, it.prog.description) }
            val sure = listOfNotNull(name?.takeIf { it.first }?.second) + guide.filter { it.first }.map { it.second }
            if (sure.isNotEmpty()) { confirmed.add(c to sure.min()); continue }
            // Le guide de la chaîne annonce d'autres équipes à cette heure : son nom ne suffit plus.
            val elsewhere = programmes.any { match.otherTeam(NhlTeams.norm("${it.prog.title} . ${it.prog.description.orEmpty()}")) }
            val maybe = listOfNotNull(name?.second?.takeUnless { elsewhere }) + guide.map { it.second }
            if (maybe.isNotEmpty()) possible.add(c to maybe.min())
        }
        val sport = byChannel.values.flatten().filter { it.sportChannel }.mapTo(HashSet()) { it.channel.id }
        val order = compareBy<Pair<ChannelEntity, HockeyOrigin>> { if (it.second == HockeyOrigin.DESCRIPTION) 1 else 0 }
            .thenByDescending { it.first.quality }
            .thenByDescending { it.first.id in sport || SportDetector.isSportChannel(it.first.name, null) }
            .thenBy { it.first.title }.thenBy { it.first.id }
        val yes = confirmed.sortedWith(order).take(MAX_CONFIRMED)
        val may = possible.sortedWith(order).take(MAX_POSSIBLE)
        return HockeyChannels(yes.map { it.first }, may.map { it.first }, (yes + may).associate { it.first.id to it.second })
    }

    /** Ce programme est-il à l'antenne pour l'essentiel du début du match ? */
    fun covers(matchStart: Long, progStart: Long, progEnd: Long) = progStart <= matchStart + START_SLACK && progEnd >= matchStart + MIN_COVER

    /** (confirmé, origine) d'après le nom de la chaîne ; null = le nom ne dit rien d'exploitable. */
    private fun fromName(m: Match, name: String): Pair<Boolean, HockeyOrigin>? {
        val segments = name.split('|').map { it.trim() }
        if (segments.size > 1 && NhlTeams.norm(segments[0]) in ended) return null
        val n = NhlTeams.norm(name)
        val both = m.both(n, name)
        if (!both && !m.oneTeam(n)) return null
        if (!both && m.otherTeam(n)) return null
        if (!dateFits(name, m.start)) return null
        // Autre sport : jugé sur le segment de l'affiche (le dernier segment porte souvent l'étiquette technique du poste).
        // Sans aucun surnom (villes ou sigles seuls), tout le nom compte.
        val affiche = if (m.ours.none { it.nickIn(n) }) n else NhlTeams.norm(
            segments.filter { s -> NhlTeams.norm(s).let { x -> m.ours.any { m.cites(it, x) || it.sigleIn(s) } } }.joinToString(" . "),
        )
        if (otherSport.containsMatchIn(affiche)) return null
        return both to HockeyOrigin.NOM
    }

    /** (confirmé, origine) d'après un programme ; null = programme écarté. */
    private fun fromProgramme(m: Match, channelName: String, title: String, description: String?): Pair<Boolean, HockeyOrigin>? {
        val t = NhlTeams.norm(title)
        val desc = description.orEmpty()
        val all = NhlTeams.norm("$title . $desc")
        val inTitle = m.both(t, title)
        if (m.otherTeam(t) && !inTitle) return null
        val segments = channelName.split('|')
        val station = NhlTeams.norm((if (segments.size >= 3) segments.dropLast(1) else segments).joinToString(" . "))
        if (otherSport.containsMatchIn(t) || otherSport.containsMatchIn(station)) return null
        if (rerun.containsMatchIn(outdoor.replace(t, " "))) return null
        if (inTitle) return true to HockeyOrigin.TITRE
        val raw = "$title . $desc"
        val clue = m.sigles(raw) || hockey.containsMatchIn(all) ||
            m.ours.any { k -> k.fullIn(all) || k.nicks.any { it !in common && it in all } }
        if (m.both(all, raw) && clue) return true to HockeyOrigin.DESCRIPTION
        if (m.otherTeam(all)) return null
        if (m.oneTeam(t)) return false to HockeyOrigin.TITRE
        if (m.oneTeam(all)) return false to HockeyOrigin.DESCRIPTION
        return null
    }

    /** La date (et l'heure GMT) écrite dans le nom d'une chaîne « événement » correspond-elle au match ? */
    private fun dateFits(name: String, start: Long): Boolean {
        val iso = ymd.find(name)
        val eu = if (iso == null) dmy.find(name) else null
        val (y, mo, d) = when {
            iso != null -> Triple(iso.groupValues[1].toInt(), iso.groupValues[2].toInt(), iso.groupValues[3].toInt())
            eu != null -> Triple(eu.groupValues[3].toInt(), eu.groupValues[2].toInt(), eu.groupValues[1].toInt())
            else -> return true
        }
        if (mo !in 1..12 || d !in 1..31) return true
        val day = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear(); set(y, mo - 1, d) }.timeInMillis
        val time = gmt.find(name)
        val h = time?.groupValues?.get(1)?.toInt()
        val min = time?.groupValues?.get(2)?.toInt()
        if (time != null && h != null && min != null && h < 24 && min < 60) {
            val offset = (time.groupValues[4].toIntOrNull() ?: 0) * (if (time.groupValues[3] == "-") -1 else 1)
            return kotlin.math.abs(day + (h - offset) * 3_600_000L + min * 60_000L - start) <= NAME_TOLERANCE
        }
        return kotlin.math.abs(day / DAY - Math.floorDiv(start, DAY)) <= 1
    }
}
