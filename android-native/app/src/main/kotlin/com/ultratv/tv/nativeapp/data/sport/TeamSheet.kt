package com.ultratv.tv.nativeapp.data.sport

/** Fiche à domicile ou à l'étranger : victoires, défaites, défaites en prolongation. */
data class SplitRecord(val wins: Int, val losses: Int, val otLosses: Int)

/** Fiche d'une équipe de la LNH (ESPN). Une valeur absente reste null : jamais inventée ni mise à 0. */
data class TeamSheet(
    val wins: Int? = null,
    val losses: Int? = null,
    val otLosses: Int? = null,
    val points: Int? = null,
    val gamesPlayed: Int? = null,
    val home: SplitRecord? = null,
    val away: SplitRecord? = null,
    /** Série en cours : positive = victoires de suite, négative = défaites de suite. */
    val streak: Int? = null,
    /** Rang dans la conférence. */
    val rank: Int? = null,
    val goalsFor: Double? = null,
    val goalsAgainst: Double? = null,
    val shotsFor: Double? = null,
    val shotsAgainst: Double? = null,
    /** Pourcentages sur 100. */
    val powerPlayPct: Double? = null,
    val penaltyKillPct: Double? = null,
    val faceoffPct: Double? = null,
    val savePct: Double? = null,
)

/** Derniers résultats (le plus récent d'abord) et prochains matchs d'une équipe. */
data class TeamGames(val recent: List<LeagueMatch>, val next: List<LeagueMatch>)

/** Lecture des deux réponses ESPN d'une équipe de hockey : teams/{id} et teams/{id}/statistics. */
object TeamSheetParser {
    /** teams/{id} : fiche « total » du bloc record. Null si illisible ou sans fiche. */
    fun record(json: String?): TeamSheet? = runCatching {
        val items = org.json.JSONObject(json ?: return null).optJSONObject("team")?.optJSONObject("record")?.optJSONArray("items") ?: return null
        val total = (0 until items.length()).mapNotNull { items.optJSONObject(it) }.firstOrNull { it.optString("type") == "total" } ?: return null
        val a = total.optJSONArray("stats") ?: return null
        val v = HashMap<String, Double>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            (o.opt("value") as? Number)?.toDouble()?.let { v[o.optString("name")] = it }
        }
        if (v.isEmpty()) return null
        fun int(k: String) = v[k]?.let { Math.round(it).toInt() }
        fun split(p: String): SplitRecord? {
            return SplitRecord(int("${p}Wins") ?: return null, int("${p}Losses") ?: return null, int("${p}OtLosses") ?: return null)
        }
        val games = int("gamesPlayed")
        fun perGame(average: String, sum: String): Double? = v[average] ?: v[sum]?.let { s -> games?.takeIf { it > 0 }?.let { s / it } }
        fun ratio(part: String, whole: String): Double? {
            val w = v[whole] ?: return null
            val p = v[part] ?: return null
            return if (w > 0) 100.0 * p / w else null
        }
        TeamSheet(
            wins = int("wins"), losses = int("losses"), otLosses = int("otLosses"), points = int("points"), gamesPlayed = games,
            home = split("home"), away = split("away"), streak = int("streak"), rank = int("playoffSeed")?.takeIf { it > 0 },
            goalsFor = perGame("avgPointsFor", "pointsFor"), goalsAgainst = perGame("avgPointsAgainst", "pointsAgainst"),
            powerPlayPct = ratio("powerPlayGoals", "powerPlayOpportunities"),
            penaltyKillPct = ratio("powerPlayGoalsAgainst", "timesShortHanded")?.let { 100.0 - it },
        )
    }.getOrNull()

    /** teams/{id}/statistics ajouté à [sheet] : tirs par match, mises au jeu, arrêts. Illisible : [sheet] inchangée. */
    fun withStatistics(sheet: TeamSheet, json: String?): TeamSheet = statistics(json)?.let { v ->
        val games = v["games"]?.takeIf { it > 0 }
        sheet.copy(
            shotsFor = games?.let { g -> v["shotsTotal"]?.let { it / g } },
            shotsAgainst = games?.let { g -> v["shotsAgainst"]?.let { it / g } },
            faceoffPct = v["faceoffPercent"],
            // ESPN écrit « .896 » : ramené sur 100.
            savePct = v["savePct"]?.let { if (it <= 1.0) it * 100.0 else it },
        )
    } ?: sheet

    /** Valeurs par nom de la réponse statistics ; null si illisible. */
    fun statistics(json: String?): Map<String, Double>? = runCatching {
        val cats = org.json.JSONObject(json ?: return null).optJSONObject("results")?.optJSONObject("stats")?.optJSONArray("categories") ?: return null
        val v = HashMap<String, Double>()
        for (i in 0 until cats.length()) {
            val a = cats.optJSONObject(i)?.optJSONArray("stats") ?: continue
            for (j in 0 until a.length()) {
                val o = a.optJSONObject(j) ?: continue
                // Le premier nom rencontré gagne (« losses » existe une fois par catégorie).
                val x = o.optString("displayValue").replace(",", "").toDoubleOrNull() ?: continue
                v.putIfAbsent(o.optString("name"), x)
            }
        }
        v.takeIf { it.isNotEmpty() }
    }.getOrNull()
}
