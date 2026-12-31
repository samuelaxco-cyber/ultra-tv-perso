package com.ultratv.tv.nativeapp.i18n

import com.ultratv.tv.nativeapp.data.repo.Genre
import com.ultratv.tv.nativeapp.ui.catalog.CatalogLayout
import com.ultratv.tv.nativeapp.ui.catalog.CategorySource
import com.ultratv.tv.nativeapp.R

/** Textes des écrans Films / Séries « catégories + grille » et des genres automatiques (EN / FR / ES / AR). */

fun DesignStrings.catalogCategoriesTitle(movies: Boolean) =
    if (movies) tx(R.string.cat_catalog_categories_title_1)
    else tx(R.string.cat_catalog_categories_title_2)

fun DesignStrings.categoriesCount(n: Int) = tx(R.string.cat_categories_count, n)

// Nouvelles catégories masquées d'office par une synchro : ligne discrète de Réglages › Catégories.
fun DesignStrings.newMaskedCategories(n: Int) = tp(R.plurals.cat_new_masked, n, n)
val DesignStrings.newMaskedCategoriesHint get() = tx(R.string.cat_new_masked_hint)

fun DesignStrings.catalogSourceName(s: CategorySource) = when (s) {
    CategorySource.GENRES -> tx(R.string.cat_catalog_source_name_genres)
    CategorySource.PROVIDER -> tx(R.string.cat_catalog_source_name_provider)
}

fun DesignStrings.catalogLayoutName(l: CatalogLayout) = when (l) {
    CatalogLayout.SPLIT -> tx(R.string.cat_catalog_layout_name_split)
    CatalogLayout.ROWS -> tx(R.string.cat_catalog_layout_name_rows)
}

/** [setting] 0 = automatique ; [auto] = nombre de colonnes que l'automatique retient. */
fun DesignStrings.catalogColumnsName(setting: Int, auto: Int) =
    if (setting == 0) tx(R.string.cat_catalog_columns_name_1, auto)
    else tx(R.string.cat_catalog_columns_name_2, setting)

val DesignStrings.genreHint get() = tx(R.string.cat_genre_hint)

fun DesignStrings.genreDetecting(done: Int, total: Int, percent: Int): String = progressText(tx(R.string.cat_n), done, total, percent)

/** « Classement TMDB 1 200 / 17 451 · 7 % » (fiches légères des catégories Ultra TV). */
fun DesignStrings.metaReadingProgress(done: Int, total: Int, percent: Int): String = progressText(tx(R.string.cat_meta_reading), done, total, percent)

/** Notes combinées : libellés de la fiche et limites du classement. */
val DesignStrings.ratingAverage get() = tx(R.string.rating_average)
val DesignStrings.ratingProvider get() = tx(R.string.rating_provider)
fun DesignStrings.ratingRankProgress(done: Int, total: Int): String = tx(R.string.rating_rank_progress, count(done), count(total))
val DesignStrings.ratingRankQuota get() = tx(R.string.rating_rank_quota)
val DesignStrings.ratingRankUnpaired get() = tx(R.string.rating_rank_unpaired)

private fun DesignStrings.count(v: Int): String = String.format(java.util.Locale.ROOT, "%,d", v).replace(',', if (lang == AppLang.French || lang == AppLang.Spanish) '\u00A0' else ',')

private fun DesignStrings.progressText(label: String, done: Int, total: Int, percent: Int): String {
    fun n(v: Int): String = String.format(java.util.Locale.ROOT, "%,d", v).replace(',', if (lang == AppLang.French || lang == AppLang.Spanish) ' ' else ',')
    val pct = if (lang == AppLang.French) "$percent %" else "$percent%"
    return label + " ${n(done)} / ${n(total)} · $pct"
}

val DesignStrings.catalogEmptyDetecting get() = tx(R.string.cat_catalog_empty_detecting)

val DesignStrings.catalogSourcePick get() = tx(R.string.cat_catalog_source_pick)
val DesignStrings.comboPill get() = tx(R.string.cat_combo_pill)
val DesignStrings.comboTitle get() = tx(R.string.cat_combo_title)
val DesignStrings.comboHint get() = tx(R.string.cat_combo_hint)
fun DesignStrings.comboShow(n: Int) = tx(R.string.cat_combo_show, n)
val DesignStrings.comboClear get() = tx(R.string.cat_combo_clear)

