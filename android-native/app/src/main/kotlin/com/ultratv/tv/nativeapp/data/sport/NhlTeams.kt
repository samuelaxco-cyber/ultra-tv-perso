package com.ultratv.tv.nativeapp.data.sport

/**
 * Une équipe de la LNH. [name] : nom complet ESPN. [cities] : villes (anglais et français) qui désignent cette équipe à elles
 * seules (aucune pour les équipes de New York) ; [fullCities] : villes acceptées seulement avec le surnom. [nicknames] :
 * surnoms anglais et français, avec leurs accents (les motifs SQL en ont besoin). [abbr] : sigle à 3 lettres.
 */
data class NhlTeam(
    val abbr: String, val name: String, val cities: List<String>, val nicknames: List<String>,
    val fullCities: List<String> = cities,
)

/** Les 32 équipes actuelles. Comparaison sur mots entiers repliés (accents et casse ignorés, « St. » = « Saint »). */
object NhlTeams {
    private fun team(abbr: String, name: String, cities: String, nicks: String, full: String = cities) =
        NhlTeam(abbr, name, list(cities), list(nicks), list(full))

    private fun list(s: String) = s.split('|').filter { it.isNotEmpty() }

    val all: List<NhlTeam> = listOf(
        team("ANA", "Anaheim Ducks", "Anaheim", "Ducks|Canards"),
        team("BOS", "Boston Bruins", "Boston", "Bruins"),
        team("BUF", "Buffalo Sabres", "Buffalo", "Sabres"),
        team("CGY", "Calgary Flames", "Calgary", "Flames|Flammes"),
        team("CAR", "Carolina Hurricanes", "Carolina|Caroline", "Hurricanes|Canes"),
        team("CHI", "Chicago Blackhawks", "Chicago", "Blackhawks|Black Hawks"),
        team("COL", "Colorado Avalanche", "Colorado", "Avalanche|Avs"),
        team("CBJ", "Columbus Blue Jackets", "Columbus", "Blue Jackets"),
        team("DAL", "Dallas Stars", "Dallas", "Stars"),
        team("DET", "Detroit Red Wings", "Detroit|Détroit", "Red Wings"),
        team("EDM", "Edmonton Oilers", "Edmonton", "Oilers"),
        team("FLA", "Florida Panthers", "Florida|Floride", "Panthers|Panthères"),
        team("LAK", "Los Angeles Kings", "Los Angeles", "Kings|Rois"),
        team("MIN", "Minnesota Wild", "Minnesota", "Wild"),
        team("MTL", "Montreal Canadiens", "Montréal", "Canadiens|Canadien|Habs"),
        team("NSH", "Nashville Predators", "Nashville", "Predators|Prédateurs|Preds"),
        team("NJD", "New Jersey Devils", "New Jersey", "Devils|Diables"),
        team("NYI", "New York Islanders", "", "Islanders|Isles", "New York"),
        team("NYR", "New York Rangers", "", "Rangers", "New York"),
        team("OTT", "Ottawa Senators", "Ottawa", "Senators|Sénateurs|Sens"),
        team("PHI", "Philadelphia Flyers", "Philadelphia|Philadelphie", "Flyers"),
        team("PIT", "Pittsburgh Penguins", "Pittsburgh", "Penguins|Pingouins|Pens"),
        team("SJS", "San Jose Sharks", "San Jose|San José", "Sharks|Requins"),
        team("SEA", "Seattle Kraken", "Seattle", "Kraken"),
        team("STL", "St. Louis Blues", "St. Louis|Saint-Louis", "Blues"),
        team("TBL", "Tampa Bay Lightning", "Tampa Bay|Tampa", "Lightning"),
        team("TOR", "Toronto Maple Leafs", "Toronto", "Maple Leafs|Leafs"),
        team("UTA", "Utah Mammoth", "Utah", "Mammoth|Utah Hockey Club"),
        team("VAN", "Vancouver Canucks", "Vancouver", "Canucks"),
        team("VGK", "Vegas Golden Knights", "Vegas|Las Vegas", "Golden Knights"),
        team("WSH", "Washington Capitals", "Washington", "Capitals|Caps"),
        team("WPG", "Winnipeg Jets", "Winnipeg", "Jets"),
    )

    /** Texte replié, mots séparés par une espace, encadré d'espaces (pour chercher des phrases de mots entiers). */
    internal fun norm(text: String): String {
        if (text.length > NORM_MAX_TEXT) return fold(text)
        normCache[text]?.let { return it }
        val n = fold(text)
        if (normCache.size >= NORM_MAX_ENTRIES) normCache.clear()
        normCache[text] = n
        return n
    }

    private const val NORM_MAX_TEXT = 400
    private const val NORM_MAX_ENTRIES = 6_000
    /** Les mêmes titres, descriptions et noms de chaîne reviennent chaque minute : repliés une seule fois. */
    private val normCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun fold(text: String): String =
        SportDetector.tokens(SportDetector.fold(text)).joinToString(" ", " ", " ") { if (it == "st") "saint" else it }

    /** Phrases repliées d'une équipe, calculées une fois. */
    internal class Keys(val team: NhlTeam) {
        val nicks: List<String> = team.nicknames.map(::norm).distinct()
        val cities: List<String> = team.cities.map(::norm).distinct()
        /** « Ville Surnom » et « Surnom de (la) / du Ville ». */
        val full: List<String> = team.fullCities.map { norm(it).trim() }.distinct().flatMap { c ->
            nicks.map { it.trim() }.flatMap { n -> listOf("$c $n", "$n de $c", "$n de la $c", "$n du $c", "$n d $c", "$n of $c").map { " $it " } }
        }
        private val sigle = Regex("(?<![\\p{L}\\p{N}])${team.abbr}(?![\\p{L}\\p{N}])")

        fun nickIn(n: String) = nicks.any { it in n }
        fun cityIn(n: String) = cities.any { it in n }
        fun fullIn(n: String) = full.any { it in n }
        /** Sigle en MAJUSCULES dans le texte d'origine. */
        fun sigleIn(raw: String) = sigle.containsMatchIn(raw)
    }

    internal val keys: List<Keys> by lazy { all.map(::Keys) }

    internal fun keysOf(team: NhlTeam): Keys = keys.first { it.team === team }

    /** L'équipe d'un nom ESPN (« Montreal Canadiens », « Canadiens de Montréal », « St Louis Blues »), ou null. */
    fun find(name: String?): NhlTeam? {
        if (name.isNullOrBlank()) return null
        val n = norm(name)
        return keys.firstOrNull { k -> n == norm(k.team.name) || n in k.full || n in k.nicks }?.team
    }

    /** Équipes citées dans [text] par leur surnom ou leur ville. */
    fun mentioned(text: String): List<NhlTeam> = norm(text).let { n -> keys.filter { it.nickIn(n) || it.cityIn(n) }.map { it.team } }
}
