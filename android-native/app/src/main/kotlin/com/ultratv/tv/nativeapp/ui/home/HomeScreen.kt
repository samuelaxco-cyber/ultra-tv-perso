package com.ultratv.tv.nativeapp.ui.home

import com.ultratv.tv.nativeapp.ui.design.designT
import com.ultratv.tv.nativeapp.ui.common.RowBleed
import com.ultratv.tv.nativeapp.ui.common.rowBleedStart
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import kotlinx.coroutines.launch
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.ultratv.tv.nativeapp.i18n.heroNextPage
import com.ultratv.tv.nativeapp.i18n.heroPrevPage
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ultratv.tv.nativeapp.ui.design.Text
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.WatchHistoryEntity
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.cardPhone
import com.ultratv.tv.nativeapp.i18n.homeChannelsCount
import com.ultratv.tv.nativeapp.i18n.homeFavoritesCount
import com.ultratv.tv.nativeapp.i18n.homeGuideSubtitle
import com.ultratv.tv.nativeapp.i18n.homeLiveNow
import com.ultratv.tv.nativeapp.i18n.homeMoreInfo
import com.ultratv.tv.nativeapp.i18n.homeMoviesCount
import com.ultratv.tv.nativeapp.i18n.homeSeriesCount
import com.ultratv.tv.nativeapp.i18n.homeTop10
import com.ultratv.tv.nativeapp.i18n.extNewEpisodes
import com.ultratv.tv.nativeapp.i18n.locale
import com.ultratv.tv.nativeapp.i18n.LocalStrings
import com.ultratv.tv.nativeapp.i18n.traktPopular
import com.ultratv.tv.nativeapp.i18n.traktListTitle
import com.ultratv.tv.nativeapp.i18n.traktUpNext
import com.ultratv.tv.nativeapp.i18n.traktRecommended
import com.ultratv.tv.nativeapp.i18n.traktTrending
import com.ultratv.tv.nativeapp.i18n.traktAvailable
import com.ultratv.tv.nativeapp.i18n.traktWatchlist
import kotlinx.coroutines.flow.first
import com.ultratv.tv.nativeapp.i18n.rowMenuRemove
import com.ultratv.tv.nativeapp.ui.common.EpgClock
import com.ultratv.tv.nativeapp.ui.common.RequestInitialFocus
import com.ultratv.tv.nativeapp.ui.common.design
import com.ultratv.tv.nativeapp.ui.design.BackdropImage
import com.ultratv.tv.nativeapp.ui.design.DIcon
import com.ultratv.tv.nativeapp.ui.design.FocusSurface
import com.ultratv.tv.nativeapp.ui.design.Icons
import com.ultratv.tv.nativeapp.ui.design.LiveBadge
import com.ultratv.tv.nativeapp.ui.design.LogoBox
import com.ultratv.tv.nativeapp.ui.design.Manrope
import com.ultratv.tv.nativeapp.ui.design.PillButton
import com.ultratv.tv.nativeapp.ui.design.PosterImage
import com.ultratv.tv.nativeapp.ui.design.ProgressLine
import com.ultratv.tv.nativeapp.ui.design.SectionTitle
import com.ultratv.tv.nativeapp.ui.design.Sora
import com.ultratv.tv.nativeapp.ui.design.ThumbImage
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.design.spx
import com.ultratv.tv.nativeapp.i18n.featuredBadge
import com.ultratv.tv.nativeapp.i18n.greetAfternoon
import com.ultratv.tv.nativeapp.i18n.greetEvening
import com.ultratv.tv.nativeapp.i18n.greetMorning
import com.ultratv.tv.nativeapp.i18n.sourcesCount
import com.ultratv.tv.nativeapp.i18n.sportLiveCount
import com.ultratv.tv.nativeapp.i18n.sportLiveNow
import com.ultratv.tv.nativeapp.i18n.sportNav
import com.ultratv.tv.nativeapp.ui.common.rememberEpgClock

