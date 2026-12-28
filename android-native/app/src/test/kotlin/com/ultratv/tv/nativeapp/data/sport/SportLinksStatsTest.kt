package com.ultratv.tv.nativeapp.data.sport

import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE

/** Filtre allégé (mêmes résultats), chaînes reliées aux matchs, résultats, et lecture de la fiche d'équipe ESPN. */
class SportLinksStatsTest {
    private val utc = TimeZone.getTimeZone("UTC")
    /** 27 décembre 2026, 20 h GMT. */
    private val now = GregorianCalendar(utc).apply { clear(); set(2026, Calendar.DECEMBER, 27, 20, 0) }.timeInMillis
    private val start = now - HOUR

    private fun game(id: String = "es-nhl-1", home: String = "Boston Bruins", away: String = "Montreal Canadiens", at: Long = start, state: MatchState = MatchState.LIVE) =
        LeagueMatch(id, at, null, home, away, null, null, if (state == MatchState.PRE) null else 2, if (state == MatchState.PRE) null else 1, state, null, null)

    private fun channel(id: Long, name: String) =
        ChannelEntity(id = id, providerId = 1, remoteId = "$id", name = name, logo = null, categoryId = null, streamUrl = "u$id")

    private fun programme(c: ChannelEntity, title: String, desc: String? = null, at: Long = start) =
        SportEntry(c, EpgEntity(id = c.id, channelId = c.id, title = title, description = desc, startMs = at, endMs = at + 3 * HOUR), true, true)

    // ───────────── filtre : mêmes résultats qu'avant ─────────────

    /** Copie fidèle de l'ancien filtre (avant le prétest), pour comparer. */
    private object Before {
        private val nhlWord = Regex(" (?:nhl|lnh|l n h|n h l) ")
        private val ufcWord = Regex(" (?:ufc) ")
        private val hockeyWord = Regex(" hockey ")
        private val minor = Regex(" (?:lhjmq|qmjhl|ohl|whl|chl|ahl|lah|echl|khl|pwhl|lphf|ncaa|iihf|junior|juniors|u18|u20|feminin|feminine|femmes|women|womens|midget|peewee|pee wee|olympique|olympiques|olympic|olympics) ")
        private val otherSport = Regex(
            " (?:nba|wnba|nfl|cfl|mlb|mls|soccer|football|foot|basket|basketball|baseball|rugby|cricket|netball|handball|super bowl|" +
                "celtics|raptors|knicks|lakers|warriors|sacramento kings|patriots|cowboys|packers|carolina panthers|new york jets|texas rangers|yankees|red sox|blue jays|dodgers) ",
        )
        private val shared = setOf("CAR", "COL", "DAL", "FLA", "LAK", "MIN", "NJD", "NYR", "OTT", "SJS", "STL", "TBL", "WPG", "WSH", "CGY")
        private val versus = Regex("\\s[-–—@/]\\s|\\s(?:vs\\.?|versus|at|contre|c\\.)\\s", RegexOption.IGNORE_CASE)

        fun leagueOf(title: String, description: String?, channelName: String): String? {
            val t = NhlTeams.norm(title)
            if (ufcWord.containsMatchIn(t)) return SportFocus.UFC
            return if (isNhl(title, t, description.orEmpty().take(400), channelName)) SportFocus.NHL else null
        }

        private fun isNhl(title: String, t: String, description: String, channelName: String): Boolean {
            if (minor.containsMatchIn(t) || otherSport.containsMatchIn(t)) return false
            if (nhlWord.containsMatchIn(t)) return true
            val d = NhlTeams.norm(description)
            val c = NhlTeams.norm(channelName)
            if (minor.containsMatchIn(d) || minor.containsMatchIn(c) || otherSport.containsMatchIn(d)) return false
            val named = NhlTeams.keys.filter { it.nickIn(t) || it.fullIn(t) }
            val hockey = hockeyWord.containsMatchIn(t) || hockeyWord.containsMatchIn(d)
            if ((nhlWord.containsMatchIn(c) || nhlWord.containsMatchIn(d)) && (hockey || named.isNotEmpty())) return true
            if (otherSport.containsMatchIn(c)) return false
            if (!versus.containsMatchIn(title)) return false
            if (hockey) return NhlTeams.keys.count { it.nickIn(t) || it.fullIn(t) || it.cityIn(t) } >= 2
            if (named.size < 2) return false
            return named.any { it.team.abbr !in shared } || SportDetector.isHockeyNetwork(channelName)
        }
    }

