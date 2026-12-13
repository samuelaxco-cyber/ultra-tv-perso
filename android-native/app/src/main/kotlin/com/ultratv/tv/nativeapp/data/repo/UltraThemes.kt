package com.ultratv.tv.nativeapp.data.repo

/**
 * Thèmes et origines des catégories Ultra TV, tirés de la fiche TMDB d'un titre (mots-clés anglais en minuscules, pays et
 * langue d'origine). Codes rangés dans `title_genre` : `T_…` (thème), `C_…` (pays ISO ; `C_QC` = Québec).
 */
object UltraThemes {
    /** Thème → mots-clés TMDB qui le signalent (mot entier : « sport » ne prend pas « transport »). */
    val THEMES: List<Pair<String, List<String>>> = listOf(
        "T_CHRISTMAS" to listOf("christmas", "santa claus", "holiday season"),
        "T_SUPERHERO" to listOf("superhero", "superheroes", "super power", "superhuman", "based on comic", "marvel cinematic universe (mcu)", "dc extended universe (dceu)"),
        "T_TRUE_STORY" to listOf("based on true story", "based on a true story", "biography", "true crime", "based on real events", "biopic"),
        "T_CRIME_INVESTIGATION" to listOf("detective", "police detective", "murder investigation", "investigation", "whodunit", "police procedural"),
        "T_MAFIA" to listOf("mafia", "gangster", "organized crime", "drug cartel", "drug dealer", "drug trafficking", "mob"),
        "T_HEIST" to listOf("heist", "bank robbery", "robbery", "con artist"),
        "T_SPY" to listOf("spy", "espionage", "secret agent", "cia", "mi6", "secret service"),
        "T_SERIAL_KILLER" to listOf("serial killer", "psychopath"),
        "T_SUPERNATURAL" to listOf("ghost", "haunted house", "haunting", "possession", "exorcism", "demon", "paranormal", "supernatural"),
        "T_VAMPIRE" to listOf("vampire", "werewolf"),
        "T_ZOMBIE" to listOf("zombie", "zombie apocalypse", "zombies"),
        "T_POST_APO" to listOf("post-apocalyptic future", "dystopia", "apocalypse", "post-apocalyptic"),
        "T_SPACE" to listOf("outer space", "space travel", "astronaut", "spaceship", "space", "alien planet"),
        "T_TIME_TRAVEL" to listOf("time travel", "time loop", "time machine"),
        "T_AI_ROBOT" to listOf("artificial intelligence (a.i.)", "artificial intelligence", "robot", "cyborg", "android"),
        "T_DISASTER" to listOf("disaster", "natural disaster", "earthquake", "tsunami", "volcano", "disaster movie"),
        "T_SURVIVAL" to listOf("survival", "stranded", "wilderness"),
        "T_MAGIC" to listOf("magic", "witch", "wizard", "sorcerer", "witchcraft"),
        "T_FAIRY_TALE" to listOf("fairy tale", "princess", "fairy"),
        "T_DINOSAUR" to listOf("dinosaur", "dinosaurs"),
        "T_ANIMALS" to listOf("dog", "talking animal", "talking dog", "cat", "horse", "anthropomorphism", "animal"),
        "T_SPORT" to listOf("sport", "sports", "boxing", "boxer", "football (soccer)", "american football", "basketball", "baseball", "ice hockey", "hockey", "olympic games", "tennis", "golf", "wrestling", "mixed martial arts"),
        "T_MARTIAL_ARTS" to listOf("martial arts", "kung fu", "karate", "samurai", "ninja"),
        "T_CARS" to listOf("car race", "street race", "racing", "race car", "car chase", "street racing"),
        "T_PRISON" to listOf("prison", "prison escape", "prisoner"),
        "T_REVENGE" to listOf("revenge", "vengeance"),
        "T_TEEN" to listOf("high school", "teenager", "teen", "coming of age", "teen movie"),
        "T_ROMCOM" to listOf("romantic comedy", "rom-com"),
        "T_BOOK" to listOf("based on novel or book", "based on novel", "based on book", "based on young adult novel", "literary adaptation"),
        "T_VIDEO_GAME" to listOf("based on video game", "video game"),
        "T_COURTROOM" to listOf("courtroom", "lawyer", "legal drama", "courtroom drama"),
        "T_MEDICAL" to listOf("hospital", "doctor", "medical drama", "surgeon"),
    )
    val THEME_CODES: List<String> = THEMES.map { it.first }

    /** Thèmes d'un titre d'après ses mots-clés (séparés par « | ») : mot-clé égal au motif, ou qui le contient en mots entiers. */
    fun themesOf(keywords: String?): List<String> {
        if (keywords.isNullOrBlank()) return emptyList()
        val kws = keywords.split('|').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return THEMES.filter { (_, pats) -> kws.any { k -> pats.any { p -> k == p || containsWord(k, p) } } }.map { it.first }
    }

    private fun containsWord(k: String, p: String): Boolean {
        var i = k.indexOf(p)
        while (i >= 0) {
            val before = i == 0 || !k[i - 1].isLetterOrDigit()
            val after = i + p.length == k.length || !k[i + p.length].isLetterOrDigit()
            if (before && after) return true
            i = k.indexOf(p, i + 1)
        }
        return false
    }

    /** Pays d'origine principal (`C_US`…) ; un titre canadien en français va dans Québec (`C_QC`). */
    fun originOf(countries: String?, origLang: String?): String? {
        val first = countries?.split(',')?.map { it.trim().uppercase() }?.firstOrNull { it.length == 2 } ?: return null
        return if (first == "CA" && origLang == "fr") QUEBEC else "C_$first"
    }

    const val QUEBEC = "C_QC"
    fun isTheme(code: String) = code.startsWith("T_")
    fun isCountry(code: String) = code.startsWith("C_")

    /** Un pays n'a sa catégorie qu'à partir de ce nombre de titres (sinon une longue traîne de pays à 1 ou 2 titres). */
    const val MIN_COUNTRY_TITLES = 8
    /** Idem pour un thème. */
    const val MIN_THEME_TITLES = 3
}