/**
 * Accueil (maquette Accueil.dc.html) : hero « À la une » de 440 px, rails « Reprendre la lecture »
 * (cartes 16:9 avec progression) et « Chaînes favorites ». Aucune donnée factice : tout vient de la
 * source ; une métadonnée absente est masquée. Chaque image occupe un cadre fixe.
 *
 * Colonne PARESSEUSE (LazyColumn, une entrée par rangée avec clé et contentType) : seules les rangées visibles
 * sont composées. Avant, une Column + verticalScroll composait et mesurait d'un coup le hero et les huit rangées
 * (≈ 60 cartes avec image) à la première image puis à chaque émission de données — images de plus d'une seconde
 * sur les box modestes. Les rangées arrivent toutes prêtes du ViewModel ([HomeRows], immuable, construite hors du
 * fil principal) : la composition ne fabrique plus de listes ni ne nettoie de titres.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onGoLive: () -> Unit,
    onGoMovies: () -> Unit,
    onGoSeries: () -> Unit,
    onGoSettings: () -> Unit,
    onGoCloud: () -> Unit = {},
    onGoPhone: () -> Unit = {},
    onGoGuide: () -> Unit = {},
    onGoSport: () -> Unit = {},
    onGoSearch: () -> Unit = {},
    onGoFavorites: () -> Unit = {},
    onPlay: (url: String, title: String) -> Unit = { _, _ -> },
    onOpenMovie: (Long) -> Unit = {},
    onOpenSeries: (Long) -> Unit = {},
    vm: HomeViewModel = hiltViewModel(),
) {
    val D = LocalDs.current
    val providers by vm.providers.collectAsStateWithLifecycle()
    val loaded by vm.providersLoaded.collectAsStateWithLifecycle()
    val heroAnim = com.ultratv.tv.nativeapp.ui.design.LocalAnimations.current
    // Défilement de « À la une » seulement au niveau d'animation complet : le ViewModel ne prépare alors qu'un titre sinon.
    vm.setHeroRotating(heroAnim.autoHero)
    val heroes by vm.heroes.collectAsStateWithLifecycle()
    // « À la une » qui défile toutes les 7 s (sans focus volé : seul le contenu change, OK ouvre le titre affiché).
    var heroIdx by rememberSaveable { mutableStateOf(0) }
    // Le bandeau tourne même quand le focus y est (à l'ouverture, il est sur « Regarder » : il ne tournait donc jamais sur la
    // TV). Chaque touche faite dans le bandeau redonne un temps d'affichage complet au titre montré. Horloge hors de
    // l'état Compose : une touche ne recompose pas l'accueil.
    val heroClock = remember { HeroClock() }
    val listState = rememberLazyListState()
    LaunchedEffect(heroes.size, heroAnim.autoHero) {
        if (heroes.size < 2 || !heroAnim.autoHero) return@LaunchedEffect
        heroClock.touch(android.os.SystemClock.uptimeMillis())
        while (true) {
            val left = heroClock.leftMs(android.os.SystemClock.uptimeMillis())
            if (left > 0) { kotlinx.coroutines.delay(left); continue }
            // Bloc « À la une » sorti de l'écran (défilement vers les rangées) : il ne tourne plus — chaque changement
            // recomposait tout l'accueil et décodait une grande image (saccades sur Fire Stick).
            if (listState.firstVisibleItemIndex == 0) heroIdx = heroStep(heroIdx, heroes.size, 1)
            heroClock.touch(android.os.SystemClock.uptimeMillis())
        }
    }
    LaunchedEffect(vm) { androidx.compose.runtime.snapshotFlow { heroIdx }.collect { vm.setHeroShown(it) } }
    val heroCountNow = heroes.size
    val touchHero: () -> Unit = remember { { heroClock.touch(android.os.SystemClock.uptimeMillis()) } }
    val stepHero: (Int) -> Unit = remember(heroCountNow) { { d -> if (heroCountNow > 1) { heroIdx = heroStep(heroIdx, heroCountNow, d); touchHero() } } }
    // Notes IMDb / RT et synopsis de repli : State NON déballé ici, lu seulement par les pastilles et le synopsis du hero.
    val heroExtras = vm.heroExtras.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    // Premières rangées à l'écran : feu vert aux tâches de fond du démarrage (voir StartupNav.homeReady).
    val drawn = rows.resume.isNotEmpty() || rows.latestMovies.isNotEmpty() || rows.channels.isNotEmpty()
    LaunchedEffect(drawn) { if (drawn) { androidx.compose.runtime.withFrameNanos { }; com.ultratv.tv.nativeapp.StartupNav.homeReady.value = true } }
    // Lecture DIFFÉRÉE : seul l'encart de chargement lit le pourcentage (State non déballé ici), l'écran entier
    // n'est plus recomposé à chaque pour-cent de synchro.
    val syncPct = vm.syncPercent.collectAsStateWithLifecycle()
    val isSyncing by vm.isSyncing.collectAsStateWithLifecycle()
    // Retour au premier plan : relecture de la bibliothèque Trakt si elle a plus d'une minute (sinon sans effet).
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_START) vm.refreshTrakt() }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // Classements par notes (et Trakt) : relus au retour sur l'accueil, puis régulièrement tant qu'il est à l'écran.
    LaunchedEffect(lifecycleOwner, vm) { lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { vm.keepFresh() } }
    // Disposition des rangées (MÊME préférence que Réglages › Affichage › Rangées de l'accueil) : menu d'une rangée.
    val appVm: com.ultratv.tv.nativeapp.ui.AppViewModel = hiltViewModel()
    val appPrefs by appVm.prefs.collectAsStateWithLifecycle()
    val homeLayout = remember(appPrefs.homeOrder, appPrefs.homeHidden) { HomeLayout.parse(appPrefs.homeOrder, appPrefs.homeHidden) }
    val saveLayout: (HomeLayout) -> Unit = remember(appVm) { { l -> appVm.setHomeLayout(l) } }
    val dataState: com.ultratv.tv.nativeapp.ui.common.DataStateViewModel = hiltViewModel()
    val failure by dataState.failure.collectAsStateWithLifecycle()

    // Actions hissées : une seule instance par écran, pas une nouvelle lambda par carte à chaque recomposition.
    val playHistory: (WatchHistoryEntity) -> Unit = remember(vm, onPlay) { { e -> vm.playFromHistory(e); onPlay(e.streamUrl, e.title) } }
    val removeHistory: (WatchHistoryEntity) -> Unit = remember(vm) { { e -> vm.dismiss(e) } }
    val openHero: (HeroItem) -> Unit = remember(onOpenMovie, onOpenSeries) { { h -> if (h.kind == HeroItem.Kind.SERIES) onOpenSeries(h.id) else onOpenMovie(h.id) } }
    val openPoster: (PosterCardUi) -> Unit = remember(onOpenMovie, onOpenSeries) { { p -> if (p.isShow) onOpenSeries(p.item.id) else onOpenMovie(p.item.id) } }
    val playChannel: (ChannelEntity) -> Unit = remember(vm, onPlay) { { c -> vm.playChannel(c) { onPlay(c.streamUrl, c.title) } } }
    // « Regarder » : film → lecture directe ; série → fiche (l'épisode à reprendre y est choisi).
    val watchHero: (HeroItem) -> Unit = remember(vm, onPlay, openHero) { { h -> val u = h.streamUrl; if (u != null) { vm.playHero(h); onPlay(u, h.title) } else openHero(h) } }
    val onShortcut: (ShortcutId) -> Unit = remember(onGoLive, onGoMovies, onGoSeries, onGoFavorites, onGoGuide) {
        { id -> when (id) { ShortcutId.LIVE -> onGoLive(); ShortcutId.MOVIES -> onGoMovies(); ShortcutId.SERIES -> onGoSeries(); ShortcutId.FAVORITES -> onGoFavorites(); ShortcutId.GUIDE -> onGoGuide() } }
    }

    if (com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current) {
        val hero = if (heroes.isEmpty()) null else heroes[heroIdx % heroes.size]
        val profileVm: com.ultratv.tv.nativeapp.ui.profile.ProfileViewModel = hiltViewModel()
        val prof by profileVm.current.collectAsStateWithLifecycle()
        // « Mon équipe » au téléphone aussi : l'équipe se choisit par appareil (Sport › Mon équipe), comme sur la télé.
        val mobileTeamSet = if (com.ultratv.tv.nativeapp.ui.sport.LocalSportEnabled.current) {
            val teamVm: com.ultratv.tv.nativeapp.ui.sport.MyTeamViewModel = hiltViewModel()
            val team by teamVm.team.collectAsStateWithLifecycle()
            team != null
        } else false
        com.ultratv.tv.nativeapp.ui.mobile.MobileHomeScreen(
            state = com.ultratv.tv.nativeapp.ui.mobile.MobileHomeState(loaded, providers.isNotEmpty(), hero, rows, prof?.initial ?: "K", prof?.color ?: 0xFFD91E2B.toInt(), heroIndex = heroIdx % heroes.size.coerceAtLeast(1), heroCount = heroes.size),
            onHeroStep = stepHero, homeLayout = homeLayout, onHomeLayout = saveLayout,
            syncPercent = { syncPct.value },
            onOpenMovie = onOpenMovie, onOpenSeries = onOpenSeries,
            onSearch = onGoSearch, onProfile = { profileVm.requestSwitch() }, onGoLive = onGoLive, onGoSettings = onGoSettings, onGoGuide = onGoGuide, onGoFavorites = onGoFavorites, onShortcut = onShortcut,
            onPlay = onPlay, onPlayHistory = playHistory, onOpenHero = openHero, onRemoveHistory = removeHistory,
            teamRow = if (mobileTeamSet) ({ com.ultratv.tv.nativeapp.ui.sport.MyTeamHomeSection(playChannel, onGoSport) }) else null,
        )
        return
    }

    // Titre affiché : lu par le bandeau seulement (voir [HomeTvContent]). Lu ici, chaque changement de titre recomposait
    // tout l'accueil, rangées comprises.
    val h = heroes.firstOrNull()
    val heroAt: () -> Pair<HeroItem, Int>? = remember(heroes) { { if (heroes.isEmpty()) null else (heroIdx % heroes.size).let { heroes[it] to it } } }
    val f = failure
    val slot = remember(h != null, loaded, providers, f != null, isSyncing) {
        homeTopSlot(h != null, loaded, providers.map { it.kind }, com.ultratv.tv.nativeapp.ui.settings.SUPPORTED_KINDS, f != null, isSyncing)
    }
    // Focus initial sur « Regarder » UNE fois par visite de l'accueil (état sauvegardé dans l'entrée de navigation) :
    // au retour d'une fiche ou du lecteur, le hero recomposé ne vole plus le focus que ScreenFocusHost (focusRestorer)
    // rend à la carte quittée.
    var heroFocusDone by rememberSaveable { mutableStateOf(false) }
    val onHeroFocused = remember { { heroFocusDone = true } }
    val clock = rememberEpgClock()
    val sportOn = com.ultratv.tv.nativeapp.ui.sport.LocalSportEnabled.current
    // Nombre de directs de sport (tuile « Sport » des raccourcis) : même ViewModel que la rangée « Sport en direct ».
    val sportLive: Int? = if (sportOn) {
        val sportVm: com.ultratv.tv.nativeapp.ui.sport.SportViewModel = hiltViewModel()
        val sportState by sportVm.state.collectAsStateWithLifecycle()
        sportState.live.size
    } else null
    // Équipe préférée (espace Sport › « Mon équipe ») : carte juste sous « À la une ».
    val myTeamSet = if (sportOn) {
        val teamVm: com.ultratv.tv.nativeapp.ui.sport.MyTeamViewModel = hiltViewModel()
        val team by teamVm.team.collectAsStateWithLifecycle()
        team != null
    } else false

    // Premier accueil du processus, liste tout en haut : composé par étapes. Au retour d'une fiche, tout d'un coup
    // (défilement et focus à restaurer). Lecture sans observation : un défilement ne recompose pas l'écran.
    val stagedStart = remember {
        HomeStaging.takeFirstDisplay(
            androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 },
        )
    }

    HomeTvContent(
        stagedStart = stagedStart,
        slot = slot, hero = h, heroIndex = 0, heroAt = heroAt, heroCount = heroes.size, heroExtras = heroExtras,
        rows = rows, providerCount = providers.size, clock = clock, sportOn = sportOn, sportLive = sportLive,
        heroFocusDone = heroFocusDone, onHeroFocused = onHeroFocused,
        playHistory = playHistory, openPoster = openPoster, playChannel = playChannel, onShortcut = onShortcut, onGoSport = onGoSport,
        onWatchHero = watchHero, onInfoHero = openHero, onHeroStep = stepHero, onHeroActivity = touchHero,
        homeLayout = homeLayout, onHomeLayout = saveLayout, listState = listState, onRemoveHistory = removeHistory,
        emptyTop = {
            when (slot) {
                HomeTopSlot.NO_SOURCE -> EmptyCard(D.homeNoSource, D.syncCloudHint, D.addSource, onGoSettings, D.cardCloud, onGoCloud, action3 = D.cardPhone, onAction3 = onGoPhone)
                // Sources héritées non prises en charge seulement (ex. Stalker, retiré en 1.1.1) : rien ne se chargera, on le dit.
                HomeTopSlot.UNSUPPORTED -> EmptyCard(D.unsupportedSource, D.unsupportedSourceHint, D.openSourceSettings, onGoSettings, takeFocus = false)
                // Source en erreur : message lisible, bouton explicite, aucun focus d'office (l'utilisateur reste sur le rail : « Accueil » n'ouvre pas les Réglages).
                HomeTopSlot.FAILURE -> if (f != null) EmptyCard(
                    LocalStrings.current.sync.messageFor(f.kind), D.sourceErrorBody(f.provider), D.openSourceSettings, onGoSettings,
                    action2 = D.retry, onAction2 = { dataState.retry(f.providerId) }, takeFocus = false,
                )
                HomeTopSlot.LOADING -> LoadingCard(D.homeEmpty) { syncPct.value }
                else -> Unit
            }
        },
        sportRow = { rowModifier, padding -> com.ultratv.tv.nativeapp.ui.sport.SportHomeSection(rowModifier, padding, playChannel, onGoSport) },
        teamRow = if (myTeamSet) ({ com.ultratv.tv.nativeapp.ui.sport.MyTeamHomeSection(playChannel, onGoSport) }) else null,
    )
}

/**
 * Accueil TV sans ViewModel (rendu testable) : en-tête (salutation, sources, heure), « À la une » + raccourcis, puis les
 * rangées. Les rangées arrivent toutes prêtes ([HomeRows]) ; [emptyTop] dessine l'encart des états sans « À la une »
 * (aucune source, erreur, chargement) et [sportRow] la rangée « Sport en direct » quand la rubrique est activée.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun HomeTvContent(
    slot: HomeTopSlot, hero: HeroItem?, heroIndex: Int, heroCount: Int, heroExtras: State<Map<String, HeroExtras>>,
    rows: HomeRows, providerCount: Int, clock: State<Long>, sportOn: Boolean, sportLive: Int?,
    heroFocusDone: Boolean, onHeroFocused: () -> Unit,
    playHistory: (WatchHistoryEntity) -> Unit, openPoster: (PosterCardUi) -> Unit, playChannel: (ChannelEntity) -> Unit,
    onShortcut: (ShortcutId) -> Unit, onGoSport: () -> Unit,
    onWatchHero: (HeroItem) -> Unit, onInfoHero: (HeroItem) -> Unit,
    emptyTop: @Composable () -> Unit,
    sportRow: @Composable (Modifier, PaddingValues) -> Unit,
    onHeroStep: (Int) -> Unit = {},
    /** Touche ou arrivée du focus dans le bandeau : le titre montré repart pour un temps complet. */
    onHeroActivity: () -> Unit = {},
    /** Disposition des rangées ; null = pas de menu de rangée (rendus de test). */
    homeLayout: HomeLayout? = null,
    onHomeLayout: (HomeLayout) -> Unit = {},
    /** État de défilement de l'accueil (hissé : la rotation de « À la une » s'arrête quand le bloc est sorti de l'écran). */
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    /** Carte « Mon équipe » (rubrique Sport, équipe choisie), juste sous l'en-tête ; null = aucune. */
    teamRow: (@Composable () -> Unit)? = null,
    /** Titre affiché et son rang, lus DANS le bandeau (défilement automatique sans recomposer l'accueil) ; null = [hero] / [heroIndex]. */
    heroAt: (() -> Pair<HeroItem, Int>?)? = null,
    /** « Retirer » de « Continuer à regarder » et des dernières chaînes (menu de la rangée) ; null = entrée absente. */
    onRemoveHistory: ((WatchHistoryEntity) -> Unit)? = null,
    /** Première image allégée puis une étape par image dessinée (voir [HomeStaging]). */
    stagedStart: Boolean = false,
    /** Carte à retrouver au retour d'une fiche ou du lecteur. */
    focusMemory: HomeFocusRestore = rememberHomeFocusRestore(listState),
) {
    val D = LocalDs.current
    // Pivot VERTICAL seulement (haut de l'élément focalisé à 30 % de l'écran, comme le pivot TV de Compose) ; les
    // rangées horizontales gardent le comportement hérité, rétabli dans chaque entrée.
    val inheritedSpec = LocalBringIntoViewSpec.current
    // Retour sur « Regarder » / « Plus d'infos » depuis une rangée : la liste remonte en haut (le hero est le premier élément).
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val animsOff = com.ultratv.tv.nativeapp.ui.design.LocalAnimations.current.off
    val scrollTop: () -> Unit = remember(listState, scope, animsOff) {
        {
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) scope.launch {
                if (animsOff) listState.scrollToItem(0) else listState.animateScrollToItem(0)
            }
        }
    }
    // Focus dans le bloc du haut (« À la une », raccourcis) : la liste doit montrer l'en-tête (salutation, heure). Le
    // défilement automatique vers l'élément focalisé s'arrête dès que le bouton est visible et annulait le retour en
    // haut lancé au même instant : on remonte donc APRÈS lui, dès que la liste est au repos et pas tout en haut.
    var topHasFocus by remember { mutableStateOf(false) }
    // Lu par le pivot hors composition (pendant le défilement) : drapeau simple, posé avant la demande de défilement.
    val topFocusFlag = remember { booleanArrayOf(false) }
    val pivotSpec = remember { HomePivotSpec { topFocusFlag[0] } }
    LaunchedEffect(topHasFocus, animsOff) {
        if (!topHasFocus) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow {
            !listState.isScrollInProgress && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
        }.collect { off -> if (off) { if (animsOff) listState.scrollToItem(0) else listState.animateScrollToItem(0) } }
    }
    // Raccourcis à côté de « À la une » (maquette) ; sans « À la une » ils gardent leur rangée à part.
    val embedShortcuts = slot == HomeTopSlot.HERO && hero != null && HomeSectionId.SHORTCUTS in rows.order
    val order = remember(rows, embedShortcuts) { if (embedShortcuts) rows.order.filter { it != HomeSectionId.SHORTCUTS } else rows.order }
    val sportAnchor = if (HomeSectionId.CHANNELS in order) HomeSectionId.CHANNELS else order.lastOrNull()
    var stage by remember { mutableStateOf(if (stagedStart) 0 else HomeStaging.LAST) }
    val stagingReady = HomeStaging.ready(slot, hero != null, rows.order)
    LaunchedEffect(stagingReady) {
        while (stagingReady && stage < HomeStaging.LAST) {
            androidx.compose.runtime.withFrameNanos { }
            stage++
        }
    }
    // Seules les entrées composées sont limitées : menu de rangée et « Sport en direct » voient la liste complète.
    val composed = if (stage >= HomeStaging.LAST) order else order.take(HomeStaging.rowsAllowed(stage, order.size))
    // Menu d'une rangée (appui long sur OK / touche Menu) : bloc visé, puis focus rendu à la rangée (même déplacée).
    val shownBlocks = remember(order) { movableShown(order) }
    var menuFor by remember { mutableStateOf<HomeBlock?>(null) }
    var refocus by remember { mutableStateOf<HomeBlock?>(null) }
    val rowFocus = remember { HashMap<HomeBlock, FocusRequester>() }
    // « Retirer » : carte visée au dernier déplacement (simple case, sans recomposition), puis carte en cours de retrait.
    val aimed = remember { arrayOfNulls<WatchHistoryEntity>(1) }
    val onAimHistory: (WatchHistoryEntity) -> Unit = remember { { e -> aimed[0] = e } }
    var removing by remember { mutableStateOf<Pair<HomeBlock, WatchHistoryEntity>?>(null) }
    val rowsNow by androidx.compose.runtime.rememberUpdatedState(rows)
    LaunchedEffect(removing) {
        val (b, gone) = removing ?: return@LaunchedEffect
        val before = shownBlocks
        // Le menu reste ouvert jusqu'à ce que la carte ait quitté la rangée : fermé avant, il rendait le focus à une carte
        // qui disparaissait aussitôt, et le focus se perdait.
        kotlinx.coroutines.withTimeoutOrNull(1_500) {
            androidx.compose.runtime.snapshotFlow { rowsNow }.first { r ->
                (if (b == HomeBlock.RESUME) r.resume else r.recentChannels).none { it.entry.kind == gone.kind && it.entry.remoteId == gone.remoteId && it.entry.providerId == gone.providerId }
            }
        }
        menuFor = null
        // Rangée vidée : le focus va à la suivante, à défaut à la précédente.
        val at = before.indexOf(b)
        refocus = if (movableShown(rowsNow.order).contains(b)) b else before.getOrNull(at + 1) ?: before.getOrNull(at - 1)
        removing = null
    }
    LaunchedEffect(refocus, order) {
        val b = refocus ?: return@LaunchedEffect
        val idx = order.indexOfFirst { it.block == b }
        if (idx >= 0) {
            listState.scrollToItem(idx + 1 + (if (teamRow != null) 1 else 0))   // + 1 : l'en-tête (« À la une »), + 1 : « Mon équipe »
            kotlinx.coroutines.delay(60)
            runCatching { rowFocus[b]?.requestFocus() }
        }
        refocus = null
    }
    val composedNames = remember(composed) { composed.map { it.name } }
    focusMemory.shown = composedNames
    val namesNow by androidx.compose.runtime.rememberUpdatedState(composedNames)
    val anchorNow by androidx.compose.runtime.rememberUpdatedState(if (sportOn) sportAnchor?.name else null)
    val hasTeam by androidx.compose.runtime.rememberUpdatedState(teamRow != null && HomeStaging.teamVisible(stage))
    LaunchedEffect(focusMemory) {
        restoreHomeFocus(
            focusMemory, listState,
            indexOf = { row ->
                val before = if (hasTeam) 2 else 1   // « À la une », puis « Mon équipe »
                when (row) {
                    HOME_TOP -> 0
                    HOME_TEAM -> 1.takeIf { hasTeam }
                    else -> namesNow.indexOf(if (row == HOME_SPORT) anchorNow else row).takeIf { it >= 0 }?.plus(before)
                }
            },
            rows = { namesNow },
        )
    }
    val sportTile = if (sportOn) SportTile(sportLive, onGoSport) else null
    val stats = remember(providerCount, rows.shortcuts, D) {
        val count = { id: ShortcutId -> rows.shortcuts.firstOrNull { it.id == id }?.count }
        buildList {
            if (providerCount > 0) add(D.sourcesCount(providerCount))
            count(ShortcutId.LIVE)?.let { add(D.homeChannelsCount(it, formatCount(it, D.locale))) }
            count(ShortcutId.MOVIES)?.let { add(D.homeMoviesCount(it, formatCount(it, D.locale))) }
            count(ShortcutId.SERIES)?.let { add(D.homeSeriesCount(it, formatCount(it, D.locale))) }
        }.joinToString(" · ")
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec, LocalHomeFocusRestore provides focusMemory) {
        LazyColumn(
            // Une touche pendant la restauration : l'utilisateur a la main, on ne déplacera plus son focus.
            Modifier.fillMaxSize().onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) focusMemory.stop(); false }
                .focusProperties { enter = { if (focusMemory.holds()) FocusRequester.Cancel else FocusRequester.Default } }.focusGroup(),
            state = listState,
            // Les rangées portent elles-mêmes leur marge gauche (elles débordent de RowBleed dans cette marge sans être rognées par la liste).
            contentPadding = PaddingValues(bottom = 54.design),
            verticalArrangement = Arrangement.spacedBy(30.design),
        ) {
            item(key = "top", contentType = slot.name) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides inheritedSpec) {
                    Column(Modifier.onFocusChanged { topFocusFlag[0] = it.hasFocus; topHasFocus = it.hasFocus }.padding(start = HomeStart, top = 44.design, end = 72.design), verticalArrangement = Arrangement.spacedBy(30.design)) {
                        HomeGreeting(clock, stats)
                        if (slot == HomeTopSlot.HERO) {
                            if (hero != null) Row(Modifier.fillMaxWidth().height(420.design), horizontalArrangement = Arrangement.spacedBy(28.design)) {
                                HeroNow(
                                    hero, heroIndex, heroAt, heroExtras, onWatch = onWatchHero, onInfo = onInfoHero, takeFocus = !heroFocusDone, onFocused = onHeroFocused, onFocusTop = scrollTop,
                                    count = heroCount, modifier = Modifier.weight(1f).fillMaxHeight(),
                                    onStep = onHeroStep, onActivity = onHeroActivity,
                                )
                                if (embedShortcuts) {
                                    val gridModifier = Modifier.width(420.design).fillMaxHeight()
                                    // Place réservée avant les raccourcis : rien ne bouge à leur arrivée.
                                    if (HomeStaging.shortcutsVisible(stage)) ShortcutGrid(rows.shortcuts, sportTile, onShortcut, gridModifier) else Box(gridModifier)
                                }
                            }
                        } else if (slot != HomeTopSlot.NONE) emptyTop()
                    }
                }
            }
            if (teamRow != null && HomeStaging.teamVisible(stage)) item(key = "my-team", contentType = "my-team") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides inheritedSpec) {
                    CompositionLocalProvider(LocalHomeRowKey provides HOME_TEAM) { Box(Modifier.padding(start = HomeStart).homeCard(ANY_CARD)) { teamRow() } }
                }
            }
            items(composed, key = { it.name }, contentType = { it.contentType }) { id ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides inheritedSpec, LocalHomeRowKey provides id.name) {
                    Box(Modifier.padding(start = HomeStart)) {
                        // Rubrique Sport activée : « Sport en direct » juste sous la rangée « Direct » (à défaut, en dernier).
                        val section: @Composable () -> Unit = {
                            val b = id.block
                            if (homeLayout != null && b != HomeBlock.SHORTCUTS) {
                                // Rangée réglable : appui long sur OK ou touche Menu ouvre son menu (bandeau et tuiles exclus).
                                val keys = remember { RowMenuKeys() }
                                val req = rowFocus.getOrPut(b) { FocusRequester() }
                                Box(
                                    Modifier.focusRequester(req).focusRestorer().onPreviewKeyEvent { e ->
                                        val n = e.nativeKeyEvent
                                        keys.handle(n.keyCode, e.type == KeyEventType.KeyDown, n.repeatCount, n.downTime, n.eventTime) { menuFor = b }
                                    }.focusGroup(),
                                ) { HomeSection(id, rows, sportTile, playHistory, openPoster, playChannel, onShortcut, onAimHistory) }
                            } else HomeSection(id, rows, sportTile, playHistory, openPoster, playChannel, onShortcut)
                        }
                        if (sportOn && id == sportAnchor) Column(verticalArrangement = Arrangement.spacedBy(30.design)) {
                            section()
                            // Sans enveloppe : la rangée ne compose rien quand aucun match n'est en direct.
                            CompositionLocalProvider(LocalHomeRowKey provides HOME_SPORT) {
                                sportRow(Modifier.homeCard(ANY_CARD).homeRow(), PaddingValues(start = RowBleed, end = 96.design))
                            }
                        } else section()
                    }
                }
            }
        }
    }
    val target = menuFor
    if (target != null && homeLayout != null) HomeRowMenuHost(
        target, homeLayout, shownBlocks, onSave = onHomeLayout,
        onDone = { b -> menuFor = null; refocus = b },
        extra = remember(target, onRemoveHistory, rows.order) {
            val e = aimed[0]?.takeIf { target == HomeBlock.RESUME || target == HomeBlock.RECENT_CHANNELS }
            if (e == null || onRemoveHistory == null) emptyList()
            else listOf(RowMenuEntry(D.rowMenuRemove(historyTitle(rows, e)), true) { if (removing == null) { onRemoveHistory(e); removing = target to e } })
        },
    )
}

