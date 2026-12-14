package com.ultratv.tv.nativeapp.ui.catalog

import com.ultratv.tv.nativeapp.i18n.traktWatched
import com.ultratv.tv.nativeapp.data.repo.atMostEvery
import com.ultratv.tv.nativeapp.data.repo.snapshotWhile
import com.ultratv.tv.nativeapp.ui.common.RowBleed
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
import com.ultratv.tv.nativeapp.data.db.SeriesDao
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
import com.ultratv.tv.nativeapp.i18n.catSection
import com.ultratv.tv.nativeapp.i18n.comboClear
import com.ultratv.tv.nativeapp.i18n.comboHint
import com.ultratv.tv.nativeapp.i18n.comboPill
import com.ultratv.tv.nativeapp.i18n.comboShow
import com.ultratv.tv.nativeapp.i18n.comboTitle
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import com.ultratv.tv.nativeapp.ui.common.peekOrNull
import com.ultratv.tv.nativeapp.ui.common.getOrNull

enum class CatalogKind { MOVIES, SERIES }

/** Carte de la grille : seulement des champs RÉELS de la source. Immuable : une cellule inchangée est sautée à la recomposition. */
@androidx.compose.runtime.Immutable
data class PosterItem(val id: Long, val title: String, val poster: String?, val year: Int?, val rating: Double?, val lang: String = "", val watched: Boolean = false, val progress: Float = 0f)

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
                combine(genreDao.observeCounts(p, kindName).atMostEvery(1_000).snapshotWhile(syncing), genreDao.observeNames()) { cnt, names ->
                    com.ultratv.tv.nativeapp.data.repo.CatalogNames.putAll(names.associate { it.code to it.name }); cnt
                }.map { cnt ->
                    val live = cnt.filter { it.n > 0 && it.categoryId != null }
                    src to com.ultratv.tv.nativeapp.data.repo.CatalogLists.sorted(live, { it.categoryId!! }, { it.n }).map { val id = it.categoryId!!; CategoryChip(id, id, it.n, isGenre = true) }
                }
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
        combine(pid, kind, sourceFlow) { p, k, s -> Triple(p, k, s) }.flatMapLatest { (p, k, s) ->
            val genre = s == CategorySource.GENRES
            if (p == null) flowOf(emptyList())
            else if (k == CatalogKind.MOVIES) (if (genre) movieDao.observeGenreRow(p, cat, ROW_SIZE) else movieDao.observeRow(p, cat, ROW_SIZE)).atMostEvery(1_000).snapshotWhile(syncing).map { l -> val lib = trakt.library.value; l.map { PosterItem(it.id, it.title, it.poster, it.year, it.rating, watched = lib.isMovieWatched(it.title, it.year)) } }
            else (if (genre) seriesDao.observeGenreRow(p, cat, ROW_SIZE) else seriesDao.observeRow(p, cat, ROW_SIZE)).atMostEvery(1_000).snapshotWhile(syncing).map { l -> l.map { PosterItem(it.id, it.title, it.poster, it.year, it.rating) } }
        }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), null)
    }

    private val readyFilter: Flow<CatalogFilter?> = combine(_filter, filterReady) { f, ok -> if (ok) f else null }

    val items: Flow<PagingData<PosterItem>> = combine(pid, kind, target, _langView, readyFilter) { p, k, t, lv, f -> listOf<Any?>(p, k, t, lv, f) }
        .distinctUntilChanged()
        .flatMapLatest { arr ->
            val p = arr[0] as Long?; val k = arr[1] as CatalogKind; val t = arr[2] as Target?; val lv = arr[3] as com.ultratv.tv.nativeapp.data.repo.LangView
            val f = arr[4] as CatalogFilter?
            // Tri A–Z : clés sans article recalculées une fois pour les titres déjà en base (ensuite immédiat).
            if (f?.sort == CatalogFilter.Sort.TITLE) titleKeys.ensure()
            val cat = t?.cat
            val genre = if (t?.source == CategorySource.GENRES) (t.codes ?: listOfNotNull(cat)).takeIf { it.isNotEmpty() }?.let { com.ultratv.tv.nativeapp.data.repo.CatalogLists.combo(it) } else null
            if (p == null || t == null || f == null) flowOf(PagingData.empty())
            else if (k == CatalogKind.MOVIES) Pager(com.ultratv.tv.nativeapp.data.repo.PagingMemory.config(42, 28, 84)) {
                if (genre != null) when (f.sort) {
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
            }.flow.map { pd -> val lib = trakt.library.value; pd.map { PosterItem(it.id, it.title, it.poster, it.year, it.rating, it.lang, lib.isMovieWatched(it.title, it.year)) } }
            else Pager(com.ultratv.tv.nativeapp.data.repo.PagingMemory.config(42, 28, 84)) {
                if (genre != null) when (f.sort) {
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
            }.flow.map { pd -> pd.map { PosterItem(it.id, it.title, it.poster, it.year, it.rating, it.lang) } }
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
    }
    LaunchedEffect(touch) { vm.setSplitCapable(!touch) }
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
    var comboOpen by remember { mutableStateOf(false) }
    if (comboOpen) ComboDialog(vm) { comboOpen = false }
    val split = !touch && lp?.layout == CatalogLayout.SPLIT
    val title = if (split) D.catalogCategoriesTitle(kind == CatalogKind.MOVIES) else if (kind == CatalogKind.MOVIES) D.moviesTitle else D.seriesTitle
    val detecting = lp?.source == CategorySource.GENRES && progress?.let { it.done < it.total } == true

    val widthDp = com.ultratv.tv.nativeapp.ui.common.LocalUiWidthDp.current
    val listReq = remember { FocusRequester() }
    // TV, rangées, vue « Tous » sans filtre : onglets + hero + rangées (pleine largeur, voir CatalogV2).
    val heroMode = !touch && !split && chipsOrNull != null && lp != null && chips.isNotEmpty() && selected == null && !filter.narrows
    com.ultratv.tv.nativeapp.ui.mobile.TouchRefresh {
    if (heroMode) CatalogHeroHost(vm, kind, chips, filter, detecting, progress, onOpen) else Column(
        Modifier.fillMaxSize().then(if (touch) Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp) else Modifier.padding(start = 72.design, end = 96.design, top = 54.design)),
        verticalArrangement = Arrangement.spacedBy(if (touch) 12.dp else if (split) 20.design else 32.design),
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
        // Mode liste (catégories en colonne) : barre de choix au-dessus. En mode rangées, les filtres sont plus bas : la
        // barre ici les affichait une seconde fois (tri en double au-dessus et au-dessous des catégories).
        if (split) lp?.let { ChoiceBar(vm, it, filter, split, touch, chips.size, listReq) }
        if (detecting && !touch) Text(D.genreHint, color = Ux.Text3, fontFamily = Manrope, fontSize = 22.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!split && touch) TouchFilterRow(vm, chips, selected, filter)
        else if (!split) {
        var catsOpen by remember { mutableStateOf(false) }
        CategoryPickerPill(chips, selected, D.allChip, Modifier) { catsOpen = true }
        if (catsOpen) CategoryPanel(listOf(CategoryChip(ALL_TITLES_KEY, D.allChip, 0)) + chips, selected ?: ALL_TITLES_KEY, { vm.select(it.takeIf { k -> k != ALL_TITLES_KEY }); catsOpen = false }, { catsOpen = false })
        // Tri et filtres : Tri · Note minimale · Période. Un filtre actif sur « Tous » affiche la grille filtrée.
        LazyRow(Modifier.rowBleedStart(RowBleed), horizontalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 14.design), contentPadding = PaddingValues(start = RowBleed)) {
            if (lp?.source == CategorySource.GENRES) item(key = "combo", contentType = "chip") { val cb by vm.combo.collectAsState(); Chip(if (cb.isEmpty()) "${D.comboPill} ▾" else comboLabel(cb), cb.isNotEmpty()) { comboOpen = true } }
            item(key = "flat", contentType = "chip") { Chip(D.flatChip, filter.flat) { vm.select(null); vm.setFilter(filter.copy(flat = !filter.flat)) } }
            items(CatalogFilter.Sort.entries, key = { "s-${it.name}" }, contentType = { "chip" }) { o -> Chip(D.catalogSortName(o), filter.sort == o) { vm.setFilter(filter.copy(sort = o)) } }
            items(CatalogFilter.RATINGS, key = { "r-$it" }, contentType = { "chip" }) { r -> Chip(if (r == 0) D.anyRating else "★ $r+", filter.minRating == r) { vm.setFilter(filter.copy(minRating = r)) } }
            items(CatalogFilter.Period.entries, key = { "p-${it.name}" }, contentType = { "chip" }) { o -> Chip(D.periodName(o), filter.period == o) { vm.setFilter(filter.copy(period = o)) } }
            // Choix Ultra TV / fournisseur : en dernier (peu utilisé ; le tri vient d'abord).
            item(key = "source", contentType = "chip") { val src = lp?.source ?: CategorySource.PROVIDER; Chip(D.catalogSourceName(src) + " ⇄", src == CategorySource.GENRES) { vm.setSource(if (src == CategorySource.GENRES) CategorySource.PROVIDER else CategorySource.GENRES) } }
        }
        }
        // Chargement : squelette de rangées à taille fixe (la mise en page ne saute plus quand les données arrivent).
        if (chipsOrNull == null || lp == null) { RowsSkeleton(touch); return@Column }
        if (split) {
            if (chips.isEmpty()) {
                if (detecting) Text(D.catalogEmptyDetecting, color = Ux.Text3, fontFamily = Manrope, fontSize = 24.spx, maxLines = 2)
                else if (!com.ultratv.tv.nativeapp.ui.common.NoDataStateCard()) Text(if (kind == CatalogKind.MOVIES) D.noMovies else D.noSeries, color = Ux.Text3, fontFamily = Manrope, fontSize = 24.spx, maxLines = 2)
                return@Column
            }
            SplitBody(
                vm = vm, chips = chips, selected = selected, items = items, listReq = listReq, isMovies = kind == CatalogKind.MOVIES,
                columns = CatalogLayoutRules.columns(lp?.columns ?: 0, split = true, touch = false, touchColumns = 0), emptyText = if (kind == CatalogKind.MOVIES) D.noMovies else D.noSeries, onOpen = onOpen,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            return@Column
        }
        // « Tous » : une rangée par catégorie (comme Netflix), « Voir tout » ouvre la grille de la catégorie.
        if (selected == null && chips.isNotEmpty() && !filter.narrows) {
            CategoryRows(vm, chips, touch, onOpen)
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
        // TV : marges de l'affiche agrandie au focus, comme la grille sous la bande de catégories (SplitBody).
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

/** Vue « Tous » TV : câble le ViewModel (rangées en cache, focus initial, filtres) à la mise en page sans état [CatalogRowsTv]. */
@Composable
private fun CatalogHeroHost(
    vm: CatalogGridViewModel, kind: CatalogKind, chips: List<CategoryChip>, filter: CatalogFilter, detecting: Boolean, progress: GenreDetector.Progress?, onOpen: (Long) -> Unit,
) {
    val D = LocalDs.current
    val first = remember { FocusRequester() }
    var firstFocused by remember { mutableStateOf(false) }
    RequestInitialFocus(first, hasFocus = { firstFocused }, key = chips.firstOrNull()?.remoteId)
    // Hero : premier titre de la première rangée (déjà en cache pour la rangée elle-même).
    val firstKey = chips.firstOrNull()?.remoteId.orEmpty()
    val firstRow by remember(firstKey) { vm.rowItems(firstKey) }.collectAsState()
    val hero = remember(firstRow) { firstRow?.firstOrNull()?.let(::heroOf) }
    val tabs = buildList {
        add(CatalogTabUi(null, D.allChip))
        chips.forEach { add(CatalogTabUi(it.remoteId, if (it.isGenre) D.genreName(it.remoteId) else it.name)) }
    }
    val openSearch = rememberScopedSearch(kind)
    val lp by vm.layoutPrefs.collectAsState()
    var comboOpen by remember { mutableStateOf(false) }
    if (comboOpen) ComboDialog(vm) { comboOpen = false }
    var catsOpen by remember { mutableStateOf(false) }
    if (catsOpen) CategoryPanel(listOf(CategoryChip(ALL_TITLES_KEY, D.allChip, 0)) + chips, ALL_TITLES_KEY, { vm.select(it.takeIf { k -> k != ALL_TITLES_KEY }); catsOpen = false }, { catsOpen = false })
    val sourceChoices by vm.sourceChoices.collectAsState()
    val currentSource by vm.currentSource.collectAsState()
    CatalogRowsTv(
        tabs = tabs, selectedKey = null, onTab = { vm.select(it) }, onSearch = openSearch,
        filters = {
            // Tri · note minimale · période (mêmes pastilles qu'avant) et, pendant la détection, son avancement.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.design), verticalAlignment = Alignment.CenterVertically) {
                // Plusieurs sources (IPTV + Plex / Jellyfin / Emby / NAS) : choix de la source affichée, en tête.
                item(key = "cats", contentType = "chip") { CategoryPickerPill(chips, null, D.catPanelTitle, Modifier) { catsOpen = true } }
                items(sourceChoices, key = { "src-${it.first}" }, contentType = { "chip" }) { c -> Chip(c.second, currentSource == c.first) { vm.pickSource(c.first) } }
            if (lp?.source == CategorySource.GENRES) item(key = "combo", contentType = "chip") { val cb by vm.combo.collectAsState(); Chip(if (cb.isEmpty()) "${D.comboPill} ▾" else comboLabel(cb), cb.isNotEmpty()) { comboOpen = true } }
            item(key = "flat", contentType = "chip") { Chip(D.flatChip, filter.flat) { vm.select(null); vm.setFilter(filter.copy(flat = !filter.flat)) } }
                items(CatalogFilter.Sort.entries, key = { "s-${it.name}" }, contentType = { "chip" }) { o -> Chip(D.catalogSortName(o), filter.sort == o) { vm.setFilter(filter.copy(sort = o)) } }
                items(CatalogFilter.RATINGS, key = { "r-$it" }, contentType = { "chip" }) { r -> Chip(if (r == 0) D.anyRating else "★ $r+", filter.minRating == r) { vm.setFilter(filter.copy(minRating = r)) } }
                items(CatalogFilter.Period.entries, key = { "p-${it.name}" }, contentType = { "chip" }) { o -> Chip(D.periodName(o), filter.period == o) { vm.setFilter(filter.copy(period = o)) } }
                // Choix Ultra TV / fournisseur : en dernier (peu utilisé ; le tri vient d'abord).
                item(key = "source", contentType = "chip") { val src = lp?.source ?: CategorySource.PROVIDER; Chip(D.catalogSourceName(src) + " ⇄", src == CategorySource.GENRES) { vm.setSource(if (src == CategorySource.GENRES) CategorySource.PROVIDER else CategorySource.GENRES) } }
                if (detecting && progress != null) item(key = "detect") { GenreProgressBanner(progress, false) }
            }
        },
        hero = hero, featuredLabel = D.featured, watchLabel = D.watch, onWatch = onOpen, heroExtra = {},
        chips = chips,
        labelOf = { c -> categoryLabel(c) },
        rowItems = { id -> vm.rowItems(id).collectAsState().value },
        seeAllLabel = D.seeAll, onOpen = onOpen, onSeeAll = { vm.select(it) },
        firstPoster = first, onFirstPosterFocus = { firstFocused = it },
        kind = com.ultratv.tv.nativeapp.ui.design.LocalPosterKind.current,
    )
}

/** « Canada + Action » : noms des catégories combinées, dans l'ordre d'affichage des familles. */
@Composable
private fun comboLabel(codes: Set<String>): String {
    val D = LocalDs.current
    return codes.sortedBy { com.ultratv.tv.nativeapp.data.repo.CatalogLists.familyIndex(it) }.joinToString(" + ") { D.genreName(it) }
}

/**
 * « Combiner des catégories » : cases à cocher sur les catégories Ultra TV, nombre de titres en direct. Familles différentes :
 * ET (Canada + Action = films canadiens d'action) ; même famille : OU (Canada + France).
 */
@Composable
private fun ComboDialog(vm: CatalogGridViewModel, onClose: () -> Unit) {
    val D = LocalDs.current
    val chips by vm.chips.collectAsState()
    val current by vm.combo.collectAsState()
    var picked by remember { mutableStateOf(current) }
    val n by remember(picked) { vm.comboCount(picked) }.collectAsState(0)
    val list = remember(chips) { chips.orEmpty().filter { it.isGenre } }
    com.ultratv.tv.nativeapp.ui.common.ModalFocusScope(onBack = onClose, modifier = Modifier.background(Ux.Scrim)) {
        Column(Modifier.widthIn(min = 640.design, max = 900.design).clip(RoundedCornerShape(28.design)).background(Ux.SurfaceDeep).padding(40.design), verticalArrangement = Arrangement.spacedBy(14.design)) {
            Text(D.comboTitle, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 36.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(D.comboHint, color = Ux.Text2, fontFamily = Manrope, fontSize = 22.spx, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(14.design), verticalAlignment = Alignment.CenterVertically) {
                Chip(if (picked.isEmpty()) D.comboPill else D.comboShow(n), picked.isNotEmpty()) { vm.setCombo(picked); onClose() }
                if (picked.isNotEmpty()) Chip(D.comboClear, false) { picked = emptySet() }
                if (picked.isNotEmpty()) Text(comboLabel(picked), color = Ux.Text3, fontFamily = Manrope, fontSize = 20.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 560.design), verticalArrangement = Arrangement.spacedBy(8.design)) {
                items(list.size, key = { "k:" + list[it].remoteId }) { i ->
                    val c = list[i]
                    val on = c.remoteId in picked
                    com.ultratv.tv.nativeapp.ui.design.ChoiceRow("${D.genreName(c.remoteId)} · ${c.count}", on, { picked = if (on) picked - c.remoteId else picked + c.remoteId },
                        heightPx = 60, fontPx = 22, bg = Ux.Surface, selectedBg = Ux.Surface2, ringWidth = 5.design)
                }
            }
        }
    }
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

/** Barre du haut : tri, note minimale et période (pastilles d'origine), puis le nombre de catégories. */
/**
 * Téléphone : une seule ligne, comme le Direct (gain de place) — Tri, Note et Période en pastilles qui ouvrent leur choix,
 * puis « Tous » et les catégories.
 */
@Composable
private fun TouchFilterRow(vm: CatalogGridViewModel, chips: List<CategoryChip>, selected: String?, filter: CatalogFilter) {
    val D = LocalDs.current
    var open by remember { mutableStateOf("") }
    val lp by vm.layoutPrefs.collectAsState()
    val combo by vm.combo.collectAsState()
    LazyRow(Modifier.rowBleedStart(RowBleed), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = RowBleed)) {
        // Catégories : un seul bouton qui ouvre le panneau de toutes les catégories (fini la bande qui défile).
        item(key = "cats") { CategoryPickerPill(chips, selected, D.allChip, Modifier) { open = "cats" } }
        if (lp?.source == CategorySource.GENRES) item(key = "combo") { Chip("${D.comboPill} ▾", combo.isNotEmpty()) { open = "combo" } }
        if (combo.isNotEmpty()) item(key = "combo-sel") { Chip(comboLabel(combo), selected == COMBO_KEY) { vm.setCombo(combo) } }
        item(key = "flat") { Chip(D.flatChip, filter.flat) { vm.select(null); vm.setFilter(filter.copy(flat = !filter.flat)) } }
        item(key = "sort") { Chip("${D.catalogSortName(filter.sort)} ▾", filter.sort != CatalogFilter.Sort.entries.first()) { open = "sort" } }
        item(key = "rating") { Chip("${if (filter.minRating == 0) D.anyRating else "★ ${filter.minRating}+"} ▾", filter.minRating != 0) { open = "rating" } }
        item(key = "period") { Chip("${D.periodName(filter.period)} ▾", filter.period != CatalogFilter.Period.entries.first()) { open = "period" } }
        // Choix Ultra TV / fournisseur : en dernier (peu utilisé ; le tri vient d'abord).
        item(key = "source") { Chip("${D.catalogSourceName(lp?.source ?: CategorySource.PROVIDER)} ▾", lp?.source == CategorySource.GENRES) { open = "source" } }
    }
    when (open) {
        "cats" -> CategoryPanel(listOf(CategoryChip(ALL_TITLES_KEY, D.allChip, 0)) + chips, selected ?: ALL_TITLES_KEY, { vm.select(it.takeIf { k -> k != ALL_TITLES_KEY }); open = "" }, { open = "" })
        "source" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.catalogSourcePick, CategorySource.entries.reversed().map { it to D.catalogSourceName(it) }, lp?.source ?: CategorySource.PROVIDER,
            { vm.setSource(it); open = "" }, { open = "" })
        "combo" -> ComboDialog(vm) { open = "" }
        "sort" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.catalogSortName(filter.sort), CatalogFilter.Sort.entries.map { it to D.catalogSortName(it) }, filter.sort,
            { vm.setFilter(filter.copy(sort = it)); open = "" }, { open = "" })
        "rating" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.anyRating, CatalogFilter.RATINGS.map { it to (if (it == 0) D.anyRating else "★ $it+") }, filter.minRating,
            { vm.setFilter(filter.copy(minRating = it)); open = "" }, { open = "" })
        "period" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.periodName(filter.period), CatalogFilter.Period.entries.map { it to D.periodName(it) }, filter.period,
            { vm.setFilter(filter.copy(period = it)); open = "" }, { open = "" })
    }
}

