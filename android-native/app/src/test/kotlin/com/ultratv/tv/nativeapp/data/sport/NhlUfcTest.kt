package com.ultratv.tv.nativeapp.data.sport

import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgEntity
import com.ultratv.tv.nativeapp.data.extmeta.ExtMetaApi
import com.ultratv.tv.nativeapp.data.extmeta.ExtResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class Espn(var answer: (String) -> ExtResponse?) : EspnApi {
    val calls = java.util.Collections.synchronizedList(mutableListOf<String>())
    override suspend fun get(pathAndQuery: String): ExtResponse? { calls += pathAndQuery; return answer(pathAndQuery) }
}

private class Worker(val answer: (String) -> ExtResponse) : ExtMetaApi {
    val calls = mutableListOf<String>()
    override fun isEnabled() = true
    override suspend fun get(pathAndQuery: String): ExtResponse? { calls += pathAndQuery; return answer(pathAndQuery) }
}

private object Fr : HockeyClock.Labels {
    override fun period(n: Int) = if (n == 1) "1re" else "${n}e"
    override fun endOf(period: String) = "Fin $period"
    override val overtime = "Prol."
    override val shootout = "T. de b."
    override fun finalIn(how: String) = "Final / ${how.lowercase()}"
}

/** LNH et UFC : extraits réduits de la forme réelle des réponses d'ESPN, relevées en décembre 2026. */
class NhlUfcTest {
    // 27 décembre 2026, 20 h 00 UTC (15 h dans l'Est américain).
    private val now = 1_798_401_600_000L

    // ── feuille de match LNH ──

    private fun stats(vararg v: Pair<String, String>) = v.joinToString(",") { """{"name":"${it.first}","displayValue":"${it.second}","label":"x"}""" }

    private fun goal(team: String, period: Int, clock: String, periodLabel: String, scorer: String, vararg assists: String): String {
        val others = assists.joinToString("") { """,{"athlete":{"displayName":"$it"},"type":"assister"}""" }
        return """{"type":{"text":"Goal"},"scoringPlay":true,"period":{"number":$period,"displayValue":"$periodLabel"},"clock":{"displayValue":"$clock"},"team":{"id":"$team"},
           "participants":[{"athlete":{"displayName":"$scorer"},"type":"scorer"}$others]}"""
    }