/** Clé des zones dont les cartes ne sont pas connues ici (« Mon équipe », « Sport en direct ») : la zone entière. */
private const val ANY_CARD = "*"

/** Marge gauche de l'accueil (maquette : 56 px après le rail). */
private val HomeStart get() = 56.design

/** Tuile « Sport » des raccourcis (rubrique activée) : [live] directs en cours (null = inconnu), [onClick] ouvre l'écran Sport. */
private class SportTile(val live: Int?, val onClick: () -> Unit)

/** Salutation selon l'heure, sources et compteurs, puis l'heure à droite (l'horloge est lue ICI : seul ce bandeau se recompose). */
@Composable
private fun HomeGreeting(clock: State<Long>, stats: String) {
    val D = LocalDs.current
    val now = clock.value
    val hour = remember(now / 60_000L) { java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY) }
    val word = when { hour in 5..11 -> D.greetMorning; hour in 12..17 -> D.greetAfternoon; else -> D.greetEvening }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.design)) {
        Text(word, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 34.spx, maxLines = 1, softWrap = false)
        // Les compteurs prennent toute la place restante (texte calé à gauche) : l'heure finit au bord droit. Avant, ils
        // partageaient l'espace à parts égales avec un Spacer, et l'heure s'arrêtait au milieu de la marge droite.
        Text(if (stats.isNotEmpty()) "· $stats" else "", color = Ux.Text3, fontFamily = Manrope, fontSize = 20.spx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(EpgClock.wall(now), color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 30.spx, maxLines = 1, softWrap = false)
    }
}

