package com.ultratv.tv.nativeapp.ui.sport

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.EpgEntity
import com.ultratv.tv.nativeapp.data.sport.LeagueMatch
import com.ultratv.tv.nativeapp.data.sport.Bout
import com.ultratv.tv.nativeapp.data.sport.PeriodScore
import com.ultratv.tv.nativeapp.data.sport.StatKeys
import com.ultratv.tv.nativeapp.data.sport.MatchSheet
import com.ultratv.tv.nativeapp.data.sport.MatchState
import com.ultratv.tv.nativeapp.data.sport.SportEntry
import com.ultratv.tv.nativeapp.data.sport.SportLogic
import com.ultratv.tv.nativeapp.data.sport.StandingRow
import com.ultratv.tv.nativeapp.data.sport.StatItem
import com.ultratv.tv.nativeapp.data.sport.TimelineItem
import com.ultratv.tv.nativeapp.i18n.I18n
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.LocalStrings
import com.ultratv.tv.nativeapp.i18n.AppLang
import com.ultratv.tv.nativeapp.i18n.designStringsFor
import com.ultratv.tv.nativeapp.i18n.stringsFor
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.mobile.LocalTouch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar

/** Rendu de l'accueil Sport unifié, de la feuille de match et du classement complet (PNG sous `build/outputs/ui-v2/`). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class SportHubRenderTest {
    @get:Rule val rule = createComposeRule()
    private val outDir = File("build/outputs/ui-v2").also { it.mkdirs() }
    @After fun resetTheme() { Ux.themeLight = false }

    private val now: Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 21); set(Calendar.MINUTE, 8); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private fun min(m: Int) = m * 60_000L

    private fun channel(id: Long, num: Int, name: String, q: Int) =
        ChannelEntity(id = id, providerId = 1, remoteId = "$id", name = name, logo = null, categoryId = "sport", streamUrl = "u", num = num, quality = q)
    private val c1 = channel(1, 101, "Stade 1 4K", 4); private val c2 = channel(2, 145, "Stade 1 HD", 2); private val c3 = channel(3, 312, "Stade 1 SD", 1)
    private val c4 = channel(4, 21, "Écran+ Sport", 2)

    private fun entry(ch: ChannelEntity, title: String, start: Long, end: Long) =
        SportEntry(ch, EpgEntity(id = start + ch.id, channelId = ch.id, title = title, description = null, startMs = start, endMs = end), sportChannel = true, strict = true)

    private val all = listOf(
        entry(c1, "NHL : Montreal Canadiens - Columbus Blue Jackets", now - min(67), now + min(83)),
        entry(c2, "NHL : Montreal Canadiens - Columbus Blue Jackets", now - min(67), now + min(83)),
        entry(c3, "NHL : Montreal Canadiens - Columbus Blue Jackets", now - min(67), now + min(83)),
        entry(c4, "UFC 323 : préliminaires", now - min(40), now + min(60)),
        entry(c2, "LNH : Toronto Maple Leafs - Ottawa Senators", now + min(37), now + min(180)),
        entry(c4, "UFC 323 : carte principale", now + min(62), now + min(240)),
    )
    private fun st() = SportState(
        loading = false, hasSource = true, hasGuide = true, live = SportLogic.liveNow(all, now), upcoming = SportLogic.upcoming(all, now),
        channels = listOf(c1, c4), alsoOn = com.ultratv.tv.nativeapp.data.sport.SportMatching.alsoOnMap(all), entries = all,
    )

    private val game = LeagueMatch("es-nhl-1", now - min(67), null, "Montreal Canadiens", "Columbus Blue Jackets", null, null, 2, 1, MatchState.LIVE, "hk|p|3|5:23", null)
    private val lonely = LeagueMatch("es-nhl-2", now - min(30), null, "Seattle Kraken", "Vancouver Canucks", null, null, 0, 0, MatchState.LIVE, "hk|end|p|1", null)
    private val later = LeagueMatch("es-nhl-3", now + min(130), null, "Edmonton Oilers", "Calgary Flames", null, null, null, null, MatchState.PRE, null, null)
    private val card = LeagueMatch("es-ufc-9", now - min(40), "UFC 323: Rodriguez vs. Garcia", null, null, null, null, null, null, MatchState.LIVE, null, null)
    private val evening = LeagueMatch("es-nhl-4", now + min(37), null, "Toronto Maple Leafs", "Ottawa Senators", null, null, null, null, MatchState.PRE, null, null)
    private val gala = card.copy(id = "es-ufc-10", startMs = now + min(20 * 1440), name = "UFC Fight Night: Rodriguez vs. Garcia", state = MatchState.PRE)

    private fun rows(): List<StandingRow> {
        val east = listOf("Carolina Hurricanes", "Montreal Canadiens", "Tampa Bay Lightning", "Washington Capitals", "Toronto Maple Leafs", "New Jersey Devils")
        val west = listOf("Colorado Avalanche", "Dallas Stars", "Minnesota Wild", "Vegas Golden Knights", "Winnipeg Jets", "Edmonton Oilers")
        return listOf("Eastern Conference" to east, "Western Conference" to west).flatMap { (g, teams) ->
            teams.mapIndexed { i, t -> StandingRow(i + 1, t, null, g, 36, 24 - i * 2, 4, 8 + i * 2, 40 - i * 9, 52 - i * 4, null) }
        }
    }
    private fun lgState(noSpoiler: Boolean = false, selected: String = "nhl") = LeaguesState(
        noSpoiler = noSpoiler, selected = selected, status = LeagueStatus.OK,
        matches = if (selected == "ufc") listOf(card, gala) else listOf(game, lonely, evening, later), table = if (selected == "ufc") null else rows(),
        liveAll = mapOf("nhl" to listOf(game, lonely), "ufc" to listOf(card)), allMatches = listOf(game, card, lonely, evening, later),
    )

    private fun capture(file: String, light: Boolean = false, touch: Boolean = false, content: @Composable () -> Unit) {
        I18n.init(ApplicationProvider.getApplicationContext())
        Ux.themeLight = light
        rule.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.French), LocalStrings provides stringsFor(AppLang.French), LocalTouch provides touch) {
                val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
                androidx.compose.runtime.SideEffect { inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
                Box(Modifier.fillMaxSize().background(Ux.Bg)) { content() }
            }
        }
        rule.waitForIdle()
        rule.onRoot().performKeyInput { pressKey(Key.ShiftLeft) }
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File(outDir, file).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("Sport capture : ${File(outDir, file).absolutePath} (${bmp.width}x${bmp.height})")
    }

    @Composable private fun home(hub: HubState, touch: Boolean) {
        val D = LocalDs.current
        val clock = remember { mutableLongStateOf(now) }
        if (touch) SportTouchContent(st(), D, clock, emptySet(), {}, {}, {}, {}, hub = hub)
        else SportTvContent(st(), D, clock, emptySet(), {}, {}, {}, {}, hub = hub)
    }

    private fun shown(text: String, substring: Boolean = false) = rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    @Test fun accueil_tv_ligueChoisie_scoreEtClassement() {
        capture("sport-hub-tv.png") { home(HubState(lg = lgState(), all = false), false) }
        assertTrue(shown("Montreal Canadiens"))
        assertTrue(shown("Classement complet"))
        assertTrue(shown("3e · 5:23"))
        assertTrue(shown("Association de l'Ouest"))
        assertTrue(!shown("Mes ligues"))
        assertEquals(1920, rule.onRoot().captureToImage().width)
    }

    @Test fun accueil_tv_tout_sansSpoiler_scoreMasque() {
        capture("sport-hub-tv-all-nospoiler.png") { home(HubState(lg = lgState(noSpoiler = true), all = true), false) }
        assertTrue(shown("UFC 323", substring = true))
        assertTrue(shown("Afficher les résultats"))
    }

    @Test fun accueil_tv_ufc_sansClassement() {
        capture("sport-hub-tv-ufc.png") { home(HubState(lg = lgState(selected = "ufc"), all = false), false) }
        assertTrue(shown("UFC 323", substring = true))
        assertTrue(!shown("Classement complet"))
    }

    @Test fun accueil_tv_clair() { capture("sport-hub-tv-light.png", light = true) { home(HubState(lg = lgState(), all = false), false) } }

    @Test fun accueil_telephone_uneColonne() {
        capture("sport-hub-phone.png", touch = true) { home(HubState(lg = lgState(), all = true), true) }
        assertTrue(shown("Montreal Canadiens"))
    }

    /** Une émission de hockey en cours n'est pas un match : elle n'apparaît pas ; chaque match montre ses chaînes. */
    @Test fun accueil_tv_tout_seulementDesMatchs() {
        capture("sport-hub-tv-all.png") { home(HubState(lg = lgState(), all = true), false) }
        assertTrue(shown("Stade 1 · 4K"))
        assertTrue(shown("Toronto Maple Leafs – Ottawa Senators"))
        assertTrue(!shown("carte principale", substring = true))
    }

    @Test fun rangeeAccueil_unMatchParCarte() {
        val cards = com.ultratv.tv.nativeapp.data.sport.SportHubLogic.onlyMatches(
            com.ultratv.tv.nativeapp.data.sport.SportHubLogic.liveCards(null, null, null, emptyList(), st().live, all, st().alsoOn, now, lgState().liveAll) { "" }, emptySet(),
        )
        assertEquals(3, cards.size)
        capture("sport-accueil-rangee.png") {
            Box(Modifier.padding(start = 40.dp, top = 40.dp)) { SportHomeRow(HomeMatches(cards), Modifier, androidx.compose.foundation.layout.PaddingValues(), {}, {}) }
        }
        assertTrue(shown("Sport en direct"))
    }

    private fun stat(key: String, h: Int, a: Int) = StatItem(key, h, a)
    private val sheet = MatchSheet(
        game, "Centre Bell",
        listOf(
            TimelineItem("goal", null, false, null, "David Pastrnak", "Charlie McAvoy, Elias Lindholm", "hk|p|1", "6:12"),
            TimelineItem("goal", null, true, null, "Cole Caufield", "Nick Suzuki", "hk|p|2", "3:40"),
            TimelineItem("goal", null, true, null, "Juraj Slafkovsky", null, "hk|p|3", "11:05"),
        ),
        listOf(
            stat(StatKeys.SHOTS, 31, 25), StatItem(StatKeys.POWER_PLAY, 1, 0, "1/3", "0/2"), stat(StatKeys.FACEOFFS, 28, 27), stat(StatKeys.HITS, 19, 22),
            stat(StatKeys.BLOCKED, 14, 9), stat(StatKeys.PIM, 6, 8), stat(StatKeys.TAKEAWAYS, 7, 4), stat(StatKeys.GIVEAWAYS, 11, 5),
        ),
        periods = listOf(PeriodScore("hk|p|1", 0, 1), PeriodScore("hk|p|2", 1, 0), PeriodScore("hk|p|3", 1, 0)),
    )

    @Test fun feuilleDeMatch_scoreAffiche_troisColonnes() {
        capture("sport-hub-match.png") {
            MatchSheetScreen(LocalDs.current, game, sheet, false, noSpoiler = false, revealed = false, channels = all.take(3), onReveal = {}, onPlay = {}, onClose = {}, league = "NHL")
        }
        assertTrue(shown("Cole Caufield"))
        assertTrue(shown("Stade 1", substring = true))
        assertTrue(shown("1/3"))
        assertTrue(shown("Revirements"))
    }

    /** Les boutons « Fiche » ne prennent pas le focus d'ouverture : OK lance la première chaîne ; BAS les atteint. */
    @Test fun feuilleDeMatch_boutonsEquipes_okLanceLaChaine_basOuvreLaFiche() {
        val played = mutableListOf<ChannelEntity>(); val teams = mutableListOf<Boolean>()
        capture("sport-hub-match-equipes.png") {
            MatchSheetScreen(LocalDs.current, game, sheet, false, noSpoiler = false, revealed = false, channels = all.take(1), onReveal = {}, onPlay = { played += it }, onClose = {}, league = "NHL", onTeam = { teams += it })
        }
        assertTrue(shown("Fiche : Montreal Canadiens"))
        rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf(all[0].channel), played)
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(1, teams.size)
    }

    @Test fun feuilleDeMatch_sansSpoiler_boutonAfficherLeScore() {
        capture("sport-hub-match-nospoiler.png") {
            MatchSheetScreen(LocalDs.current, game, sheet, false, noSpoiler = true, revealed = false, channels = all.take(3), onReveal = {}, onPlay = {}, onClose = {}, league = "NHL")
        }
        assertTrue(shown("Afficher le score"))
        assertTrue(!shown("Cole Caufield"))
    }

    @Test fun feuilleUfc_carteDesCombats() {
        val fights = MatchSheet(card, "T-Mobile Arena", emptyList(), emptyList(), bouts = listOf(
            Bout("Yair Rodriguez", "Steve Garcia", "Featherweight", null), Bout("Kevin Holland", "Randy Brown", "Welterweight", 0),
            Bout("Melquizael Costa", "Morgan Charriere", "Featherweight", 1),
        ))
        capture("sport-hub-ufc-feuille.png") {
            MatchSheetScreen(LocalDs.current, card, fights, false, noSpoiler = false, revealed = false, channels = listOf(all[3]), onReveal = {}, onPlay = {}, onClose = {}, league = "UFC")
        }
        assertTrue(shown("Yair Rodriguez"))
        assertTrue(shown("Carte des combats"))
        assertTrue(!shown("Statistiques"))
    }

    @Test fun feuilleProgramme_sansScore_choixDeLaChaine() {
        val cm = com.ultratv.tv.nativeapp.data.sport.LiveCardModel(
            "g1", "Qualifications de la CAN", null, "RD Congo", "Sierra Leone", "Football : Qualifications de la CAN | RD Congo / Sierra Leone",
            null, null, null, listOf(all[0], all[1], all[2]), 0.5f,
        )
        capture("sport-hub-programme.png") {
            MatchSheetScreen(
                LocalDs.current, com.ultratv.tv.nativeapp.data.sport.SportHubLogic.guideMatch(cm), null, false, noSpoiler = false, revealed = false,
                channels = cm.channels, onReveal = {}, onPlay = {}, onClose = {}, league = cm.league, programme = cm.channels.first(),
            )
        }
        assertTrue(rule.onAllNodesWithText("RD Congo").fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("n° 312", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun classementComplet_parConference() {
        capture("sport-hub-standings.png") {
            StandingsScreen(LocalDs.current, lgState(), LeagueActions {}, onClose = {})
        }
        assertTrue(shown("Association de l'Est"))
        assertTrue(shown("DP"))
        assertTrue(!shown("Journée", substring = true))
    }

    @Test fun monEquipe_carteAccueil_et_selecteur() {
        val team = com.ultratv.tv.nativeapp.data.sport.FavoriteTeam("nhl", "Montreal Canadiens")
        val rds = channel(7, 40, "RDS HD", 3)
        val next = LeagueMatch("es-nhl-5", now + min(52), null, "Seattle Kraken", "Montreal Canadiens", null, null, null, null, MatchState.PRE, null, null)
        val last = LeagueMatch("es-nhl-3", now - min(24 * 60), null, "Montreal Canadiens", "Ottawa Senators", null, null, 5, 1, MatchState.POST, null, null)
        val e = entry(rds, "LNH : Kraken - Canadiens", now + min(50), now + min(200))
        val row = StandingRow(4, "Montreal Canadiens", null, "Eastern Conference", 30, 18, 3, 9, null, 39, null)
        val s = com.ultratv.tv.nativeapp.data.sport.MyTeamSummary(team, null, null, next, last, row, 16, "WLWWL")
        capture("sport-mon-equipe-accueil.png") {
            Box(Modifier.padding(start = 40.dp, top = 40.dp)) {
                MyTeamCard(s, false, listOf(e), now, {}, {})
            }
        }
    }

    @Test fun monEquipe_selecteur() {
        val team = com.ultratv.tv.nativeapp.data.sport.FavoriteTeam("nhl", "Montreal Canadiens")
        val teams = listOf("Anaheim Ducks", "Boston Bruins", "Buffalo Sabres", "Calgary Flames", "Montreal Canadiens", "Ottawa Senators", "Toronto Maple Leafs", "Vancouver Canucks").map { it to null as String? }
        capture("sport-mon-equipe-selecteur.png") {
            MyTeamPicker(LocalDs.current, com.ultratv.tv.nativeapp.data.sport.LeagueCatalog.shown.filter { it.key != "ufc" }, team, "nhl" to teams, {}, {}, {})
        }
    }

    @Test fun monEquipe_selecteur_alerte() {
        val team = com.ultratv.tv.nativeapp.data.sport.FavoriteTeam("nhl", "Montreal Canadiens")
        val teams = listOf("Boston Bruins", "Montreal Canadiens", "Ottawa Senators", "Toronto Maple Leafs").map { it to null as String? }
        capture("sport-mon-equipe-selecteur-alerte.png") {
            MyTeamPicker(LocalDs.current, com.ultratv.tv.nativeapp.data.sport.LeagueCatalog.shown.filter { it.key != "ufc" }, team, "nhl" to teams, {}, {}, {}, alertOn = false, onAlert = {})
        }
    }

    // ───────────── résultats et fiche d'équipe ─────────────

    // L'écran retient les résultats d'hier et d'aujourd'hui d'après l'horloge RÉELLE (pas [now], fixé à 21 h 08) :
    // 5 h et 10 h plus tôt y sont toujours, quels que soient l'heure et le fuseau de la machine.
    private val real = System.currentTimeMillis()
    private val finished = LeagueMatch("es-nhl-20", real - min(5 * 60), null, "Montreal Canadiens", "Toronto Maple Leafs", null, null, 4, 3, MatchState.POST, "hk|end|so", null)
    private val beaten = LeagueMatch("es-nhl-21", real - min(10 * 60), null, "Ottawa Senators", "Boston Bruins", null, null, 1, 5, MatchState.POST, null, null)

    private fun withResults(noSpoiler: Boolean) = HubState(lg = lgState(noSpoiler).copy(allMatches = listOf(game, card, lonely, later, finished, beaten)), all = true, resultsOpen = true)

    @Test fun accueil_tv_resultats() {
        capture("sport-hub-tv-results.png") { home(withResults(false), false) }
        assertTrue(shown("Résultats (2)"))
        assertTrue(shown("4 – 3"))
    }

    @Test fun accueil_tv_resultats_sansSpoiler() {
        capture("sport-hub-tv-results-nospoiler.png") { home(withResults(true), false) }
        assertTrue(!shown("4 – 3"))
    }

    private fun teamState() = TeamState(
        "Montreal Canadiens", row = StandingRow(2, "Montreal Canadiens", null, "Eastern Conference", 40, 20, 8, 12, -2, 48, null, "10"),
        sheet = com.ultratv.tv.nativeapp.data.sport.TeamSheet(
            20, 12, 8, 48, 40, com.ultratv.tv.nativeapp.data.sport.SplitRecord(9, 8, 4), com.ultratv.tv.nativeapp.data.sport.SplitRecord(11, 4, 4), 2, 5,
            2.925, 2.975, 27.0, 27.4, 16.4, 78.4, 53.2, 89.6,
        ),
        loadingSheet = false, games = com.ultratv.tv.nativeapp.data.sport.TeamGames(listOf(finished, beaten), listOf(later)), loadingGames = false,
    )

    @Composable private fun team(noSpoiler: Boolean) =
        TeamSheetScreen(LocalDs.current, teamState(), noSpoiler, false, emptySet(), {}, {}, {}, nowMs = now)

    @Test fun ficheDEquipe_tv() {
        capture("sport-equipe-tv.png") { team(false) }
        assertTrue(shown("Montreal Canadiens"))
        assertTrue(shown("9-8-4"))
        assertTrue(shown("4 – 3"))
    }

    @Test fun ficheDEquipe_telephone() {
        capture("sport-equipe-phone.png", touch = true) { team(false) }
        assertTrue(shown("9-8-4"))
    }

    @Test fun ficheDEquipe_sansSpoiler() {
        capture("sport-equipe-tv-nospoiler.png") { team(true) }
        assertTrue(!shown("9-8-4"))
        assertTrue(!shown("4 – 3"))
        assertTrue(!shown("Rang", substring = true))
    }
}
