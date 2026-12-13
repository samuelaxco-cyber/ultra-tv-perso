package com.ultratv.tv.nativeapp.ui.catalog

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * ▼ / ▲ dans une grille d'affiches : l'affiche de la MÊME colonne (signalé le 12 déc. : depuis une affiche du milieu, ▼ revenait
 * à la première colonne). Compose cherche la cible avant d'avoir placé la rangée qui entre à l'écran et prenait alors la
 * première affiche de cette rangée. Ici : l'affiche visée est focalisée directement ; pas encore placée → la grille défile
 * d'une rangée, puis le focus y va. Dernière rangée incomplète : ▼ va à la dernière affiche. Première rangée : ▲ n'est pas
 * pris (la bande des catégories le reçoit).
 */
internal class GridColumnFocus(private val state: LazyGridState, private val scope: CoroutineScope) {
    private val reqs = HashMap<Int, FocusRequester>()

    fun register(i: Int, r: FocusRequester) { reqs[i] = r }
    fun unregister(i: Int, r: FocusRequester) { if (reqs[i] === r) reqs.remove(i) }

    /** Cible de ▼ / ▲ depuis [i], ou null (laisser faire le système). */
    fun target(i: Int, down: Boolean, columns: Int, count: Int): Int? {
        if (columns <= 1 || i < 0 || i >= count) return null
        val t = if (down) i + columns else i - columns
        if (t < 0) return null
        if (t >= count) return if (i / columns < (count - 1) / columns) count - 1 else null
        return t
    }

    fun move(t: Int, down: Boolean) {
        if (reqs[t]?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true) return
        scope.launch {
            val info = state.layoutInfo
            val h = info.visibleItemsInfo.firstOrNull()?.size?.height ?: 0
            if (h > 0) state.scrollBy(((h + info.mainAxisItemSpacing) * (if (down) 1 else -1)).toFloat())
            repeat(4) {
                withFrameNanos { }
                if (reqs[t]?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true) return@launch
            }
            // Toujours pas placée (saut de plusieurs rangées) : la grille va à elle.
            state.scrollToItem(t)
            repeat(4) {
                withFrameNanos { }
                if (reqs[t]?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true) return@launch
            }
        }
    }
}

@Composable
internal fun rememberGridColumnFocus(state: LazyGridState): GridColumnFocus {
    val scope = rememberCoroutineScope()
    return remember(state, scope) { GridColumnFocus(state, scope) }
}

/** Affiche [i] d'une grille de [columns] colonnes et [count] affiches : ▼ / ▲ restent dans sa colonne (voir [GridColumnFocus]). */
internal fun Modifier.gridColumnFocus(g: GridColumnFocus?, i: Int, columns: Int, count: Int): Modifier = if (g == null) this else composed {
    val r = remember { FocusRequester() }
    DisposableEffect(g, i) { g.register(i, r); onDispose { g.unregister(i, r) } }
    this.focusRequester(r).onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown || (e.key != Key.DirectionDown && e.key != Key.DirectionUp)) return@onPreviewKeyEvent false
        val down = e.key == Key.DirectionDown
        val t = g.target(i, down, columns, count) ?: return@onPreviewKeyEvent false
        g.move(t, down); true
    }
}