/** Nom localisé d'une catégorie Ultra TV : liste (Nouveautés…), décennie, ou genre automatique (code de [Genre]) ; un code inconnu est rendu tel quel. */
fun DesignStrings.genreName(code: String): String = when (code) {
    com.ultratv.tv.nativeapp.data.repo.CatalogLists.NEW -> tx(R.string.cat_list_new)
    com.ultratv.tv.nativeapp.data.repo.CatalogLists.POPULAR -> tx(R.string.cat_list_popular)
    com.ultratv.tv.nativeapp.data.repo.CatalogLists.TOP -> tx(R.string.cat_list_top)
    "D_OLD" -> tx(R.string.cat_list_old)
    "T_CHRISTMAS" -> tx(R.string.cat_theme_christmas)
    "T_SUPERHERO" -> tx(R.string.cat_theme_superhero)
    "T_TRUE_STORY" -> tx(R.string.cat_theme_true_story)
    "T_CRIME_INVESTIGATION" -> tx(R.string.cat_theme_crime_investigation)
    "T_MAFIA" -> tx(R.string.cat_theme_mafia)
    "T_HEIST" -> tx(R.string.cat_theme_heist)
    "T_SPY" -> tx(R.string.cat_theme_spy)
    "T_SERIAL_KILLER" -> tx(R.string.cat_theme_serial_killer)
    "T_SUPERNATURAL" -> tx(R.string.cat_theme_supernatural)
    "T_VAMPIRE" -> tx(R.string.cat_theme_vampire)
    "T_ZOMBIE" -> tx(R.string.cat_theme_zombie)
    "T_POST_APO" -> tx(R.string.cat_theme_post_apo)
    "T_SPACE" -> tx(R.string.cat_theme_space)
    "T_TIME_TRAVEL" -> tx(R.string.cat_theme_time_travel)
    "T_AI_ROBOT" -> tx(R.string.cat_theme_ai_robot)
    "T_DISASTER" -> tx(R.string.cat_theme_disaster)
    "T_SURVIVAL" -> tx(R.string.cat_theme_survival)
    "T_MAGIC" -> tx(R.string.cat_theme_magic)
    "T_FAIRY_TALE" -> tx(R.string.cat_theme_fairy_tale)
    "T_DINOSAUR" -> tx(R.string.cat_theme_dinosaur)
    "T_ANIMALS" -> tx(R.string.cat_theme_animals)
    "T_SPORT" -> tx(R.string.cat_theme_sport)
    "T_MARTIAL_ARTS" -> tx(R.string.cat_theme_martial_arts)
    "T_CARS" -> tx(R.string.cat_theme_cars)
    "T_PRISON" -> tx(R.string.cat_theme_prison)
    "T_REVENGE" -> tx(R.string.cat_theme_revenge)
    "T_TEEN" -> tx(R.string.cat_theme_teen)
    "T_ROMCOM" -> tx(R.string.cat_theme_romcom)
    "T_BOOK" -> tx(R.string.cat_theme_book)
    "T_VIDEO_GAME" -> tx(R.string.cat_theme_video_game)
    "T_COURTROOM" -> tx(R.string.cat_theme_courtroom)
    "T_MEDICAL" -> tx(R.string.cat_theme_medical)
    com.ultratv.tv.nativeapp.data.repo.UltraThemes.QUEBEC -> tx(R.string.cat_origin_quebec)
    "PR_OSCAR" -> tx(R.string.cat_prize_oscar)
    "PR_PALME" -> tx(R.string.cat_prize_palme)
    "PR_GLOBE" -> tx(R.string.cat_prize_globe)
    "PR_EMMY" -> tx(R.string.cat_prize_emmy)
    "PR_CESAR" -> tx(R.string.cat_prize_cesar)
    "PR_CANADA" -> tx(R.string.cat_prize_canada)
    "PR_QUEBEC" -> tx(R.string.cat_prize_quebec)
    "AD_BOOK" -> tx(R.string.cat_adapt_book)
    "AD_COMIC" -> tx(R.string.cat_adapt_comic)
    "AD_GAME" -> tx(R.string.cat_adapt_game)
    "AG_ALL" -> tx(R.string.cat_age_all)
    "AG_13" -> tx(R.string.cat_age_13)
    "AG_16" -> tx(R.string.cat_age_16)
    else -> when {
        // Sagas, réalisateurs, acteurs, plateformes : nom lu sur la fiche TMDB (table cat_name), gardé en mémoire.
        code.startsWith("SG_") -> com.ultratv.tv.nativeapp.data.repo.CatalogNames.of(code) ?: code
        code.startsWith("RE_") -> com.ultratv.tv.nativeapp.data.repo.CatalogNames.of(code)?.let { tx(R.string.cat_by_director, it) } ?: code
        code.startsWith("AC_") -> com.ultratv.tv.nativeapp.data.repo.CatalogNames.of(code)?.let { tx(R.string.cat_with_actor, it) } ?: code
        code.startsWith("PF_") -> com.ultratv.tv.nativeapp.data.repo.CatalogNames.of(code)?.let { tx(R.string.cat_also_on, com.ultratv.tv.nativeapp.data.repo.PlatformNames.clean(it)) } ?: code
        code.startsWith("D_") && code.length == 6 -> tx(R.string.cat_list_decade, code.drop(2).toInt())
        com.ultratv.tv.nativeapp.data.repo.CatalogLists.isYear(code) -> code.drop(2)
        // Pays d'origine : nom du pays dans la langue de l'application (Locale Java).
        code.startsWith("C_") && code.length == 4 -> java.util.Locale("", code.drop(2)).getDisplayCountry(if (lang == AppLang.System) java.util.Locale.getDefault() else java.util.Locale(lang.code)).ifBlank { code.drop(2) }
        else -> genreOnlyName(code)
    }
}