/** Pivot vertical de l'accueil : voir [pivotScrollDistance] ; animation courte (125 ms) comme le pivot TV de Compose. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
/**
 * [topFocused] : focus dans le bloc du haut (« À la une », raccourcis). Le pivot ne déplace alors PAS la page : il
 * voulait amener le bouton à 30 % de l'écran, donc descendre la page et cacher l'en-tête ; le retour en haut la
 * remontait ensuite, d'où un va-et-vient à chaque Gauche / Droite entre les boutons.
 */
private class HomePivotSpec(private val topFocused: () -> Boolean) : BringIntoViewSpec {
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.tween(durationMillis = 125, easing = androidx.compose.animation.core.CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f))
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (topFocused()) 0f else pivotScrollDistance(offset, size, containerSize)
}

/**
 * Rangée horizontale de l'accueil : débordement à gauche (première carte agrandie non rognée) + groupe de focus avec
 * restauration — revenir dans la rangée (Haut/Bas, retour du menu latéral, rangée recomposée après être sortie de
 * l'écran) rend le focus à la DERNIÈRE carte visée de cette rangée, jamais à la première par défaut.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun Modifier.homeRow(): Modifier = this.rowBleedStart(RowBleed).focusRestorer().focusGroup()

@Composable
private fun HomeSection(
    id: HomeSectionId,
    rows: HomeRows,
    sportTile: SportTile?,
    playHistory: (WatchHistoryEntity) -> Unit,
    openPoster: (PosterCardUi) -> Unit,
    playChannel: (ChannelEntity) -> Unit,
    onShortcut: (ShortcutId) -> Unit,
    onAimHistory: (WatchHistoryEntity) -> Unit = {},
) {
    val D = LocalDs.current
    when (id) {
        HomeSectionId.SHORTCUTS -> ShortcutsRow(rows.shortcuts, sportTile, onShortcut)
        HomeSectionId.TOP10 -> Section(D.homeTop10) { Top10Row(rows.top10, openPoster) }
        HomeSectionId.RESUME -> Section(D.continueWatching) { ResumeRow(rows.resume, playHistory, onAimHistory) }
        // Trakt : seulement ce qui est disponible dans la playlist (rien si le compte n'est pas lié).
        HomeSectionId.LIBRARY_1, HomeSectionId.LIBRARY_2, HomeSectionId.LIBRARY_3, HomeSectionId.LIBRARY_4, HomeSectionId.LIBRARY_5, HomeSectionId.LIBRARY_6 ->
            rows.libraries.getOrNull(id.libraryIndex)?.let { l ->
                Section(D.catalogSortName(com.ultratv.tv.nativeapp.ui.catalog.CatalogFilter.Sort.RECENT) + " \u00B7 " + l.name) { PosterRow(l.cards, openPoster) }
            }
        HomeSectionId.TRAKT_AVAILABLE -> Section(D.traktAvailable) { PosterRow(rows.availableNow, openPoster) }
        HomeSectionId.TRAKT_WATCHLIST -> Section(D.traktWatchlist) { PosterRow(rows.watchlist, openPoster) }
        HomeSectionId.TRAKT_RECOMMENDED -> Section(D.traktRecommended) { PosterRow(rows.recommended, openPoster) }
        HomeSectionId.TRAKT_TRENDING -> Section(D.traktTrending) { PosterRow(rows.trending, openPoster) }
        HomeSectionId.TRAKT_POPULAR -> Section(D.traktPopular) { PosterRow(rows.popular, openPoster) }
        HomeSectionId.TRAKT_UP_NEXT -> Section(D.traktUpNext) { PosterRow(rows.upNext, openPoster) }
        HomeSectionId.NEW_EPISODES -> Section(D.extNewEpisodes) { NewEpisodesRow(rows.newEpisodes, openPoster) }
        HomeSectionId.TRAKT_LIST_1, HomeSectionId.TRAKT_LIST_2, HomeSectionId.TRAKT_LIST_3, HomeSectionId.TRAKT_LIST_4, HomeSectionId.TRAKT_LIST_5, HomeSectionId.TRAKT_LIST_6, HomeSectionId.TRAKT_LIST_7, HomeSectionId.TRAKT_LIST_8, HomeSectionId.TRAKT_LIST_9, HomeSectionId.TRAKT_LIST_10 ->
            rows.traktLists.getOrNull(id.traktListIndex)?.let { l -> Section(D.traktListTitle(l.id, l.name)) { PosterRow(l.cards, openPoster) } }
        HomeSectionId.RECENT_CHANNELS -> Section(D.recentlyWatched) { ResumeRow(rows.recentChannels, playHistory, onAimHistory) }
        HomeSectionId.LATEST_MOVIES -> Section(D.latestMovies) { PosterRow(rows.latestMovies, openPoster) }
        HomeSectionId.LATEST_SERIES -> Section(D.latestSeries) { PosterRow(rows.latestSeries, openPoster) }
        HomeSectionId.BECAUSE_WATCHED -> Section(D.becauseWatched(rows.becauseTitle)) { PosterRow(rows.because, openPoster) }
        HomeSectionId.FAMILY -> Section(D.familyRow) { PosterRow(rows.family, openPoster, D.seeAll) { com.ultratv.tv.nativeapp.ui.catalog.CatalogSourceChoice.pendingGenre.value = "FAMILY"; onShortcut(ShortcutId.MOVIES) } }
        HomeSectionId.FAMILY_SERIES -> Section(D.familySeriesRow) { PosterRow(rows.familySeries, openPoster, D.seeAll) { com.ultratv.tv.nativeapp.ui.catalog.CatalogSourceChoice.pendingGenre.value = "FAMILY"; onShortcut(ShortcutId.SERIES) } }
        HomeSectionId.TOP_MOVIES -> Section(D.topRatedMovies) { PosterRow(rows.topMovies, openPoster) }
        HomeSectionId.TOP_SERIES -> Section(D.topRatedSeries) { PosterRow(rows.topSeries, openPoster) }
        // « En direct maintenant » (maquette) ; le libellé est celui de la rubrique Sport, même sens.
        HomeSectionId.CHANNELS -> Section(if (rows.showingFavorites) D.favoriteChannels else D.sportLiveNow) {
            ChannelRow(rows.channels, playChannel, D.seeAll) { onShortcut(if (rows.showingFavorites) ShortcutId.FAVORITES else ShortcutId.LIVE) }
        }
    }
}

@Composable
private fun ResumeRow(rawCards: List<ResumeCardUi>, onPlay: (WatchHistoryEntity) -> Unit, onAim: (WatchHistoryEntity) -> Unit = {}) {
    val cards = remember(rawCards) { rawCards.withUniqueKeys() }
    val state = rememberHomeRowState(remember(cards) { cards.map { it.key } })
    LazyRow(Modifier.homeRow(), state = state, horizontalArrangement = Arrangement.spacedBy(28.design), contentPadding = PaddingValues(start = RowBleed, end = 96.design)) {
        itemsIndexed(cards, key = { _, c -> c.key }, contentType = { _, _ -> "resume" }) { i, c -> ResumeCard(c, Modifier.homeCard(c.key, i).onFocusChanged { if (it.hasFocus) onAim(c.entry) }) { onPlay(c.entry) } }
    }
}

/** « Nouveaux épisodes » : affiches des séries, « Série · S2 É5 · Demain » (libellés localisés ici, une fois par langue). */
@Composable
private fun NewEpisodesRow(cards: List<NewEpisodeCardUi>, onOpen: (PosterCardUi) -> Unit) {
    val D = LocalDs.current
    val posters = remember(cards, D.lang) {
        val now = System.currentTimeMillis()
        cards.map { c ->
            val tag = if (c.season != null && c.number != null) D.episodeTag(c.season, c.number) else null
            newEpisodePosterOf(c, tag, com.ultratv.tv.nativeapp.ui.detail.airDayLabel(D, c.airAt, now))
        }
    }
    PosterRow(posters, onOpen)
}

