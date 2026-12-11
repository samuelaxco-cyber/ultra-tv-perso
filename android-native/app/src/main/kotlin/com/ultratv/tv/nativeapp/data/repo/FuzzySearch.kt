package com.ultratv.tv.nativeapp.data.repo

import java.text.Normalizer

/**
 * Recherche tolérante aux fautes de frappe (« brekin bad » → Breaking Bad), en repli quand la recherche exacte
 * (FTS) ne trouve aucun film ni série. Deux temps : des candidats par FTS sur le DÉBUT de chaque mot (3 lettres,
 * mots reliés par OR), puis un classement par distance d'édition mot à mot. Logique pure, testée à part.
 */
object FuzzySearch {
    /** Score minimal (0..1) pour retenir un titre. */
    const val THRESHOLD = 0.72

    /** Requête FTS4 des candidats : préfixes de 3 lettres, au moins un mot de 3 lettres ; null sinon. */
    fun candidateMatch(raw: String): String? {
        val pre = tokens(raw).filter { it.length >= 3 }.map { it.take(3) }.distinct().take(6)
        if (pre.isEmpty()) return null
        return pre.joinToString(" OR ") { "$it*" }
    }

    /** Minuscules, sans accents ni ponctuation, mots séparés ; arabe plié comme la recherche ([ArabicFold]). */
    fun tokens(s: String): List<String> {
        // Appelé 3 fois par titre à la synchro (clé de tri, clé de regroupement) : AUCUNE expression régulière ici. Avant,
        // deux Regex (\p{Mn}, [^\p{L}\p{N}]) étaient COMPILÉES à chaque appel : quasi gratuit sur la JVM du banc, mais
        // ~17 ms par titre sur Fire Stick (ICU) — 30 000 films = 8 à 12 min de synchro quand la liste du fournisseur change.
        // Même résultat : marques combinantes (Mn) retirées après NFD, mots = suites de lettres (L) et de chiffres (N).
        val folded = ArabicFold.fold(s)
        val text = if (folded.all { it.code < 128 }) folded else Normalizer.normalize(folded, Normalizer.Form.NFD)
        val out = ArrayList<String>(8)
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            when (Character.getType(cp)) {
                Character.NON_SPACING_MARK.toInt() -> Unit
                Character.UPPERCASE_LETTER.toInt(), Character.LOWERCASE_LETTER.toInt(), Character.TITLECASE_LETTER.toInt(),
                Character.MODIFIER_LETTER.toInt(), Character.OTHER_LETTER.toInt(),
                Character.DECIMAL_DIGIT_NUMBER.toInt(), Character.LETTER_NUMBER.toInt(), Character.OTHER_NUMBER.toInt() -> sb.appendCodePoint(cp)
                else -> if (sb.isNotEmpty()) { out += sb.toString(); sb.setLength(0) }
            }
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    /**
     * Ressemblance (0..1) entre la saisie et un titre : pour chaque mot saisi, le mot du titre le plus proche
     * (distance d'édition rapportée à la longueur), moyenne pondérée par la longueur des mots saisis.
     */
    fun score(query: String, title: String): Double {
        val q = tokens(query).filter { it.length >= 2 }
        val t = tokens(title)
        if (q.isEmpty() || t.isEmpty()) return 0.0
        var sum = 0.0; var weight = 0
        for (w in q) {
            val best = t.maxOf { x -> similarity(w, x) }
            sum += best * w.length; weight += w.length
        }
        return sum / weight
    }

    /** Titres ressemblants, du plus proche au moins proche. */
    fun <T> rank(query: String, items: List<T>, title: (T) -> String, limit: Int): List<T> =
        items.asSequence()
            .map { it to score(query, title(it)) }
            .filter { it.second >= THRESHOLD }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(limit)
            .toList()

    /** 1 − distance de Damerau-Levenshtein / longueur du plus long ; un mot saisi plus court compte comme préfixe. */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        // Saisie en cours : « break » contre « breaking » ne doit pas être pénalisé par la fin manquante.
        val bb = if (b.length > a.length + 1) b.take(a.length + 1) else b
        val d = distance(a, bb)
        return 1.0 - d.toDouble() / maxOf(a.length, bb.length)
    }

    private fun distance(a: String, b: String): Int {
        val n = a.length; val m = b.length
        if (n == 0) return m
        if (m == 0) return n
        val d = Array(n + 1) { IntArray(m + 1) }
        for (i in 0..n) d[i][0] = i
        for (j in 0..m) d[0][j] = j
        for (i in 1..n) for (j in 1..m) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
            d[i][j] = v
        }
        return d[n][m]
    }
}
