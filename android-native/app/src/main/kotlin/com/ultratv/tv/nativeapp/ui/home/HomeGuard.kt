package com.ultratv.tv.nativeapp.ui.home

import com.ultratv.tv.nativeapp.data.db.CategoryEntity
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.db.MovieEntity
import com.ultratv.tv.nativeapp.data.db.SeriesEntity
import com.ultratv.tv.nativeapp.data.db.TitleCopy
import com.ultratv.tv.nativeapp.data.db.TitleSuggestion
import com.ultratv.tv.nativeapp.data.profile.AdultHeuristic
import com.ultratv.tv.nativeapp.data.trakt.TraktCard
import com.ultratv.tv.nativeapp.data.trakt.TraktRows
import com.ultratv.tv.nativeapp.data.versions.HomeLanguage

/**
 * Ce que l'ACCUEIL ne montre jamais, sur TV comme sur téléphone et tablette (écran vu par toute la famille) : aucun titre
 * ni aucune chaîne d'une catégorie masquée pour le profil actif (catégories adultes comprises pour un profil enfant),
 * verrouillée par code, désactivée, ou dont le nom est celui d'une catégorie adulte ; aucun titre qui ressemble à un titre
 * adulte ; aucune chaîne verrouillée. Même règle que la chaîne « Nouveautés » d'Android TV (voir NewsChannelPlan.visible),
 * appliquée à toutes les rangées : Top 10, mieux notés, derniers ajouts, reprises, Trakt, bandeau « À la une »…
 *
 * Clés de catégorie : `KIND:source:catégorie` (KIND = LIVE, MOVIE ou SERIES), comme HiddenCategoriesStore.
 */
