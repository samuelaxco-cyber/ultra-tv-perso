package com.ultratv.tv.nativeapp.data.repo

/**
 * Radio-Canada s'appelle « ICI TELE » chez les fournisseurs (relevé du 31 déc. : « CA FR: ICI TELE HD », « ICI TELE ESTRIE HD »…) :
 * introuvable sous son vrai nom. On l'affiche et on la cherche donc sous « RADIO-CANADA ». « ICI TELEVISION » et « ICI MONTREAL »
 * sont une AUTRE chaîne (multiculturelle, Montréal) : jamais renommées.
 */
object RadioCanada {
    private val NAME = Regex("""^ICI\s+(?:RADIO(?:[\s-]*CANADA)?\s+)?T[EÉ]L[EÉ](?![\p{L}\p{N}])\s*""", RegexOption.IGNORE_CASE)

    /** « ICI TELE » → « RADIO-CANADA », « ICI TELE ESTRIE » → « RADIO-CANADA ESTRIE » ; autre nom ou autre pays : inchangé. */
    fun display(name: String, country: String?): String {
        if (country != "CA") return name
        val m = NAME.find(name) ?: return name
        return ("RADIO-CANADA " + name.substring(m.range.last + 1).trim(' ', '-')).trim()
    }

    /** Recherche à faire EN PLUS pour cette saisie (« radio can… », « src ») ; null = rien. */
    fun extraQuery(query: String): String? {
        val q = LiveUltra.fold(query)
        val asked = q == "SRC" || (q.length >= 7 && "RADIO CANADA".startsWith(q)) || q.startsWith("RADIO CANADA")
        return if (asked) (if (q.startsWith("RADIO CANADA")) "ici tele " + q.removePrefix("RADIO CANADA").trim() else "ici tele").trim().lowercase() else null
    }
}
