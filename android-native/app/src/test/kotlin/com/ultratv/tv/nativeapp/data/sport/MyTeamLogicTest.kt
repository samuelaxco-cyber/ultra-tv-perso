package com.ultratv.tv.nativeapp.data.sport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyTeamLogicTest {
    private val now = 1_800_000_000_000L
    private val h = 3_600_000L
    private val mtl = FavoriteTeam("nhl", "Montreal Canadiens")

    private fun m(id: String, home: String, away: String, start: Long, state: MatchState, hs: Int? = null, a: Int? = null) =
        LeagueMatch(id, start, null, home, away, null, null, hs, a, state, null, null)

    @Test fun codage_aller_retour_et_valeurs_invalides() {
        assertEquals(mtl, FavoriteTeam.decode(mtl.encode()))
        assertNull(FavoriteTeam.decode(null))
        assertNull(FavoriteTeam.decode("inconnue|Equipe"))
        assertNull(FavoriteTeam.decode("nhl|"))
        assertNull(FavoriteTeam.decode("sans-separateur"))
    }

    @Test fun resume_direct_prochain_dernier_forme_et_classement() {
        val games = listOf(
            m("1", "Montreal Canadiens", "Boston Bruins", now - 72 * h, MatchState.POST, 4, 2),          // V
            m("2", "Toronto Maple Leafs", "Montreal Canadiens", now - 48 * h, MatchState.POST, 3, 1),    // D
            m("3", "Montreal Canadiens", "Ottawa Senators", now - 24 * h, MatchState.POST, 5, 1),        // V
            m("4", "New York Rangers", "New York Islanders", now - 20 * h, MatchState.POST, 2, 2),       // autre équipe
            m("5", "Seattle Kraken", "Montreal Canadiens", now + 26 * h, MatchState.PRE),
            m("6", "Montreal Canadiens", "Detroit Red Wings", now + 50 * h, MatchState.PRE),
        )
        val table = listOf(
            StandingRow(1, "Toronto Maple Leafs", null, "Eastern Conference", 30, 20, 3, 7, null, 43, null),
            StandingRow(4, "Montreal Canadiens", "https://x/mtl.png", "Eastern Conference", 30, 18, 3, 9, null, 39, null),
            StandingRow(1, "Seattle Kraken", null, "Western Conference", 30, 15, 5, 10, null, 35, null),
        )
        val s = MyTeamLogic.summary(mtl, games, table, now)
        assertNull(s.live)
        assertEquals("5", s.next?.id)
        assertEquals("3", s.last?.id)
        assertEquals("WLW", s.form)
        assertEquals(4, s.standing?.rank)
        assertEquals(2, s.groupSize)
        assertEquals("https://x/mtl.png", s.badge)
        assertEquals(TeamOutcome.WIN, MyTeamLogic.outcome(s.last!!, mtl.name))
        assertEquals(5 to 1, MyTeamLogic.scoreFor(s.last!!, mtl.name))
        assertFalse(MyTeamLogic.isHome(s.next!!, mtl.name))
        assertEquals("Seattle Kraken", MyTeamLogic.opponent(s.next!!, mtl.name))
        assertEquals("18-9-3", MyTeamLogic.record(s.standing!!, SportKind.HOCKEY))
    }

    @Test fun direct_en_cours_et_noms_rapproches() {
        val live = m("9", "Montréal Canadiens", "Boston Bruins", now - h, MatchState.LIVE, 1, 0)
        val s = MyTeamLogic.summary(mtl, listOf(live), null, now)
        assertEquals("9", s.live?.id)
        assertTrue(MyTeamLogic.isTeam("Canadiens", mtl.name))
        assertFalse(MyTeamLogic.isTeam("New York Rangers", "New York Islanders"))
    }

    @Test fun candidats_tries_sans_doublon_avec_ecusson() {
        val table = listOf(StandingRow(1, "Boston Bruins", null, null, null, null, null, null, null, null, null))
        val games = listOf(LeagueMatch("1", now, null, "Boston Bruins", "Anaheim Ducks", "https://x/bos.png", null, null, null, MatchState.PRE, null, null))
        val c = MyTeamLogic.candidates(table, games)
        assertEquals(listOf("Anaheim Ducks", "Boston Bruins"), c.map { it.first })
        assertEquals("https://x/bos.png", c[1].second)
    }
}
