package com.ultratv.tv.nativeapp.ui.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/**
 * Mémoire du focus de l'accueil TV : rangée ([HomeSectionId.name], [HOME_TOP], [HOME_TEAM] ou [HOME_SPORT]) et carte
 * (clé et rang) visées en dernier, sauvegardées avec l'entrée de navigation. Au retour d'une fiche ou du lecteur,
 * l'accueil rend le focus à cette carte (focusRestorer ne survit pas à la navigation : ses cartes paresseuses
 * n'existent pas encore et le focus tombait sur la première carte d'une autre rangée).
 *
 * Champs NON observables : un déplacement du focus ne recompose rien. Seul [generation] est un State, changé quand la
 * cible est déplacée (rangée disparue).
 */
internal class HomeFocusRestore(row: String? = null, card: String? = null, index: Int = 0, slot: Int = 0) {
    var row = row; private set
    private var card = card
    private var index = index
    /** Rang de la rangée parmi les rangées affichées : repli si elle a disparu. */
    var slot = slot; private set
    /** Vrai tant qu'une restauration est en cours : les focus intermédiaires ne sont pas mémorisés. */
    var pending = row != null; private set
    private var target = card
    var generation by mutableIntStateOf(0); private set
    val requester = FocusRequester()
    /** Rangées affichées, dans l'ordre (tenu à jour par l'accueil). */
    var shown: List<String> = emptyList()

    private var asking = false

    /**
     * Tant que la carte visée est attendue et que sa rangée est là, aucun autre focus n'entre dans la liste : le focus
     * d'ouverture de l'écran prenait la première carte venue, dont le défilement continuait après le nôtre et laissait la
     * page à une autre hauteur. Rangée absente : on laisse entrer (la télécommande doit rester utilisable).
     */
    fun holds(): Boolean = pending && !asking && (row == HOME_TOP || isZone() || row in shown)

    /** « Mon équipe » / « Sport en direct » : leur contenu peut manquer au retour (plus de match). */
    fun isZone(): Boolean = row == HOME_TEAM || row == HOME_SPORT

    fun ask() {
        asking = true
        try { runCatching { requester.requestFocus() } } finally { asking = false }
    }

    fun isTarget(row: String, key: String): Boolean = pending && row == this.row && key == target

    fun focused(row: String, key: String, index: Int) {
        if (pending) {
            if (isTarget(row, key)) pending = false
            return
        }
        this.row = row; card = key; this.index = index; target = key
        // « À la une », équipe et sport ne sont pas des rangées : ils gardent le rang 0 (ou celui de leur rangée d'ancrage).
        slot = shown.indexOf(row).coerceAtLeast(0)
    }

    /**
     * La rangée visée se compose avec les clés [keys] : la cible est la même carte, à défaut l'ancien rang borné.
     * Rend le décalage à appliquer au défilement de la rangée (null : ce n'est pas la rangée visée).
     */
    fun aim(row: String, keys: List<String>): Int? {
        if (!pending || row != this.row || keys.isEmpty()) return null
        val at = keys.indexOf(card).takeIf { it >= 0 } ?: index.coerceIn(0, keys.lastIndex)
        target = keys[at]
        return at - index
    }

    /** Rangée disparue : on vise [row], même rang de carte. */
    fun retarget(row: String) { this.row = row; card = null; target = null; generation++ }

    fun stop() { pending = false }

    fun clear() { row = null; card = null; target = null; index = 0; slot = 0; pending = false }

    companion object {
        val Saver: Saver<HomeFocusRestore, Any> = listSaver(
            save = { m -> m.row?.let { listOf(it, m.card.orEmpty(), m.index, m.slot) } ?: emptyList() },
            restore = { l -> if (l.isEmpty()) HomeFocusRestore() else HomeFocusRestore(l[0] as String, l[1] as String, l[2] as Int, l[3] as Int) },
        )
    }
}

internal const val HOME_TOP = "top"
internal const val HOME_TEAM = "my-team"
internal const val HOME_SPORT = "sport"

internal val LocalHomeFocusRestore = compositionLocalOf<HomeFocusRestore?> { null }
internal val LocalHomeRowKey = compositionLocalOf { HOME_TOP }

/** La mémoire de cette visite ; vidée (et page remontée) si l'accueil est rouvert par le menu ([HomeFreshStart]). */
@Composable
internal fun rememberHomeFocusRestore(listState: LazyListState): HomeFocusRestore {
    val memory = rememberSaveable(saver = HomeFocusRestore.Saver) { HomeFocusRestore() }
    remember(memory) {
        if (HomeFreshStart.consume()) { memory.clear(); listState.requestScrollToItem(0) }
    }
    return memory
}

/** Carte (ou bouton) de l'accueil : mémorisée quand elle reçoit le focus, et cible de la restauration. */
@Composable
internal fun Modifier.homeCard(key: String, index: Int = 0): Modifier {
    val memory = LocalHomeFocusRestore.current ?: return this
    val row = LocalHomeRowKey.current
    memory.generation // relu quand la cible est déplacée
    val aimed = if (memory.isTarget(row, key)) focusRequester(memory.requester) else this
    return aimed.onFocusChanged { if (it.hasFocus) memory.focused(row, key, index) }
}

/** État de défilement d'une rangée : amène la carte visée à l'écran (à la même place si elle a changé de rang). */
@Composable
internal fun rememberHomeRowState(keys: List<String>): LazyListState {
    val state = rememberLazyListState()
    val memory = LocalHomeFocusRestore.current ?: return state
    val row = LocalHomeRowKey.current
    remember(keys, memory.generation) {
        val shift = memory.aim(row, keys)
        // Lecture sans observation : le défilement de la rangée ne doit pas la recomposer.
        if (shift != null && shift != 0) Snapshot.withoutReadObservation {
            state.requestScrollToItem((state.firstVisibleItemIndex + shift).coerceAtLeast(0), state.firstVisibleItemScrollOffset)
        }
    }
    return state
}

/**
 * Rend le focus à la carte mémorisée : la rangée est amenée à l'écran (par identité : d'autres ont pu apparaître ou
 * changer de place), puis la carte est demandée à chaque image. Borné, et abandonné à la première touche.
 */
internal suspend fun restoreHomeFocus(memory: HomeFocusRestore, listState: LazyListState, indexOf: (String) -> Int?, rows: () -> List<String>) {
    if (!memory.pending) return
    try {
        var frame = 0
        while (memory.pending && frame < RESTORE_FRAMES) {
            var index = memory.row?.let(indexOf)
            if (frame >= MISSING_ROW_FRAMES && (index == null || memory.isZone())) {
                val now = rows()
                if (now.isNotEmpty()) {
                    memory.retarget(now[memory.slot.coerceIn(0, now.lastIndex)])
                    index = memory.row?.let(indexOf)
                }
            }
            val info = listState.layoutInfo
            if (index != null && info.totalItemsCount > 0) {
                if (info.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
                memory.ask()
            }
            if (!memory.pending) break
            androidx.compose.runtime.withFrameNanos { }
            frame++
        }
    } finally {
        memory.stop()
    }
}

/** Environ 3 s à 60 images/s : au-delà, les rangées ne reviendront plus, on ne touche plus au focus. */
private const val RESTORE_FRAMES = 180
/** Attente d'une rangée absente avant de se rabattre sur sa voisine. */
private const val MISSING_ROW_FRAMES = 60
