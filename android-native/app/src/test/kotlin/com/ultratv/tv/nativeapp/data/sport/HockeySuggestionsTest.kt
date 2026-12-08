package com.ultratv.tv.nativeapp.data.sport

import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HockeySuggestionsTest {
    private val start = 10_000_000L
    private val game = LeagueMatch("es-nhl-1", start, null, "Montreal Canadiens", "Boston Bruins", null, null, null, null, MatchState.LIVE, null, null)
    private fun channel(id: Long, name: String) = ChannelEntity(id = id, providerId = 1, remoteId = "$id", name = name, logo = null, categoryId = null, streamUrl = "u$id")
    private fun programme(c: ChannelEntity, title: String, at: Long = start) = SportEntry(c, EpgEntity(channelId = c.id, title = title, description = null, startMs = at, endMs = at + 7_200_000), true, true)

    @Test fun genericEtEquipeSontProposesSansPretendreConfirmerLeMatch() {
        val tva = channel(1, "TVA Sports")
        val rds = channel(2, "RDS2")
        val tsn = channel(3, "TSN1")
        val music = channel(4, "Musique")
        val items = listOf(programme(tva, "Hockey L N H"), programme(rds, "Les Canadiens de Montréal"), programme(music, "Concert"))
        val got = HockeySuggestions.channels(game, items, listOf(tva, rds, tsn, music), emptySet())
        assertEquals(listOf(2L, 1L, 3L), got.map { it.id })
        assertTrue(HockeySuggestions.channels(game.copy(state = MatchState.POST), items, listOf(tva), emptySet()).isEmpty())
    }

    @Test fun pasDeDoublonAvecUneChaineConfirmeeEtIgnoreAutreProgramme() {
        val tva = channel(1, "TVA Sports")
        val rds = channel(2, "RDS")
        val items = listOf(programme(tva, "NHL Hockey"), programme(rds, "Tennis"))
        assertTrue(HockeySuggestions.channels(game, items, listOf(tva, rds), setOf(1)).isEmpty())
    }

    @Test fun variantesHockeyEtVilleEtHoraireEloigne() {
        val a = channel(1, "TVA Sports")
        val b = channel(2, "RDS")
        val c = channel(3, "TSN")
        val items = listOf(programme(a, "Hockey"), programme(b, "LNH en direct"), programme(c, "Boston", start + 15L * 3_600_000))
        val got = HockeySuggestions.channels(game, items, listOf(a, b, c), emptySet()).map { it.id }
        assertTrue(got.containsAll(listOf(1L, 2L)))
        // TSN n'a aucun guide au moment du match : il reste une suggestion non confirmée.
        assertTrue(3L in got)
    }
}
