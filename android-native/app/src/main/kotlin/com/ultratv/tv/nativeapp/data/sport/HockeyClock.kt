package com.ultratv.tv.nativeapp.data.sport

/**
 * Temps de jeu du hockey. L'analyse d'ESPN range dans [LeagueMatch.progress] un code sans langue (« hk|p|3|5:23 »),
 * traduit seulement à l'affichage : jamais de « ' » après une horloge de hockey.
 */
object HockeyClock {
    const val PREFIX = "hk|"

    /** Libellés traduits fournis par l'écran. */
    interface Labels {
        fun period(n: Int): String
        fun endOf(period: String): String
        val overtime: String
        val shootout: String
        fun finalIn(how: String): String
    }

    private val SHOOTOUT = Regex("shootout|(?<![a-z])so(?![a-z])", RegexOption.IGNORE_CASE)

    /** Code d'une période : 1 à 3, puis prolongation ; en saison régulière la 5e est le barrage (tirs). */
    fun periodToken(n: Int, playoffs: Boolean): String = when {
        n <= 3 -> "hk|p|$n"
        n >= 5 && !playoffs -> "hk|so"
        else -> "hk|ot|${n - 3}"
    }

    /** Match en cours : null si ESPN ne donne pas la période. */
    fun live(period: Int, clock: String?, statusName: String?, detail: String?, playoffs: Boolean): String? {
        val d = detail.orEmpty()
        if (statusName.orEmpty().contains("SHOOTOUT") || SHOOTOUT.containsMatchIn(d)) return "hk|so"
        if (period <= 0) return null
        val base = periodToken(period, playoffs)
        if (statusName.orEmpty().contains("END_PERIOD") || d.startsWith("End", true)) return "hk|end|" + base.removePrefix(PREFIX)
        val time = clock?.trim()?.takeIf { it.isNotEmpty() && base != "hk|so" }
        return if (time == null) base else "$base|$time"
    }

    /** Match terminé : seulement s'il est allé en prolongation ou en tirs de barrage. */
    fun final(period: Int, detail: String?, playoffs: Boolean): String? {
        val d = detail.orEmpty()
        return when {
            SHOOTOUT.containsMatchIn(d) -> "hk|fso"
            d.contains("OT") || period == 4 || (playoffs && period > 4) -> "hk|fot"
            period >= 5 -> "hk|fso"
            else -> null
        }
    }

    /** Texte affiché pour un code ; tout autre texte (minute de football, source de secours) est rendu tel quel. */
    fun format(raw: String, l: Labels): String {
        if (!raw.startsWith(PREFIX)) return raw
        val p = raw.removePrefix(PREFIX).split('|')
        fun name(kind: String, n: Int?): String = when (kind) {
            "p" -> l.period(n ?: 1)
            "so" -> l.shootout
            else -> if ((n ?: 1) > 1) "${l.overtime} $n" else l.overtime
        }
        return when (p[0]) {
            "fot" -> l.finalIn(l.overtime)
            "fso" -> l.finalIn(l.shootout)
            "so" -> l.shootout
            "end" -> l.endOf(name(p.getOrElse(1) { "p" }, p.getOrNull(2)?.toIntOrNull()))
            else -> listOfNotNull(name(p[0], p.getOrNull(1)?.toIntOrNull()), p.getOrNull(2)).joinToString(" · ")
        }
    }
}