    private fun summary(plays: String, seasonType: Int = 2, homeStats: String, awayStats: String, status: String = """"name":"STATUS_FINAL","state":"post","shortDetail":"Final"""") =
        """{"header":{"id":"401","season":{"type":$seasonType},"competitions":[{"date":"2026-12-27T00:00Z","status":{"period":3,"type":{$status}},"competitors":[
           {"homeAway":"home","score":"3","team":{"id":"4","displayName":"Chicago Blackhawks"},"linescores":[{"displayValue":"0"},{"displayValue":"2"},{"displayValue":"1"}]},
           {"homeAway":"away","score":"1","team":{"id":"15","displayName":"Philadelphia Flyers"},"linescores":[{"displayValue":"1"},{"displayValue":"0"},{"displayValue":"0"}]}]}]},
           "boxscore":{"teams":[{"homeAway":"away","statistics":[$awayStats]},{"homeAway":"home","statistics":[$homeStats]}]},
           "plays":[{"scoringPlay":false,"period":{"number":1},"team":{"id":"4"}},$plays]}"""

    @Test fun feuille_statistiquesParNom_domicileEtVisiteurDansLeBonSens() {
        val home = stats("shotsTotal" to "31", "powerPlayGoals" to "1", "powerPlayOpportunities" to "3", "faceoffsWon" to "28", "faceoffPercent" to "50.9", "hits" to "19", "blockedShots" to "14", "penaltyMinutes" to "6", "takeaways" to "7", "giveaways" to "11")
        val away = stats("shotsTotal" to "25", "powerPlayGoals" to "0", "powerPlayOpportunities" to "2", "faceoffsWon" to "27", "hits" to "22", "blockedShots" to "9", "penaltyMinutes" to "8", "giveaways" to "5")
        val s = EspnParser.sheet(summary(goal("15", 1, "6:12", "1st", "Tippett", "Konecny", "Michkov"), homeStats = home, awayStats = away), "nhl")!!
        assertEquals("Chicago Blackhawks", s.match.home); assertEquals(3, s.match.homeScore)
        assertEquals("Philadelphia Flyers", s.match.away); assertEquals(1, s.match.awayScore)
        // « takeaways » manque chez le visiteur : omise, jamais mise à 0.
        assertEquals(
            listOf(StatKeys.SHOTS, StatKeys.POWER_PLAY, StatKeys.FACEOFFS, StatKeys.HITS, StatKeys.BLOCKED, StatKeys.PIM, StatKeys.GIVEAWAYS),
            s.stats.map { it.label },
        )
        assertEquals(StatItem(StatKeys.SHOTS, 31, 25), s.stats[0])
        assertEquals("1/3", s.stats[1].homeText); assertEquals("0/2", s.stats[1].awayText)
        val g = s.timeline.single()
        assertEquals(false, g.home); assertEquals("Tippett", g.player); assertEquals("Konecny, Michkov", g.assist)
        assertEquals("hk|p|1", g.period); assertEquals("6:12", g.clock); assertNull(g.minute)
        assertEquals(listOf(PeriodScore("hk|p|1", 0, 1), PeriodScore("hk|p|2", 2, 0), PeriodScore("hk|p|3", 1, 0)), s.periods)
    }

    @Test fun feuille_tirsDeBarrageNonComptes_prolongationGardee() {
        val plays = listOf(
            goal("4", 3, "19:59", "3rd", "A"), goal("15", 4, "2:00", "OT", "B"), goal("4", 5, "0:00", "SO", "C"),
        ).joinToString(",")
        val s = EspnParser.sheet(summary(plays, homeStats = "", awayStats = ""), "nhl")!!
        assertEquals(listOf("A", "B"), s.timeline.map { it.player })
        assertEquals("hk|ot|1", s.timeline[1].period)
        assertTrue(s.stats.isEmpty())
        // En séries, une 5e période est une vraie prolongation.
        val po = EspnParser.sheet(summary(goal("4", 5, "1:00", "2OT", "D"), seasonType = 3, homeStats = "", awayStats = ""), "nhl")!!
        assertEquals("hk|ot|2", po.timeline.single().period)
    }

    // ── temps de jeu ──

    private fun nhlEvent(period: Int, clock: String, name: String, state: String, detail: String) = """{"events":[{"id":"9","date":"2026-12-28T00:00Z",
        "status":{"displayClock":"$clock","period":$period,"type":{"name":"$name","state":"$state","shortDetail":"$detail"}},"competitions":[{"competitors":[
        {"homeAway":"home","score":"2","team":{"displayName":"Montreal Canadiens"}},{"homeAway":"away","score":"1","team":{"displayName":"Boston Bruins"}}]}]}]}"""

    private fun shown(period: Int, clock: String, name: String, state: String, detail: String): String? =
        SportHubLogic.minuteOf(EspnParser.events(nhlEvent(period, clock, name, state, detail), "nhl")!!.single())?.let { HockeyClock.format(it, Fr) }

    @Test fun temps_periodeEtHorloge_sansApostrophe_niCoupure() {
        assertEquals("3e · 5:23", shown(3, "5:23", "STATUS_IN_PROGRESS", "in", "5:23 - 3rd"))
        assertEquals("1re · 12:51", shown(1, "12:51", "STATUS_IN_PROGRESS", "in", "12:51 - 1st"))
        assertEquals("Fin 2e", shown(2, "0:00", "STATUS_END_PERIOD", "in", "End of 2nd"))
        assertEquals("Prol. · 3:00", shown(4, "3:00", "STATUS_IN_PROGRESS", "in", "3:00 - OT"))
        assertEquals("T. de b.", shown(5, "0:00", "STATUS_SHOOTOUT", "in", "SO"))
        assertEquals("Final / prol.", shown(4, "0:00", "STATUS_FINAL", "post", "Final/OT"))
        assertEquals("Final / t. de b.", shown(5, "0:00", "STATUS_FINAL", "post", "Final/SO"))
        assertNull(shown(3, "0:00", "STATUS_FINAL", "post", "Final"))
        assertNull(shown(0, "0:00", "STATUS_SCHEDULED", "pre", "12/27 - 7:00 PM EST"))
    }

    @Test fun temps_leFootballGardeSaMinute() {
        fun m(p: String) = LeagueMatch("es-1", 0, null, "A", "B", null, null, 0, 0, MatchState.LIVE, p, null)
        assertEquals("63'", SportHubLogic.minuteOf(m("63")))
        assertEquals("45'+2'", SportHubLogic.minuteOf(m("45'+2'")))
        assertEquals("HT", SportHubLogic.minuteOf(m("HT")))
        assertEquals("63'", HockeyClock.format("63'", Fr))
    }

    // ── calendrier par jour ──

    private fun day(id: String, start: String) = ExtResponse(200, """{"events":[{"id":"$id","date":"$start","status":{"type":{"state":"pre"}},"competitions":[{"competitors":[
        {"homeAway":"home","team":{"displayName":"Montreal Canadiens"}},{"homeAway":"away","team":{"displayName":"Boston Bruins"}}]}]}]}""")

    @Test fun jours_dateDeLEstAmericain() {
        // 28 décembre 03:00 UTC : encore le 27 dans l'Est.
        assertEquals(listOf("20261226", "20261227", "20261228", "20261229"), LeagueRepository.daysOf(1_798_426_800_000L, -1, 2))
    }

    @Test fun calendrier_unAppelParJour_unEchecNEffacePasLesAutres() = runBlocking {
        val e = Espn { p -> if (p.endsWith("20261226")) ExtResponse(500, null) else day(p.takeLast(8), "2026-12-28T00:00Z") }
        val w = Worker { ExtResponse(503, null) }
        val r = LeagueRepository(w, e).schedule("nhl", now) as LeagueResult.Ok
        assertEquals(setOf("es-nhl-20261227", "es-nhl-20261228", "es-nhl-20261229"), r.value.map { it.id }.toSet())
        assertTrue(r.stale)
        assertEquals(
            listOf("20261226", "20261227", "20261228", "20261229").map { "/apis/site/v2/sports/hockey/nhl/scoreboard?dates=$it" },
            e.calls.toList().sorted(),
        )
        assertTrue(w.calls.isEmpty())
    }

    @Test fun calendrier_toutEnEchec_repliEtRienDeMemorise() = runBlocking {
        val e = Espn { ExtResponse(500, null) }
        val w = Worker { ExtResponse(503, null) }
        val repo = LeagueRepository(w, e)
        assertEquals(LeagueResult.Unavailable, repo.schedule("nhl", now))
        assertEquals(listOf("sports/league?id=nhl&view=schedule"), w.calls)
        // Une heure plus tard ESPN répond : rien de vide n'avait été gardé comme réussite.
        e.answer = { day("7", "2026-12-28T00:00Z") }
        assertEquals("es-nhl-7", (repo.schedule("nhl", now + 3_600_000L) as LeagueResult.Ok).value.first().id)
    }

    // ── UFC ──

    private fun bout(a: String, b: String, weight: String, state: String, winner: Int? = null) =
        """{"type":{"abbreviation":"$weight"},"status":{"type":{"state":"$state"}},"competitors":[
           {"order":2,"winner":${winner == 1},"athlete":{"displayName":"$b"}},{"order":1,"winner":${winner == 0},"athlete":{"displayName":"$a"}}]}"""

    private fun ufc(vararg bouts: String, state: String = "pre", completed: Boolean = false) = """{"events":[{"id":"600062421","date":"2026-12-27T22:00Z","name":"UFC 323: Rodriguez vs. Garcia",
        "status":{"type":{"state":"$state","completed":$completed,"name":"STATUS_SCHEDULED"}},"venues":[{"fullName":"T-Mobile Arena"}],"competitions":[${bouts.joinToString(",")}]}]}"""

    private fun state(json: String) = EspnParser.ufcEvents(json)!!.single().state

    @Test fun ufc_etats_dApresLesCombats() {
        assertEquals(MatchState.PRE, state(ufc(bout("A", "B", "Lightweight", "pre"))))
        assertEquals(MatchState.LIVE, state(ufc(bout("A", "B", "Lightweight", "post"), bout("C", "D", "Middleweight", "pre"))))
        assertEquals(MatchState.LIVE, state(ufc(bout("A", "B", "Lightweight", "in"), state = "in")))
        assertEquals(MatchState.POST, state(ufc(bout("A", "B", "Lightweight", "post"), bout("C", "D", "Middleweight", "post"), state = "in")))
    }

    @Test fun ufc_evenementSansDomicile_feuilleCombatPrincipalEnPremier() {
        val json = ufc(bout("Prelim A", "Prelim B", "W Bantamweight", "post", winner = 1), bout("Rodriguez", "Garcia", "Featherweight", "pre"))
        val m = EspnParser.ufcEvents(json)!!.single()
        assertEquals("es-ufc-600062421", m.id); assertEquals("UFC 323: Rodriguez vs. Garcia", m.title)
        assertNull(m.home); assertNull(m.away); assertNull(m.homeScore); assertNull(m.progress)
        val s = EspnParser.ufcSheet(json, "600062421")!!
        assertEquals("T-Mobile Arena", s.venue)
        assertEquals(listOf(Bout("Rodriguez", "Garcia", "Featherweight", null), Bout("Prelim A", "Prelim B", "W Bantamweight", 1)), s.bouts)
        assertNull(EspnParser.ufcSheet(json, "1"))
    }

    @Test fun ufc_depot_plageDeDates_feuilleSansSummary_pasDeClassement() = runBlocking {
        val e = Espn { ExtResponse(200, ufc(bout("A", "B", "Lightweight", "pre"))) }
        val w = Worker { ExtResponse(503, null) }
        val repo = LeagueRepository(w, e)
        assertEquals(1, (repo.schedule("ufc", now) as LeagueResult.Ok).value.size)
        assertEquals(1, (repo.sheet("es-ufc-600062421", finished = false, now = now) as LeagueResult.Ok).value.bouts.size)
        assertEquals(emptyList<StandingRow>(), (repo.table("ufc", now) as LeagueResult.Ok).value)
        assertEquals(List(2) { "/apis/site/v2/sports/mma/ufc/scoreboard?dates=20261220-20270210" }, e.calls.toList())
        assertTrue(w.calls.isEmpty())
    }

    // ── filtre LNH / UFC ──

    private fun league(title: String, channel: String = "TSN 1", description: String? = null) = SportFocus.leagueOf(title, description, channel)

    @Test fun filtre_lnhEtUfc_reconnus() {
        for (t in listOf("NHL : Canadiens - Bruins", "LNH: Boston at Montreal", "Hockey : Montréal vs Boston", "Canadiens de Montréal c. Maple Leafs de Toronto", "Bruins @ Sabres"))
            assertEquals(t, "nhl", league(t))
        assertEquals("nhl", league("Hockey LNH", "RDS"))
        assertEquals("nhl", league("En direct : Oilers", "Sportsnet", "Match de la LNH à Edmonton."))
        assertEquals("nhl", league("Devils vs Kings", "NHL 03"))
        assertEquals("nhl", league("On the Fly : Hockey", "NHL Network"))
        assertEquals("ufc", league("UFC 323 : Main card"))
        assertEquals("ufc", league("MMA - UFC Fight Night"))
    }

    @Test fun filtre_fauxAmisEcartes() {
        for (t in listOf(
            "Hockey LHJMQ : Québec - Rimouski", "OHL: London Knights vs Kingston", "AHL : Laval Rocket - Toronto Marlies",
            "Championnat mondial junior : Canada - Suède", "KHL: SKA - CSKA", "LPHF : Montréal - Toronto", "PWHL Boston vs Ottawa",
            "NBA : Sacramento Kings - Los Angeles Lakers", "NFL: Carolina Panthers vs New York Jets", "MLB: Texas Rangers at Toronto Blue Jays",
            "Football : Rangers - Celtic", "Winnipeg Jets magazine", "Boxe : Canelo - Crawford", "Bellator MMA", "Football : Toronto - Montréal",
        )) assertNull(t, league(t))
        // Deux surnoms partagés avec d'autres sports : seulement sur une chaîne de hockey.
        assertNull(league("Kings vs Jets", "Sport 2"))
        assertEquals("nhl", league("Kings vs Jets", "TSN 1"))
        // Une chaîne nommée « NHL Network » qui passe autre chose.
        assertNull(league("Paid Programming", "NHL Network"))
        assertNull(league("Hockey : Canada - Suède", "RDS", "Championnat mondial junior."))
        assertNull(league("Rugby : Sharks - Bulls", "Sport 2"))
    }

    private fun entry(id: Long, title: String, start: Long, end: Long) = SportEntry(
        ChannelEntity(id = id, providerId = 1, remoteId = "$id", name = "Chaîne $id", logo = null, categoryId = "sport", streamUrl = "u", num = id.toInt(), quality = 2),
        EpgEntity(id = id, channelId = id, title = title, description = null, startMs = start, endMs = end), true, true,
    )

    @Test fun chainesUfc_programmesUfcPendantLEvenement() {
        val h = 3_600_000L
        val m = LeagueMatch("es-ufc-1", now, "UFC 323", null, null, null, null, null, null, MatchState.PRE, null, null)
        val all = listOf(
            entry(1, "UFC 323 prelims", now, now + 2 * h), entry(2, "UFC 323", now + 3 * h, now + 6 * h),
            entry(3, "UFC 323 Countdown", now, now + h), entry(4, "UFC 322 replay", now + h, now + 2 * h),
            entry(5, "Boxe", now, now + h), entry(6, "UFC Classics", now - 5 * h, now - 4 * h),
        )
        assertEquals(setOf(1L, 2L), LeagueChannels.channelsFor(m, all).map { it.channel.id }.toSet())
    }

    @Test fun carteEnDirect_matchSansChaine_etGuideRattacheSansDoublon() {
        val m = LeagueMatch("es-nhl-1", now, null, "Montreal Canadiens", "Boston Bruins", null, null, 1, 0, MatchState.LIVE, "hk|p|1|9:00", null)
        val none = SportHubLogic.liveCards(null, "NHL", null, listOf(m), emptyList(), emptyList(), emptyMap(), now) { "" }
        assertEquals("mes-nhl-1", none.single().key); assertEquals("NHL", none.single().league); assertTrue(none.single().channels.isEmpty())
        // Deux chaînes du même match : une seule carte.
        val two = listOf(entry(1, "NHL : Canadiens - Bruins", now, now + 1000), entry(2, "Hockey : Montreal Canadiens - Boston Bruins", now + 60_000, now + 9_000_000))
        val cards = SportHubLogic.liveCards(null, "NHL", null, listOf(m), two, two, emptyMap(), now) { "" }
        assertEquals(1, cards.size); assertEquals(2, cards.single().channels.size); assertEquals(1, cards.single().homeScore)
    }

    @Test fun aVenir_tout_matchsDesDeuxLiguesSeulement() {
        fun pre(id: String) = LeagueMatch(id, now + 3_600_000L, "x", null, null, null, null, null, null, MatchState.PRE, null, null)
        val l = SportHubLogic.unlistedMatches(null, listOf(pre("es-nhl-1"), pre("es-ufc-2"), pre("fd-3")), emptyList(), emptyList(), now, now + 86_400_000L)
        assertEquals(listOf("es-nhl-1", "es-ufc-2"), l.map { it.id })
    }

    @Test fun aVenir_galaUfcAnnonceDesSemainesDAvance_pasUnMatchLnh() {
        fun pre(id: String) = LeagueMatch(id, now + 20 * 86_400_000L, "x", null, null, null, null, null, null, MatchState.PRE, null, null)
        val l = SportHubLogic.unlistedMatches(null, listOf(pre("es-nhl-1"), pre("es-ufc-2")), emptyList(), emptyList(), now, now + 86_400_000L)
        assertEquals(listOf("es-ufc-2"), l.map { it.id })
    }

    // ───────────── seulement des matchs ─────────────

    private fun prog(id: Long, title: String) = SportEntry(
        com.ultratv.tv.nativeapp.data.db.ChannelEntity(id = id, providerId = 1, remoteId = "$id", name = "Chaîne $id", logo = null, categoryId = "s", streamUrl = "u"),
        com.ultratv.tv.nativeapp.data.db.EpgEntity(channelId = id, title = title, description = null, startMs = 0L, endMs = 7_200_000L), true, true,
    )
    private fun guideCard(title: String, home: String? = null, away: String? = null) = LiveCardModel("g$title", "NHL", null, home, away, title, null, null, null, listOf(prog(1, title)), null)

    @Test fun `en direct - les emissions sans match disparaissent, les matchs avec chaine passent devant`() {
        val m = LeagueMatch("es-nhl-1", 0L, null, "Montreal Canadiens", "Boston Bruins", null, null, 1, 0, MatchState.LIVE, null, null)
        val alone = LiveCardModel("m1", "NHL", null, m.home, m.away, m.title, 1, 0, m, emptyList(), null)
        val onTv = alone.copy(key = "m2", match = m.copy(id = "es-nhl-2"), channels = listOf(prog(2, "LNH : Canadiens - Bruins")))
        val show = guideCard("NHL Tonight"); val replay = guideCard("NHL : Oilers - Flames", "Oilers", "Flames"); val ufc = guideCard("UFC 300")
        val cards = listOf(alone, show, replay, ufc, onTv)
        assertEquals(listOf("m2", "m1"), SportHubLogic.onlyMatches(cards, emptySet()).map { it.key })
        // Calendrier de la LNH en panne : le guide prend le relais, pour ses affiches seulement.
        assertEquals(setOf("m2", "m1", replay.key), SportHubLogic.onlyMatches(cards, setOf("nhl")).map { it.key }.toSet())
        assertEquals(setOf("m2", "m1", ufc.key), SportHubLogic.onlyMatches(cards, setOf("ufc")).map { it.key }.toSet())
    }

    @Test fun `a venir - le guide ne sert que sans calendrier`() {
        val days = listOf(SportDay(0L, listOf(prog(1, "NHL : Oilers - Flames"), prog(2, "NHL Tonight"))))
        assertEquals(0, SportHubLogic.guideGames(days, emptySet()).size)
        assertEquals(listOf(1L), SportHubLogic.guideGames(days, setOf("nhl")).flatMap { it.entries }.map { it.channel.id })
    }

    @Test fun `chaines affichees - trois au plus, le reste est compte`() {
        fun list(n: Int) = (1L..n).map { prog(it, "x") }
        assertEquals(3 to 0, SportHubLogic.shownChannels(list(3)).let { it.first.size to it.second })
        assertEquals(2 to 3, SportHubLogic.shownChannels(list(5)).let { it.first.size to it.second })
    }
}