/** Rangée d'affiches (catalogue ou Trakt, films et séries mêlés) ; sélectionner ouvre la fiche existante. */
@Composable
private fun PosterRow(rawCards: List<PosterCardUi>, onOpen: (PosterCardUi) -> Unit, seeAll: String? = null, onSeeAll: () -> Unit = {}) {
    val cards = remember(rawCards) { rawCards.withUniqueKeys() }
    val state = rememberHomeRowState(remember(cards, seeAll != null) { cards.map { it.key } + listOfNotNull(SEE_ALL.takeIf { seeAll != null }) })
    LazyRow(Modifier.homeRow(), state = state, horizontalArrangement = Arrangement.spacedBy(28.design), contentPadding = PosterRowPadding) {
        itemsIndexed(cards, key = { _, p -> p.key }, contentType = { _, _ -> "poster" }) { i, p ->
            com.ultratv.tv.nativeapp.ui.catalog.PosterCell(p.item, Modifier.homeCard(p.key, i).width(PosterWidth), kind = p.kind, imageWidth = PosterWidth) { onOpen(p) }
        }
        // Dernière carte : ouvre la catégorie complète (Films / Séries) quand la rangée est pleine.
        if (seeAll != null) item(key = SEE_ALL, contentType = SEE_ALL) { SeeAllPosterCard(seeAll, Modifier.homeCard(SEE_ALL, cards.size), onSeeAll) }
    }
}