@Composable
private fun ChoiceBar(vm: CatalogGridViewModel, lp: CatalogLayoutPrefs, filter: CatalogFilter, split: Boolean, touch: Boolean, categoryCount: Int, down: FocusRequester?) {
    val D = LocalDs.current
    val m = Modifier
    // Trois sélecteurs (1.5.36, avis d'interface du 12 déc.) : « Ajouts récents ▾ · Toutes notes ▾ · Toutes années ▾ ». OK ouvre
    // la liste des choix (focus sur la valeur cochée) ; Retour ou un choix rend le focus au sélecteur. Avant : 15 pastilles
    // en ligne (5 tris, 4 notes, 6 périodes), 9 appuis pour atteindre la première période.
    var open by remember { mutableStateOf("") }
    val sortReq = remember { FocusRequester() }
    val ratingReq = remember { FocusRequester() }
    val periodReq = remember { FocusRequester() }
    var reopenFocus by remember { mutableStateOf<FocusRequester?>(null) }
    fun close(back: FocusRequester) { open = ""; reopenFocus = back }
    reopenFocus?.let { r -> androidx.compose.runtime.LaunchedEffect(r) {
        for (i in 0 until 10) { if (runCatching { r.requestFocus() }.getOrDefault(false)) break; kotlinx.coroutines.delay(30) }
        reopenFocus = null
    } }
    val srcReq = remember { FocusRequester() }
    LazyRow(Modifier.rowBleedStart(RowBleed), horizontalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 16.design), contentPadding = PaddingValues(start = RowBleed), verticalAlignment = Alignment.CenterVertically) {
        // Catégories du fournisseur ou catégories Ultra TV (genres, nouveautés, décennies… d'après TMDB).
        if (lp.source == CategorySource.GENRES) item(key = "combo", contentType = "pill") { val cb by vm.combo.collectAsState(); Chip("${D.comboPill} ▾", cb.isNotEmpty()) { open = "combo" } }
        item(key = "sort", contentType = "pill") { Chip("${D.catalogSortName(filter.sort)} ▾", filter.sort != CatalogFilter.Sort.entries.first(), m.focusRequester(sortReq)) { open = "sort" } }
        item(key = "rating", contentType = "pill") { Chip("${if (filter.minRating == 0) D.anyRating else "★ ${filter.minRating}+"} ▾", filter.minRating != 0, m.focusRequester(ratingReq)) { open = "rating" } }
        item(key = "period", contentType = "pill") { Chip("${D.periodName(filter.period)} ▾", filter.period != CatalogFilter.Period.entries.first(), m.focusRequester(periodReq)) { open = "period" } }
        // Choix Ultra TV / fournisseur : en dernier (peu utilisé ; le tri vient d'abord).
        item(key = "source", contentType = "pill") { Chip("${D.catalogSourceName(lp.source)} ▾", lp.source == CategorySource.GENRES, m.focusRequester(srcReq)) { open = "source" } }
        item(key = "count", contentType = "count") {
            Text(D.categoriesCount(categoryCount), color = Ux.Text3, fontFamily = Manrope, fontSize = if (touch) 13.sp else 24.spx, maxLines = 1, modifier = Modifier.padding(start = if (touch) 4.dp else 8.design))
        }
    }
    when (open) {
        "source" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.catalogSourcePick, CategorySource.entries.reversed().map { it to D.catalogSourceName(it) }, lp.source,
            { vm.setSource(it); close(srcReq) }, { close(srcReq) })
        "combo" -> ComboDialog(vm) { open = "" }
        "sort" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.catalogSortName(filter.sort), CatalogFilter.Sort.entries.map { it to D.catalogSortName(it) }, filter.sort,
            { vm.setFilter(filter.copy(sort = it)); close(sortReq) }, { close(sortReq) })
        "rating" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.anyRating, CatalogFilter.RATINGS.map { it to (if (it == 0) D.anyRating else "★ $it+") }, filter.minRating,
            { vm.setFilter(filter.copy(minRating = it)); close(ratingReq) }, { close(ratingReq) })
        "period" -> com.ultratv.tv.nativeapp.ui.design.ChoiceDialog(D.periodName(filter.period), CatalogFilter.Period.entries.map { it to D.periodName(it) }, filter.period,
            { vm.setFilter(filter.copy(period = it)); close(periodReq) }, { close(periodReq) })
    }
}

