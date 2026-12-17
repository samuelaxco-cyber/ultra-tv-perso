package com.ultratv.tv.nativeapp.ui.catalog

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transformWhile

/**
 * Une rangée affichée ne bouge plus : la première liste NON vide est gardée (notes, classement ou synchro réécrivent la base
 * sans arrêt, et les affiches changeaient de place sous les yeux). Relue quand le filtre change ou à la réouverture de l'écran.
 */
internal fun <T> Flow<List<T>>.firstFilled(): Flow<List<T>> = transformWhile { emit(it); it.isEmpty() }

/** Les catégories déjà affichées gardent leur place ; les nouvelles arrivent à la fin, celles qui n'ont plus rien s'enlèvent. */
internal fun <T> keepOrder(shown: List<T>, fresh: List<T>, id: (T) -> String): List<T> {
    val place = shown.withIndex().associate { (i, t) -> id(t) to i }
    return fresh.sortedBy { place[id(it)] ?: Int.MAX_VALUE }
}
