package com.ultratv.tv.nativeapp.data.repo

/**
 * Faux programmes du fournisseur (« Chaîne non disponible », « Channel No Longer Available ») alors que la chaîne joue :
 * traités comme une absence de guide. Seul le titre ENTIER normalisé compte (jamais « contient ») : une vraie émission ne
 * disparaît pas.
 */
object EpgPlaceholder {
    private val TITLES = setOf(
        "chaine non disponible", "chaine indisponible", "chaine pas disponible", "chaine plus disponible",
        "chaine n est plus disponible", "cette chaine n est plus disponible", "cette chaine n est pas disponible",
        "channel no longer available", "channel not available", "channel unavailable", "channel is no longer available",
        "channel is not available", "this channel is no longer available", "this channel is not available",
        "this channel is unavailable",
        "canal no disponible", "canal ya no disponible", "este canal ya no esta disponible", "este canal no esta disponible",
    )
    private val MARKS = Regex("\\p{Mn}+")
    private val OTHERS = Regex("[^a-z0-9]+")

    fun isPlaceholder(title: String): Boolean {
        // Tri rapide : presque tous les titres sortent ici, sans rien allouer (le guide compte des milliers de lignes).
        if (title.length > 60 || (!title.contains("dispon", ignoreCase = true) && !title.contains("avail", ignoreCase = true))) return false
        val plain = java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD).replace(MARKS, "")
        return plain.lowercase(java.util.Locale.ROOT).replace(OTHERS, " ").trim() in TITLES
    }
}