/**
 * Bande de catégories (en haut) + grille d'affiches pleine largeur (dessous). Télécommande : ◀ / ▶ parcourent la bande
 * (la mise en page l'inverse en arabe), ▼ passe de la bande à la grille, ▲ depuis la première ligne de la grille revient
 * à la catégorie choisie, ▲ depuis la bande mène à la barre de choix. Retour dans la grille ramène à la bande.
 * Le choix d'une catégorie suit le focus de la bande (avec une courte pause) ; OK ou ▼ valide et passe à la grille.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SplitBody(
    vm: CatalogGridViewModel,
    isMovies: Boolean,
    chips: List<CategoryChip>,
    selected: String?,
    items: androidx.paging.compose.LazyPagingItems<PosterItem>,
    listReq: FocusRequester,
    columns: Int,
    emptyText: String,
    onOpen: (Long) -> Unit,
    modifier: Modifier,
) {
    val gridReq = remember { FocusRequester() }
    val selReq = remember { FocusRequester() }
    var listFocused by remember { mutableStateOf(false) }
    var gridFocused by remember { mutableStateOf(false) }
    // Focus initial sur la catégorie choisie ; au retour d'une fiche, le focusRestorer de l'écran a déjà rendu le focus.
    RequestInitialFocus(selReq, hasFocus = { listFocused || gridFocused }, key = chips.isEmpty())
    androidx.activity.compose.BackHandler(enabled = gridFocused) { runCatching { listReq.requestFocus() } }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.design)) {
        val D = LocalDs.current
        val combo by vm.combo.collectAsState()
        val comboN by remember(combo) { vm.comboCount(combo) }.collectAsState(0)
        val comboLabel = comboLabel(combo)
        val stripChips = remember(chips, D.lang, combo, comboN) {
            // Catégories Ultra TV : un titre est dans plusieurs listes (genres, nouveautés…), mais dans une seule décennie.
            val total = if (chips.any { it.isGenre }) chips.filter { com.ultratv.tv.nativeapp.data.repo.CatalogLists.isDecade(it.remoteId) }.sumOf { it.count } else chips.sumOf { it.count }
            listOf(CategoryChip(ALL_TITLES_KEY, if (isMovies) D.allMoviesChip else D.allSeriesChip, total)) +
                (if (combo.isEmpty()) emptyList() else listOf(CategoryChip(COMBO_KEY, comboLabel, comboN))) + chips
        }
        // Toutes les catégories dans un panneau rangé par famille (la bande qui défilait n'en montrait que quelques-unes).
        var catsOpen by remember { mutableStateOf(false) }
        val chosen = stripChips.firstOrNull { it.remoteId == selected } ?: stripChips.first()
        Chip("☰  ${categoryLabel(chosen)} · ${chosen.count}  ▾", true,
            Modifier.focusRequester(listReq).focusRequester(selReq).onFocusChanged { listFocused = it.hasFocus }
                .onPreviewKeyEvent { e ->
                    e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.DirectionDown && runCatching { gridReq.requestFocus() }.isSuccess
                }) { catsOpen = true }
        if (catsOpen) CategoryPanel(stripChips, chosen.remoteId, { vm.select(it); catsOpen = false; runCatching { selReq.requestFocus() } }, { catsOpen = false; runCatching { selReq.requestFocus() } })
        val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        val colFocus = rememberGridColumnFocus(gridState)
        // Défilement remis en haut quand la catégorie change (pas à la restauration d'une fiche : même catégorie).
        var shown by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(selected) }
        LaunchedEffect(selected) { if (shown != selected) { gridState.scrollToItem(0); shown = selected } }
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().onFocusChanged { gridFocused = it.hasFocus }.focusRestorer().focusRequester(gridReq).focusGroup(),
        ) {
            val gap = 24.design
            // Marges de l'affiche agrandie au focus (×1,15 + contour) : sur les côtés, la grille déborde dans la marge de
            // l'écran (cellules à la même place) ; en haut, une marge intérieure et un défilement qui la respecte.
            val cell0 = (maxWidth - gap * (columns - 1)) / columns
            val bleedX = CatalogLayoutRules.focusOverflowX(cell0.value, 10.design.value).dp
            val bleedY = CatalogLayoutRules.focusOverflowY(cell0.value, 10.design.value).dp
            if (items.itemCount == 0) {
                if (items.loadState.refresh is androidx.paging.LoadState.Loading) SkeletonRow(false)
                else Text(emptyText, color = Ux.Text3, fontFamily = Manrope, fontSize = 24.spx, maxLines = 2)
            } else {
                val safeKey = com.ultratv.tv.nativeapp.ui.common.rememberSafeItemKey(items) { it.id }
                PosterGridScrollSpec(bleedY) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(columns),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    contentPadding = PaddingValues(start = bleedX, end = bleedX, top = bleedY, bottom = 54.design),
                    modifier = Modifier.fillMaxSize().horizontalBleed(bleedX),
                ) {
                    items(count = items.itemCount, key = safeKey, contentType = { "poster" }) { i ->
                        val it = items.getOrNull(i)
                        // Première ligne : ▲ revient à la catégorie choisie (ou à la bande si aucune n'est choisie).
                        val m = if (CatalogLayoutRules.isFirstRow(i, columns)) Modifier.onPreviewKeyEvent { e ->
                            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.DirectionUp)
                                // Puce choisie, sinon (aucune, ou pas encore composée) la bande entière.
                                (selected != null && runCatching { selReq.requestFocus() }.isSuccess) || runCatching { listReq.requestFocus() }.isSuccess
                            else false
                        } else Modifier
                        if (it != null) PosterCell(it, m.gridColumnFocus(colFocus, i, columns, items.itemCount), imageWidth = cell0) { onOpen(it.id) }
                        else androidx.compose.foundation.layout.Spacer(Modifier.height(1.design))
                    }
                }
                }
            }
        }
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

/** Bouton « catégorie choisie ▾ » (ou [allLabel] sans choix) : ouvre [CategoryPanel]. */
@Composable
private fun CategoryPickerPill(chips: List<CategoryChip>, selected: String?, allLabel: String, modifier: Modifier, onClick: () -> Unit) {
    val c = chips.firstOrNull { it.remoteId == selected }
    Chip("☰  ${c?.let { "${categoryLabel(it)} · ${it.count}" } ?: allLabel}  ▾", c != null, modifier, onClick)
}

