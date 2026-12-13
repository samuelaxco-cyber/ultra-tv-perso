package com.ultratv.tv.nativeapp.data.repo

import java.util.Calendar

/**
 * Catégories Ultra TV qui ne sont pas des genres : codes rangés dans `title_genre` (lvl = -1) à côté des genres, donc
 * servies par les mêmes requêtes (grille, rangées, compteurs). Ordre d'affichage : listes, thèmes, pays, genres, décennies, « Autres ».
 */
object CatalogLists {
    const val NEW = "L_NEW"
    const val POPULAR = "L_POP"
    const val TOP = "L_TOP"
    val LISTS = listOf(NEW, POPULAR, TOP)
    val DECADES = listOf("D_2020", "D_2010", "D_2000", "D_1990", "D_1980", "D_OLD")

    /** Nombre de titres de « Populaires ». */
    const val POPULAR_SIZE = 300

    /** « Les mieux notés » : note TMDB minimale et nombre de votes minimal (films, puis séries). */
    fun topThreshold(movies: Boolean): Pair<Double, Int> = if (movies) 7.5 to 1_000 else 8.0 to 300

    /** Fenêtre des Nouveautés : sortie dans les 12 derniers mois (jusqu'à 30 jours à venir) ; sans date TMDB, année du fournisseur. */
    data class Window(val from: String, val to: String, val minYear: Int)

    fun newWindow(nowMs: Long): Window {
        val c = Calendar.getInstance().apply { timeInMillis = nowMs }
        val year = c.get(Calendar.YEAR); val month = c.get(Calendar.MONTH) + 1
        fun fmt(cal: Calendar) = String.format(java.util.Locale.ROOT, "%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        val from = Calendar.getInstance().apply { timeInMillis = nowMs; add(Calendar.YEAR, -1) }
        val to = Calendar.getInstance().apply { timeInMillis = nowMs; add(Calendar.DAY_OF_MONTH, 30) }
        // Premier semestre : l'année en cours compte encore peu de titres, l'année passée aussi.
        return Window(fmt(from), fmt(to), if (month <= 6) year - 1 else year)
    }

    fun isList(code: String) = code in LISTS
    fun isDecade(code: String) = code in DECADES
    /** Listes et décennies (refaites en SQL à chaque passage, lvl = -1). */
    fun isUltra(code: String) = isList(code) || isDecade(code)

    /** Tout sauf les genres : listes, décennies, thèmes, pays. */
    fun isExtra(code: String) = isUltra(code) || UltraThemes.isTheme(code) || UltraThemes.isCountry(code)

    /** Rang d'une famille : listes, thèmes, pays, genres, décennies, « Autres ». */
    private fun family(c: String): Int = when {
        isList(c) -> 0; UltraThemes.isTheme(c) -> 1; UltraThemes.isCountry(c) -> 2; isDecade(c) -> 4; c == GenreGrouping.OTHER_CODE -> 5; else -> 3
    }

    /**
     * Ordre d'affichage : listes (ordre fixe), thèmes, pays, genres (chacun du plus fourni au moins fourni), décennies (récentes
     * d'abord), « Autres ». Les pays et thèmes trop peu fournis sont retirés.
     */
    fun <T> sorted(entries: List<T>, code: (T) -> String, count: (T) -> Int): List<T> =
        entries.filter {
            val c = code(it)
            when { UltraThemes.isCountry(c) -> count(it) >= UltraThemes.MIN_COUNTRY_TITLES; UltraThemes.isTheme(c) -> count(it) >= UltraThemes.MIN_THEME_TITLES; else -> true }
        }.sortedWith(compareBy<T>(
            { family(code(it)) },
            { val c = code(it); when { isList(c) -> LISTS.indexOf(c); isDecade(c) -> DECADES.indexOf(c); else -> -count(it) } },
            { code(it) },
        ))

    /**
     * Catégories combinées, rangées par famille (listes, thèmes, pays, genres, décennies) : un titre doit appartenir à AU MOINS
     * une catégorie de chaque famille choisie. « Canada + Action » = canadiens ET d'action ; « Canada + France » = l'un OU l'autre.
     */
    data class Combo(val g1: List<String>, val g2: List<String>, val g3: List<String>, val g4: List<String>, val g5: List<String>) {
        val n1 get() = g1.size; val n2 get() = g2.size; val n3 get() = g3.size; val n4 get() = g4.size; val n5 get() = g5.size
    }

    fun combo(codes: Collection<String>): Combo {
        val by = codes.distinct().groupBy { familyIndex(it) }
        fun f(i: Int) = by[i].orEmpty()
        return Combo(f(0), f(1), f(2), f(3), f(4))
    }

    /** 0 listes, 1 thèmes, 2 pays, 3 genres (et « Autres »), 4 décennies. */
    fun familyIndex(c: String): Int = when { isList(c) -> 0; UltraThemes.isTheme(c) -> 1; UltraThemes.isCountry(c) -> 2; isDecade(c) -> 4; else -> 3 }
}
