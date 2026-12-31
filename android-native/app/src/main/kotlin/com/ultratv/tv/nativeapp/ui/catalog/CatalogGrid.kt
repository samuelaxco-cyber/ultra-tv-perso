package com.ultratv.tv.nativeapp.ui.catalog

import com.ultratv.tv.nativeapp.i18n.traktWatched
import com.ultratv.tv.nativeapp.data.repo.atMostEvery
import com.ultratv.tv.nativeapp.data.repo.snapshotWhile
import com.ultratv.tv.nativeapp.ui.common.RowBleed
import com.ultratv.tv.nativeapp.ui.common.rowBleedEnd
import com.ultratv.tv.nativeapp.ui.common.rowBleedStart
import com.ultratv.tv.nativeapp.ui.common.horizontalBleed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.paging.map
import com.ultratv.tv.nativeapp.ui.design.Text
import com.ultratv.tv.nativeapp.data.db.CategoryEntity
import com.ultratv.tv.nativeapp.data.db.CategoryCount
import com.ultratv.tv.nativeapp.data.db.MovieDao
import com.ultratv.tv.nativeapp.data.db.shownRating
import com.ultratv.tv.nativeapp.i18n.ratingRankProgress
import com.ultratv.tv.nativeapp.i18n.ratingRankQuota
import com.ultratv.tv.nativeapp.i18n.ratingRankUnpaired
import androidx.compose.ui.platform.testTag
import com.ultratv.tv.nativeapp.data.db.SeriesDao
import com.ultratv.tv.nativeapp.data.tmdb.TmdbKind
import com.ultratv.tv.nativeapp.data.prefs.HiddenCategoriesStore
import com.ultratv.tv.nativeapp.data.repo.CatalogRepository
import com.ultratv.tv.nativeapp.data.repo.ProviderRepository
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.ui.common.RequestInitialFocus
import com.ultratv.tv.nativeapp.ui.common.design
import com.ultratv.tv.nativeapp.ui.common.prettyCategoryName
import com.ultratv.tv.nativeapp.ui.design.FocusSurface
import com.ultratv.tv.nativeapp.ui.design.Manrope
import com.ultratv.tv.nativeapp.ui.design.PosterImage
import com.ultratv.tv.nativeapp.ui.design.Sora
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.design.spx
import dagger.hilt.android.lifecycle.HiltViewModel
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.ultratv.tv.nativeapp.data.db.GenreDao
import com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore
import com.ultratv.tv.nativeapp.data.repo.GenreDetector
import com.ultratv.tv.nativeapp.data.repo.GenreGrouping
import com.ultratv.tv.nativeapp.i18n.catalogCategoriesTitle
import com.ultratv.tv.nativeapp.i18n.catalogColumnsName
import com.ultratv.tv.nativeapp.i18n.catalogEmptyDetecting
import com.ultratv.tv.nativeapp.i18n.catalogLayoutName
import com.ultratv.tv.nativeapp.i18n.catalogSourceName
import com.ultratv.tv.nativeapp.i18n.catalogSourcePick
import com.ultratv.tv.nativeapp.i18n.catPanelTitle
import com.ultratv.tv.nativeapp.i18n.catMenuHint
import com.ultratv.tv.nativeapp.i18n.catSection
import com.ultratv.tv.nativeapp.i18n.comboClear
import com.ultratv.tv.nativeapp.i18n.comboHint
import com.ultratv.tv.nativeapp.i18n.comboPill
import com.ultratv.tv.nativeapp.i18n.metaReadingProgress
import com.ultratv.tv.nativeapp.i18n.categoriesCount
import com.ultratv.tv.nativeapp.i18n.genreDetecting
import com.ultratv.tv.nativeapp.i18n.genreHint
import com.ultratv.tv.nativeapp.i18n.genreName
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import com.ultratv.tv.nativeapp.ui.common.peekOrNull
import com.ultratv.tv.nativeapp.ui.common.getOrNull

enum class CatalogKind { MOVIES, SERIES }

/** Carte de la grille : seulement des champs RÉELS de la source. Immuable : une cellule inchangée est sautée à la recomposition. */
@androidx.compose.runtime.Immutable
data class PosterItem(val id: Long, val title: String, val poster: String?, val year: Int?, val rating: Double?, val lang: String = "", val watched: Boolean = false, val progress: Float = 0f, /** Titre du catalogue quand [title] porte autre chose (« Titre · S1E2 »). */ val ratingTitle: String? = null)

/** Catégorie affichée : [count] titres ; [isGenre] = genre automatique (le nom est alors localisé à l'affichage, [remoteId] est le code du genre). */
data class CategoryChip(val remoteId: String, val name: String, val count: Int = 0, val isGenre: Boolean = false)

/** Puce « Tous les films / Toutes les séries » en tête de la bande (1.5.40) : tout le catalogue, sans les catégories du fournisseur. */
internal const val ALL_TITLES_KEY = "\u0000all"

/** Puce des catégories combinées (« Canada + Action ») : voir [CatalogGridViewModel.setCombo]. */
internal const val COMBO_KEY = "\u0000combo"

/** Catégorie réellement affichée : [cat] null = « Tous » (rangées) ; [source] = d'où viennent les catégories chargées. */
private data class Target(val cat: String?, val source: CategorySource, val codes: List<String>? = null)

