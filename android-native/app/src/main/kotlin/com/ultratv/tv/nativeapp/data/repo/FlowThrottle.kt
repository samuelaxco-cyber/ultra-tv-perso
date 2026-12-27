package com.ultratv.tv.nativeapp.data.repo

import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.produce
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.transform

/**
 * Au plus une valeur toutes les [ms] millisecondes, la PREMIÈRE tout de suite, puis toujours la plus récente.
 * Room ré-émet ses requêtes (COUNT, GROUP BY…) à CHAQUE écriture de la table : pendant une synchro, des centaines
 * de fois par seconde. Une seule souscription en amont (merge(take(1), drop(1).sample()) en lançait deux).
 */
fun <T> Flow<T>.atMostEvery(ms: Long): Flow<T> = conflate().transform { emit(it); delay(ms) }

/**
 * Pendant une synchro ([syncing] = true), ne lit la source qu'UNE fois (instantané) au lieu de l'observer : une requête Room
 * observée est relancée à CHAQUE lot inséré (des centaines de fois pour 55 000 chaînes) — [atMostEvery] ne limite que ce qui
 * est ÉMIS, pas les requêtes. Le suivi complet reprend à la fin de la synchro (une relecture), l'écran affiche alors le
 * résultat final au lieu de clignoter pendant l'écriture.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> Flow<T>.snapshotWhile(syncing: Flow<Boolean>): Flow<T> =
    syncing.distinctUntilChanged().flatMapLatest { busy -> if (busy) this.take(1) else this }

/**
 * Regroupe une rafale : émet la DERNIÈRE valeur après [quietMs] sans nouvelle valeur, au plus tard [maxMs] après la
 * première valeur en attente (un flux continu n'est jamais retenu sans fin). À la fin de la source, la valeur en attente
 * est émise ; erreurs et annulation sont propagées. Aucune horloge système : seulement des délais (temps virtuel en test).
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> Flow<T>.settle(quietMs: Long, maxMs: Long): Flow<T> = flow {
    coroutineScope {
        val values = produce { this@settle.collect { send(it) } }
        var pending: T? = null
        var waiting = false
        // Échéance de [maxMs] : non nulle tant qu'une valeur attend.
        var deadline: Job? = null
        var open = true
        while (open) {
            var due = false
            val limit = deadline
            select<Unit> {
                // En premier : une source sans répit ne doit pas faire oublier l'échéance.
                if (limit != null) limit.onJoin { due = true }
                values.onReceiveCatching { r ->
                    if (r.isClosed) {
                        r.exceptionOrNull()?.let { throw it }
                        open = false
                        due = true
                    } else {
                        pending = r.getOrThrow()
                        waiting = true
                        if (deadline == null) deadline = launch { delay(maxMs) }
                    }
                }
                if (limit != null) onTimeout(quietMs) { due = true }
            }
            if (due && waiting) {
                deadline?.cancel()
                deadline = null
                waiting = false
                @Suppress("UNCHECKED_CAST")
                val value = pending as T
                pending = null
                emit(value)
            }
        }
    }
}
