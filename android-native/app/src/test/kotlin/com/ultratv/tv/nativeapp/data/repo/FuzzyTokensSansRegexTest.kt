package com.ultratv.tv.nativeapp.data.repo

import java.text.Normalizer
import org.junit.Assert.assertEquals
import org.junit.Test

/** [FuzzySearch.tokens] sans expression régulière (1.5.23) : même découpage que l'ancienne version à Regex. */
class FuzzyTokensSansRegexTest {
    private fun ancien(s: String): List<String> =
        Normalizer.normalize(ArabicFold.fold(s), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }

    @Test
    fun memeDecoupageQueLAncienneVersion() {
        val titres = listOf(
            "", "   ", "Breaking Bad", "FR | Le Seigneur des Anneaux : La Communauté de l'Anneau (2001)", "Amélie Poulain",
            "Ça — l'été ², ½ et Ⅳ", "[4K] Dune: Part Two (2024) MULTI", "VF - L'Été où j'ai appris à voler", "Pokémon 3: Le Sort de l'Unown",
            "مسلسل الحفرة", "أحلام إسماعيل", "Ñandú – São Paulo", "x_y.z--w", "Señor 2: Ñ", "Crème brûlée & co.", "ŒUVRE",
            "日本語のタイトル 2", "Ελληνικά Γράμματα", "Русский Фильм 3", "AR: مسلسل 7", "Ⓐ test ①", "tab\there", "Ⅻ moments",
        )
        for (t in titres) assertEquals(t, ancien(t), FuzzySearch.tokens(t))
    }
}
