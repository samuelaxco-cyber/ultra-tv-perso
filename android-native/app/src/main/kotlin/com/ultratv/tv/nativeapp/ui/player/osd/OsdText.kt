package com.ultratv.tv.nativeapp.ui.player.osd

/** Carte « ENSUITE » : plage horaire, titre et résumé du programme suivant. */
data class OsdNextInfo(val range: String, val title: String, val summary: String?)

/** Petits calculs de texte de l'OSD (purs). */
object OsdText {
    /** Pastille HDR : « hdr10 » → « HDR10 », « hlg » → « HLG », « dv » → « Dolby Vision » ; null = SDR / inconnu. */
    fun hdrLabel(kind: String?): String? = when (kind?.lowercase()) { "hdr10" -> "HDR10"; "hlg" -> "HLG"; "dv" -> "Dolby Vision"; "hdr" -> "HDR"; else -> null }

    /** Nombre de chaînes récentes montrées sur la rangée (disposition de la maquette). */
    const val RECENTS_SHOWN = 5

    /** Initiales d'un nom de chaîne : deux premiers mots (« France Info » → « FI »), sinon deux premiers caractères. */
    fun initials(name: String): String {
        val words = name.trim().split(WHITESPACE).map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
        return when {
            words.isEmpty() -> "·"
            words.size == 1 -> words[0].take(2)
            else -> "${words[0].first()}${words[1].first()}"
        }.uppercase()
    }

    /** Qualité de la chaîne (4 = 4K … 1 = SD) ; null si inconnue. */
    fun qualityLabel(q: Int): String? = com.ultratv.tv.nativeapp.data.quality.MeasuredQuality.label(q)
}

private val WHITESPACE = Regex("\\s+")