/**
 * Toutes les catégories d'un coup (1.5.48, demande du 13 déc.) : rangées par famille — années récentes et listes, prix,
 * adaptations, thèmes, pays, genres, âge, plateformes, décennies, sagas, réalisateurs, acteurs — chaque famille sous son
 * titre, ses puces passant à la ligne. Catégories du fournisseur : une seule famille, sans titre. Les puces de tête
 * (« Tous », combinaison en cours) viennent en premier. Le focus part sur la catégorie choisie ; Retour ferme.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun CategoryPanel(chips: List<CategoryChip>, selected: String?, onPick: (String) -> Unit, onClose: () -> Unit) {
    val D = LocalDs.current
    val touch = com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current
    val sections = remember(chips, D.lang) { categorySections(chips) }
    val selReq = remember { FocusRequester() }
    LaunchedEffect(Unit) { for (i in 0 until 10) { if (runCatching { selReq.requestFocus() }.getOrDefault(false)) break; kotlinx.coroutines.delay(30) } }
    com.ultratv.tv.nativeapp.ui.common.ModalFocusScope(onBack = onClose, modifier = Modifier.background(Ux.Scrim)) {
        Column(
            Modifier.fillMaxWidth(if (touch) 1f else 0.86f).fillMaxHeight(if (touch) 1f else 0.88f)
                .clip(RoundedCornerShape(if (touch) 0.dp else 28.design)).background(Ux.SurfaceDeep)
                .padding(if (touch) 16.dp else 40.design),
            verticalArrangement = Arrangement.spacedBy(if (touch) 10.dp else 16.design),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(D.catPanelTitle, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = if (touch) 22.sp else 36.spx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (touch) Chip("✕", false, Modifier, onClose)
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(if (touch) 14.dp else 26.design)) {
                sections.forEach { (title, list) ->
                    Column(verticalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 12.design)) {
                        if (title != null) Text(D.catSection(title), color = Ux.Text2, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = if (touch) 14.sp else 24.spx, maxLines = 1)
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 14.design),
                            verticalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 14.design),
                        ) {
                            list.forEach { c ->
                                val on = c.remoteId == selected
                                val label = if (c.count > 0) "${categoryLabel(c)} · ${c.count}" else categoryLabel(c)
                                Chip(label, on, if (on) Modifier.focusRequester(selReq) else Modifier) { onPick(c.remoteId) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Familles du panneau, dans l'ordre d'arrivée des puces (déjà triées) : (code représentatif de la famille ou null, puces). */
