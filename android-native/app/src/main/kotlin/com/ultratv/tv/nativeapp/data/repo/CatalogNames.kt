package com.ultratv.tv.nativeapp.data.repo

import java.util.concurrent.ConcurrentHashMap

/**
 * Noms des catégories dynamiques (sagas, réalisateurs, acteurs, plateformes), copie en mémoire de la table `cat_name`
 * tenue à jour par l'écran Films / Séries : `genreName` les lit sans accès à la base pendant le dessin.
 */
object CatalogNames {
    private val names = ConcurrentHashMap<String, String>()
    fun of(code: String): String? = names[code]
    fun putAll(m: Map<String, String>) { names.putAll(m) }
}