private fun DesignStrings.genreOnlyName(code: String): String = when (runCatching { Genre.valueOf(code) }.getOrNull()) {
    Genre.ACTION -> tx(R.string.cat_genre_name_action)
    Genre.ADVENTURE -> tx(R.string.cat_genre_name_adventure)
    Genre.ANIMATION -> tx(R.string.cat_genre_name_animation)
    Genre.ANIME -> tx(R.string.cat_genre_name_anime)
    Genre.COMEDY -> tx(R.string.cat_genre_name_comedy)
    Genre.CRIME -> tx(R.string.cat_genre_name_crime)
    Genre.DOCUMENTARY -> tx(R.string.cat_genre_name_documentary)
    Genre.DRAMA -> tx(R.string.cat_genre_name_drama)
    Genre.FAMILY -> tx(R.string.cat_genre_name_family)
    Genre.FANTASY -> tx(R.string.cat_genre_name_fantasy)
    Genre.HISTORY -> tx(R.string.cat_genre_name_history)
    Genre.HORROR -> tx(R.string.cat_genre_name_horror)
    Genre.MUSIC -> tx(R.string.cat_genre_name_music)
    Genre.MYSTERY -> tx(R.string.cat_genre_name_mystery)
    Genre.ROMANCE -> tx(R.string.cat_genre_name_romance)
    Genre.SCIFI -> tx(R.string.cat_genre_name_scifi)
    Genre.THRILLER -> tx(R.string.cat_genre_name_thriller)
    Genre.WAR -> tx(R.string.cat_genre_name_war)
    Genre.WESTERN -> tx(R.string.cat_genre_name_western)
    Genre.OTHER -> tx(R.string.cat_genre_name_other)
    null -> code
}

/** Titre du panneau de toutes les catégories (Films / Séries). */
val DesignStrings.catPanelTitle: String get() = tx(R.string.cat_panel_title)

/** Titre de la famille d'une catégorie dans le panneau (code représentatif : « L_NEW », « Y_2026 », « PR_OSCAR »…). */
fun DesignStrings.catSection(code: String): String = when {
    com.ultratv.tv.nativeapp.data.repo.CatalogLists.isYear(code) -> tx(R.string.cat_sec_years)
    code.startsWith("L_") -> tx(R.string.cat_sec_lists)
    else -> when (com.ultratv.tv.nativeapp.data.repo.CatalogLists.familyIndex(code)) {
        1 -> tx(R.string.cat_sec_themes); 2 -> tx(R.string.cat_sec_countries); 4 -> tx(R.string.cat_sec_decades)
        5 -> tx(R.string.cat_sec_prizes); 6 -> tx(R.string.cat_sec_adaptations); 7 -> tx(R.string.cat_sec_ages)
        8 -> tx(R.string.cat_sec_platforms); 9 -> tx(R.string.cat_sec_sagas); 10 -> tx(R.string.cat_sec_directors)
        11 -> tx(R.string.cat_sec_actors); else -> tx(R.string.cat_sec_genres)
    }
}

/** Catégories maison du Direct (1.5.50) : chaînes connues, la meilleure copie de chacune. */
fun DesignStrings.liveUltraName(g: com.ultratv.tv.nativeapp.data.repo.LiveReference.Group): String = when (g) {
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.QC -> tx(R.string.live_u_qc)
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.SPORT_FR -> tx(R.string.live_u_sport_fr)
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.SPORT_EN -> tx(R.string.live_u_sport_en)
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.FILMS_FR -> tx(R.string.live_u_films_fr)
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.FILMS_EN -> tx(R.string.live_u_films_en)
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.NEWS -> tx(R.string.live_u_news)
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.KIDS -> tx(R.string.live_u_kids)
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.DOCS -> tx(R.string.live_u_docs)
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.FRANCE -> tx(R.string.live_u_france)
    com.ultratv.tv.nativeapp.data.repo.LiveReference.Group.CANADA_EN -> tx(R.string.live_u_canada_en)
}

/** Menu d'une chaîne : la même chaîne dans d'autres flux du fournisseur (remplacement). */
val DesignStrings.otherSources: String get() = tx(R.string.live_other_sources)

/** Bouton unique des catégories (1.5.52) : phrase d'aide du panneau. */
val DesignStrings.catMenuHint: String get() = tx(R.string.cat_menu_hint)
