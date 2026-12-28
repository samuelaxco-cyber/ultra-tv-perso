package com.ultratv.tv.nativeapp.data.sport

/**
 * L'onglet Sport, la rangée de l'accueil et la chaîne Google TV ne montrent que la LNH et l'UFC. Fonctions pures :
 * à quelle des deux appartient un match ou un programme du guide ? Prudent : le hockey junior, mineur, féminin ou
 * étranger et les autres sports de villes homonymes sont écartés.
 */
object SportFocus {
    const val NHL = "nhl"
    const val UFC = "ufc"
    val KEYS = listOf(NHL, UFC)

    fun leagueOf(m: LeagueMatch): String? = KEYS.firstOrNull { m.id.startsWith("es-$it-") }

    private val nhlWord = Regex(" (?:nhl|lnh|l n h|n h l) ")
    private val ufcWord = Regex(" (?:ufc) ")
    private val hockeyWord = Regex(" hockey ")
    /** Autres hockeys : junior, mineur, féminin, universitaire, international. */
    private val minor = Regex(
        " (?:lhjmq|qmjhl|ohl|whl|chl|ahl|lah|echl|khl|pwhl|lphf|ncaa|iihf|junior|juniors|u18|u20|feminin|feminine|femmes|women|womens|midget|peewee|pee wee|olympique|olympiques|olympic|olympics) ",
    )
    private val otherSport = Regex(
        " (?:nba|wnba|nfl|cfl|mlb|mls|soccer|football|foot|basket|basketball|baseball|rugby|cricket|netball|handball|super bowl|" +
            "celtics|raptors|knicks|lakers|warriors|sacramento kings|patriots|cowboys|packers|carolina panthers|new york jets|texas rangers|yankees|red sox|blue jays|dodgers) ",
    )
    /** Surnoms portés aussi par des équipes d'autres sports : à deux, ils demandent un indice de hockey. */
    private val shared = setOf("CAR", "COL", "DAL", "FLA", "LAK", "MIN", "NJD", "NYR", "OTT", "SJS", "STL", "TBL", "WPG", "WSH", "CGY")
    private val versus = Regex("\\s[-–—@/]\\s|\\s(?:vs\\.?|versus|at|contre|c\\.)\\s", RegexOption.IGNORE_CASE)

    fun leagueOf(title: String, description: String?, channelName: String): String? {
        val t = NhlTeams.norm(title)
        if (ufcWord.containsMatchIn(t)) return UFC
        return if (isNhl(title, t, description.orEmpty().take(400), channelName)) NHL else null
    }

    private fun isNhl(title: String, t: String, description: String, channelName: String): Boolean {
        if (nhlWord.containsMatchIn(t)) return !minor.containsMatchIn(t) && !otherSport.containsMatchIn(t)
        // Prétest bon marché (simples « contient ») : sans surnom d'équipe ni « hockey », aucune règle plus bas ne peut dire oui.
        // Presque tous les programmes s'arrêtent ici, sans les longues expressions ni le repli de la description et du nom.
        val named = NhlTeams.keys.filter { it.nickIn(t) }
        if (named.isEmpty() && !hockeyWord.containsMatchIn(t) && !mayHaveHockey(description)) return false
        if (minor.containsMatchIn(t) || otherSport.containsMatchIn(t)) return false
        val d = NhlTeams.norm(description)
        val hockey = hockeyWord.containsMatchIn(t) || hockeyWord.containsMatchIn(d)
        if (named.isEmpty() && !hockey) return false
        val c = NhlTeams.norm(channelName)
        if (minor.containsMatchIn(d) || minor.containsMatchIn(c) || otherSport.containsMatchIn(d)) return false
        // La chaîne seule ne suffit pas (« NHL Network » passe aussi autre chose) : il faut une équipe ou « hockey ».
        if (nhlWord.containsMatchIn(c) || nhlWord.containsMatchIn(d)) return true
        if (otherSport.containsMatchIn(c)) return false
        if (!versus.containsMatchIn(title)) return false
        // Avec « hockey », les villes comptent aussi ; sinon il faut les deux surnoms.
        if (hockey) return NhlTeams.keys.count { it.nickIn(t) || it.cityIn(t) } >= 2
        if (named.size < 2) return false
        return named.any { it.team.abbr !in shared } || SportDetector.isHockeyNetwork(channelName)
    }

    /** « hockey » peut-il se trouver dans ce texte ? Les lettres spéciales (petites capitales, etc.) sont laissées au repli. */
    private fun mayHaveHockey(text: String): Boolean = text.contains("hockey", ignoreCase = true) || text.any { it.code >= 0x250 && it.isLetter() }

    fun leagueOf(e: SportEntry): String? = leagueOf(e.prog.title, e.prog.description, e.channel.name)

    fun filter(entries: List<SportEntry>): List<SportEntry> = entries.filter { leagueOf(it) != null }
}