internal fun categorySections(chips: List<CategoryChip>): List<Pair<String?, List<CategoryChip>>> {
    val out = LinkedHashMap<String?, MutableList<CategoryChip>>()
    for (c in chips) {
        val key: String? = when {
            c.remoteId == ALL_TITLES_KEY || c.remoteId == COMBO_KEY || !c.isGenre -> null
            com.ultratv.tv.nativeapp.data.repo.CatalogLists.isYear(c.remoteId) -> "Y_"
            com.ultratv.tv.nativeapp.data.repo.CatalogLists.isList(c.remoteId) -> "L_"
            else -> "F" + com.ultratv.tv.nativeapp.data.repo.CatalogLists.familyIndex(c.remoteId)
        }
        out.getOrPut(key) { ArrayList() } += c
    }
    // Section sans titre (« Tous », combinaison, catégories du fournisseur) en premier ; titres : un code de la famille.
    return out.entries.sortedBy { if (it.key == null) 0 else 1 }.map { (k, v) -> (if (k == null) null else v.first().remoteId) to v }
}

@Composable
private fun CategoryRows(vm: CatalogGridViewModel, chips: List<CategoryChip>, touch: Boolean, onOpen: (Long) -> Unit) {
    val D = LocalDs.current
    val first = remember { FocusRequester() }
    var firstFocused by remember { mutableStateOf(false) }
    RequestInitialFocus(first, hasFocus = { firstFocused }, key = chips.firstOrNull()?.remoteId)
    androidx.compose.foundation.lazy.LazyColumn(
        verticalArrangement = Arrangement.spacedBy(if (touch) 18.dp else 36.design),
        contentPadding = PaddingValues(bottom = if (touch) 16.dp else 54.design),
        modifier = Modifier.fillMaxWidth(),
    ) {
        val rowKeys = com.ultratv.tv.nativeapp.ui.common.uniqueKeys(chips) { "c:" + it.remoteId }
        items(chips.size, key = { rowKeys[it] }, contentType = { "row" }) { idx ->
            val c = chips[idx]
            val loaded by remember(c.remoteId) { vm.rowItems(c.remoteId) }.collectAsState()
            val list = loaded.orEmpty()
            val listKeys = remember(list) { com.ultratv.tv.nativeapp.ui.common.uniqueKeys(list) { it.id } }
            Column(verticalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 16.design)) {
                Text(categoryLabel(c), color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = if (touch) 18.sp else 30.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (loaded == null) { SkeletonRow(touch); return@Column }
                LazyRow(Modifier.rowBleedStart(RowBleed), horizontalArrangement = Arrangement.spacedBy(if (touch) 10.dp else 24.design), contentPadding = if (touch) PaddingValues(start = RowBleed, end = 16.dp)
                    // Affiche ciblée agrandie (x1,15 + contour) : ~34 px au-dessus, qui recouvraient le titre de la rangée.
                    else PaddingValues(start = RowBleed, end = 96.design, top = 34.design, bottom = 8.design)) {
                    items(list.size, key = { listKeys[it] }, contentType = { "poster" }) { i ->
                        val it = list[i]
                        val w = if (touch) 120.dp else 200.design
                        val m = Modifier.width(w)
                        PosterCell(it, if (idx == 0 && i == 0) m.focusRequester(first).onFocusChanged { f -> firstFocused = f.isFocused } else m, imageWidth = w) { onOpen(it.id) }
                    }
                    if (list.size >= ROW_SIZE) item(key = "more-${c.remoteId}") {
                        FocusSurface(onClick = { vm.select(c.remoteId) }, shape = RoundedCornerShape(18.design), bg = Ux.Surface,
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
        val meta = androidx.compose.runtime.remember(item.year, item.rating) { listOfNotNull(item.year?.toString(), item.rating?.let { "★ %.1f".format(java.util.Locale.ROOT, it) }).joinToString(" · ") }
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
