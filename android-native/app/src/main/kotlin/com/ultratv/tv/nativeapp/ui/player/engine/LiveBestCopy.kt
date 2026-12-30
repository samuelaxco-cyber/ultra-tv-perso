package com.ultratv.tv.nativeapp.ui.player.engine

import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.quality.MeasuredQuality
import com.ultratv.tv.nativeapp.data.repo.LiveUltra

/**
 * Copies d'une chaîne vues à l'écran pendant la session, avec leur netteté MESURÉE (jamais écrites sur disque). Constat du
 * 29 déc. : RDS regardé en 1080p, retour sur la chaîne par une autre ligne du fournisseur, image en 720p. Une ligne moins
 * nette d'une même chaîne lance donc la copie la plus nette déjà vue. Une copie choisie à la main (« Autres sources »,
 * « Autres qualités ») coupe cette règle pour sa chaîne, une copie en panne n'est pas reprise.
 */
class LiveBestCopy(private val memory: LiveCopyMemory = LiveCopyMemory.session) {
    private val seen = LinkedHashMap<String, Pair<ChannelEntity, Int>>()
    private val chosen = LinkedHashMap<String, ChannelEntity>()

    /** [c] joue, image mesurée à [packed] (voir [MeasuredQuality]). */
    @Synchronized
    fun played(c: ChannelEntity, packed: Int) { seen.putRecent(LiveCopyPlan.keyOf(c), c to packed) }

    /** Copie demandée expressément par la personne. */
    @Synchronized
    fun choose(c: ChannelEntity) { chosen.putRecent(LiveCopyPlan.keyOf(c), c) }

    /**
     * Copie à lancer pour [c] : [c] elle-même, sauf si une copie nettement meilleure est connue parmi celles de la session et
     * [others] (autres qualités, mesure lue par [measured]). [cap] : qualité à ne pas dépasser (0 = aucune).
     */
    @Synchronized
    fun best(c: ChannelEntity, others: List<ChannelEntity> = emptyList(), cap: Int = 0, locked: Set<String> = emptySet(), measured: (String) -> Int?): ChannelEntity {
        if (chosen.values.any { sameStation(it, c) }) return c
        val own = MeasuredQuality.effectiveTier(c.quality, seen[LiveCopyPlan.keyOf(c)]?.second ?: measured(LiveCopyPlan.keyOf(c)))
        val known = seen.values + others.mapNotNull { o -> measured(LiveCopyPlan.keyOf(o))?.let { o to it } }
        return known.filter { (o, m) ->
            val tier = MeasuredQuality.tierOfPacked(m); val key = LiveCopyPlan.keyOf(o)
            tier > own && (cap == 0 || tier <= cap) && key !in locked && o.streamUrl.isNotBlank() && !memory.isFailed(key) && sameStation(o, c)
        }.maxByOrNull { it.second }?.first ?: c
    }

    private fun <V> LinkedHashMap<String, V>.putRecent(k: String, v: V) { remove(k); put(k, v); while (size > MAX) remove(keys.first()) }

    companion object {
        private const val MAX = 60
        val session = LiveBestCopy()

        /** Même chaîne : reconnue par la référence (région comprise), sinon même titre, même langue et même pays. */
        fun sameStation(a: ChannelEntity, b: ChannelEntity): Boolean {
            if (a.providerId != b.providerId) return false
            val x = station(a); val y = station(b)
            if (x != null || y != null) return x == y
            return a.title.equals(b.title, ignoreCase = true) && a.lang == b.lang && (a.country == null || b.country == null || a.country == b.country)
        }

        private fun station(c: ChannelEntity): String? =
            LiveUltra.match(LiveUltra.Cand(c.id, c.name, c.title, c.country, c.quality, c.flags, c.categoryId))?.let { "${it.ref.key}|${it.region.orEmpty()}" }
    }
}
