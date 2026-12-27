package com.ultratv.tv.nativeapp.ui.home

/**
 * Premier accueil TV du processus composé par étapes, une par image dessinée : sur Fire TV Stick, tout composer d'un coup
 * bloquait le fil principal. 0 = salutation et « À la une », 1 = raccourcis, 2 = « Mon équipe » et première rangée, 3 = tout.
 */
internal object HomeStaging {
    const val LAST = 3

    /** L'accueil TV a-t-il déjà été affiché dans ce processus ? */
    private var shown = false

    /** Vrai une seule fois : premier affichage du processus, et seulement liste tout en haut. */
    fun takeFirstDisplay(atTop: Boolean): Boolean {
        val first = !shown
        shown = true
        return first && atTop
    }

    /** Remise à zéro (tests). */
    fun reset() { shown = false }

    /**
     * Les étapes avancent-elles ? Bandeau prêt ou vraies rangées arrivées (les raccourcis seuls ne comptent pas pendant
     * l'attente du bandeau) ; dans les autres états (aucune source, erreur…), dès qu'il y a quelque chose à montrer.
     */
    fun ready(slot: HomeTopSlot, hasHero: Boolean, order: List<HomeSectionId>): Boolean {
        val rows = order.any { it != HomeSectionId.SHORTCUTS }
        return when (slot) {
            HomeTopSlot.HERO -> hasHero || rows
            HomeTopSlot.LOADING -> rows
            else -> order.isNotEmpty()
        }
    }

    fun shortcutsVisible(stage: Int): Boolean = stage >= 1

    fun teamVisible(stage: Int): Boolean = stage >= 2

    /** Nombre de rangées composées à l'étape [stage] sur [total]. */
    fun rowsAllowed(stage: Int, total: Int): Int = when {
        stage >= LAST -> total
        stage == 2 -> minOf(1, total)
        else -> 0
    }
}
