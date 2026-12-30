package com.ultratv.tv.nativeapp.ui.player.engine

import com.ultratv.tv.nativeapp.data.db.ChannelEntity

/**
 * Copies d'une même chaîne déjà tombées en panne (durée de vie de l'appli, jamais écrit sur disque). Une copie en panne
 * n'est pas reproposée avant [forgetMs] : pas de va-et-vient entre deux sources cassées. Au plus [maxSwitches] changements
 * d'affilée pour une chaîne : au-delà, la panne vient sans doute de la connexion, l'écran d'erreur reprend la main.
 */
class LiveCopyMemory(
    private val forgetMs: Long = 15 * 60_000L,
    private val maxSwitches: Int = 4,
    private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    private val failed = HashMap<String, Long>()

    /** [current] vient de tomber en panne : meilleure copie restante parmi [ordered] (de la meilleure à la moins bonne), ou null. */
    @Synchronized
    fun next(current: String, ordered: List<String>): String? {
        val now = nowMs()
        failed.values.removeAll { now - it >= forgetMs }
        failed[current] = now
        if ((ordered + current).distinct().count { it in failed } > maxSwitches) return null
        return ordered.firstOrNull { it !in failed }
    }

    /** [key] est-elle tombée en panne récemment ? */
    @Synchronized
    fun isFailed(key: String): Boolean = failed[key]?.let { nowMs() - it < forgetMs } == true

    /** « Réessayer » demandé par la personne : toutes les copies redeviennent possibles. */
    @Synchronized
    fun clear() { failed.clear() }

    companion object { val session = LiveCopyMemory() }
}

/** Autres copies utilisables d'une chaîne, dans l'ordre d'essai (pur, testé). */
object LiveCopyPlan {
    fun keyOf(c: ChannelEntity) = "${c.providerId}:${c.remoteId}"

    /**
     * [known] : copies reconnues par la référence, de la meilleure à la moins bonne ; [variants] : même titre et même langue.
     * Le même titre passe avant une autre station de la même chaîne (TVA Québec avant TVA Montréal). Écartés : la copie en
     * cours, la même adresse sous un autre numéro, un autre pays, les catégories masquées par le profil.
     */
    fun order(current: ChannelEntity, known: List<ChannelEntity>, variants: List<ChannelEntity>, hidden: Set<String>): List<ChannelEntity> {
        val knownKeys = known.mapTo(HashSet()) { keyOf(it) }
        return (known.sortedByDescending { it.title.equals(current.title, ignoreCase = true) } + variants)
            .distinctBy { keyOf(it) }
            .filter { c ->
                c.providerId == current.providerId && c.remoteId != current.remoteId && c.streamUrl.isNotBlank() && c.streamUrl != current.streamUrl &&
                    (keyOf(c) in knownKeys || c.country == null || current.country == null || c.country == current.country) &&
                    "LIVE:${c.providerId}:${c.categoryId}" !in hidden
            }
            .distinctBy { it.streamUrl }
    }
}
