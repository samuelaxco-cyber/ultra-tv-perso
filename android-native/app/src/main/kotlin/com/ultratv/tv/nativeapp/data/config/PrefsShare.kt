package com.ultratv.tv.nativeapp.data.config

import android.content.Context
import com.ultratv.tv.nativeapp.data.prefs.HiddenChannel
import com.ultratv.tv.nativeapp.ui.common.isTelevision

/**
 * Règles pures du partage des réglages d'affichage : qui publie la première fois, quand le catalogue est prêt, ce que le
 * serveur accepte (`parsePrefs`), et le résultat d'un envoi demandé par l'utilisateur.
 */

/** L'appareil DE RÉFÉRENCE publie seul son état la première fois : la télé. Pour inverser la règle, changer cette fonction. */
fun estReference(ctx: Context): Boolean = isTelevision(ctx)

/** Résultat du bouton « Envoyer ces catégories à mes autres appareils ». */
enum class EnvoiResult { OK, PAS_DE_RESEAU, REFUSE, PARTAGE_DESACTIVE, NON_RELIE, CATALOGUE }

/** Ce que la réconciliation automatique doit faire pour une source liée. */
enum class Reconciliation { RIEN, PUBLIER, PREMIERE }

/** Première fois : ce qui vient d'être relu sur le compte n'est JAMAIS écrasé. */
enum class Premiere { PUBLIER, APPLIQUER }

object PrefsShare {
    const val MAX_HIDDEN = 3000
    /** Plafond des listes par profil (chOrder, pHidden, pHiddenCh, pOrder). */
    const val MAX_LISTS = 400
    const val MAX_BODY = 512 * 1024

    fun reconciliation(prefsAt: Long, enAttente: Boolean, reference: Boolean, catalogueCharge: Boolean): Reconciliation = when {
        !catalogueCharge || enAttente -> Reconciliation.RIEN
        prefsAt > 0L -> Reconciliation.PUBLIER
        reference -> Reconciliation.PREMIERE
        else -> Reconciliation.RIEN
    }

    /**
     * Deux appareils ont changé des réglages depuis le dernier échange : fusion au lieu de garder le dernier. [base] = état
     * d'ici juste après cet échange. Catégories : ce qui a été coupé ou rouvert ICI est reporté sur l'état du compte. Autres
     * réglages : la valeur d'ici si elle a changé depuis, sinon celle du compte.
     */
    fun fusion(base: CloudPrefs, local: CloudPrefs, remote: CloudPrefs): CloudPrefs {
        fun <T> choix(b: T?, l: T?, r: T?): T? = if (l == b) r ?: l else l
        val disabled = DisplayPrefs.KINDS.values.associateWith { k ->
            val b = base.disabled[k].orEmpty().toSet(); val l = local.disabled[k].orEmpty().toSet()
            (remote.disabled[k].orEmpty().toSet() + (l - b) - (b - l)).sorted()
        }
        return remote.copy(
            langs = if (local.langs?.toSet() == base.langs?.toSet()) remote.langs else local.langs,
            disabled = disabled,
            order = choix(base.order, local.order, remote.order), hidden = choix(base.hidden, local.hidden, remote.hidden),
            chOrder = choix(base.chOrder, local.chOrder, remote.chOrder), pHidden = choix(base.pHidden, local.pHidden, remote.pHidden),
            pHiddenCh = choix(base.pHiddenCh, local.pHiddenCh, remote.pHiddenCh), pOrder = choix(base.pOrder, local.pOrder, remote.pOrder),
            favCats = choix(base.favCats, local.favCats, remote.favCats),
        )
    }

    fun premiere(remote: CloudPrefs?): Premiere = if (remote == null) Premiere.PUBLIER else Premiere.APPLIQUER

    /**
     * Catalogue prêt à être publié : chaque type attendu pour cette sorte de source a des catégories, ou a déjà été
     * synchronisé, ou sa synchro est coupée par l'utilisateur ; et il y a au moins une catégorie.
     */
    fun catalogueCharge(sorte: String, nbCategories: (String) -> Int, dernierSync: (String) -> Long, synchroActive: (String) -> Boolean): Boolean {
        val attendus = when (sorte) {
            "M3U", "M3U_LOCAL" -> listOf("LIVE")
            "XTREAM", "STALKER" -> listOf("LIVE", "MOVIE", "SERIES")
            else -> listOf("MOVIE", "SERIES")
        }
        return attendus.any { nbCategories(it) > 0 } &&
            attendus.all { nbCategories(it) > 0 || dernierSync(it) > 0L || !synchroActive(it) }
    }

