package com.ultratv.tv.nativeapp.data.repo

/**
 * Plateformes de TMDB : le même service y figure plusieurs fois (« Amazon Prime Video » et « Amazon Prime Video with Ads »,
 * « Paramount Plus » et « Paramount Plus Amazon Channel »…). Une seule catégorie par service, sous son nom simple.
 */
object PlatformNames {
    private val SUFFIXES = listOf(
        Regex("""\s*\(?\b(?:(?:standard|basic|essential|premium)\s+)?(?:with ads|avec (?:annonces|pubs?|publicités?))\)?$""", RegexOption.IGNORE_CASE),
        Regex("""\s+(?:amazon|apple tv|roku(?: premium)?) channel$""", RegexOption.IGNORE_CASE),
        // Formule (« Paramount Plus Premium ») : seulement après un service connu, « YouTube Premium » est un vrai nom.
        Regex("""(?<=plus|\+|netflix)\s+(?:standard|basic|essential|premium)$""", RegexOption.IGNORE_CASE),
    )

    /** Nom sans la formule d'abonnement ni la boutique qui la revend. */
    fun clean(name: String): String {
        var n = name.trim()
        while (true) {
            val next = SUFFIXES.fold(n) { a, r -> a.replace(r, "").trim() }
            if (next == n || next.isEmpty()) return n
            n = next
        }
    }

    /** Clé de regroupement : même service = même clé. */
    fun key(name: String): String = when (val k = clean(name).lowercase().replace("+", " plus").replace(Regex("\\s+"), " ").trim()) {
        "prime video" -> "amazon prime video"
        "apple tv plus" -> "apple tv"
        else -> k
    }

    /** Codes à fondre dans un autre ([names] : code → nom) : la formule de base garde sa catégorie, à défaut le plus petit code. */
    fun aliases(names: Map<String, String>): Map<String, String> {
        val out = HashMap<String, String>()
        names.entries.filter { it.key.startsWith("PF_") }.groupBy { key(it.value) }.values.filter { it.size > 1 }.forEach { same ->
            val main = same.minWith(compareBy({ if (clean(it.value) == it.value.trim()) 0 else 1 }, { it.key.length }, { it.key })).key
            same.forEach { if (it.key != main) out[it.key] = main }
        }
        return out
    }
}
