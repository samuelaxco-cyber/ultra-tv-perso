package com.ultratv.tv.nativeapp.data.repo

import java.util.Calendar

/**
 * Catégories Ultra TV qui ne sont pas des genres : codes rangés dans `title_genre` (lvl = -1) à côté des genres, donc
 * servies par les mêmes requêtes (grille, rangées, compteurs). Ordre d'affichage : voir [sorted].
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
    fun isUltra(code: String) = isList(code) || isDecade(code) || isYear(code)

    /** Année récente (« Y_2025 ») : les [RECENT_YEARS] dernières années, la plus récente d'abord. */
    fun isYear(code: String) = code.length == 6 && code.startsWith("Y_") && code.drop(2).all(Char::isDigit)
    const val RECENT_YEARS = 3
    fun recentYears(nowMs: Long = System.currentTimeMillis()): List<Int> {
        val y = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }.get(java.util.Calendar.YEAR)
        return (0 until RECENT_YEARS).map { y - it }
    }

    // ── Familles ajoutées par la fiche TMDB complète et Wikidata ──────────────────────────────────────────────────
    /** Prix gagnés (Wikidata) : Oscars, Golden Globes, Emmy, César, Palme d'or, prix canadiens, prix québécois. */
    val PRIZES = listOf("PR_OSCAR", "PR_PALME", "PR_GLOBE", "PR_EMMY", "PR_CESAR", "PR_CANADA", "PR_QUEBEC")
    /** Adaptations (Wikidata) : d'un livre, d'une BD ou d'un manga, d'un jeu vidéo. */
    val ADAPTATIONS = listOf("AD_BOOK", "AD_COMIC", "AD_GAME")
    /** Âge conseillé (classement canadien, sinon américain). */
    val AGES = listOf("AG_ALL", "AG_13", "AG_16")

    /** Seuils d'affichage (titres du catalogue) : en dessous, la catégorie n'aide pas à choisir. */
    const val MIN_SAGA_TITLES = 2
    const val MIN_DIRECTOR_TITLES = 3
    const val MIN_ACTOR_TITLES = 4
    const val MIN_PLATFORM_TITLES = 5
    const val MIN_ADAPTATION_TITLES = 3

    /** Catégories dont le nom vient des données (saga, réalisateur, acteur, plateforme) : table cat_name. */
    fun isDynamic(c: String) = c.startsWith("SG_") || c.startsWith("RE_") || c.startsWith("AC_") || c.startsWith("PF_")

    /** Tout sauf les genres : listes, décennies, thèmes, pays, prix, adaptations, âge, plateformes, sagas, équipe. */
    fun isExtra(code: String) = isUltra(code) || UltraThemes.isTheme(code) || UltraThemes.isCountry(code) || familyIndex(code) >= 5

    /** Rang d'affichage : listes et années, prix, adaptations, thèmes, pays, genres, âge, plateformes, décennies, sagas, réalisateurs, acteurs, « Autres ». */
    private fun displayRank(c: String): Int = if (isYear(c)) 0 else when (familyIndex(c)) {
        0 -> 0; 5 -> 1; 6 -> 2; 1 -> 3; 2 -> 4; 3 -> if (c == GenreGrouping.OTHER_CODE) 12 else 5; 7 -> 6; 8 -> 7; 4 -> 8; 9 -> 9; 10 -> 10; else -> 11
    }

    private fun fixedOrder(c: String): Int = when {
        isHead(c) -> headRank(c); isDecade(c) -> DECADES.indexOf(c); c in PRIZES -> PRIZES.indexOf(c); c in AGES -> AGES.indexOf(c); else -> -1
    }

    /** Tête de l'écran (demande du 30 déc.) : Dernières sorties, années (2026, 2025, 2024), Populaires, Les mieux notés. */
    fun isHead(c: String) = isList(c) || isYear(c)
    private fun headRank(c: String): Int = when {
        c == NEW -> 0; isYear(c) -> 10_000 - c.drop(2).toInt(); c == POPULAR -> 20_000; else -> 20_001
    }

    /** Remet la tête à sa place : les listes sont refaites en base à chaque passage et reviendraient sinon à la fin de l'écran. */
    fun <T> headFirst(entries: List<T>, code: (T) -> String): List<T> {
        val (head, rest) = entries.partition { isHead(code(it)) }
        return head.sortedBy { headRank(code(it)) } + rest
    }

    /** Rangées par famille sur l'écran Films / Séries (les plus fournies) ; tout le reste se trouve dans le panneau « Catégories ». */
    private fun maxRows(c: String): Int = when (familyIndex(c)) {
        1 -> 8; 5 -> 3; 6 -> 2; 7 -> 0; 8 -> 5; 9 -> 6; 10 -> 2; 11 -> 2; else -> Int.MAX_VALUE
    }

    /** Catégories montrées en rangées : sans « Années 2020 » (doublon des années récentes), l'âge, « Autres », ni les longues suites de noms. */
    fun <T> forRows(entries: List<T>, code: (T) -> String): List<T> {
        val seen = HashMap<Int, Int>()
        return entries.filter {
            val c = code(it)
            if (c == GenreGrouping.OTHER_CODE || c == "D_2020") return@filter false
            val n = (seen[familyIndex(c)] ?: 0) + 1
            seen[familyIndex(c)] = n
            n <= maxRows(c)
        }.ifEmpty { entries }
    }

    private fun minTitles(c: String): Int = when {
        UltraThemes.isCountry(c) -> UltraThemes.MIN_COUNTRY_TITLES
        UltraThemes.isTheme(c) -> UltraThemes.MIN_THEME_TITLES
        c.startsWith("SG_") -> MIN_SAGA_TITLES
        c.startsWith("RE_") -> MIN_DIRECTOR_TITLES
        c.startsWith("AC_") -> MIN_ACTOR_TITLES
        c.startsWith("PF_") -> MIN_PLATFORM_TITLES
        c.startsWith("AD_") -> MIN_ADAPTATION_TITLES
        else -> 0
    }

    /**
     * Ordre d'affichage : tête ([isHead]), prix, adaptations, thèmes, pays, genres, âge, plateformes, décennies, sagas, réalisateurs,
     * acteurs, « Autres » ; dans une famille, ordre fixe s'il y en a un, sinon du plus fourni au moins fourni. Les catégories
     * trop peu fournies (pays, thèmes, sagas, équipe, plateformes, adaptations) sont retirées.
     */
    fun <T> sorted(entries: List<T>, code: (T) -> String, count: (T) -> Int): List<T> =
        entries.filter { !UltraThemes.isCountry(code(it)) && count(it) >= minTitles(code(it)) }
            .sortedWith(compareBy<T>(
                { displayRank(code(it)) },
                { val c = code(it); fixedOrder(c).takeIf { o -> o >= 0 } ?: -count(it) },
                { code(it) },
            ))

    /**
     * Catégories combinées : un titre doit appartenir à AU MOINS une catégorie de chaque famille choisie (« Canada + Action »
     * = canadiens ET d'action ; « Canada + France » = l'un OU l'autre). [nf] : nombre de familles distinctes ; la requête
     * compte, pour chaque titre, les familles distinctes trouvées parmi [codes] (même découpage que [familyIndex], en SQL).
     */
    data class Combo(val codes: List<String>, val nf: Int)

    fun combo(codes: Collection<String>): Combo {
        val c = codes.distinct()
        return Combo(c, c.map(::familyIndex).distinct().size)
    }

    /**
     * Famille d'un code, par son préfixe (même découpage que les requêtes SQL de GenreDao / Daos) : 0 listes, 1 thèmes, 2 pays,
     * 3 genres et « Autres », 4 décennies et années, 5 prix, 6 adaptations, 7 âge, 8 plateformes, 9 sagas, 10 réalisateurs, 11 acteurs.
     */
    fun familyIndex(c: String): Int = when {
        c.startsWith("L_") -> 0; c.startsWith("T_") -> 1; c.startsWith("C_") -> 2; c.startsWith("D_") || c.startsWith("Y_") -> 4
        c.startsWith("PR_") -> 5; c.startsWith("AD_") -> 6; c.startsWith("AG_") -> 7; c.startsWith("PF_") -> 8
        c.startsWith("SG_") -> 9; c.startsWith("RE_") -> 10; c.startsWith("AC_") -> 11
        else -> 3
    }
}