/** « Tout voir » à la taille d'une affiche. */
@Composable
private fun SeeAllPosterCard(label: String, modifier: Modifier, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, shape = RoundedCornerShape(18.design), bg = Ux.Surface, modifier = modifier.width(PosterWidth).height(PosterWidth * 3 / 2)) { f ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, color = if (f) Ux.TextOnLight else Ux.Text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 24.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChannelRow(cards: List<ChannelCardUi>, onPlay: (ChannelEntity) -> Unit, seeAll: String, onSeeAll: () -> Unit) {
    val unique = remember(cards) { cards.distinctBy { it.channel.id } }
    val state = rememberHomeRowState(remember(unique) { unique.map { it.channel.id.toString() } + SEE_ALL })
    LazyRow(Modifier.homeRow(), state = state, horizontalArrangement = Arrangement.spacedBy(16.design), contentPadding = PaddingValues(start = RowBleed, end = 96.design)) {
        itemsIndexed(unique, key = { _, c -> c.channel.id }, contentType = { _, _ -> "channel" }) { i, c -> ChannelCard(c, Modifier.homeCard(c.channel.id.toString(), i)) { onPlay(c.channel) } }
        // « Tout voir » : dernière carte de la rangée (un lien en haut à droite du titre capterait le focus en descendant).
        item(key = SEE_ALL, contentType = SEE_ALL) { SeeAllCard(seeAll, Modifier.homeCard(SEE_ALL, unique.size), onSeeAll) }
    }
}

/** Dernière carte d'une rangée : ouvre l'écran complet. */
@Composable
private fun SeeAllCard(label: String, modifier: Modifier, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, shape = RoundedCornerShape(22.design), bg = Ux.Card, focusedBg = Ux.Cta, focusedScale = 1.03f, ringWidth = 0.dp, modifier = modifier.width(220.design).height(CHANNEL_CARD_HEIGHT)) { f ->
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = if (f) Ux.TextOnLight else Ux.Text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 24.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(10.design))
            DIcon(Icons.Arrow, 26.design, if (f) Ux.TextOnLight else Ux.Text, strokeWidth = 2.4f)
        }
    }
}

/** « Top 10 aujourd'hui » : affiches avec leur rang (1 à 10) en pastille sur l'affiche. */
@Composable
private fun Top10Row(rawCards: List<PosterCardUi>, onOpen: (PosterCardUi) -> Unit) {
    val cards = remember(rawCards) { rawCards.withUniqueKeys() }
    val state = rememberHomeRowState(remember(cards) { cards.map { it.key } })
    LazyRow(Modifier.homeRow(), state = state, horizontalArrangement = Arrangement.spacedBy(28.design), contentPadding = PosterRowPadding) {
        itemsIndexed(cards, key = { _, p -> p.key }, contentType = { _, _ -> "top10" }) { i, p ->
            Box(Modifier.homeCard(p.key, i).width(PosterWidth)) {
                com.ultratv.tv.nativeapp.ui.catalog.PosterCell(p.item, Modifier.fillMaxWidth(), kind = p.kind, imageWidth = PosterWidth) { onOpen(p) }
                // Pastille de rang en bas à gauche de l'affiche (le titre et la méta occupent ~100 de plus sous l'affiche).
                Text(
                    "${i + 1}", color = Ux.OnAccent, fontFamily = Sora, fontWeight = FontWeight.ExtraBold, fontSize = 34.spx, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.design, bottom = 108.design)
                        .clip(RoundedCornerShape(10.design)).background(Ux.Accent).padding(horizontal = 14.design, vertical = 2.design),
                )
            }
        }
    }
}

// ───────────────────────── Raccourcis ─────────────────────────

/** Ordre d'affichage de la maquette : Direct, Guide TV, Films, Séries, Favoris, puis Sport (null = tuile Sport). */
private fun shortcutDisplay(items: List<ShortcutUi>, withSport: Boolean): List<ShortcutUi?> {
    val byId = items.associateBy { it.id }
    return buildList<ShortcutUi?> {
        for (id in listOf(ShortcutId.LIVE, ShortcutId.GUIDE, ShortcutId.MOVIES, ShortcutId.SERIES, ShortcutId.FAVORITES)) byId[id]?.let { add(it) }
        if (withSport) add(null)
    }
}

private fun shortcutIcon(id: ShortcutId): String = when (id) {
    ShortcutId.LIVE -> Icons.Live
    ShortcutId.MOVIES -> Icons.Movies
    ShortcutId.SERIES -> Icons.Series
    ShortcutId.FAVORITES -> Icons.Heart
    ShortcutId.GUIDE -> Icons.Guide
}

/** Six raccourcis en grille de deux colonnes à droite de « À la une » (une seule colonne de hauteur fixe : pas de liste paresseuse). */
@Composable
private fun ShortcutGrid(items: List<ShortcutUi>, sport: SportTile?, onSelect: (ShortcutId) -> Unit, modifier: Modifier) {
    val tiles = remember(items, sport != null) { shortcutDisplay(items, sport != null).chunked(2) }
    Column(modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(14.design)) {
        for (pair in tiles) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.design)) {
            for (sc in pair) ShortcutTile(sc, sport, Modifier.weight(1f).fillMaxHeight(), onSelect)
        }
    }
}

/** Rangée de raccourcis quand « À la une » est absent (aucun titre, chargement…) : une ligne, tuiles à largeurs égales. */
@Composable
private fun ShortcutsRow(items: List<ShortcutUi>, sport: SportTile?, onSelect: (ShortcutId) -> Unit) {
    Row(Modifier.homeRow().padding(end = 96.design), horizontalArrangement = Arrangement.spacedBy(16.design)) {
        shortcutDisplay(items, sport != null).forEach { sc -> ShortcutTile(sc, sport, Modifier.weight(1f).height(110.design), onSelect) }
    }
}

/** Tuile (maquette) : icône, titre en gras et compteur ; au focus le fond s'inverse (palette de focus). [sc] nul = tuile Sport. */
@Composable
private fun ShortcutTile(sc: ShortcutUi?, sport: SportTile?, modifier: Modifier, onSelect: (ShortcutId) -> Unit) {
    val D = LocalDs.current
    val S = LocalStrings.current
    val (title, subtitle) = remember(sc?.id, sc?.count, sport?.live, D, S) {
        if (sc == null) D.sportNav to (sport?.live?.takeIf { it > 0 }?.let { D.sportLiveCount(formatCount(it, D.locale)) } ?: "")
        else {
            val n = sc.count ?: 0
            val c = formatCount(n, D.locale)
            when (sc.id) {
                ShortcutId.LIVE -> D.directTitle to D.homeChannelsCount(n, c)
                ShortcutId.MOVIES -> S.moviesTitle to D.homeMoviesCount(n, c)
                ShortcutId.SERIES -> S.seriesTitle to D.homeSeriesCount(n, c)
                ShortcutId.FAVORITES -> S.navFavorites to D.homeFavoritesCount(n, c)
                ShortcutId.GUIDE -> D.tvGuide to D.homeGuideSubtitle
            }
        }
    }
    val icon = if (sc == null) com.ultratv.tv.nativeapp.ui.sport.SportIcons.Trophy else shortcutIcon(sc.id)
    FocusSurface(
        onClick = { if (sc == null) sport?.onClick?.invoke() else onSelect(sc.id) },
        shape = RoundedCornerShape(22.design), bg = Ux.Card, focusedBg = Ux.Cta, focusedScale = 1.03f, ringWidth = 0.dp, modifier = modifier.homeCard("shortcut:" + (sc?.id?.name ?: "SPORT")),
    ) { f ->
        Row(Modifier.fillMaxSize().padding(horizontal = 18.design), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.design)) {
            DIcon(icon, 30.design, if (f) Ux.TextOnLight else Ux.Text, strokeWidth = 2f)
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.design)) {
                Text(title, color = if (f) Ux.TextOnLight else Ux.Text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 21.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotEmpty()) Text(subtitle, color = if (f) Ux.OnFocus2 else Ux.Text3, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 17.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private val PosterWidth get() = 200.design
/** Clé de la carte « Tout voir » d'une rangée. */
private const val SEE_ALL = "see-all"
/**
 * Marges des rangées d'affiches : l'affiche ciblée grandit de 15 % (≈ 23 px en haut pour 300 de haut) plus son contour (10) ;
 * sans cette marge, elle recouvrait le titre de la rangée (« Ma watchlist Trakt » barré par l'affiche).
 */
private val PosterRowPadding get() = PaddingValues(start = RowBleed, end = 96.design, top = 34.design, bottom = 8.design)

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.design)) {
        SectionTitle(title, 26)
        content()
    }
}

// ───────────────────────── Hero « À la une » ─────────────────────────