    @Test fun filtre_memesResultatsQuAvant() {
        val titles = listOf(
            "NHL: Habs @ Bruins", "Hockey LNH : Canadien - Bruins", "Canadiens de Montréal vs Bruins de Boston", "Boston - Montréal",
            "Montreal Canadiens at Boston Bruins", "Canadiens vs Bruins", "Maple Leafs - Senators", "Panthers vs Jets", "Stars - Wild",
            "Kings vs Flames", "Hockey : Boston - Montréal", "Hockey", "Hockey junior : Canadiens - Bruins", "NBA: Wizards vs. Cavaliers",
            "Carolina Panthers vs New York Jets", "Le Canadien à Boston", "Les Canadiens", "UFC 323 : carte principale", "Téléjournal",
            "Météo", "Sportsnet Tonight", "Saturday Night", "St. Louis Blues vs Utah Mammoth", "ʜᴏᴄᴋᴇʏ : Toronto - Ottawa",
            "Football : Boston - Montréal", "NHL Network Special", "Rangers vs Devils", "Lightning at Capitals",
        )
        val descriptions = listOf(
            null, "", "Les Canadiens de Montréal rendent visite aux Bruins de Boston.", "Un match de HOCKEY à Toronto.",
            "Toute l'actualité de la LNH.", "Hockey de la LAH.", "Basketball de la NBA.", "Un film.", "ʜᴏᴄᴋᴇʏ en direct", "Хоккей",
        )
        val channels = listOf("Chaine 7", "TSN 1", "NHL Network", "RDS HD", "CA: SOCCER PPV 46", "AHL TV", "Sportsnet Ontario")
        var yes = 0
        for (t in titles) for (d in descriptions) for (c in channels) {
            val expected = Before.leagueOf(t, d, c)
            assertEquals("$t | $d | $c", expected, SportFocus.leagueOf(t, d, c))
            if (expected != null) yes++
        }
        assertTrue(yes > 100)
    }

    // ───────────── chaînes reliées aux matchs ─────────────

    private val byName = channel(1, "Bruins vs Canadiens | PPV 3")
    private val byDescription = channel(2, "Chaine 7")
    private val otherGame = channel(3, "Maple Leafs vs Senators | PPV 4")
    private val oneTeam = channel(4, "Boston Bruins TV")

    private fun linkOf(m: LeagueMatch, entries: List<SportEntry>): Map<String, List<SportEntry>> {
        val r = HockeySuggestions.channels(m, listOf(byName, byDescription, otherGame, oneTeam), entries)
        return mapOf(m.id to HockeyLinks.entriesFor(m, r, entries))
    }

    @Test fun matchsARelier_directEtAVenirDAujourdhui() {
        val live = game()
        val tonight = game("es-nhl-2", "Ottawa Senators", "Toronto Maple Leafs", now + 2 * HOUR, MatchState.PRE)
        val tomorrow = game("es-nhl-3", at = now + 20 * HOUR, state = MatchState.PRE)
        val done = game("es-nhl-4", at = now - 6 * HOUR, state = MatchState.POST)
        val ufc = LeagueMatch("es-ufc-1", now, "UFC 323", null, null, null, null, null, null, MatchState.LIVE, null, null)
        assertEquals(listOf("es-nhl-1", "es-nhl-2"), HockeyLinks.wanted(listOf(tonight, tomorrow, done, ufc, live), now, utc).map { it.id })
    }

    @Test fun matchEnDirectSansLeMotHockey_relieParLeNomOuLaDescription() {
        val m = game()
        val described = programme(byDescription, "Saturday Night", "The Boston Bruins host the Montreal Canadiens.")
        val wrong = programme(otherGame, "Maple Leafs vs Senators")
        val linked = linkOf(m, listOf(described, wrong))
        assertEquals(setOf(1L, 2L), linked.getValue(m.id).map { it.channel.id }.toSet())
        // Une seule carte, avec le score, et aucune chaîne d'un autre match ni d'une seule équipe.
        val cards = SportHubLogic.liveCards("nhl", "NHL", null, listOf(m), listOf(described), listOf(described, wrong), emptyMap(), now, linked = linked) { it.prog.title }
        assertEquals(1, cards.size)
        assertEquals(m.id, cards[0].match?.id)
        assertEquals(2, cards[0].homeScore)
        assertEquals(setOf(1L, 2L), cards[0].channels.map { it.channel.id }.toSet())
    }

    @Test fun chaineReliee_carteDuMatchMemeSansProgrammeDeSport() {
        val m = game()
        val linked = linkOf(m, emptyList())
        val cards = SportHubLogic.liveCards(null, null, null, listOf(m), emptyList(), emptyList(), emptyMap(), now, mapOf("nhl" to listOf(m)), linked) { it.prog.title }
        assertEquals(1, cards.size)
        assertEquals(listOf(1L), cards[0].channels.map { it.channel.id })
    }

