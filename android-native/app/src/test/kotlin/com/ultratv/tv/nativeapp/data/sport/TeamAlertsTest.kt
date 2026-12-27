package com.ultratv.tv.nativeapp.data.sport

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgEntity
import com.ultratv.tv.nativeapp.data.db.UltraDb
import com.ultratv.tv.nativeapp.data.reminders.ReminderEntity
import com.ultratv.tv.nativeapp.data.reminders.RemindersScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** « M'avertir quand mon équipe joue » : ce qui est posé, mis à jour, retiré, et ce qui n'est jamais touché. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TeamAlertsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(ctx, UltraDb::class.java).allowMainThreadQueries().build()
    private val dao = db.reminderDao()
    private val scheduler = RemindersScheduler(ctx, dao)
    private val now = System.currentTimeMillis()
    private val hour = 3_600_000L
    private val start = now + 2 * hour

    private class Fake : TeamAlertSources {
        var teamRaw = "nhl|Montreal Canadiens"
        var result: LeagueResult<List<LeagueMatch>> = LeagueResult.Ok(emptyList())
        var guide = AlertGuide(emptyList(), hasGuide = true)
        var calls = 0
        override suspend fun team() = teamRaw
        override suspend fun providerIds() = listOf(1L)
        override suspend fun schedule(league: String, nowMs: Long): LeagueResult<List<LeagueMatch>> { calls++; return result }
        override suspend fun guide(providerId: Long, nowMs: Long) = guide
        override val changes: Flow<Any> = emptyFlow()
        override val guideSynced: Flow<Unit> = emptyFlow()
    }

    private val fake = Fake()
    private val alerts = TeamAlerts(ctx, dao, scheduler, fake, { now }, {})

    @After fun close() = db.close()

    private fun match(at: Long = start) =
        LeagueMatch("m1", at, null, "Seattle Kraken", "Montreal Canadiens", null, null, 0, 0, MatchState.PRE, null, null)

    private fun guide(at: Long = start) = AlertGuide(
        listOf(
            SportEntry(
                ChannelEntity(id = 7, providerId = 1, remoteId = "rds", name = "RDS", logo = null, categoryId = "sport", streamUrl = "u", num = 1, quality = 2),
                EpgEntity(id = 1, channelId = 7, title = "LNH : Kraken - Canadiens", description = null, startMs = at, endMs = at + 3 * hour),
                sportChannel = true, strict = true,
            ),
        ),
        hasGuide = true,
    )

    private fun setUp(at: Long = start, channel: Boolean = true) {
        fake.result = LeagueResult.Ok(listOf(match(at)))
        fake.guide = if (channel) guide(at) else AlertGuide(emptyList(), hasGuide = true)
    }

    private fun rows() = runBlocking { dao.upcoming(now) }
    private fun pass() = runBlocking { alerts.refresh() }

    @Test fun `pose un seul rappel, au titre sans score`() {
        setUp()
        pass(); val first = rows().single()
        pass()
        assertEquals(first, rows().single())
        assertEquals("Seattle Kraken – Montreal Canadiens", first.programmeTitle)
        assertEquals(start, first.startMs)
        assertEquals("rds", first.channelRemoteId)
        assertEquals(1L, first.providerId)
    }

    @Test fun `heure deplacee - le rappel suit`() {
        setUp(); pass()
        setUp(at = start + hour); pass()
        assertEquals(start + hour, rows().single().startMs)
    }

    @Test fun `chaine trouvee plus tard`() {
        setUp(channel = false); pass()
        assertEquals(-1L, rows().single().providerId)
        assertEquals("team:m1", rows().single().channelRemoteId)
        setUp(); pass()
        assertEquals("rds", rows().single().channelRemoteId)
    }

    @Test fun `equipe changee - retire meme sans reseau`() {
        setUp(); pass()
        fake.teamRaw = "nhl|Boston Bruins"
        fake.result = LeagueResult.Unavailable
        pass()
        assertTrue(rows().isEmpty())
    }

    @Test fun `option coupee - retire, sans appel reseau`() {
        setUp(); pass()
        val calls = fake.calls
        alerts.setEnabled(false); pass()
        assertTrue(rows().isEmpty())
        assertEquals(calls, fake.calls)
    }

    @Test fun `rappel annule par la personne - jamais repose`() {
        setUp(); pass()
        runBlocking { scheduler.cancel(rows().single().id) }
        pass()
        setUp(at = start + hour); pass()
        assertTrue(rows().isEmpty())
    }

    @Test fun `rappel manuel conserve, sans doublon`() {
        setUp()
        runBlocking { scheduler.add(ReminderEntity(providerId = 1, channelRemoteId = "rds", channelName = "RDS", programmeTitle = "LNH : Kraken - Canadiens", startMs = start, endMs = start + hour)) }
        val manual = rows().single()
        pass()
        assertEquals(manual, rows().single())
        alerts.setEnabled(false); pass()
        assertEquals(manual, rows().single())
    }

    @Test fun `echec reseau - rien n'est retire`() {
        setUp(); pass()
        val before = rows()
        fake.result = LeagueResult.Unavailable
        pass()
        assertEquals(before, rows())
    }

    @Test fun `chaine d'une categorie masquee par le profil ignoree`() {
        setUp()
        fake.guide = guide().copy(hiddenKeys = setOf("LIVE:1:sport"))
        pass()
        assertEquals(-1L, rows().single().providerId)
    }
}