/** Bandeau du titre courant : SEUL endroit qui lit le rang affiché ([at]). */
@Composable
private fun HeroNow(
    first: HeroItem, firstIndex: Int, at: (() -> Pair<HeroItem, Int>?)?, extras: State<Map<String, HeroExtras>>,
    onWatch: (HeroItem) -> Unit, onInfo: (HeroItem) -> Unit, takeFocus: Boolean, onFocused: () -> Unit, onFocusTop: () -> Unit,
    count: Int, modifier: Modifier, onStep: (Int) -> Unit, onActivity: () -> Unit,
) {
    val (h, i) = at?.invoke() ?: (first to firstIndex)
    Hero(h, extras, onWatch, onInfo, takeFocus, onFocused, onFocusTop, index = i, count = count, modifier = modifier, onStep = onStep, onActivity = onActivity)
}

@Composable
private fun Hero(
    h: HeroItem, extras: State<Map<String, HeroExtras>>, onWatch: (HeroItem) -> Unit, onInfo: (HeroItem) -> Unit,
    takeFocus: Boolean, onFocused: () -> Unit, onFocusTop: () -> Unit, index: Int = 0, count: Int = 1, modifier: Modifier = Modifier,
    onStep: (Int) -> Unit = {}, onActivity: () -> Unit = {},
) = com.ultratv.tv.nativeapp.ui.design.NoTextWrap {
    // Bandeau de hauteur fixe : pas de ligne de plus (les boutons « Regarder / Plus d'infos » étaient écrasés).
    HeroBody(h, extras, onWatch, onInfo, takeFocus, onFocused, onFocusTop, index, count, modifier, onStep, onActivity)
}

@Composable
private fun HeroBody(
    h: HeroItem, extras: State<Map<String, HeroExtras>>, onWatch: (HeroItem) -> Unit, onInfo: (HeroItem) -> Unit,
    takeFocus: Boolean, onFocused: () -> Unit, onFocusTop: () -> Unit, index: Int, count: Int, modifier: Modifier,
    onStep: (Int) -> Unit, onActivity: () -> Unit,
) {
    val D = LocalDs.current
    val requester = remember { FocusRequester() }
    // Ordre du focus : Regarder → Plus d'infos → ‹ → › dans le sens de lecture (miroir en arabe).
    val infoReq = remember { FocusRequester() }
    val prevReq = remember { FocusRequester() }
    val nextReq = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    if (takeFocus) RequestInitialFocus(requester, hasFocus = { focused })
    val paged = count > 1
    // Voisins posés en GAUCHE / DROITE absolues selon la langue (les propriétés start/end suivent la direction de la vue
    // racine, pas celle imposée par l'appli) : en arabe « suivant » est à gauche.
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    fun Modifier.neighbours(before: FocusRequester?, after: FocusRequester?): Modifier = if (!paged) this else focusProperties {
        val back = if (rtl) after else before
        val fwd = if (rtl) before else after
        back?.let { left = it }
        fwd?.let { right = it }
    }
    // Carte arrondie : image à droite, panneau de texte de 640 px à gauche sur un voile simple (aucun flou).
    // ⏪ / Précédent et ⏩ / Suivant changent de page tant que le focus est dans le bloc (les flèches gardent la navigation).
    Box(
        modifier.clip(RoundedCornerShape(32.design)).background(Ux.Tone)
            .onFocusChanged { if (it.hasFocus) onActivity() }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) onActivity()
                val step = if (paged) heroKeyStep(e.nativeKeyEvent.keyCode) else null
                if (step != null && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onStep(step)
                step != null
            },
    ) {
        // UNE seule image de fond. Fondu léger entre deux titres (coupé net si les animations sont désactivées).
        androidx.compose.animation.Crossfade(targetState = h, animationSpec = com.ultratv.tv.nativeapp.ui.design.LocalAnimations.current.let { if (it.rotateHero) it.tween<Float>(500) else androidx.compose.animation.core.snap<Float>() }, label = "hero") { cur ->
            Box(Modifier.fillMaxSize()) {
                if (cur.backdrop != null) {
                    BackdropImage(cur.backdrop, Modifier.fillMaxSize(), decodeSize = DpSize(1232.design, 420.design))
                } else {
                    // Sans image paysage : l'affiche 2:3 à droite, dans une zone fixe (jamais étirée).
                    PosterImage(cur.poster, cur.title, Modifier.align(Alignment.CenterEnd).padding(end = 120.design).height(360.design).width(240.design), radius = 20, kind = if (cur.kind == HeroItem.Kind.SERIES) com.ultratv.tv.nativeapp.data.tmdb.TmdbKind.TV else com.ultratv.tv.nativeapp.data.tmdb.TmdbKind.MOVIE, decodeSize = DpSize(240.design, 360.design))
                }
            }
        }
        Column(
            Modifier.align(Alignment.CenterStart).fillMaxHeight().width(760.design).background(heroVeil(rtl)).padding(start = 48.design, end = 168.design, top = 44.design, bottom = 44.design),
            verticalArrangement = Arrangement.spacedBy(14.design, Alignment.Bottom),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.design)) {
                Text(
                    D.featuredBadge.uppercase(), color = Ux.OnAccent, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 17.spx, letterSpacing = 1.spx, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Ux.Accent).padding(horizontal = 12.design, vertical = 5.design),
                )
                HeroInfoRow(h, extras)
            }
            HeroTitle(h, extras)
            HeroPlot(h, extras)
            Row(Modifier.padding(top = 6.design), horizontalArrangement = Arrangement.spacedBy(12.design)) {
                PillButton(
                    D.watch, onClick = { onWatch(h) }, heightPx = 58, hPadPx = 28, fontPx = 19, weight = FontWeight.Bold,
                    iconPath = Icons.Play, iconFill = true, bg = Ux.Cta,
                    modifier = Modifier.homeCard("watch").focusRequester(requester)
                        .neighbours(null, infoReq)
                        .onFocusChanged { focused = it.isFocused; if (it.isFocused) { onFocused(); onFocusTop() } },
                )
                PillButton(
                    D.homeMoreInfo, onClick = { onInfo(h) }, heightPx = 58, hPadPx = 26, fontPx = 19, weight = FontWeight.Bold,
                    modifier = Modifier.homeCard("info").focusRequester(infoReq)
                        .neighbours(requester, prevReq)
                        .onFocusChanged { if (it.isFocused) onFocusTop() },
                )
            }
        }
        // Pagination : ‹ points › (titre affiché / nombre de titres « à la une ») ; OK sur ‹ ou › change de page, en boucle.
        if (paged) Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 20.design, bottom = 14.design),
            horizontalArrangement = Arrangement.spacedBy(10.design), verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroPageButton(D.heroPrevPage, next = false, onClick = { onStep(-1) }, modifier = Modifier.homeCard("prev").focusRequester(prevReq).neighbours(infoReq, nextReq))
            if (count > HERO_DOTS_MAX) Text("${index + 1} / $count", color = Color.White, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 18.spx, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 14.design, vertical = 8.design))
            else repeat(count) { i ->
                Box(Modifier.height(8.design).width(if (i == index) 28.design else 8.design).clip(RoundedCornerShape(4.design)).background(if (i == index) Color.White else Color.White.copy(alpha = 0.4f)))
            }
            HeroPageButton(D.heroNextPage, next = true, onClick = { onStep(1) }, modifier = Modifier.homeCard("next").focusRequester(nextReq).neighbours(prevReq, null))
        }
    }
}

/**
 * Bouton rond « ‹ » / « › » du carrousel « À la une » ([next] = page suivante) ; [label] est lu par l'accessibilité.
 * Le chevron suit le sens de lecture : en arabe « page précédente » est à droite et pointe vers la droite.
 */
@Composable
private fun HeroPageButton(label: String, next: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val flip = next != rtl
    FocusSurface(
        onClick = onClick, shape = CircleShape, bg = Color.Black.copy(alpha = 0.45f), focusedBg = Ux.Cta, focusedScale = 1.1f, ringWidth = 0.dp,
        modifier = modifier.size(44.design).semantics { contentDescription = label },
    ) { f ->
        DIcon(Icons.Chevron, 24.design, if (f) Ux.TextOnLight else Color.White, strokeWidth = 2.6f,
            modifier = Modifier.align(Alignment.Center).graphicsLayer { scaleX = if (flip) -1f else 1f })
    }
}

/** Voile du texte du bandeau : plein du côté du texte, puis fondu vers l'image (avant : panneau gris coupé net au milieu). */
@Composable
private fun heroVeil(rtl: Boolean): androidx.compose.ui.graphics.Brush {
    val bg = Ux.Bg
    return remember(bg, rtl) {
        val dense = bg.copy(alpha = 0.90f); val mid = bg.copy(alpha = 0.74f); val none = bg.copy(alpha = 0f)
        if (rtl) androidx.compose.ui.graphics.Brush.horizontalGradient(0f to none, 0.35f to mid, 1f to dense)
        else androidx.compose.ui.graphics.Brush.horizontalGradient(0f to dense, 0.65f to mid, 1f to none)
    }
}

