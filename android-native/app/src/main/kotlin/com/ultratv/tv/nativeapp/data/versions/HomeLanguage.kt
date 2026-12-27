package com.ultratv.tv.nativeapp.data.versions

import com.ultratv.tv.nativeapp.data.repo.LanguageDetector
import com.ultratv.tv.nativeapp.i18n.AppLang
import com.ultratv.tv.nativeapp.i18n.I18n
import java.text.Normalizer

/**
 * Langue des SUGGESTIONS de l'accueil : quand l'application n'est pas en anglais, les versions anglaises ne sont plus
 * proposées (un film américain offert en français reste) et, entre plusieurs copies, celle de la langue de l'application
 * passe devant. Ne concerne ni les reprises, ni la watchlist, ni les pages Films et Séries. Fonctions pures.
 */
object HomeLanguage {
    /** « MULTI-SUB » / « MULTI SUBS » : plusieurs sous-titres seulement, donc la version originale. */
    private val SUBS_ONLY = Regex("""(?i)\bMULTI[- ]?SUBS?\b""")
    /** Tout autre marqueur MULTI : plusieurs pistes audio, dont peut-être le français. */
    private val MULTI_AUDIO = Regex("""(?i)\b(MULTI(?![- ]?SUBS?\b)|MULTIAUDIO|DUAL)\b""")
    private val FRENCH_TAG = Regex("""(?i)\b(VOSTFR|TRUEFRENCH|FRENCH|VFF|VFQ|VF)\b""")

    /** Langue préférée d'après le réglage de l'application ; « » (anglais) = aucun filtre ni préférence. */
    fun preferred(appLanguage: String): String {
        val lang = I18n.resolve(AppLang.fromCode(appLanguage))
        return if (lang == AppLang.English) "" else lang.baseLanguage
    }

    /**
     * Version anglaise ? [name] = nom brut de la source, [lang] = colonne stockée à la synchro, [frenchCategory] = la
     * catégorie est française. Le préfixe est relu : une ligne écrite avant la reconnaissance de « 4K-EN - » garde un
     * [lang] périmé tant que la synchro ne la réécrit pas.
     */
    fun isEnglish(name: String, lang: String, frenchCategory: Boolean = false): Boolean {
        if (lang == "en") return true
        val n = Normalizer.normalize(name, Normalizer.Form.NFKC)
        val prefix = LanguageDetector.byPrefix(n)
        if (prefix == "fr" || frenchCategory || FRENCH_TAG.containsMatchIn(n)) return false
        if (MULTI_AUDIO.containsMatchIn(n)) return false
        return prefix == "en" || SUBS_ONLY.containsMatchIn(n)
    }

    /** Préférence entre copies : langue de l'application, puis MULTI, puis indéterminé, puis le reste. 0 sans préférence. */
    fun rank(lang: String, preferred: String): Int = when {
        preferred.isEmpty() -> 0
        lang == preferred -> 3
        lang == LanguageDetector.MULTI -> 2
        lang == LanguageDetector.UNDETERMINED -> 1
        else -> 0
    }

    /** Listes publiques Trakt qui sont des SUGGESTIONS (classements, « parce que », genres) ; pas les listes personnelles. */
    fun isSuggestionList(id: String): Boolean =
        id.startsWith("chart-") && id != "chart-in-progress" && id != "chart-new-episodes"
}
