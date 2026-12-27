package com.ultratv.tv.nativeapp.data.sport

import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

private const val MIN = 60_000L

class HockeySuggestionsTest {
    /** 26 décembre 2026, 19 h GMT. */
    private val start = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, Calendar.DECEMBER, 26, 19, 0) }.timeInMillis

    private fun game(home: String = "Boston Bruins", away: String = "Montreal Canadiens", state: MatchState = MatchState.PRE) =
        LeagueMatch("es-nhl-1", start, null, home, away, null, null, null, null, state, null, null)

    private fun channel(id: Long, name: String, quality: Int = 0) =
        ChannelEntity(id = id, providerId = 1, remoteId = "$id", name = name, logo = null, categoryId = null, streamUrl = "u$id", quality = quality)

    private fun programme(c: ChannelEntity, title: String, desc: String? = null, at: Long = start, durationMin: Long = 180) =
        SportEntry(c, EpgEntity(channelId = c.id, title = title, description = desc, startMs = at, endMs = at + durationMin * MIN), true, true)

    /** « C » (confirmé), « P » (possible) ou « - » pour un seul programme sur une chaîne neutre. */
    private fun guide(title: String, desc: String? = null, match: LeagueMatch = game(), name: String = "Chaine 7"): String {
        val c = channel(1, name)
        return verdict(HockeySuggestions.channels(match, emptyList(), listOf(programme(c, title, desc))))
    }

    /** Même chose d'après le seul nom de la chaîne. */
    private fun named(name: String, match: LeagueMatch = game()) = verdict(HockeySuggestions.channels(match, listOf(channel(1, name)), emptyList()))

    private fun verdict(r: HockeyChannels) = if (r.confirmed.isNotEmpty()) "C" else if (r.possible.isNotEmpty()) "P" else "-"

    @Test fun lesDeuxEquipesDansLeTitre_francaisEtAnglais() {
        for (t in listOf(
            "Canadiens de Montréal vs Bruins de Boston", "Montreal Canadiens at Boston Bruins", "Hockey LNH : Canadien - Bruins",
            "NHL: Habs @ Bruins", "Boston - Montréal", "NHL MTL @ BOS", "Le Canadien à Boston", "Winter Classic: Canadiens vs Bruins",
        )) assertEquals(t, "C", guide(t))
    }

    @Test fun descriptionSeule() {
        assertEquals("C", guide("Hockey LNH", "Les Canadiens de Montréal rendent visite aux Bruins de Boston au TD Garden."))
        assertEquals("C", guide("Saturday Night", "The Boston Bruins host the Montreal Canadiens."))
        assertEquals("C", guide("Hockey", "Boston reçoit Montréal."))
        val c = channel(1, "Chaine 7")
        val r = HockeySuggestions.channels(game(), emptyList(), listOf(programme(c, "Sports", "Canadiens vs Bruins")))
        assertEquals(HockeyOrigin.DESCRIPTION, r.origins[1L])
    }

    @Test fun uneSeuleEquipeSansAmbiguite() {
        assertEquals("P", guide("Les Canadiens de Montréal"))
        assertEquals("P", guide("Boston Bruins"))
        assertEquals("P", guide("Hockey LNH", "Les Bruins sont à domicile."))
        assertEquals("P", named("NHL | Boston Bruins"))
        assertEquals("P", named("CA: Montreal Canadiens TV"))
    }

    @Test fun jamaisHockeySeulVilleSeuleNiMotCourant() {
        assertEquals("-", guide("Hockey LNH"))
        assertEquals("-", guide("NHL Hockey", "Match en direct."))
        assertEquals("-", guide("Boston", "Visite de la ville."))
        assertEquals("-", guide("Bruins"))
        assertEquals("-", guide("Le Téléjournal", "Les Canadiens paient plus d'impôts cette année."))
        assertEquals("-", guide("Nouvelles", "Des Canadiens bloqués à Boston par la tempête."))
        assertEquals("-", guide("Actualités", "Washington et Ottawa reprennent les discussions.", game("Washington Capitals", "Ottawa Senators")))
        assertEquals("-", named("Boston 25 News"))
        assertEquals("-", named("New York 1", game("New York Rangers", "New York Islanders")))
    }

    @Test fun diffuseurSansGuideRejete() {
        for (n in listOf("RDS", "RDS2", "TSN1", "Sportsnet East", "TVA Sports", "NHL Network")) assertEquals(n, "-", named(n))
    }

    @Test fun autreMatchALaMemeHeureRejete() {
        assertEquals("-", guide("Toronto Maple Leafs vs Ottawa Senators"))
        assertEquals("-", guide("Bruins vs Sabres"))
        assertEquals("-", guide("Hockey LNH", "Les Sabres de Buffalo affrontent les Bruins de Boston."))
        assertEquals("C", guide("LNH en soirée : Canadiens-Bruins, puis Leafs-Sens"))
    }

    @Test fun autreSportRejete() {
        val rangers = game("New York Rangers", "Boston Bruins")
        assertEquals("-", guide("Rangers - Celtic", match = rangers))
        assertEquals("-", guide("MLB: Boston Red Sox at Texas Rangers", match = rangers))
        assertEquals("-", guide("Football : Rangers Glasgow", match = rangers))
        assertEquals("-", guide("NFL: Carolina Panthers", match = game("Florida Panthers", "Carolina Hurricanes")))
        assertEquals("-", guide("Carolina Panthers vs Seahawks", match = game("Florida Panthers", "Carolina Hurricanes")))
        assertEquals("-", guide("NBA: Sacramento Kings vs Boston", match = game("Los Angeles Kings", "Boston Bruins")))
        assertEquals("-", guide("NFL: New York Jets at Buffalo", match = game("Winnipeg Jets", "Buffalo Sabres")))
        assertEquals("-", guide("Boston Celtics - Montreal"))
        assertEquals("-", guide("LAH : Canadiens vs Bruins"))
        assertEquals("-", named("NFL | Boston vs Montreal"))
    }

    @Test fun reprisesEtResumesRejetes() {
        for (t in listOf("Canadiens vs Bruins (reprise)", "Replay: Canadiens @ Bruins", "Classique : Canadiens - Bruins", "NHL Highlights Canadiens Bruins", "Résumé Canadiens Bruins"))
            assertEquals(t, "-", guide(t))
    }

    @Test fun horaireDuProgramme() {
        val c = channel(1, "Chaine 7")
        fun at(offsetMin: Long, durationMin: Long) =
            verdict(HockeySuggestions.channels(game(), emptyList(), listOf(programme(c, "Canadiens - Bruins", at = start + offsetMin * MIN, durationMin = durationMin))))
        assertEquals("C", at(-60, 240))
        assertEquals("C", at(30, 180))
        assertEquals("-", at(45, 180))       // commence trop tard
        assertEquals("-", at(-90, 120))      // finit avant la première heure de jeu
        assertEquals("-", at(24 * 60, 180))
    }

    @Test fun chaineEvenement() {
        assertEquals("C", named("Canadiens vs. Bruins | all | 26-12-2026 | 19:00 (GMT) | 8K EXCLUSIVE | CA: SOCCER PPV 24"))
        assertEquals("-", named("End | Canadiens vs. Bruins | all | 26-12-2026 | 19:00 (GMT) | CA: SOCCER PPV 24"))
        assertEquals("-", named("Terminé | Canadiens vs. Bruins"))
        assertEquals("-", named("NHL | Canadiens vs Bruins | 24-12-2026"))
        assertEquals("-", named("NHL | Canadiens vs Bruins | 26-12-2026 | 01:00 GMT"))
        assertEquals("C", named("NHL | Canadiens vs Bruins | 2026-12-27"))
        assertEquals("C", named("NHL | Canadiens vs Bruins | 26/12/2026 | 18:00 UTC"))
        assertEquals("C", named("NHL: MTL @ BOS"))
        assertEquals("-", named("Trail Blazers vs. Wizards | 26-12-2026 | CA: SOCCER PPV 24"))
    }

    @Test fun leNomLEmporteSurLeGuide_maisPasPourUnePossibilite() {
        val event = channel(1, "NHL | Canadiens vs Bruins")
        val team = channel(2, "NHL | Boston Bruins")
        val items = listOf(programme(event, "Leafs - Sens"), programme(team, "Leafs - Sens"))
        val r = HockeySuggestions.channels(game(), listOf(event, team), items)
        assertEquals(listOf(1L), r.confirmed.map { it.id })
        assertTrue(r.possible.isEmpty())
    }

    @Test fun ordreSansDoublonEtBornes() {
        val desc = channel(1, "A", quality = 4)
        val sd = channel(2, "B", quality = 1)
        val hd = channel(3, "Canadiens vs Bruins", quality = 2)
        val r = HockeySuggestions.channels(
            game(), listOf(hd),
            listOf(programme(desc, "Sports", "Canadiens vs Bruins"), programme(sd, "Canadiens - Bruins"), programme(hd, "Canadiens - Bruins"), programme(hd, "Boston Bruins")),
        )
        assertEquals(listOf(3L, 2L, 1L), r.confirmed.map { it.id })
        assertTrue(r.possible.isEmpty())
        val many = (10L..30L).map { programme(channel(it, "C$it"), "Canadiens - Bruins") } +
            (40L..50L).map { programme(channel(it, "D$it"), "Boston Bruins") }
        val big = HockeySuggestions.channels(game(), emptyList(), many)
        assertEquals(10, big.confirmed.size)
        assertEquals(5, big.possible.size)
    }

    @Test fun rienApresLeMatchNiPourUneEquipeInconnue() {
        val name = "Canadiens vs Bruins"
        assertEquals("-", named(name, game(state = MatchState.POST)))
        assertEquals("-", named(name, game(home = "Rocket de Laval")))
        assertEquals("-", named(name, game().copy(startMs = null)))
        assertEquals("C", named(name, game(state = MatchState.LIVE)))
    }

    @Test fun les32EquipesParLeurNomEspn() {
        val espn = listOf(
            "Anaheim Ducks", "Boston Bruins", "Buffalo Sabres", "Calgary Flames", "Carolina Hurricanes", "Chicago Blackhawks", "Colorado Avalanche",
            "Columbus Blue Jackets", "Dallas Stars", "Detroit Red Wings", "Edmonton Oilers", "Florida Panthers", "Los Angeles Kings", "Minnesota Wild",
            "Montreal Canadiens", "Nashville Predators", "New Jersey Devils", "New York Islanders", "New York Rangers", "Ottawa Senators",
            "Philadelphia Flyers", "Pittsburgh Penguins", "San Jose Sharks", "Seattle Kraken", "St. Louis Blues", "Tampa Bay Lightning",
            "Toronto Maple Leafs", "Utah Mammoth", "Vancouver Canucks", "Vegas Golden Knights", "Washington Capitals", "Winnipeg Jets",
        )
        assertEquals(32, NhlTeams.all.size)
        for (n in espn) assertEquals(n, n, NhlTeams.find(n)?.name)
        assertEquals("St. Louis Blues", NhlTeams.find("Saint Louis Blues")?.name)
        assertEquals("Montreal Canadiens", NhlTeams.find("Canadiens de Montréal")?.name)
        assertNull(NhlTeams.find("New York"))
        assertTrue(NhlTeams.mentioned("New York ce soir").isEmpty())
        assertEquals(listOf("BOS", "MTL"), NhlTeams.mentioned("Montréal reçoit les Bruins").map { it.abbr })
    }
}