data class HomeGuard(
    val blockedCategories: Set<String> = emptySet(),
    /** Chaînes verrouillées une à une (`source:identifiant`, voir LockedChannelsStore). */
    val lockedChannels: Set<String> = emptySet(),
    /** Faux pour l'historique d'un profil adulte : un titre qui « ressemble » à de l'adulte reste dans ses récentes. */
    val adultTitles: Boolean = true,
    /** Langue préférée des suggestions ([HomeLanguage.preferred]) ; « » = application en anglais, rien n'est écarté. */
    val preferredLang: String = "",
    /** Catégories françaises (clés comme [blockedCategories]) : un titre « MULTI-SUB » y reste proposé. */
    val frenchCategories: Set<String> = emptySet(),
) {
    fun allows(kind: String, providerId: Long, categoryId: String?, title: String?): Boolean =
        (categoryId.isNullOrEmpty() || key(kind, providerId, categoryId) !in blockedCategories) &&
            (!adultTitles || title.isNullOrBlank() || !AdultHeuristic.isAdult(title))

    /** Version anglaise à ne pas SUGGÉRER (voir [HomeLanguage]) ; n'entre pas dans [allows]. */
    fun hidesEnglish(kind: String, providerId: Long, categoryId: String?, name: String, lang: String): Boolean =
        preferredLang.isNotEmpty() &&
            HomeLanguage.isEnglish(name, lang, !categoryId.isNullOrEmpty() && key(kind, providerId, categoryId) in frenchCategories)

    /** Rangées de suggestions : [allows] et pas une version anglaise. */
    fun suggests(m: MovieEntity): Boolean =
        allows("MOVIE", m.providerId, m.categoryId, m.title) && !hidesEnglish("MOVIE", m.providerId, m.categoryId, m.name, m.lang)

    fun suggests(s: SeriesEntity): Boolean =
        allows("SERIES", s.providerId, s.categoryId, s.title) && !hidesEnglish("SERIES", s.providerId, s.categoryId, s.name, s.lang)

    /**
     * « Parce que vous avez regardé » : [items] sont les représentants choisis en SQL, parfois la copie anglaise. Chacun
     * est remplacé par la meilleure copie proposable de [copies] (même titre) ; sans copie proposable, il est retiré.
     */
    fun suggestedSimilar(items: List<MovieEntity>, copies: List<MovieEntity>): List<MovieEntity> {
        if (preferredLang.isEmpty()) return items.filter(::suggests)
        val byGroup = copies.filter { it.groupKey.isNotEmpty() && !it.poster.isNullOrBlank() && suggests(it) }
            .groupBy { it.providerId to it.groupKey }
        return items.mapNotNull { m ->
            val best = byGroup[m.providerId to m.groupKey]?.maxByOrNull { HomeLanguage.rank(it.lang, preferredLang) * 1_000 + it.repScore }
            val keep = suggests(m)
            if (best != null && (!keep || HomeLanguage.rank(best.lang, preferredLang) > HomeLanguage.rank(m.lang, preferredLang))) best
            else m.takeIf { keep }
        }.distinctBy { it.id }
    }

    private fun kind(c: TraktCard) = if (c.isShow) "SERIES" else "MOVIE"
    private fun allowsCard(c: TraktCard, providerId: Long, info: TitleSuggestion?) = allows(kind(c), providerId, info?.categoryId, c.title)
    private fun suggestsCard(c: TraktCard, providerId: Long, info: TitleSuggestion?) =
        allowsCard(c, providerId, info) && (info == null || !hidesEnglish(kind(c), providerId, info.categoryId, info.name, info.lang))

    /** Cartes Trakt à remplacer par une autre copie (masquées, ou anglaises) : les seules dont les copies sont à lire. */
    fun traktRejected(cards: List<TraktCard>, providerId: Long, info: (TraktCard) -> TitleSuggestion?): List<TraktCard> =
        cards.filter { !suggestsCard(it, providerId, info(it)) }

    /**
     * Rangées Trakt : [allows] partout ; les SUGGESTIONS (recommandations, tendances, populaires, semaine, classements)
     * perdent en plus les versions anglaises. La watchlist, « à suivre » et les listes personnelles restent entières.
     * Une carte refusée est remplacée par la meilleure autre copie acceptable du même titre ([copies]), sinon retirée.
     */
    fun filterTrakt(
        rows: TraktRows, providerId: Long, copies: (TraktCard) -> List<TitleCopy> = { emptyList() }, info: (TraktCard) -> TitleSuggestion?,
    ): TraktRows {
        fun shown(c: TraktCard, accepts: (TraktCard, Long, TitleSuggestion?) -> Boolean): TraktCard? {
            if (accepts(c, providerId, info(c))) return c
            return copies(c).sortedWith(compareByDescending<TitleCopy> { HomeLanguage.rank(it.lang, preferredLang) }.thenByDescending { it.repScore }.thenBy { it.id })
                .firstNotNullOfOrNull { o ->
                    TraktCard(c.isShow, o.id, o.title, o.poster ?: c.poster, o.year ?: c.year, o.rating ?: c.rating)
                        .takeIf { accepts(it, providerId, TitleSuggestion(o.id, o.categoryId, o.name, o.lang)) }
                }
        }
        fun List<TraktCard>.ok() = mapNotNull { shown(it, ::allowsCard) }.distinctBy { it.isShow to it.id }
        fun List<TraktCard>.suggested() = mapNotNull { shown(it, ::suggestsCard) }.distinctBy { it.isShow to it.id }
        return rows.copy(
            watchlist = rows.watchlist.ok(), recommendations = rows.recommendations.suggested(),
            trending = rows.trending.suggested(), popular = rows.popular.suggested(),
            lists = rows.lists.map { it.copy(cards = if (HomeLanguage.isSuggestionList(it.id)) it.cards.suggested() else it.cards.ok()) }
                .filter { it.cards.isNotEmpty() },
            upNext = rows.upNext.mapNotNull { u -> shown(u.card, ::allowsCard)?.let { u.copy(card = it) } },
            recent = rows.recent.ok(), weekly = rows.weekly.suggested(),
        )
    }

    fun allowsChannel(c: ChannelEntity): Boolean =
        "${c.providerId}:${c.remoteId}" !in lockedChannels && allows("LIVE", c.providerId, c.categoryId, c.name)

    companion object {
        val NONE = HomeGuard()

        /**
         * Historique de l'utilisateur (« Dernières chaînes regardées ») : il montre ce qu'il a regardé, même dans une catégorie
         * masquée ou désactivée (sur une box, 1 549 catégories désactivées pour 135 actives faisaient disparaître des chaînes
         * réellement regardées). Seuls le verrou parental (catégorie ou chaîne) et, pour un profil Enfants, l'adulte l'excluent.
         */
        fun forHistory(categories: List<CategoryEntity>, lockedChannels: Set<String>, kids: Boolean): HomeGuard = HomeGuard(
            blockedCategories = categories.filter { it.locked || (kids && AdultHeuristic.isAdult(it.name)) }
                .map { key(it.kind, it.providerId, it.remoteId) }.toSet(),
            lockedChannels = lockedChannels,
            adultTitles = kids,
        )

        fun key(kind: String, providerId: Long, categoryId: String) = "$kind:$providerId:$categoryId"

        /**
         * [hidden] = catégories masquées du profil actif (adultes déjà comprises pour un profil enfant) ; [categories] = catégories
         * de la source (tous types) : verrouillées, désactivées et adultes par leur nom sont écartées en plus.
         */
        fun of(hidden: Set<String>, categories: List<CategoryEntity>, lockedChannels: Set<String>): HomeGuard = HomeGuard(
            blockedCategories = hidden + categories.filter { it.locked || !it.enabled || AdultHeuristic.isAdult(it.name) }
                .map { key(it.kind, it.providerId, it.remoteId) },
            lockedChannels = lockedChannels,
            frenchCategories = categories.filter { it.lang == "fr" }.map { key(it.kind, it.providerId, it.remoteId) }.toSet(),
        )
    }
}
