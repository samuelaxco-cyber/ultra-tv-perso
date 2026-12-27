package com.ultratv.tv.nativeapp.data.versions

import com.ultratv.tv.nativeapp.data.db.MovieEntity
import com.ultratv.tv.nativeapp.data.db.SeriesEntity

/**
 * Choix du représentant d'un groupe de copies PARMI LES COPIES VISIBLES, pour les rangées filtrées en Kotlin après la requête
 * (profil : catégorie masquée / verrouillée / adulte, titre adulte — voir HomeGuard). Même règle et même départage que le SQL
 * (`refreshGroupReps` et les requêtes `NOT EXISTS`) : plus grand `repScore`, puis plus petit
 * identifiant du FOURNISSEUR (`remoteId`, le même sur tous les appareils : la télé et le téléphone montrent la même copie). Une ligne sans clé (`groupKey` vide,
 * pas encore regroupée) reste toujours. L'ordre de la liste est conservé : la copie retenue garde SA place.
 *
 * Fonction pure : [visible] est appliqué AVANT le choix, de sorte qu'un titre dont la meilleure copie est masquée reste montré par
 * une autre copie visible.
 */
object BestCopies {
    fun <T, K : Comparable<K>> pick(
        items: List<T>, visible: (T) -> Boolean,
        providerId: (T) -> Long, groupKey: (T) -> String, repScore: (T) -> Int, id: (T) -> K,
    ): List<T> {
        val shown = items.filter(visible)
        val eff = effectiveKeys(shown, providerId, groupKey)
        val winner = HashMap<Pair<Long, String>, T>()
        for (x in shown) {
            val key = eff.getValue(x)
            if (key.isEmpty()) continue
            val k = providerId(x) to key
            val w = winner[k]
            if (w == null || repScore(x) > repScore(w) || (repScore(x) == repScore(w) && id(x) < id(w))) winner[k] = x
        }
        return shown.filter { x -> eff.getValue(x).let { it.isEmpty() || winner[providerId(x) to it] === x } }
    }

    /**
     * Clé de chaque élément, une copie SANS année (« titre|0 », voir TitleGroup) rattachée à la copie du même titre AVEC année
     * de la même source quand la liste n'en contient qu'une : « Gabriella - 2026 [MULTI-SUB] » et « Gabriella - » font une
     * seule carte. Plusieurs années pour ce titre (vrais homonymes) : la copie sans année garde sa propre carte.
     */
    private fun <T> effectiveKeys(shown: List<T>, providerId: (T) -> Long, groupKey: (T) -> String): Map<T, String> {
        val years = HashMap<Pair<Long, String>, MutableSet<String>>()
        for (x in shown) {
            val k = groupKey(x)
            val i = k.lastIndexOf('|')
            if (i <= 0 || k.substring(i + 1) == NO_YEAR) continue
            years.getOrPut(providerId(x) to k.substring(0, i)) { HashSet() } += k.substring(i + 1)
        }
        val out = java.util.IdentityHashMap<T, String>()
        for (x in shown) {
            val k = groupKey(x)
            val i = k.lastIndexOf('|')
            out[x] = if (i > 0 && k.substring(i + 1) == NO_YEAR) {
                years[providerId(x) to k.substring(0, i)]?.singleOrNull()?.let { k.substring(0, i) + "|" + it } ?: k
            } else k
        }
        return out
    }

    private const val NO_YEAR = "0"
}

/** [preferredLang] non vide (suggestions de l'accueil) : la copie de cette langue passe avant la qualité ([HomeLanguage.rank]). */
fun List<MovieEntity>.bestCopies(preferredLang: String = "", visible: (MovieEntity) -> Boolean = { true }): List<MovieEntity> =
    BestCopies.pick(this, visible, { it.providerId }, { it.groupKey }, { HomeLanguage.rank(it.lang, preferredLang) * LANG_WEIGHT + it.repScore }, { it.remoteId })

@JvmName("bestSeriesCopies")
fun List<SeriesEntity>.bestCopies(preferredLang: String = "", visible: (SeriesEntity) -> Boolean = { true }): List<SeriesEntity> =
    BestCopies.pick(this, visible, { it.providerId }, { it.groupKey }, { HomeLanguage.rank(it.lang, preferredLang) * LANG_WEIGHT + it.repScore }, { it.remoteId })

/** Plus grand que tout `repScore` (affiche + qualité). */
private const val LANG_WEIGHT = 1_000