/** Titre affiché sur la carte de [e] (nettoyé), à défaut celui de l'historique. */
private fun historyTitle(rows: HomeRows, e: WatchHistoryEntity): String =
    (rows.resume + rows.recentChannels).firstOrNull { it.entry.kind == e.kind && it.entry.remoteId == e.remoteId && it.entry.providerId == e.providerId }?.title ?: e.title

/** « 2013 | Drame | 1 h 41 min » puis pastilles IMDb et Rotten Tomatoes ; les notes arrivent plus tard (State lu ICI seulement). */
@Composable
private fun HeroInfoRow(h: HeroItem, extras: State<Map<String, HeroExtras>>) {
    val D = LocalDs.current
    val line = remember(h.key, D) { heroInfoLine(h.year, h.genre, h.runtimeMin?.let { runtimeLabel(it, D.hourShort, D.minShort, D.locale) }) }
    val badges = heroRatingBadges(extras.value[h.key]?.ratings, h.rating)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.design)) {
        if (line.isNotEmpty()) Text(line, color = Ux.Text2, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 17.spx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        badges.imdb?.let { Text(it, color = Color(0xFF0A0A0C), fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 17.spx, maxLines = 1, modifier = Modifier.clip(RoundedCornerShape(6.design)).background(Color(0xFFF5C518)).padding(horizontal = 8.design, vertical = 2.design)) }
        badges.fallback?.let { Text(it, color = Ux.Text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 17.spx, maxLines = 1) }
        badges.rt?.let { Text("\uD83C\uDF45 $it", color = Ux.Text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 17.spx, maxLines = 1) }
    }
}

/** Titre du bandeau : logo officiel (Fanart.tv) s'il existe et une fois chargé, sinon le titre texte (State lu ICI seulement). */
@Composable
private fun HeroTitle(h: HeroItem, extras: State<Map<String, HeroExtras>>) {
    com.ultratv.tv.nativeapp.ui.detail.TitleLogo(extras.value[h.key]?.logo, h.title, maxWidth = 540.design, maxHeight = 150.design) {
        Text(
            h.title, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 60.spx, lineHeight = 62.spx,
            letterSpacing = (-0.75).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Synopsis sur deux lignes (source, à défaut TMDB une fois résolu) ; rien si aucun n'existe. */
@Composable
private fun HeroPlot(h: HeroItem, extras: State<Map<String, HeroExtras>>) {
    val text = h.plot?.takeIf { it.isNotBlank() } ?: extras.value[h.key]?.overview
    if (text != null) Text(text, color = Ux.Text2, fontFamily = Manrope, fontSize = 20.spx, lineHeight = 30.spx, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 920.design))
}

@Composable
private fun EmptyCard(title: String, hint: String, action: String, onAction: () -> Unit, action2: String? = null, onAction2: () -> Unit = {}, takeFocus: Boolean = true, action3: String? = null, onAction3: () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(end = 96.design).clip(RoundedCornerShape(32.design)).background(Ux.SurfaceDeep).padding(56.design),
        verticalArrangement = Arrangement.spacedBy(20.design),
    ) {
        Text(title, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 48.spx, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(hint, color = Ux.Text2, fontFamily = Manrope, fontSize = 26.spx, lineHeight = 36.spx, maxLines = 5, overflow = TextOverflow.Ellipsis)
        val requester = remember { FocusRequester() }
        var focused by remember { mutableStateOf(false) }
        if (takeFocus) RequestInitialFocus(requester, hasFocus = { focused })
        Row(horizontalArrangement = Arrangement.spacedBy(24.design)) {
            PillButton(action, onClick = onAction, bg = Ux.Cta, weight = FontWeight.Bold, modifier = Modifier.focusRequester(requester).onFocusChanged { focused = it.isFocused })
            if (action2 != null) PillButton(action2, onClick = onAction2, weight = FontWeight.Bold)
            if (action3 != null) PillButton(action3, onClick = onAction3, weight = FontWeight.Bold)
        }
    }
}

@Composable
private fun LoadingCard(text: String, percent: () -> Int?) {
    Column(
        Modifier.fillMaxWidth().padding(end = 96.design).height(440.design).clip(RoundedCornerShape(32.design)).background(Ux.SurfaceDeep).padding(56.design),
        verticalArrangement = Arrangement.spacedBy(24.design, Alignment.Bottom),
    ) {
        Text(text, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 48.spx, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Box(Modifier.fillMaxWidth().height(10.design).clip(RoundedCornerShape(5.design)).background(Ux.Surface2)) {
            // Pourcentage lu ICI (lecture différée) : seule cette carte se recompose pendant la synchro.
            ProgressLine((percent() ?: 0) / 100f, Modifier.fillMaxWidth(), heightPx = 10)
        }
    }
}

// ───────────────────────── Cartes ─────────────────────────

/** Dégradé simple (aucun flou) sous le titre d'une carte « Reprendre » : lisible sur n'importe quelle vignette. */
private val ResumeScrim = androidx.compose.ui.graphics.Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xCC000000))

/** Carte « Reprendre » (maquette) : vignette 16:9 plein cadre, titre et reste à voir en bas, progression en pied. */
@Composable
private fun ResumeCard(c: ResumeCardUi, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val D = LocalDs.current
    val e = c.entry
    // Titre nettoyé et progression calculés dans le ViewModel (hors fil principal) ; seul le libellé localisé est formaté ici, une fois.
    val meta = remember(c.minutesLeft, D) {
        val mins = c.minutesLeft
        mins?.let { minutesLeftLabel(D, it) }
    }
    FocusSurface(onClick = onClick, shape = RoundedCornerShape(20.design), bg = Ux.Card, focusedBg = Ux.Card, focusedScale = 1.04f, ringWidth = 5.design, modifier = modifier.width(320.design).height(180.design)) { _ ->
        Box(Modifier.fillMaxSize()) {
            ThumbImage(e.poster, e.title, Modifier.fillMaxSize(), radius = 20, decodeSize = DpSize(320.design, 180.design))
            Box(Modifier.fillMaxSize().background(ResumeScrim))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 16.design, end = 16.design, bottom = 18.design), verticalArrangement = Arrangement.spacedBy(4.design)) {
                Text(c.title, color = Color.White, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 20.spx, lineHeight = 24.spx, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (meta != null) Text(meta, color = Color(0xD9FFFFFF), fontFamily = Manrope, fontSize = 18.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ProgressLine(c.progress, Modifier.align(Alignment.BottomStart).fillMaxWidth(), heightPx = 5, track = Color(0x33F4F5F7))
        }
    }
}

private val CHANNEL_CARD_HEIGHT get() = 150.designT

/**
 * Carte chaîne « En direct maintenant » (maquette) : logo, numéro · nom et horaire, titre du programme en cours et sa
 * progression ; OK lance la chaîne (contexte LIVE posé par le ViewModel).
 */
@Composable
private fun ChannelCard(card: ChannelCardUi, modifier: Modifier, onClick: () -> Unit) {
    val c = card.channel
    FocusSurface(onClick = onClick, shape = RoundedCornerShape(22.design), bg = Ux.Card, focusedBg = Ux.Cta, focusedScale = 1.03f, ringWidth = 0.dp, modifier = modifier.width(320.design).height(CHANNEL_CARD_HEIGHT)) { f ->
        Column(Modifier.fillMaxSize().padding(horizontal = 18.design, vertical = 16.design), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.design)) {
                LogoBox(c.logo, c.title, Modifier.width(48.design).height(48.design), radius = 13, pad = 4, bg = if (f) Color(0xFFE4E4E7) else Ux.Tile, decodeSize = DpSize(48.design, 48.design))
                Column(Modifier.weight(1f)) {
                    // Sans numéro : celui de la source est souvent propre à une catégorie (« 2 » partout sur une rangée mélangée).
                    Text(c.title, color = if (f) Ux.TextOnLight else Ux.Text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 19.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (card.timeRange != null) Text(card.timeRange, color = if (f) Ux.OnFocus2 else Ux.Text3, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 17.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(card.nowTitle ?: "", color = if (f) Ux.OnFocus2 else Ux.Text2, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 19.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ProgressLine(card.progress ?: 0f, Modifier.fillMaxWidth().clip(RoundedCornerShape(2.design)), heightPx = 4, track = if (f) Ux.TextOnLight.copy(alpha = 0.12f) else Ux.Text.copy(alpha = 0.10f))
        }
    }
}

/** « 45 min restantes » / « 2 h 05 restantes » des cartes Reprendre (TV et téléphone), langue de l'appli, chiffres latins. */
internal fun minutesLeftLabel(D: com.ultratv.tv.nativeapp.i18n.DesignStrings, mins: Int): String =
    if (mins >= 60) D.hourMinLeft.format(D.locale, mins / 60, mins % 60) else D.minLeft.format(D.locale, mins)
