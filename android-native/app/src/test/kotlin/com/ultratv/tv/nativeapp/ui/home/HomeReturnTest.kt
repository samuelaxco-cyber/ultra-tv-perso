package com.ultratv.tv.nativeapp.ui.home

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.repo.ProviderRepository
import com.ultratv.tv.nativeapp.data.repo.SyncStatusBus
import com.ultratv.tv.nativeapp.data.sync.SyncCoordinator
import com.ultratv.tv.nativeapp.data.tmdb.TmdbKind
import com.ultratv.tv.nativeapp.i18n.AppLang
import com.ultratv.tv.nativeapp.i18n.I18n
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.LocalStrings
import com.ultratv.tv.nativeapp.i18n.designStringsFor
import com.ultratv.tv.nativeapp.i18n.stringsFor
import com.ultratv.tv.nativeapp.ui.catalog.PosterItem
import com.ultratv.tv.nativeapp.ui.common.ScreenFocusHost
import com.ultratv.tv.nativeapp.ui.mobile.LocalTouch
import com.ultratv.tv.nativeapp.ui.mobile.MobileHomeScreen
import com.ultratv.tv.nativeapp.ui.mobile.MobileHomeState
import com.ultratv.tv.nativeapp.ui.mobile.RefreshViewModel
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ouvrir un titre depuis l'accueil puis faire Retour : on retrouve la même rangée et la même affiche. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class HomeReturnTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private var list: androidx.compose.foundation.lazy.LazyListState? = null
    private var rows by mutableStateOf(rows())

    @Before fun texts() { I18n.init(ApplicationProvider.getApplicationContext()); HomeStaging.reset(); HomeFreshStart.consume() }

    private fun cards(row: String, base: Long, n: Int = 15) = (0L until n).map { i ->
        PosterCardUi("$row${base + i}", PosterItem(base + i, "$row $i", null, 2024, null), isShow = false, kind = TmdbKind.MOVIE)
    }

    private fun rows() = HomeRows(
        latestMovies = cards("Film", 100), latestSeries = cards("Serie", 200),
        topMovies = cards("Topfilm", 300), topSeries = cards("Topserie", 400),
        popular = cards("Populaire", 500), trending = cards("Tendance", 600),
    )

    private val hero = HeroItem(
        kind = HeroItem.Kind.MOVIE, id = 1, title = "Une", year = 2024, genre = null, rating = 7.8, backdrop = null, poster = null, plot = "Résumé", runtimeMin = 126,
    )

    private fun show(touch: Boolean) {
        rule.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.French), LocalStrings provides stringsFor(AppLang.French), LocalTouch provides touch) {
                if (!touch) {
                    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
                    androidx.compose.runtime.SideEffect { inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
                }
                nav = rememberNavController()
                NavHost(nav, "home") {
                    composable("home") { ScreenFocusHost { if (touch) Phone() else Tv() } }
                    composable("detail") { ScreenFocusHost { Box(Modifier.fillMaxSize().focusable()) { Text("FICHE") } } }
                }
            }
        }
        rule.waitForIdle()
    }

    @androidx.compose.runtime.Composable
    private fun Tv() {
        var done by rememberSaveable { mutableStateOf(false) }
        val clock = remember { mutableLongStateOf(0L) }
        val extras = remember { mutableStateOf(emptyMap<String, HeroExtras>()) }
        HomeTvContent(
            slot = HomeTopSlot.HERO, hero = hero, heroIndex = 0, heroCount = 1, heroExtras = extras, rows = rows, providerCount = 1, clock = clock,
            sportOn = false, sportLive = null, heroFocusDone = done, onHeroFocused = { done = true },
            playHistory = {}, openPoster = { nav.navigate("detail") }, playChannel = {}, onShortcut = {}, onGoSport = {}, onWatchHero = {}, onInfoHero = { nav.navigate("detail") },
            emptyTop = {}, sportRow = { _, _ -> }, homeLayout = HomeLayout.parse("", ""), listState = rememberLazyListState().also { list = it },
        )
    }

    /** TouchRefresh demande son ViewModel par hiltViewModel() : sans Hilt, on le range d'avance dans un magasin à part. */
    private val phoneOwner: ViewModelStoreOwner by lazy {
        val store = ViewModelStore()
        val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
        // Dépôt des sources jamais appelé ici (seulement par « tirer pour rafraîchir ») : instance vide, sans constructeur.
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val sources = unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, ProviderRepository::class.java) as ProviderRepository
        ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                RefreshViewModel(sources, SyncCoordinator(ApplicationProvider.getApplicationContext()), SyncStatusBus()) as T
        })[RefreshViewModel::class.java]
        owner
    }

    /** Activité factice que Hilt accepte : sa fabrique n'est jamais utilisée, le ViewModel est déjà dans le magasin. */
    class HiltStubActivity : androidx.activity.ComponentActivity(), dagger.hilt.internal.GeneratedComponentManager<Any> {
        private val component: Any by lazy {
            val entry = Class.forName("dagger.hilt.android.internal.lifecycle.HiltViewModelFactory\$ActivityCreatorEntryPoint")
            java.lang.reflect.Proxy.newProxyInstance(entry.classLoader, arrayOf(entry, dagger.hilt.internal.GeneratedComponent::class.java)) { _, method, _ ->
                if (java.util.Map::class.java.isAssignableFrom(method.returnType)) emptyMap<Any, Any>() else null
            }
        }
        override fun generatedComponent(): Any = component
    }

    private val hiltActivity by lazy { org.robolectric.Robolectric.buildActivity(HiltStubActivity::class.java).get() }

    @androidx.compose.runtime.Composable
    private fun Phone() = CompositionLocalProvider(LocalViewModelStoreOwner provides phoneOwner, LocalContext provides hiltActivity) {
        MobileHomeScreen(
            state = MobileHomeState(true, true, hero, rows, "S", 0xFFD91E2B.toInt()), syncPercent = { null }, onSearch = {}, onProfile = {}, onGoLive = {}, onGoSettings = {},
            onGoGuide = {}, onGoFavorites = {}, onPlay = { _, _ -> }, onPlayHistory = {}, onOpenHero = {}, onOpenMovie = { nav.navigate("detail") }, homeLayout = HomeLayout.parse("", ""),
        )
    }

    private fun press(key: Key, times: Int = 1) = repeat(times) { rule.onRoot().performKeyInput { pressKey(key) }; rule.waitForIdle() }

    /**
     * Identité stable de l'élément focalisé (les SemanticsConfiguration varient d'une instance à l'autre) : ses textes
     * (boutons, tuiles) et, pour une affiche, le titre « Nom · année » que seule l'affiche focalisée montre.
     */
    private fun focused(): String {
        fun texts(x: androidx.compose.ui.semantics.SemanticsNode): List<String> =
            x.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
                x.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + x.children.flatMap { texts(it) }
        val own = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().flatMap { texts(it) }
        val title = rule.onAllNodes(hasText(" · 2024", substring = true), useUnmergedTree = true).fetchSemanticsNodes().flatMap { texts(it) }
        return (own + title).joinToString("|")
    }

    private fun focusedRowCard(): String = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().firstOrNull()?.let { n ->
        val b = n.boundsInRoot; "${b.left.toInt()},${b.top.toInt()}"
    } ?: "aucun"

    private fun back() { rule.runOnUiThread { nav.popBackStack() }; rule.waitForIdle(); rule.mainClock.advanceTimeBy(3_000); rule.waitForIdle() }

    private fun openDeep(): String {
        press(Key.DirectionDown, 3); press(Key.DirectionRight, 7)
        rule.mainClock.advanceTimeBy(1_000); rule.waitForIdle()
        val before = focused() + " @" + focusedRowCard()
        println("AVANT $before liste=${list?.firstVisibleItemIndex}/${list?.firstVisibleItemScrollOffset}")
        press(Key.DirectionCenter)
        rule.onNodeWithText("FICHE").assertIsDisplayed()
        return before
    }

    @Test fun `tele - retour sur la meme affiche`() {
        show(touch = false)
        val before = openDeep()
        back()
        println("APRES ${focused()} @${focusedRowCard()} liste=${list?.firstVisibleItemIndex}/${list?.firstVisibleItemScrollOffset}")
        org.junit.Assert.assertEquals(before, focused() + " @" + focusedRowCard())
    }

    @Test fun `tele - une rangee est apparue au-dessus et la rangee a change d'ordre`() {
        show(touch = false)
        val before = openDeep()
        rule.runOnUiThread { rows = rows.copy(recommended = cards("Recommande", 700), latestSeries = rows.latestSeries.reversed(), latestMovies = rows.latestMovies.reversed(), popular = rows.popular.reversed(), trending = rows.trending.reversed(), topMovies = rows.topMovies.reversed(), topSeries = rows.topSeries.reversed()) }
        back()
        println("APRES ${focused()} @${focusedRowCard()} liste=${list?.firstVisibleItemIndex}/${list?.firstVisibleItemScrollOffset}")
        org.junit.Assert.assertEquals(before.substringBefore(" @"), focused())
    }

    @Test fun `telephone - retour a la meme hauteur et dans la meme rangee`() {
        show(touch = true)
        rule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToKey(HomeSectionId.LATEST_SERIES.name)
        rule.onNode(hasScrollToIndexAction() and androidx.compose.ui.test.hasAnyDescendant(hasText("Serie 0")) and androidx.compose.ui.test.hasAnyAncestor(hasScrollToIndexAction())).performScrollToKey("Serie209")
        rule.waitForIdle()
        fun at() = rule.onNodeWithText("Serie 9").fetchSemanticsNode().boundsInRoot
        val before = at()
        rule.runOnUiThread { nav.navigate("detail") }; rule.waitForIdle()
        back()
        rule.onNodeWithText("Serie 9").assertIsDisplayed()
        org.junit.Assert.assertEquals(before, at())
    }

    private fun leaveAndReturnSlowly(whileAway: () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { whileAway(); nav.popBackStack() }
        repeat(5) { rule.mainClock.advanceTimeByFrame() }
    }

    private fun settle() { rule.mainClock.autoAdvance = true; rule.mainClock.advanceTimeBy(3_000); rule.waitForIdle() }

    @Test fun `tele - retour par le menu = haut de page`() {
        show(touch = false)
        openDeep()
        rule.runOnUiThread { HomeFreshStart.mark() }
        back()
        org.junit.Assert.assertEquals(0 to 0, list!!.firstVisibleItemIndex to list!!.firstVisibleItemScrollOffset)
        org.junit.Assert.assertFalse(focused(), focused().contains("Tendance"))
    }

    @Test fun `tele - carte disparue = la voisine, meme place`() {
        show(touch = false)
        openDeep()
        rule.runOnUiThread { rows = rows.copy(trending = rows.trending.filterNot { it.item.title == "Tendance 7" }) }
        back()
        org.junit.Assert.assertTrue(focused(), focused().contains("Tendance 8 · 2024"))
    }

    @Test fun `tele - rangee disparue = la rangee qui a pris sa place`() {
        show(touch = false)
        openDeep()
        rule.runOnUiThread { rows = rows.copy(trending = emptyList()) }
        back()
        // Ordre : ... Top series, Tendance (partie), Populaire.
        org.junit.Assert.assertTrue(focused(), focused().contains("Populaire 7 · 2024"))
    }

    @Test fun `tele - un bouton du bandeau retrouve le focus`() {
        show(touch = false)
        press(Key.DirectionRight)
        val before = focused() + " @" + focusedRowCard()
        press(Key.DirectionCenter)
        rule.onNodeWithText("FICHE").assertIsDisplayed()
        back()
        org.junit.Assert.assertEquals(before, focused() + " @" + focusedRowCard())
    }

    @Test fun `tele - rangees arrivees en retard apres le retour`() {
        show(touch = false)
        val before = openDeep()
        val all = rows
        leaveAndReturnSlowly { rows = HomeRows() }
        rule.runOnUiThread { rows = all }
        settle()
        org.junit.Assert.assertEquals(before.substringBefore(" @"), focused())
        // À un pixel près : le chemin de défilement diffère (la page était repartie du haut), l'arrondi aussi.
        val (x, y) = before.substringAfter(" @").split(",").map { it.toInt() }
        val (x2, y2) = focusedRowCard().split(",").map { it.toInt() }
        org.junit.Assert.assertTrue("$x,$y -> $x2,$y2", kotlin.math.abs(x - x2) <= 2 && kotlin.math.abs(y - y2) <= 2)
    }

    @Test fun `tele - touche pressee pendant la restauration = pas de vol de focus`() {
        show(touch = false)
        openDeep()
        val all = rows
        leaveAndReturnSlowly { rows = HomeRows() }
        rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        val chosen = focused()
        rule.runOnUiThread { rows = all }
        settle()
        org.junit.Assert.assertEquals(chosen, focused())
        org.junit.Assert.assertFalse(focused(), focused().contains("Tendance"))
    }

    @Test fun `telephone - rangees vides pendant l'absence puis revenues`() {
        show(touch = true)
        rule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToKey(HomeSectionId.LATEST_SERIES.name)
        rule.onNode(hasScrollToIndexAction() and androidx.compose.ui.test.hasAnyDescendant(hasText("Serie 0")) and androidx.compose.ui.test.hasAnyAncestor(hasScrollToIndexAction())).performScrollToKey("Serie209")
        rule.waitForIdle()
        fun at() = rule.onNodeWithText("Serie 9").fetchSemanticsNode().boundsInRoot
        val before = at()
        val all = rows
        rule.runOnUiThread { nav.navigate("detail") }; rule.waitForIdle()
        leaveAndReturnSlowly { rows = HomeRows() }
        rule.runOnUiThread { rows = all }
        settle()
        rule.onNodeWithText("Serie 9").assertIsDisplayed()
        org.junit.Assert.assertEquals(before, at())
    }
}
