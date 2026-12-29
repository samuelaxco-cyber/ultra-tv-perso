package com.ultratv.tv.nativeapp.ui.sport

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgEntity
import com.ultratv.tv.nativeapp.data.sport.LeagueMatch
import com.ultratv.tv.nativeapp.data.sport.LiveCardModel
import com.ultratv.tv.nativeapp.data.sport.MatchState
import com.ultratv.tv.nativeapp.data.sport.SportEntry
import com.ultratv.tv.nativeapp.i18n.AppLang
import com.ultratv.tv.nativeapp.i18n.I18n
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.LocalStrings
import com.ultratv.tv.nativeapp.i18n.designStringsFor
import com.ultratv.tv.nativeapp.i18n.stringsFor
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Rangée « Sport en direct » de l'accueil : une carte par match, avec ses chaînes ; jamais de plantage sur une chaîne partagée. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SportHomeRowDuplicateTest {
    @get:Rule val rule = createComposeRule()

    private fun channel(id: Long, name: String) = ChannelEntity(id = id, providerId = 1, remoteId = "$id", name = name, logo = null, categoryId = "sport", streamUrl = "u", num = id.toInt())
    private fun on(ch: ChannelEntity) = SportEntry(ch, EpgEntity(id = ch.id, channelId = ch.id, title = "Hockey", description = null, startMs = 0L, endMs = 7_200_000L), sportChannel = true, strict = true)
    private fun card(id: String, home: String, away: String, channels: List<ChannelEntity>) = LiveCardModel(
        "m$id", "NHL", null, home, away, "$home - $away", 1, 0,
        LeagueMatch(id, 0L, null, home, away, null, null, 1, 0, MatchState.LIVE, null, null), channels.map(::on), null,
    )

    @Test fun `une carte par match avec ses chaines - ok lance la meilleure, sans chaine ouvre Sport`() {
        I18n.init(ApplicationProvider.getApplicationContext())
        val a = channel(1, "RDS"); val b = channel(2, "Sportsnet")
        val played = mutableListOf<Long>(); var opened = 0
        val cards = listOf(card("es-nhl-1", "Canadiens", "Bruins", listOf(a, b)), card("es-nhl-2", "Kraken", "Canucks", listOf(a)), card("es-nhl-3", "Oilers", "Flames", emptyList()))
        rule.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.French), LocalStrings provides stringsFor(AppLang.French)) {
                SportHomeRow(HomeMatches(cards), Modifier, PaddingValues(), { played += it.id }, { opened++ })
            }
        }
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodesWithText("Canadiens").fetchSemanticsNodes().size)
        assertEquals(2, rule.onAllNodesWithText("RDS", substring = true).fetchSemanticsNodes().size)
        assertEquals(1, rule.onAllNodesWithText("Sportsnet", substring = true).fetchSemanticsNodes().size)
        rule.onNodeWithText("Canadiens").performClick()
        rule.onNodeWithText("Oilers").performClick()
        assertEquals(listOf(1L), played)
        assertEquals(1, opened)
    }
}