private const val ROW_SIZE = 20
/** Le choix d'une catégorie suit le focus de la liste, après cette pause : un défilement rapide ne lance pas une requête par ligne. */
private const val PREVIEW_DELAY_MS = 280L

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CatalogGridViewModel @Inject constructor(
    providerRepo: ProviderRepository,
    profileRepo: com.ultratv.tv.nativeapp.data.profile.ProfileRepository,
    private val catalog: CatalogRepository,
    private val hiddenStore: HiddenCategoriesStore,
    private val favCats: com.ultratv.tv.nativeapp.data.prefs.FavoriteCategoriesStore,
    private val movieDao: MovieDao,
    private val seriesDao: SeriesDao,
    private val trakt: com.ultratv.tv.nativeapp.data.trakt.TraktLibraryRepository,
    syncBus: com.ultratv.tv.nativeapp.data.repo.SyncStatusBus,
    private val prefs: UserPreferencesStore,
    private val genreDao: GenreDao,
    private val genreDetector: GenreDetector,
    private val metaEnricher: com.ultratv.tv.nativeapp.data.repo.TitleMetaEnricher,
    private val titleKeys: com.ultratv.tv.nativeapp.data.repo.TitleSortKeys,
    private val ranking: com.ultratv.tv.nativeapp.data.repo.RatingRanking,
) : ViewModel() {
    private val kind = MutableStateFlow(CatalogKind.MOVIES)
    fun bind(k: CatalogKind) { kind.value = k }
    private fun kindName(k: CatalogKind) = if (k == CatalogKind.MOVIES) "MOVIE" else "SERIES"

    /** Liste + grille seulement hors tactile ; en tactile l'écran reste en rangées quel que soit le réglage mémorisé. */
    private val splitCapable = MutableStateFlow(true)
    fun setSplitCapable(v: Boolean) { splitCapable.value = v }

    /** Réglages mémorisés (source, affichage, colonnes) ; null tant que les préférences ne sont pas lues. */
    val layoutPrefs: StateFlow<CatalogLayoutPrefs?> = prefs.flow
        .map { CatalogLayoutPrefs(CategorySource.parse(it.catalogSource), CatalogLayout.parse(it.catalogLayout), it.catalogColumns) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val sourceFlow = layoutPrefs.filterNotNull().map { it.source }.distinctUntilChanged()

    /** Tri et filtres de la grille. Le tri est mémorisé ; la note et la période restent propres à la visite. */
    private val _filter = MutableStateFlow(CatalogFilter.DEFAULT)
    val filter: StateFlow<CatalogFilter> = _filter
    private val filterReady = MutableStateFlow(false)
    /** Préférences de tri lues (avant : le tri mémorisé écrasait un tri posé trop tôt). */
    val ready: StateFlow<Boolean> = filterReady
    /** Tri / filtre de la visite SANS l'enregistrer (mode simple : ses onglets ne changent pas le tri de l'écran habituel). */
    fun setFilterTransient(f: CatalogFilter) { _filter.value = f }
    fun setFilter(f: CatalogFilter) {
        val sortChanged = f.sort != _filter.value.sort
        val flatChanged = f.flat != _filter.value.flat
        _filter.value = f
        if (sortChanged) viewModelScope.launch { prefs.setCatalogSort(f.sortCode) }
        if (flatChanged) viewModelScope.launch { prefs.setCatalogFlat(f.flat) }
    }

    fun setSource(s: CategorySource) { _selected.value = null; _combo.value = emptySet(); viewModelScope.launch { prefs.setCatalogSource(s.key) } }

    /** Catégories Ultra TV combinées (familles différentes : ET ; même famille : OU). Vide = aucune combinaison. */
    private val _combo = MutableStateFlow<Set<String>>(emptySet())
    val combo: StateFlow<Set<String>> = _combo
    fun setCombo(codes: Set<String>) {
        previewJob?.cancel()
        _combo.value = codes
        _selected.value = if (codes.isEmpty()) null else COMBO_KEY
        if (_filter.value.flat) setFilter(_filter.value.copy(flat = false))
    }

    /** Nombre de titres d'une combinaison (une copie par groupe de versions), pour la fenêtre « Combiner ». */
    fun comboCount(codes: Set<String>): Flow<Int> = combine(pid, kind) { p, k -> p to k }.flatMapLatest { (p, k) ->
        val c = com.ultratv.tv.nativeapp.data.repo.CatalogLists.combo(codes)
        if (p == null || codes.isEmpty()) flowOf(0)
        else if (k == CatalogKind.MOVIES) genreDao.observeComboCountMovies(p, c.codes, c.nf)
        else genreDao.observeComboCountSeries(p, c.codes, c.nf)
    }
    fun setLayout(l: CatalogLayout) { viewModelScope.launch { prefs.setCatalogLayout(l.key) } }
    fun setColumns(c: Int) { viewModelScope.launch { prefs.setCatalogColumns(c) } }

    private val _selected = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = _selected
    fun select(remoteId: String?) {
        previewJob?.cancel(); _selected.value = remoteId
        // Une catégorie (ou « Tous ») choisie quitte « Tous les titres » : sinon la vue sans catégorie l'emportait et le clic
        // ne changeait rien (1.5.17). La pastille « Tous les titres » appelle select(null) PUIS rétablit son propre état.
        if (_filter.value.flat) setFilter(_filter.value.copy(flat = false))
    }

    private var previewJob: Job? = null
    /** Sélection qui suit le focus de la liste (avec une courte pause, voir [PREVIEW_DELAY_MS]). */
    fun preview(remoteId: String) {
        if (_selected.value == remoteId) { previewJob?.cancel(); return }
        previewJob?.cancel()
        previewJob = viewModelScope.launch { delay(PREVIEW_DELAY_MS); _selected.value = remoteId }
    }

    init {
        viewModelScope.launch {
            val u = prefs.flow.first()
            val code = u.catalogSort
            _filter.value = _filter.value.copy(sort = CatalogFilter.Sort.entries.firstOrNull { it.code == code } ?: CatalogFilter.Sort.PROVIDER, flat = u.catalogFlat)
            filterReady.value = true
        }
    }

    /** Synchro en cours : compteurs et rangées lus une seule fois au lieu d'être relancés à chaque lot inséré. */
    private val syncing = syncBus.status.map { it != null }.distinctUntilChanged()

    // Sources visibles pour le profil courant (choix du profil) : les serveurs masqués n'apparaissent ni en filtre ni en choix.
    private val providersFlow = combine(providerRepo.observeProviders(), profileRepo.currentSources) { ps, names ->
        com.ultratv.tv.nativeapp.data.profile.ProfileSourcesRules.visible(ps, names)
    }
    private val pid = combine(providersFlow, CatalogSourceChoice.id) { ps, choice -> CatalogSourceChoice.resolve(ps.map { it.id to it.active }, choice) }.distinctUntilChanged()

    /** Sources proposées en filtre dans Films / Séries : la source IPTV active + chaque serveur multimédia / NAS (null = un seul choix, rien à afficher). */
    val sourceChoices: StateFlow<List<Pair<Long, String>>> = combine(providersFlow, pid) { ps, _ ->
        CatalogSourceChoice.choices(ps.map { Triple(it.id, it.name, it.kind to it.active) })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val currentSource: StateFlow<Long?> = pid.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun pickSource(id: Long) { _selected.value = null; CatalogSourceChoice.id.value = id }

    init {
        // Genres automatiques : calcul lancé (sans bloquer) quand la source de catégories l'utilise, et relancé à la fin de
        // chaque synchro — incrémental, seuls les titres nouveaux ou enrichis depuis sont traités.
        viewModelScope.launch {
            combine(pid, kind, sourceFlow, syncing) { p, k, s, sy -> listOf<Any?>(p, k, s, sy) }.collect { a ->
                val p = a[0] as Long?; val k = a[1] as CatalogKind
                if (p != null && a[2] == CategorySource.GENRES && a[3] == false) { genreDetector.ensure(p, kindName(k)); metaEnricher.ensure(p, kindName(k)) }
            }
        }
    }

    init {
        // Notes combinées (Trakt, IMDb, Rotten Tomatoes, Metacritic) : lues peu à peu en tâche de fond, hors synchro.
        viewModelScope.launch {
            combine(pid, kind, syncing) { p, k, sy -> Triple(p, k, sy) }.distinctUntilChanged().collect { (p, k, sy) -> if (p != null && !sy) ranking.ensure(p, kindName(k)) }
        }
    }

    /** Avancement des notes combinées pour l'écran affiché (null = pas encore compté). */
    val ratingProgress: StateFlow<com.ultratv.tv.nativeapp.data.repo.RatingProgress?> = combine(ranking.progress, kind) { m, k -> m[kindName(k)] }
        .distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Avancement du classement TMDB (catégories Ultra TV) pour l'écran affiché (null = rien en cours). */
    val metaProgress: StateFlow<GenreDetector.Progress?> = combine(metaEnricher.progress, kind) { m, k -> m[kindName(k)] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Avancement de la détection des genres pour l'écran affiché (null = rien en cours). */
    val genreProgress: StateFlow<GenreDetector.Progress?> = combine(genreDetector.progress, kind) { m, k -> m[kindName(k)] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Catégories : genres automatiques (comptes en une requête GROUP BY, plus fournis d'abord, « Autres » en dernier) ou
     * catégories NON vides du fournisseur (compteurs SQL), hors catégories masquées.
     * null = pas encore chargées (rien n'est affiché de faux pendant ce temps : ni « aucun film », ni grille à plat).
     */
    private val chipsFull: StateFlow<Pair<CategorySource, List<CategoryChip>>?> = combine(pid, kind, hiddenStore.hidden, sourceFlow) { p, k, h, s -> listOf<Any?>(p, k, h, s) }
        .flatMapLatest { a ->
            @Suppress("UNCHECKED_CAST") val p = a[0] as Long?; val k = a[1] as CatalogKind; val hidden = a[2] as Set<String>; val src = a[3] as CategorySource
            val kindName = kindName(k)
            if (p == null) flowOf(src to emptyList())
            else if (src == CategorySource.GENRES) {
                // Noms des sagas, réalisateurs, acteurs et plateformes chargés avant les puces (genreName les lit en mémoire).
                combine(genreDao.observeCounts(p, kindName).atMostEvery(1_000).snapshotWhile(syncing), genreDao.observeNameChanges().map { genreDao.allNames() }) { cnt, names ->
                    com.ultratv.tv.nativeapp.data.repo.CatalogNames.putAll(names); cnt
                }.map { cnt ->
                    val live = cnt.filter { it.n > 0 && it.categoryId != null }
                    src to com.ultratv.tv.nativeapp.data.repo.CatalogLists.sorted(live, { it.categoryId!! }, { it.n }).map { val id = it.categoryId!!; CategoryChip(id, id, it.n, isGenre = true) }
                }.runningFold(src to emptyList<CategoryChip>()) { shown, fresh -> src to com.ultratv.tv.nativeapp.data.repo.CatalogLists.headFirst(keepOrder(shown.second, fresh.second) { it.remoteId }) { it.remoteId } }.drop(1)
            } else {
                val counts: Flow<List<CategoryCount>> = if (k == CatalogKind.MOVIES) movieDao.observeCategoryCounts(p).atMostEvery(1_000).snapshotWhile(syncing) else seriesDao.observeCategoryCounts(p).atMostEvery(1_000).snapshotWhile(syncing)
                combine(catalog.categories(p, kindName), counts, favCats.keys) { cats: List<CategoryEntity>, cnt, fk ->
                    val byId = cnt.filter { it.n > 0 && it.categoryId != null }.associate { it.categoryId!! to it.n }
                    // Catégories favorites (issue #249) en tête, avec une étoile ; les autres gardent l'ordre personnalisé.
                    val favs = com.ultratv.tv.nativeapp.data.prefs.FavoriteCategoriesStore.idsOf(fk, p, kindName)
                    src to com.ultratv.tv.nativeapp.data.prefs.FavoriteCategoriesStore.favoritesFirst(
                        cats.filter { it.remoteId in byId && hiddenStore.keyFor(kindName, p, it.remoteId) !in hidden }
                            .map { CategoryChip(it.remoteId, (if (it.remoteId in favs) "★ " else "") + prettyCategoryName(it.name), byId.getValue(it.remoteId)) },
                        favs,
                    ) { it.remoteId }
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val chips: StateFlow<List<CategoryChip>?> = chipsFull.map { it?.second }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Catégories des rangées : avec une note ou une période, seulement celles qui ont au moins un titre (sinon une rangée
     * apparaissait en gris puis disparaissait). null = pas encore calculées.
     */
    val rowChips: StateFlow<List<CategoryChip>?> by lazy {
        val rows = chipsFull.map { cf -> if (cf?.first == CategorySource.GENRES) cf.first to com.ultratv.tv.nativeapp.data.repo.CatalogLists.forRows(cf.second) { it.remoteId } else cf }
        combine(rows, _filter, pid, kind) { cf, f, p, k -> RowChipsQuery(cf, f, p, k) }.mapLatest { (cf, f, p, k) ->
            when {
                cf == null -> null
                p == null || (f.minRating <= 0 && f.yearFrom == 0 && f.yearTo == 0) -> cf.second
                else -> {
                    val genre = cf.first == CategorySource.GENRES
                    val ids = (if (k == CatalogKind.MOVIES) (if (genre) movieDao.genresMatching(p, f.minRating, f.yearFrom, f.yearTo) else movieDao.categoriesMatching(p, f.minRating, f.yearFrom, f.yearTo))
                        else (if (genre) seriesDao.genresMatching(p, f.minRating, f.yearFrom, f.yearTo) else seriesDao.categoriesMatching(p, f.minRating, f.yearFrom, f.yearTo))).toHashSet()
                    cf.second.filter { it.remoteId in ids }
                }
            }
        }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    private data class RowChipsQuery(val chips: Pair<CategorySource, List<CategoryChip>>?, val filter: CatalogFilter, val pid: Long?, val kind: CatalogKind)

    /**
     * Catégorie réellement affichée. Liste + grille : toujours une catégorie (la sélection, sinon la première) ; rangées :
     * la sélection, null = « Tous ». null (Target) tant que les catégories ne sont pas chargées.
     */
    private val selCombo = combine(_selected, _combo) { a, b -> a to b }
    private val target: Flow<Target?> = combine(chipsFull, selCombo, layoutPrefs, splitCapable, _filter) { cf, sc, lp, cap, flt ->
        val (sel, combo) = sc
        if (cf == null || lp == null) null
        else if (sel == COMBO_KEY && combo.isNotEmpty() && cf.first == CategorySource.GENRES && !flt.flat) Target(COMBO_KEY, CategorySource.GENRES, combo.toList())
        // « Tous les titres » : aucune catégorie, quel que soit l'affichage (la vue liste + grille imposait la première).
        else if (flt.flat) Target(null, CategorySource.PROVIDER)
        else if (cap && lp.layout == CatalogLayout.SPLIT && sel == ALL_TITLES_KEY) Target(null, CategorySource.PROVIDER)
        else if (cap && lp.layout == CatalogLayout.SPLIT) Target(sel?.takeIf { s -> cf.second.any { it.remoteId == s } } ?: cf.second.firstOrNull()?.remoteId, cf.first)
        else Target(sel?.takeIf { it != ALL_TITLES_KEY }, cf.first)
    }.distinctUntilChanged()

    val effectiveSelected: StateFlow<String?> = combine(target, _selected) { t, sel -> if (t != null && t.cat == null && sel == ALL_TITLES_KEY) ALL_TITLES_KEY else t?.cat }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _langView = kotlinx.coroutines.flow.MutableStateFlow(com.ultratv.tv.nativeapp.data.repo.LangView.ALL)
    val langView: StateFlow<com.ultratv.tv.nativeapp.data.repo.LangView> = _langView
    fun toggleLang(code: String) { _langView.value = _langView.value.toggle(code) }
    fun clearLangView() { _langView.value = com.ultratv.tv.nativeapp.data.repo.LangView.ALL }
    val langCounts: StateFlow<List<com.ultratv.tv.nativeapp.data.db.LangCount>> = combine(pid, kind) { p, k -> p to k }
        .flatMapLatest { (p, k) -> if (p == null) flowOf(emptyList()) else if (k == CatalogKind.MOVIES) movieDao.observeLangCounts(p).atMostEvery(1_000).snapshotWhile(syncing) else seriesDao.observeLangCounts(p).atMostEvery(1_000).snapshotWhile(syncing) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Rangée d'une catégorie (ou d'un genre) pour la vue « Tous » (les 20 plus récents), MISE EN CACHE par catégorie : une rangée
     * qui sort puis revient à l'écran en défilant retrouve sa dernière valeur tout de suite (avant : nouvelle requête,
     * squelette puis clignotement). Pendant une synchro, au plus une relecture par seconde.
     */
    private val rowCache = java.util.concurrent.ConcurrentHashMap<String, StateFlow<List<PosterItem>?>>()

    // Manque de mémoire : les rangées déjà construites sont rendues (les rangées affichées se rechargent depuis la base).
    private val pressure = com.ultratv.tv.nativeapp.data.memory.MemoryPressure.register { rowCache.clear() }
    override fun onCleared() { pressure.close(); super.onCleared() }
    fun rowItems(cat: String): StateFlow<List<PosterItem>?> = rowCache.getOrPut(cat) {
        combine(pid, kind, sourceFlow, _filter, filterReady) { p, k, s, f, ok -> if (ok) RowQuery(p, k, s, f) else null }.filterNotNull().distinctUntilChanged()
            .flatMapLatest { (p, k, s, f) ->
                val genre = s == CategorySource.GENRES
                flow {
                    if (f.sort == CatalogFilter.Sort.TITLE) titleKeys.ensure()
                    if (p != null && f.usesRating) try { ranking.apply(p, kindName(k)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
                    emitAll(
                        if (p == null) flowOf(emptyList())
                        else if (k == CatalogKind.MOVIES) (if (genre) movieDao.observeGenreRowFiltered(p, cat, f.sortFor(cat).code, f.minRating, f.yearFrom, f.yearTo, ROW_SIZE) else movieDao.observeRowFiltered(p, cat, f.sortCode, f.minRating, f.yearFrom, f.yearTo, ROW_SIZE)).atMostEvery(1_000).snapshotWhile(syncing).map { l -> val lib = trakt.library.value; l.map { PosterItem(it.id, it.title, it.poster, it.year, it.shownRating, watched = lib.isMovieWatched(it.title, it.year)) } }
                        else (if (genre) seriesDao.observeGenreRowFiltered(p, cat, f.sortFor(cat).code, f.minRating, f.yearFrom, f.yearTo, ROW_SIZE) else seriesDao.observeRowFiltered(p, cat, f.sortCode, f.minRating, f.yearFrom, f.yearTo, ROW_SIZE)).atMostEvery(1_000).snapshotWhile(syncing).map { l -> l.map { PosterItem(it.id, it.title, it.poster, it.year, it.shownRating) } },
                    )
                }.firstFilled()
            }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), null)
    }

    /** Rangées proches préparées d'avance : la requête est lancée et gardée en cache avant d'arriver à l'écran. */
    suspend fun preloadRows(ids: List<String>) = kotlinx.coroutines.coroutineScope {
        ids.forEach { id -> launch { rowItems(id).filterNotNull().first() } }
    }

    private data class RowQuery(val pid: Long?, val kind: CatalogKind, val source: CategorySource, val filter: CatalogFilter)

    private val readyFilter: Flow<CatalogFilter?> = combine(_filter, filterReady) { f, ok -> if (ok) f else null }

    val items: Flow<PagingData<PosterItem>> = combine(pid, kind, target, _langView, readyFilter) { p, k, t, lv, f -> listOf<Any?>(p, k, t, lv, f) }
        .distinctUntilChanged()
        .flatMapLatest { arr ->
            val p = arr[0] as Long?; val k = arr[1] as CatalogKind; val t = arr[2] as Target?; val lv = arr[3] as com.ultratv.tv.nativeapp.data.repo.LangView
            val f = arr[4] as CatalogFilter?
            // Tri A–Z : clés sans article recalculées une fois pour les titres déjà en base (ensuite immédiat).
            if (f?.sort == CatalogFilter.Sort.TITLE) titleKeys.ensure()
            // Tri ou filtre par note : dernières notes combinées reportées AVANT d'afficher (ensuite l'ordre ne bouge plus à l'écran).
            if (p != null && f != null && f.usesRating) try { ranking.apply(p, kindName(k)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
            val cat = t?.cat
            val genre = if (t?.source == CategorySource.GENRES) (t.codes ?: listOfNotNull(cat)).takeIf { it.isNotEmpty() }?.let { com.ultratv.tv.nativeapp.data.repo.CatalogLists.combo(it) } else null
            if (p == null || t == null || f == null) flowOf(PagingData.empty())
            else if (k == CatalogKind.MOVIES) Pager(com.ultratv.tv.nativeapp.data.repo.PagingMemory.config(42, 28, 84)) {
                if (genre != null) when (f.sortFor(genre.codes.singleOrNull())) {
                    CatalogFilter.Sort.RATING -> movieDao.pagedGenreByRating(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    CatalogFilter.Sort.TITLE -> movieDao.pagedGenreByTitle(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    CatalogFilter.Sort.RECENT -> movieDao.pagedGenreByRecent(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    CatalogFilter.Sort.YEAR -> movieDao.pagedGenreByYear(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    CatalogFilter.Sort.PROVIDER -> movieDao.pagedGenreByProvider(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                }
                else if (f.narrows) when {
                    cat != null -> movieDao.pagedFilteredInCategory(p, cat, lv.useLang, lv.langs, f.sortCode, f.minRating, f.yearFrom, f.yearTo)
                    f.sort == CatalogFilter.Sort.RATING -> movieDao.pagedFilteredByRating(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    f.sort == CatalogFilter.Sort.RECENT -> movieDao.pagedFilteredByRecent(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    f.sort == CatalogFilter.Sort.YEAR -> movieDao.pagedFilteredByYear(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    f.sort == CatalogFilter.Sort.TITLE -> movieDao.pagedFilteredByTitle(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    else -> movieDao.pagedFilteredByProvider(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                }
                else if (cat == null) movieDao.pagedAll(p, lv.useLang, lv.langs) else movieDao.pagedForCategory(p, cat, lv.useLang, lv.langs)
            }.flow.map { pd -> val lib = trakt.library.value; pd.map { PosterItem(it.id, it.title, it.poster, it.year, it.shownRating, it.lang, lib.isMovieWatched(it.title, it.year)) } }
            else Pager(com.ultratv.tv.nativeapp.data.repo.PagingMemory.config(42, 28, 84)) {
                if (genre != null) when (f.sortFor(genre.codes.singleOrNull())) {
                    CatalogFilter.Sort.RATING -> seriesDao.pagedGenreByRating(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    CatalogFilter.Sort.TITLE -> seriesDao.pagedGenreByTitle(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    CatalogFilter.Sort.RECENT -> seriesDao.pagedGenreByRecent(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    CatalogFilter.Sort.YEAR -> seriesDao.pagedGenreByYear(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    CatalogFilter.Sort.PROVIDER -> seriesDao.pagedGenreByProvider(p, genre.codes, genre.nf, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                }
                else if (f.narrows) when {
                    cat != null -> seriesDao.pagedFilteredInCategory(p, cat, lv.useLang, lv.langs, f.sortCode, f.minRating, f.yearFrom, f.yearTo)
                    f.sort == CatalogFilter.Sort.RATING -> seriesDao.pagedFilteredByRating(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    f.sort == CatalogFilter.Sort.RECENT -> seriesDao.pagedFilteredByRecent(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    f.sort == CatalogFilter.Sort.YEAR -> seriesDao.pagedFilteredByYear(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    f.sort == CatalogFilter.Sort.TITLE -> seriesDao.pagedFilteredByTitle(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                    else -> seriesDao.pagedFilteredByProvider(p, lv.useLang, lv.langs, f.minRating, f.yearFrom, f.yearTo)
                }
                else if (cat == null) seriesDao.pagedAll(p, lv.useLang, lv.langs) else seriesDao.pagedForCategory(p, cat, lv.useLang, lv.langs)
            }.flow.map { pd -> pd.map { PosterItem(it.id, it.title, it.poster, it.year, it.shownRating, it.lang) } }
        }.cachedIn(viewModelScope)
}

/** Nom affiché d'une catégorie : genre automatique localisé, ou nom du fournisseur. */
@Composable
private fun categoryLabel(c: CategoryChip): String = if (c.isGenre) LocalDs.current.genreName(c.remoteId) else c.name

/**
 * Films / Séries : deux présentations au choix (mémorisé).
 *  - Liste + grille (TV) : colonne de catégories avec leur nombre de titres à gauche, grille d'affiches paresseuse à droite.
 *  - Rangées : une rangée par catégorie (affichage d'origine, toujours utilisé en tactile).
 * Les catégories viennent du fournisseur ou des genres automatiques. Paginé : seules les affiches visibles existent en
 * mémoire (180 000 films sur la source réelle).
 */
@Composable
fun CatalogGridScreen(kind: CatalogKind, onOpen: (Long) -> Unit) {
    val vm: CatalogGridViewModel = hiltViewModel(key = kind.name)
    val touch = com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current
    LaunchedEffect(kind) {
        vm.bind(kind)
        // « Tout voir » d'une bibliothèque : on arrive directement sur cette bibliothèque (catégorie du serveur).
        CatalogSourceChoice.pendingCategory.value?.let { vm.select(it); CatalogSourceChoice.pendingCategory.value = null }
        // « Tout voir » d'une rangée de l'accueil (ex. Famille) : on passe aux catégories automatiques et on ouvre ce genre.
        CatalogSourceChoice.pendingGenre.value?.let { vm.setSource(CategorySource.GENRES); vm.select(it); CatalogSourceChoice.pendingGenre.value = null }
    }
    // Télé = téléphone (demande du 13 déc.) : plus de mode « liste » (catégories en colonne) ni d'affiche « À la une ».
    LaunchedEffect(Unit) { vm.setSplitCapable(false) }
    val D = LocalDs.current
    val chipsOrNull by vm.chips.collectAsState()
    val chips = chipsOrNull.orEmpty()
    val selected by vm.effectiveSelected.collectAsState()
    val filter by vm.filter.collectAsState()
    val lp by vm.layoutPrefs.collectAsState()
    val progress by vm.genreProgress.collectAsState()
    val metaProgress by vm.metaProgress.collectAsState()
    val items = vm.items.collectAsLazyPagingItems()
    val langView by vm.langView.collectAsState()
    val langCounts by vm.langCounts.collectAsState()
    var langPanel by remember { mutableStateOf(false) }
    val title = if (kind == CatalogKind.MOVIES) D.moviesTitle else D.seriesTitle
    val detecting = lp?.source == CategorySource.GENRES && progress?.let { it.done < it.total } == true

    val widthDp = com.ultratv.tv.nativeapp.ui.common.LocalUiWidthDp.current
    com.ultratv.tv.nativeapp.ui.mobile.TouchRefresh {
    Column(
        Modifier.fillMaxSize().then(if (touch) Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp) else Modifier.padding(start = 72.design, end = 96.design, top = 54.design)),
        verticalArrangement = Arrangement.spacedBy(if (touch) 12.dp else 28.design),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = if (touch) 28.sp else 48.spx, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.design)) {
                if (detecting) progress?.let { GenreProgressBanner(it, touch) }
                else if (lp?.source == CategorySource.GENRES) metaProgress?.takeIf { it.done < it.total }?.let { GenreProgressBanner(it, touch, meta = true) }
                val srcChoices by vm.sourceChoices.collectAsState()
                val curSrc by vm.currentSource.collectAsState()
                if (srcChoices.size > 1) srcChoices.forEach { c -> Chip(c.second, curSrc == c.first) { vm.pickSource(c.first) } }
                // Recherche limitée à la rubrique (plus rapide que la recherche générale) : loupe en tactile, pastille en TV.
                val openSearch = rememberScopedSearch(kind)
                if (touch) com.ultratv.tv.nativeapp.ui.mobile.SearchAction(onClick = openSearch) else SearchChip(openSearch)
            }
        }
        if (detecting && !touch) Text(D.genreHint, color = Ux.Text3, fontFamily = Manrope, fontSize = 22.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // Même barre partout : ☰ Catégories · Tri ▾ · Note ▾ · Période ▾. Un filtre actif sur « Tous » affiche la grille filtrée.
        FilterRow(vm, chips, selected, filter)
        // Tri / filtre par note : dire où en est la note combinée, au lieu de laisser croire à un classement complet.
        if (filter.usesRating) { val rp by vm.ratingProgress.collectAsState(); RatingNotice(rp, touch) }
        // Chargement : squelette de rangées à taille fixe (la mise en page ne saute plus quand les données arrivent).
        if (chipsOrNull == null || lp == null) { RowsSkeleton(touch); return@Column }
        // « Tous » : une rangée par catégorie (comme Netflix), « Voir tout » ouvre la grille de la catégorie.
        // La position dans les rangées survit à une fiche ouverte puis refermée, et à un « Voir tout ».
        val rowsState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        if (selected == null && chips.isNotEmpty() && !filter.flat) {
            rowsState.SaveableStateProvider("rows") { CategoryRows(vm, touch, onOpen) }
            return@Column
        }
        if (items.itemCount == 0) {
            // Grille en cours de chargement : squelette, pas « aucun film ».
            if (items.loadState.refresh is androidx.paging.LoadState.Loading) { RowsSkeleton(touch); return@Column }
            if (chips.isEmpty() && com.ultratv.tv.nativeapp.ui.common.NoDataStateCard()) return@Column
            Text(if (kind == CatalogKind.MOVIES) D.noMovies else D.noSeries, color = Ux.Text3, fontFamily = Manrope, fontSize = 24.spx, maxLines = 2)
            return@Column
        }
        val first = remember { FocusRequester() }
        var firstFocused by remember { mutableStateOf(false) }
        RequestInitialFocus(first, hasFocus = { firstFocused }, key = selected to filter)
        val safeKey0 = com.ultratv.tv.nativeapp.ui.common.rememberSafeItemKey(items) { it.id }
        val gridCols = CatalogLayoutRules.columns(lp?.columns ?: 0, split = false, touch = touch, touchColumns = com.ultratv.tv.nativeapp.ui.mobile.gridColumns(widthDp - 40f - (if (widthDp >= 600f) 88f else 0f)))
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        // TV : marges de l'affiche agrandie au focus.
        val cell0 = (maxWidth - 28.design * (gridCols - 1)) / gridCols
        val bleedX = if (touch) 0.dp else CatalogLayoutRules.focusOverflowX(cell0.value, 10.design.value).dp
        val bleedY = if (touch) 4.dp else CatalogLayoutRules.focusOverflowY(cell0.value, 10.design.value).dp
        PosterGridScrollSpec(if (touch) 0.dp else bleedY) {
        val fullGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        val fullColFocus = if (touch) null else rememberGridColumnFocus(fullGridState)
        LazyVerticalGrid(
            state = fullGridState,
            columns = GridCells.Fixed(gridCols),
            horizontalArrangement = Arrangement.spacedBy(if (touch) 12.dp else 28.design),
            verticalArrangement = Arrangement.spacedBy(if (touch) 14.dp else 28.design),
            contentPadding = PaddingValues(start = bleedX, end = bleedX, top = bleedY, bottom = if (touch) 16.dp else 54.design),
            modifier = Modifier.fillMaxWidth().horizontalBleed(bleedX),
        ) {
            items(count = items.itemCount, key = safeKey0, contentType = { "poster" }) { i ->
                val it = items.getOrNull(i)
                if (it != null) PosterCell(it, (if (i == 0) Modifier.focusRequester(first).onFocusChanged { f -> firstFocused = f.isFocused } else Modifier).gridColumnFocus(fullColFocus, i, gridCols, items.itemCount)) { onOpen(it.id) }
                else androidx.compose.foundation.layout.Spacer(Modifier.height(1.design))
            }
        }
        }
        }
    }
    }
}

/** Limites du classement par note : avancement, limite du jour, ou appareil non relié. Rien une fois tout vérifié. */
@Composable
internal fun RatingNotice(p: com.ultratv.tv.nativeapp.data.repo.RatingProgress?, touch: Boolean) {
    if (p == null || p.total == 0 || (p.paired && p.done >= p.total)) return
    val D = LocalDs.current
    val text = if (!p.paired) D.ratingRankUnpaired else D.ratingRankProgress(p.done, p.total) + if (p.quota) " " + D.ratingRankQuota else ""
    Text(
        text, color = Ux.Text3, fontFamily = Manrope, fontSize = if (touch) 12.sp else 20.spx, lineHeight = if (touch) 16.sp else 27.spx, maxLines = if (touch) 7 else 3,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("rating-notice"),
    )
}

/**
 * Note combinée d'une carte, demandée seulement quand la carte est restée à l'écran (ou au focus) [quietMs] ; mise à jour
 * d'elle-même si une source manquante arrive plus tard. null = garder la note de la liste.
 */
@Composable
internal fun rememberCombinedRating(item: PosterItem, kind: TmdbKind?, active: Boolean, quietMs: Long): Double? {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.ultratv.tv.nativeapp.UltraTvApp
    var average by remember(item.id, item.title, item.year, kind) { mutableStateOf<Double?>(null) }
    LaunchedEffect(active, item.id, item.title, item.year, kind) {
        if (!active || kind == null || app == null) return@LaunchedEffect
        delay(quietMs)
        app.ratingsClient.get().watchTitle(kind, item.ratingTitle ?: item.title, item.year).collect { r -> r?.average?.let { average = it } }
    }
    return average
}

/** « Canada + Action » : noms des catégories combinées, dans l'ordre d'affichage des familles. */
@Composable
private fun comboLabel(codes: Set<String>): String {
    val D = LocalDs.current
    return codes.sortedBy { com.ultratv.tv.nativeapp.data.repo.CatalogLists.familyIndex(it) }.joinToString(" + ") { D.genreName(it) }
}

/** Petit bandeau « Détection des genres 10 021 / 17 451 · 57 % ». */
@Composable
private fun GenreProgressBanner(p: GenreDetector.Progress, touch: Boolean, meta: Boolean = false) {
    val D = LocalDs.current
    val text = remember(p.done / 50, p.total, D.lang, meta) { if (meta) D.metaReadingProgress(p.done, p.total, p.percent) else D.genreDetecting(p.done, p.total, p.percent) }
    Text(
        text, color = Ux.Text2, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = if (touch) 11.sp else 20.spx, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(if (touch) 10.dp else 16.design)).background(Ux.Surface).padding(horizontal = if (touch) 10.dp else 20.design, vertical = if (touch) 6.dp else 10.design),
    )
}

/**
 * Barre du haut, la même sur la télé et le téléphone : ☰ Catégories · Tri ▾ · Note ▾ · Période ▾. Chaque sélecteur ouvre
 * la liste de ses choix (focus sur la valeur cochée) ; un choix ou Retour rend le focus au sélecteur (télécommande).
 */
@Composable
private fun FilterRow(vm: CatalogGridViewModel, chips: List<CategoryChip>, selected: String?, filter: CatalogFilter) =
    FilterBar(filter, vm::setFilter) { CategoryMenuButton(vm, chips, selected, filter) }

/** Barre sans état (rendue seule en test) : [menu] = le bouton ☰ des catégories. */
@Composable
internal fun FilterBar(filter: CatalogFilter, setFilter: (CatalogFilter) -> Unit, menu: @Composable () -> Unit) {
    val D = LocalDs.current
    val touch = com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current
    var open by remember { mutableStateOf("") }
    val sortReq = remember { FocusRequester() }
    val ratingReq = remember { FocusRequester() }
    val periodReq = remember { FocusRequester() }
    var reopenFocus by remember { mutableStateOf<FocusRequester?>(null) }
    fun close(back: FocusRequester) { open = ""; if (!touch) reopenFocus = back }
    reopenFocus?.let { r -> LaunchedEffect(r) {
        for (i in 0 until 10) { if (runCatching { r.requestFocus() }.getOrDefault(false)) break; kotlinx.coroutines.delay(30) }
        reopenFocus = null
    } }
    LazyRow(
        Modifier.rowBleedStart(RowBleed), horizontalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 16.design),
        contentPadding = PaddingValues(start = RowBleed), verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "cats", contentType = "pill") { menu() }
        item(key = "sort", contentType = "pill") { Chip("${D.catalogSortName(filter.sort)} ▾", filter.sort != CatalogFilter.Sort.entries.first(), Modifier.focusRequester(sortReq)) { open = "sort" } }
        item(key = "rating", contentType = "pill") { Chip("${if (filter.minRating == 0) D.anyRating else "★ ${filter.minRating}+"} ▾", filter.minRating != 0, Modifier.focusRequester(ratingReq)) { open = "rating" } }
        item(key = "period", contentType = "pill") { Chip("${D.periodName(filter.period)} ▾", filter.period != CatalogFilter.Period.entries.first(), Modifier.focusRequester(periodReq)) { open = "period" } }
    }
    when (open) {
        "sort" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.catalogSortName(filter.sort), CatalogFilter.Sort.entries.map { it to D.catalogSortName(it) }, filter.sort,
            { setFilter(filter.copy(sort = it)); close(sortReq) }, { close(sortReq) })
        "rating" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.anyRating, CatalogFilter.RATINGS.map { it to (if (it == 0) D.anyRating else "★ $it+") }, filter.minRating,
            { setFilter(filter.copy(minRating = it)); close(ratingReq) }, { close(ratingReq) })
        "period" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.periodName(filter.period), CatalogFilter.Period.entries.map { it to D.periodName(it) }, filter.period,
            { setFilter(filter.copy(period = it)); close(periodReq) }, { close(periodReq) })
    }
}

/**
 * Défilement de la grille d'affiches : l'affiche focalisée est amenée à l'écran avec [margin] libre au-dessus et
 * au-dessous, pour que sa version agrandie (×1,15 + contour) ne soit pas rognée par le bord de la grille.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun PosterGridScrollSpec(margin: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    // Tactile (marge nulle) : défilement par défaut inchangé.
    if (margin <= 0.dp) { content(); return }
    val base = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val marginPx = with(androidx.compose.ui.platform.LocalDensity.current) { margin.toPx() }
    val spec = remember(base, marginPx) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
            // Défilement court et linéaire : flèche tenue = pas d'animations empilées (saccades sur Fire Stick).
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
                androidx.compose.animation.core.tween(140, easing = androidx.compose.animation.core.LinearEasing)
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                CatalogLayoutRules.scrollWithMargin(offset, size, containerSize, marginPx)
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * UN seul bouton pour choisir ce qu'on regarde (1.5.52, demande du 13 déc.) : « ☰ Action · 1 240 ▾ », « ☰ Canada + Action ▾ »,
 * « ☰ Tous les titres ▾ »… Il remplace les anciens boutons séparés (catégorie, Combiner, Tous les titres, Ultra TV /
 * fournisseur) : tout se choisit dans [CategoryMenuPanel].
 */
@Composable
private fun CategoryMenuButton(vm: CatalogGridViewModel, chips: List<CategoryChip>, selected: String?, filter: CatalogFilter, modifier: Modifier = Modifier) {
    val combo by vm.combo.collectAsState()
    val comboN by remember(combo) { vm.comboCount(combo) }.collectAsState(0)
    var open by remember { mutableStateOf(false) }
    val (label, on) = categoryMenuLabel(chips, selected, filter.flat, combo, comboN)
    Chip("☰  $label  ▾", on, modifier) { open = true }
    if (open) CategoryMenuPanel(vm, chips, selected, filter) { open = false }
}

/** Libellé du bouton : vue en cours (Tous les titres, combinaison, catégorie) ; « Catégories » et inactif sans choix. */
@Composable
private fun categoryMenuLabel(chips: List<CategoryChip>, selected: String?, flat: Boolean, combo: Set<String>, comboN: Int): Pair<String, Boolean> {
    val D = LocalDs.current
    val c = chips.firstOrNull { it.remoteId == selected }
    return when {
        flat -> D.flatChip to true
        selected == COMBO_KEY && combo.isNotEmpty() -> "${comboLabel(combo)} · $comboN" to true
        c != null && c.remoteId != ALL_TITLES_KEY -> "${categoryLabel(c)} · ${c.count}" to true
        else -> D.catalogSourcePick to false
    }
}

/**
 * Le panneau du bouton unique. En haut : catégories Ultra TV ou du fournisseur (deux puces). Puis « Tous », « Tous les titres »
 * et « + Combiner ». Puis toutes les catégories, rangées par famille. OK sur une catégorie l'ouvre. En mode Combiner, les
 * catégories se cochent (familles différentes : ET ; même famille : OU), le nombre de titres suit, « Voir n titres » applique.
 * Le focus part sur le choix en cours ; Retour ferme.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun CategoryMenuPanel(vm: CatalogGridViewModel, chips: List<CategoryChip>, selected: String?, filter: CatalogFilter, onClose: () -> Unit) {
    val lp by vm.layoutPrefs.collectAsState()
    val current by vm.combo.collectAsState()
    CategoryMenuContent(
        chips, selected, filter.flat, lp?.source ?: CategorySource.PROVIDER, current,
        CategoryMenuActions(
            setSource = vm::setSource,
            // « Tous les titres » n'est plus au panneau : tout choix (ou « aucune catégorie ») quitte la grille à plat.
            select = { id -> if (filter.flat) vm.setFilter(filter.copy(flat = false)); vm.select(id) },
            setCombo = { ids -> if (filter.flat) vm.setFilter(filter.copy(flat = false)); vm.setCombo(ids) },
            comboCount = vm::comboCount,
        ),
        onClose,
    )
}

/** Gestes du panneau (séparés du ViewModel : le panneau se rend seul en test). */
internal class CategoryMenuActions(
    val setSource: (CategorySource) -> Unit,
    val select: (String?) -> Unit,
    val setCombo: (Set<String>) -> Unit,
    val comboCount: (Set<String>) -> kotlinx.coroutines.flow.Flow<Int>,
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun CategoryMenuContent(
    chips: List<CategoryChip>, selected: String?, flat: Boolean, source: CategorySource, current: Set<String>,
    act: CategoryMenuActions, onClose: () -> Unit,
) {
    val D = LocalDs.current
    val touch = com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current
    // Catégories Ultra TV : un appui coche ou décoche et S'APPLIQUE aussitôt (le panneau se ferme) ; rouvrir et cocher une
    // autre catégorie les combine. Aucun bouton à valider.
    // Catégories du fournisseur (non combinables) : un appui ouvre la catégorie, un second appui la quitte.
    // Aucune catégorie = tout le catalogue : pas de bouton « Tous » (implicite, demande du 13 déc.) ; décocher la
    // dernière catégorie revient à tout voir sur-le-champ.
    val multi = source == CategorySource.GENRES
    val list = remember(chips) { chips.filter { it.remoteId != ALL_TITLES_KEY && it.remoteId != COMBO_KEY } }
    var picked by remember(source) {
        mutableStateOf(
            when {
                !multi || flat -> emptySet()
                selected == COMBO_KEY -> current
                selected != null && list.any { it.remoteId == selected } -> setOf(selected)
                else -> emptySet()
            },
        )
    }
    val sections = remember(list, D.lang) { categorySections(list) }
    // Une seule cible de focus : le choix en cours.
    val focusKey = when {
        multi && picked.isNotEmpty() -> list.firstOrNull { it.remoteId in picked }?.remoteId
        !flat && selected != null && list.any { it.remoteId == selected } -> selected
        else -> null
    } ?: list.firstOrNull()?.remoteId
    val entries = remember(sections, touch) { menuEntries(sections, if (touch) 3 else 6) }
    // Ouvre la liste sur le groupe qui contient le choix en cours (il doit être composé pour recevoir le focus).
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(
        initialFirstVisibleItemIndex = remember { maxOf(0, entries.indexOfFirst { e -> e.chips?.any { it.remoteId == focusKey } == true } - 1) },
    )
    val selReq = remember { FocusRequester() }
    LaunchedEffect(source) { for (i in 0 until 10) { if (runCatching { selReq.requestFocus() }.getOrDefault(false)) break; kotlinx.coroutines.delay(30) } }
    fun f(key: String) = if (key == focusKey) Modifier.focusRequester(selReq) else Modifier
    val gap = if (touch) 8.dp else 14.design
    com.ultratv.tv.nativeapp.ui.common.ModalFocusScope(onBack = onClose, modifier = Modifier.background(Ux.Scrim)) {
        Column(
            Modifier.fillMaxWidth(if (touch) 1f else 0.86f).fillMaxHeight(if (touch) 1f else 0.88f)
                .clip(RoundedCornerShape(if (touch) 0.dp else 28.design)).background(Ux.SurfaceDeep)
                .padding(if (touch) 16.dp else 40.design),
            verticalArrangement = Arrangement.spacedBy(if (touch) 10.dp else 16.design),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                Text(D.catalogSourcePick, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = if (touch) 22.sp else 36.spx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (touch) Chip("✕", false, Modifier, onClose)
            }
            // Catégories Ultra TV ou du fournisseur : changer recharge la liste dans le panneau, sans le fermer.
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
                CategorySource.entries.reversed().forEach { s ->
                    Chip(D.catalogSourceName(s), s == source) { if (s != source) act.setSource(s) }
                }
            }
            if (multi) {
                Text(D.catMenuHint, color = Ux.Text2, fontFamily = Manrope, fontSize = if (touch) 13.sp else 22.spx, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (picked.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                    Chip(D.comboClear, false) { picked = emptySet(); act.select(null); onClose() }
                    if (picked.size > 1) Text(comboLabel(picked), color = Ux.Text3, fontFamily = Manrope, fontSize = if (touch) 12.sp else 20.spx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            // Liste PARESSEUSE : seules les pastilles visibles sont composées (des centaines d'un coup bloquaient la Fire TV 5 à 20 s).
            // Chaque famille est coupée en petits groupes qui se replient seuls.
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 12.design)) {
                entries.forEach { e ->
                    if (e.chips == null) item(key = "h" + e.key, contentType = "title") {
                        Text(D.catSection(e.title.orEmpty()), color = Ux.Text2, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = if (touch) 14.sp else 24.spx, maxLines = 1, modifier = Modifier.padding(top = if (touch) 6.dp else 14.design))
                    } else item(key = "c" + e.key, contentType = "chips") {
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
                            e.chips.forEach { c ->
                                val id = c.remoteId
                                val on = if (multi) id in picked else id == selected && !flat
                                val label = if (c.count > 0) "${categoryLabel(c)} · ${c.count}" else categoryLabel(c)
                                Chip((if (multi && on) "✓ " else "") + label, on, f(id)) {
                                    if (multi) {
                                        picked = if (id in picked) picked - id else picked + id
                                        when (picked.size) { 0 -> act.select(null); 1 -> act.select(picked.first()); else -> act.setCombo(picked) }
                                        onClose()
                                    } else { act.select(if (on) null else id); onClose() }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Ligne du panneau : un titre de famille (chips == null) ou un petit groupe de pastilles. */
internal class MenuEntry(val key: String, val title: String?, val chips: List<CategoryChip>?)

/** Familles découpées en groupes de [perRow] pastilles : le panneau ne compose que ce qui se voit. */
internal fun menuEntries(sections: List<Pair<String?, List<CategoryChip>>>, perRow: Int): List<MenuEntry> {
    val out = ArrayList<MenuEntry>()
    sections.forEachIndexed { i, (title, items) ->
        if (title != null) out += MenuEntry("s$i", title, null)
        items.chunked(perRow).forEach { out += MenuEntry(it.first().remoteId, null, it) }
    }
    return out
}

/** Familles du panneau, dans l'ordre d'arrivée des puces (déjà triées) : (code représentatif de la famille ou null, puces). */
internal fun categorySections(chips: List<CategoryChip>): List<Pair<String?, List<CategoryChip>>> {
    val out = LinkedHashMap<String?, MutableList<CategoryChip>>()
    for (c in chips) {
        val key: String? = when {
            c.remoteId == ALL_TITLES_KEY || c.remoteId == COMBO_KEY || !c.isGenre -> null
            // Listes et années ensemble, dans l'ordre de l'écran : Dernières sorties, 2026, 2025, 2024, Populaires…
            com.ultratv.tv.nativeapp.data.repo.CatalogLists.isHead(c.remoteId) -> "L_"
            else -> "F" + com.ultratv.tv.nativeapp.data.repo.CatalogLists.familyIndex(c.remoteId)
        }
        out.getOrPut(key) { ArrayList() } += c
    }
    // Section sans titre (« Tous », combinaison, catégories du fournisseur) en premier ; titres : un code de la famille.
    return out.entries.sortedBy { if (it.key == null) 0 else 1 }.map { (k, v) -> (if (k == null) null else v.first().remoteId) to v }
}

@Composable
private fun CategoryRows(vm: CatalogGridViewModel, touch: Boolean, onOpen: (Long) -> Unit) {
    val rowChips by vm.rowChips.collectAsState()
    val chips = rowChips ?: run { RowsSkeleton(touch); return }
    CategoryRowsBody(
        chips, touch, rowItems = { id -> remember(id) { vm.rowItems(id) }.collectAsState().value }, onSeeAll = { vm.select(it) }, onOpen = onOpen,
        preload = { ids -> vm.preloadRows(ids) },
    )
}

private const val PRELOAD_ROWS = 3

/** Une rangée par catégorie, « Voir tout » au bout ; sans état (rendue seule en test). */
@Composable
internal fun CategoryRowsBody(
    chips: List<CategoryChip>, touch: Boolean, rowItems: @Composable (String) -> List<PosterItem>?, onSeeAll: (String) -> Unit, onOpen: (Long) -> Unit,
    preload: suspend (List<String>) -> Unit = {},
) {
    val D = LocalDs.current
    val first = remember { FocusRequester() }
    var firstFocused by remember { mutableStateOf(false) }
    RequestInitialFocus(first, hasFocus = { firstFocused }, key = chips.firstOrNull()?.remoteId)
    // Dernière affiche ciblée, gardée quand on ouvre une fiche : au retour, c'est elle qui reprend le focus. Lue une seule
    // fois à la composition (l'écrire à chaque déplacement ne redessine rien).
    val saved = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val restore = remember { saved.value }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val currentPreload by androidx.compose.runtime.rememberUpdatedState(preload)
    LaunchedEffect(listState, chips) {
        androidx.compose.runtime.snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collectLatest { last -> if (last != null) currentPreload(chips.drop(last + 1).take(PRELOAD_ROWS).map { it.remoteId }) }
    }
    androidx.compose.foundation.lazy.LazyColumn(
        state = listState,
        // TV : l'affiche réserve déjà la place de son titre (76) ; un grand vide restait entre deux rangées.
        verticalArrangement = Arrangement.spacedBy(if (touch) 18.dp else 8.design),
        contentPadding = PaddingValues(bottom = if (touch) 16.dp else 54.design),
        // Jusqu'au bord droit de l'écran (la page garde sa marge) : les affiches y étaient coupées net.
        modifier = Modifier.rowBleedEnd(if (touch) 12.dp else 96.design).fillMaxWidth(),
    ) {
        val rowKeys = com.ultratv.tv.nativeapp.ui.common.uniqueKeys(chips) { "c:" + it.remoteId }
        items(chips.size, key = { rowKeys[it] }, contentType = { "row" }) { idx ->
            val c = chips[idx]
            val loaded = rowItems(c.remoteId)
            val list = loaded.orEmpty()
            val listKeys = remember(list) { com.ultratv.tv.nativeapp.ui.common.uniqueKeys(list) { it.id } }
            if (loaded != null && loaded.isEmpty()) return@items
            Column(verticalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 0.design)) {
                Text(categoryLabel(c), color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = if (touch) 18.sp else 30.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (loaded == null) { SkeletonRow(touch); return@Column }
                LazyRow(Modifier.rowBleedStart(RowBleed), horizontalArrangement = Arrangement.spacedBy(if (touch) 10.dp else 24.design), contentPadding = if (touch) PaddingValues(start = RowBleed, end = 12.dp)
                    // Affiche ciblée agrandie (x1,15 + contour) : ~34 px au-dessus, qui recouvraient le titre de la rangée.
                    else PaddingValues(start = RowBleed, end = 96.design, top = 34.design, bottom = 8.design)) {
                    items(list.size, key = { listKeys[it] }, contentType = { "poster" }) { i ->
                        val it = list[i]
                        val w = if (touch) 120.dp else 200.design
                        val m = Modifier.width(w)
                        val key = "${c.remoteId}|${it.id}"
                        val target = if (restore != null) key == restore else idx == 0 && i == 0
                        val tracked = m.onFocusChanged { f -> if (f.hasFocus) { saved.value = key }; if (target) firstFocused = f.hasFocus }
                        PosterCell(it, if (target) tracked.focusRequester(first) else tracked, imageWidth = w) { onOpen(it.id) }
                    }
                    if (list.size >= ROW_SIZE) item(key = "more-${c.remoteId}") {
                        FocusSurface(onClick = { onSeeAll(c.remoteId) }, shape = RoundedCornerShape(18.design), bg = Ux.Surface,
                            modifier = Modifier.width(if (touch) 120.dp else 200.design).height(if (touch) 180.dp else 300.design)) { f ->
                            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(D.seeAll, color = if (f) Ux.TextOnLight else Ux.Text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = if (touch) 14.sp else 24.spx)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Rangée d'affiches vides, à la taille exacte d'une vraie rangée (affiche 2:3 + titre + méta). */
@Composable
internal fun SkeletonRow(touch: Boolean) {
    val w = if (touch) 120.dp else 200.design
    Row(horizontalArrangement = Arrangement.spacedBy(if (touch) 10.dp else 24.design)) {
        repeat(if (touch) 3 else 7) {
            Column(verticalArrangement = Arrangement.spacedBy(if (touch) 6.dp else 10.design)) {
                androidx.compose.foundation.layout.Box(Modifier.width(w).height(w * 1.5f).clip(RoundedCornerShape(if (touch) 12.dp else 18.design)).background(Ux.Surface))
                androidx.compose.foundation.layout.Box(Modifier.width(w * 0.8f).height(if (touch) 12.dp else 22.design).clip(RoundedCornerShape(6.design)).background(Ux.Surface))
                androidx.compose.foundation.layout.Box(Modifier.width(w * 0.5f).height(if (touch) 10.dp else 18.design).clip(RoundedCornerShape(6.design)).background(Ux.Surface))
            }
        }
    }
}

/** Écran Films / Séries en chargement : deux rangées squelettes avec leur titre. */
@Composable
private fun RowsSkeleton(touch: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(if (touch) 18.dp else 36.design)) {
        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 16.design)) {
                androidx.compose.foundation.layout.Box(Modifier.width(if (touch) 140.dp else 320.design).height(if (touch) 16.dp else 30.design).clip(RoundedCornerShape(8.design)).background(Ux.Surface))
                SkeletonRow(touch)
            }
        }
    }
}

/** Ouvre la recherche limitée à Films ou à Séries. */
@Composable
internal fun rememberScopedSearch(kind: CatalogKind): () -> Unit {
    val open = com.ultratv.tv.nativeapp.ui.mobile.LocalOpenSearch.current
    return remember(kind, open) {
        {
            com.ultratv.tv.nativeapp.ui.search.SearchScope.pending.value =
                if (kind == CatalogKind.MOVIES) com.ultratv.tv.nativeapp.ui.search.SearchTab.MOVIES else com.ultratv.tv.nativeapp.ui.search.SearchTab.SERIES
            open()
        }
    }
}

/** Pastille « Recherche » (loupe + libellé), à la taille des onglets. */
@Composable
internal fun SearchChip(onClick: () -> Unit) {
    val S = com.ultratv.tv.nativeapp.i18n.LocalStrings.current
    FocusSurface(onClick = onClick, shape = RoundedCornerShape(24.design), bg = Ux.Surface, focusedScale = 1f, ringWidth = 0.dp, focusedBg = Ux.Cta, modifier = Modifier.height(48.design)) { f ->
        Row(Modifier.padding(horizontal = 20.design).height(48.design), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.design)) {
            com.ultratv.tv.nativeapp.ui.design.DIcon(com.ultratv.tv.nativeapp.ui.design.Icons.Search, 22.design, if (f) Ux.TextOnLight else Ux.Text2, strokeWidth = 2.4f)
            Text(S.navSearch, color = if (f) Ux.TextOnLight else Ux.Text2, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 18.spx, maxLines = 1)
        }
    }
}

@Composable
internal fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val touch = com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current
    // TV (maquette v2) : onglet 48 px, rond ; sélectionné = couleur de focus de la palette, les autres sur la carte.
    FocusSurface(onClick = onClick, shape = RoundedCornerShape(if (touch) 20.dp else 24.design), bg = if (selected) Ux.Cta else Ux.Surface, focusedScale = if (touch) 1.06f else 1f, ringWidth = if (touch) 6.design else 0.dp, focusedBg = if (touch || !selected) Ux.Cta else Ux.Accent, modifier = modifier.height(if (touch) 40.dp else 48.design)) { f ->
        androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = if (touch) 16.dp else 22.design).height(if (touch) 40.dp else 48.design), contentAlignment = Alignment.Center) {
            Text(label, color = if (!touch && selected && f) Ux.OnAccent else if (f || selected) Ux.TextOnLight else Ux.Text2, fontFamily = Manrope, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, fontSize = if (touch) 13.sp else 18.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Affiche 2:3 (focus : ×1,06 + anneau), titre 22 gras sur 1 ligne, année · note 18.
 * [kind] : type d'œuvre pour le repli TMDB (par défaut celui de l'écran) — passé directement par les rangées mêlant films
 * et séries, sans CompositionLocalProvider par carte. [imageWidth] : largeur connue de la carte (rangées) → l'affiche
 * est décodée à 2:3 de cette largeur dès la composition ; null (grille à colonnes variables) → taille de mise en page.
 */
@Composable
internal fun PosterCell(
    item: PosterItem,
    modifier: Modifier,
    kind: com.ultratv.tv.nativeapp.data.tmdb.TmdbKind? = com.ultratv.tv.nativeapp.ui.design.LocalPosterKind.current,
    imageWidth: androidx.compose.ui.unit.Dp? = null,
    onClick: () -> Unit,
) {
    val touch = com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current
    // TV : affiche v2 (contour + titre au focus) ; tactile : cellule d'origine.
    if (!touch) { PosterCellTv(item, modifier, kind, imageWidth, onClick); return }
    val average = rememberCombinedRating(item, kind, active = true, quietMs = 1_500)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (touch) 6.dp else 12.design)) {
        FocusSurface(onClick = onClick, shape = RoundedCornerShape(18.design), bg = Ux.Surface, ringWidth = 5.design, focusedBg = Color0xE4E4E7, modifier = Modifier.fillMaxWidth().aspectRatio23()) {
            Box(Modifier.fillMaxSize()) {
                PosterImage(
                    item.poster, item.title, Modifier.fillMaxSize(), radius = 18, kind = kind,
                    decodeSize = imageWidth?.let { androidx.compose.ui.unit.DpSize(it, it * 1.5f) },
                )
                com.ultratv.tv.nativeapp.ui.common.LangBadge(item.lang, modifier = Modifier.align(Alignment.TopStart).padding(10.design))
                if (item.watched) WatchedBadge(Modifier.align(Alignment.BottomEnd).padding(8.design))
            }
        }
        // Deux lignes réservées (cellules alignées dans la rangée / la grille) : un titre long n'est plus coupé à 15 caractères.
        Text(item.title, color = Ux.Text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = if (touch) 13.sp else 22.spx,
            lineHeight = if (touch) 16.sp else 27.spx, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Formatage (String.format) une fois par affiche, pas à chaque recomposition de la cellule.
        val meta = androidx.compose.runtime.remember(item.year, item.rating, average) { listOfNotNull(item.year?.toString(), (average ?: item.rating)?.let { "★ %.1f".format(java.util.Locale.ROOT, it) }).joinToString(" · ") }
        Text(meta, color = Ux.Text3, fontFamily = Manrope, fontSize = if (touch) 12.sp else 22.spx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.height(if (touch) 16.dp else 30.design))
    }
}

private val Color0xE4E4E7 = androidx.compose.ui.graphics.Color(0xFFE4E4E7)
private fun Modifier.aspectRatio23() = this.aspectRatio(2f / 3f)

/** Pastille « ✓ Vu » (film vu sur Trakt) : discrète, en bas à droite de l'affiche. */
@Composable
internal fun WatchedBadge(modifier: Modifier = Modifier) {
    val touch = com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current
    Text(
        "✓ " + com.ultratv.tv.nativeapp.i18n.LocalDs.current.traktWatched, color = Ux.White, fontFamily = Manrope, fontWeight = FontWeight.Bold,
        fontSize = if (touch) 10.sp else 20.spx, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(6.design)).background(androidx.compose.ui.graphics.Color(0xCC0A0A0C)).padding(horizontal = 8.design, vertical = 3.design),
    )
}