    // ───────────── résultats ─────────────

    @Test fun resultats_hierEtAujourdhui_lesPlusRecentsDAbord() {
        val today = game("es-nhl-10", at = now - 3 * HOUR, state = MatchState.POST)
        val yesterday = game("es-nhl-11", at = now - 30 * HOUR, state = MatchState.POST)
        val older = game("es-nhl-12", at = now - 50 * HOUR, state = MatchState.POST)
        val live = game()
        val ufc = LeagueMatch("es-ufc-2", now - 10 * HOUR, "UFC 323", null, null, null, null, null, null, MatchState.POST, null, null)
        val all = listOf(older, yesterday, live, ufc, today)
        assertEquals(listOf("es-nhl-10", "es-ufc-2", "es-nhl-11"), SportHubLogic.results(null, all, now, utc).map { it.id })
        assertEquals(listOf("es-nhl-10", "es-nhl-11"), SportHubLogic.results("nhl", all, now, utc).map { it.id })
    }

    // ───────────── fiche d'équipe ─────────────

    private fun stat(name: String, value: Number) = """{"name":"$name","value":$value}"""
    private val record = """{"team":{"id":"10","standingSummary":"3rd in Atlantic Division","record":{"items":[{"type":"total","summary":"20-12-8","stats":[""" +
        listOf(
            "wins" to 20.0, "losses" to 12.0, "otLosses" to 8.0, "points" to 48.0, "gamesPlayed" to 40.0, "homeWins" to 9.0, "homeLosses" to 8.0, "homeOtLosses" to 4.0,
            "awayWins" to 11.0, "awayLosses" to 4.0, "awayOtLosses" to 4.0, "streak" to 2.0, "avgPointsFor" to 2.925, "avgPointsAgainst" to 2.975, "playoffSeed" to 5.0,
            "powerPlayGoals" to 18.0, "powerPlayOpportunities" to 110.0, "powerPlayGoalsAgainst" to 29.0, "timesShortHanded" to 134.0,
        ).joinToString(",") { stat(it.first, it.second) } + "]}]}}}"

    private fun shown(name: String, value: String) = """{"name":"$name","displayValue":"$value"}"""
    private val statistics = """{"results":{"stats":{"categories":[{"name":"general","stats":[${shown("games", "39")}]},""" +
        """{"name":"offensive","stats":[${shown("shotsTotal", "1053")},${shown("faceoffPercent", "53.2")}]},""" +
        """{"name":"defensive","stats":[${shown("savePct", ".896")},${shown("shotsAgainst", "1069")}]}]}}}"""

    @Test fun ficheDEquipe_lectureDesDeuxReponses() {
        val s = TeamSheetParser.withStatistics(TeamSheetParser.record(record)!!, statistics)
        assertEquals(Triple(20, 12, 8), Triple(s.wins, s.losses, s.otLosses))
        assertEquals(48, s.points)
        assertEquals(SplitRecord(9, 8, 4), s.home)
        assertEquals(SplitRecord(11, 4, 4), s.away)
        assertEquals(2, s.streak)
        assertEquals(5, s.rank)
        assertEquals(2.925, s.goalsFor!!, 1e-9)
        assertEquals(100.0 * 18 / 110, s.powerPlayPct!!, 1e-9)
        assertEquals(100.0 - 100.0 * 29 / 134, s.penaltyKillPct!!, 1e-9)
        assertEquals(27.0, s.shotsFor!!, 1e-9)
        assertEquals(1069.0 / 39, s.shotsAgainst!!, 1e-9)
        assertEquals(53.2, s.faceoffPct!!, 1e-9)
        assertEquals(89.6, s.savePct!!, 1e-9)
    }

    @Test fun ficheDEquipe_valeursAbsentes_jamaisInventees() {
        val s = TeamSheetParser.record("""{"team":{"record":{"items":[{"type":"total","stats":[${stat("wins", 3)},${stat("homeWins", 1)}]}]}}}""")
        assertNotNull(s)
        assertEquals(3, s!!.wins)
        assertNull(s.losses)
        assertNull(s.home)
        assertNull(s.streak)
        assertNull(s.goalsFor)
        assertNull(s.powerPlayPct)
        assertNull(s.penaltyKillPct)
        assertEquals(s, TeamSheetParser.withStatistics(s, "{}"))
        assertNull(TeamSheetParser.withStatistics(s, """{"results":{"stats":{"categories":[{"stats":[${shown("shotsTotal", "10")}]}]}}}""").shotsFor)
        assertNull(TeamSheetParser.record("""{"team":{}}"""))
        assertNull(TeamSheetParser.record("pas du json"))
    }
}
