package com.ultratv.tv.nativeapp.data.sync

import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Priorité « arrière-plan » pour le travail lourd de la synchro (analyse JSON / XML, conversion, écriture Room, copie réseau).
 * Sur une box à 4 petits cœurs, ces fils tournaient à la même priorité que le fil d'interface : l'écran saccadait
 * (« Davey! duration=1–3 s ») pendant toute la synchro. En priorité d'arrière-plan, l'ordonnanceur donne la main à
 * l'interface dès qu'elle a une image à produire. La priorité d'origine du fil (partagé, issu d'un pool) est restaurée.
 */
object SyncThread {
    /**
     * Sous la priorité « arrière-plan » (10) : à 10 et plus, Android 9 (Fire OS 7) place aussi le fil dans le groupe CPU
     * d'arrière-plan, qui ne reçoit qu'une petite part du processeur — la synchro du Fire Stick 4K durait des minutes.
     * DEFAULT + 4 cède toujours la main au fil d'interface, sans ce plafond.
     */
    const val PRIORITY = android.os.Process.THREAD_PRIORITY_DEFAULT + 4
    /** Priorité restaurée à chaque suspension, puis réappliquée sur le fil de reprise. */
    private object BackgroundPriority : ThreadContextElement<Int?>, AbstractCoroutineContextElement(Key) {
        object Key : CoroutineContext.Key<BackgroundPriority>
        override fun updateThreadContext(context: CoroutineContext): Int? {
            val previous = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrNull()
            runCatching { android.os.Process.setThreadPriority(PRIORITY) }
            return previous
        }
        override fun restoreThreadContext(context: CoroutineContext, oldState: Int?) {
            if (oldState != null) runCatching { android.os.Process.setThreadPriority(oldState) }
        }
    }

    suspend fun <T> backgroundSuspend(block: suspend () -> T): T = withContext(BackgroundPriority) { block() }

    inline fun <T> background(block: () -> T): T {
        val previous = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrNull()
        runCatching { android.os.Process.setThreadPriority(PRIORITY) }
        try {
            return block()
        } finally {
            if (previous != null) runCatching { android.os.Process.setThreadPriority(previous) }
        }
    }
}