    /**
     * Catégories désactivées à publier : celles d'ici, plus celles du dernier échange que cet appareil ne connaît pas
     * (absentes de son catalogue) : sinon republier les réactivait sur les autres appareils.
     */
    fun garderInconnues(local: Set<String>, partagees: Collection<String>, connues: Set<String>): Set<String> {
        val inconnues = partagees.filter { it !in connues && it !in local }
        return local + inconnues.take((DisplayPrefs.MAX_IDS - local.size).coerceAtLeast(0))
    }

    /** Clé de rapprochement d'un profil par son nom : le serveur coupe les noms à 24 caractères. */
    fun cleProfil(nom: String): String = nom.trim().take(24).trim().lowercase()

    private val langue = Regex("[A-Za-z0-9_-]{1,16}")
    private fun idValide(id: String) = id.length in 1..128 && id.none { it.code < 0x20 || it.code == 0x7f }
    private fun nomValide(n: String) = n.filterNot { it.code < 0x20 || it.code == 0x7f }.trim().isNotEmpty()

    private fun ids(l: List<String>) = l.filter(::idValide).distinct()
    private fun chaines(l: List<HiddenChannel>) = l.filter { idValide(it.id) }.map { it.copy(cat = it.cat?.takeIf(::idValide)) }

    /**
     * L'état tel que `parsePrefs` l'accepte : un seul élément hors règle faisait refuser TOUT l'envoi (400). Les éléments
     * invalides sont retirés ; un champ facultatif trop long est omis en entier (le serveur garde alors le sien : un envoi
     * partiel vaudrait suppression).
     */
    fun conforme(p: CloudPrefs): CloudPrefs {
        fun <T> borne(l: List<T>?, max: Int): List<T>? = l?.takeIf { it.size <= max }
        fun parType(m: Map<String, List<String>>?): Map<String, List<String>>? =
            m?.mapValues { ids(it.value) }?.takeIf { r -> r.values.all { it.size <= DisplayPrefs.MAX_IDS } }
        fun parProfil(l: List<ProfileHiddenShare>?): List<ProfileHiddenShare>? {
            val r = l?.filter { nomValide(it.p) }?.map { it.copy(ids = ids(it.ids)) } ?: return null
            return borne(r, MAX_LISTS)?.takeIf { x -> x.all { it.ids.size <= DisplayPrefs.MAX_IDS } }
        }
        val out = p.copy(
            langs = p.langs?.filter { langue.matches(it) }?.take(64),
            disabled = p.disabled.mapValues { ids(it.value) },
            order = parType(p.order),
            hidden = borne(p.hidden?.let(::chaines), MAX_HIDDEN),
            chOrder = borne(p.chOrder?.filter { nomValide(it.p) && idValide(it.s) }?.map { it.copy(k = ids(it.k)) }, MAX_LISTS)
                ?.takeIf { l -> l.all { it.k.size <= DisplayPrefs.MAX_IDS } },
            pHidden = parProfil(p.pHidden),
            pHiddenCh = borne(p.pHiddenCh?.filter { nomValide(it.p) }?.map { it.copy(ch = chaines(it.ch)) }, MAX_LISTS)
                ?.takeIf { l -> l.all { it.ch.size <= MAX_HIDDEN } },
            pOrder = parProfil(p.pOrder),
            favCats = parType(p.favCats),
        )
        // Corps trop gros : les champs facultatifs les plus lourds sont omis, un par un.
        val retraits = listOf<(CloudPrefs) -> CloudPrefs>(
            { it.copy(chOrder = null) }, { it.copy(pOrder = null) }, { it.copy(order = null) },
            { it.copy(pHiddenCh = null) }, { it.copy(hidden = null) }, { it.copy(pHidden = null) }, { it.copy(favCats = null) },
        )
        var r = out
        for (retrait in retraits) {
            if (DisplayPrefs.toJson(r).toByteArray(Charsets.UTF_8).size <= MAX_BODY) break
            r = retrait(r)
        }
        return r
    }

    /** Raison simple d'un échec d'envoi, pour l'utilisateur. */
    fun resultatDe(e: Throwable): EnvoiResult = when (e) {
        is java.io.IOException -> EnvoiResult.PAS_DE_RESEAU
        is TokenRejectedException -> EnvoiResult.NON_RELIE
        else -> EnvoiResult.REFUSE
    }
}
