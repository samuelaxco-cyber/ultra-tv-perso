package com.ultratv.tv.nativeapp.data.repo

import java.text.Normalizer

/**
 * Catégories maison du Direct (1.5.50), logique pure testée sur la JVM : chaque chaîne du fournisseur est rapprochée
 * d'une chaîne de [LiveReference] par son nom ; pour chaque chaîne de référence on ne MONTRE que la meilleure copie
 * (qualité lue dans le nom : 4K > Full HD > HD > inconnue > SD ; 50/60 i/s et RAW en plus ; BACKUP et LQ en moins) ;
 * les autres copies deviennent ses « autres sources », proposées en remplacement.
 */
object LiveUltra {
    /** Identifiant d'une catégorie maison dans la colonne du Direct (jamais celui d'une catégorie du fournisseur). */
    const val PREFIX = "__u:"

    fun categoryId(g: LiveReference.Group) = PREFIX + g.id
    fun isUltra(id: String?) = id != null && id.startsWith(PREFIX)
    fun groupOf(id: String?): LiveReference.Group? =
        if (!isUltra(id)) null else LiveReference.Group.entries.firstOrNull { it.id == id!!.removePrefix(PREFIX) }

    /** Ligne lue en base (colonnes seulement, jamais l'adresse du flux). */
    data class Cand(
        val id: Long, val name: String, val title: String, val country: String?, val quality: Int, val flags: Int,
        val categoryId: String?,
    )

    private val MARKS = Regex("\\p{Mn}+")
    private val NON_ALNUM = Regex("[^A-Z0-9]+")
    private val LETTER_DIGIT = Regex("(?<=[A-Z])(?=[0-9])|(?<=[0-9])(?=[A-Z])")
    private val SPACES = Regex("\\s+")

    /** Nom plié : majuscules, sans accents ni ponctuation, « + » → PLUS, « & » → ET, chiffres détachés des lettres. */
    fun fold(s: String): String {
        var t = Normalizer.normalize(s, Normalizer.Form.NFKC)
        t = Normalizer.normalize(t, Normalizer.Form.NFD).replace(MARKS, "").uppercase()
        t = t.replace("+", " PLUS ").replace("&", " ET ").replace("'", "")
        t = t.replace(NON_ALNUM, " ").replace(LETTER_DIGIT, " ")
        return t.replace(SPACES, " ").trim()
    }

    private val PREFIX_PART = Regex("""^\s*[\[(]?([A-Za-z0-9 \-]{1,14})[\])]?\s*[:|]""")
    private val FR_TOKENS = setOf("FR", "QC", "FRENCH", "VF", "VFQ")

    /** Le préfixe du nom brut annonce-t-il le français (« CA FR: », « FR| », « QC: ») ? */
    fun frTag(raw: String): Boolean {
        val n = Normalizer.normalize(raw, Normalizer.Form.NFKC).uppercase()
        val p = PREFIX_PART.find(n)?.groupValues?.get(1) ?: return false
        return p.split(' ', '-').any { it in FR_TOKENS }
    }

    /** Mots de fin sans valeur pour le rapprochement (« TVA SPORTS (CA) », « RDS QC »). */
    private val TRAILING_NOISE = setOf("CA", "QC", "FR", "EN", "US", "USA", "UK", "HQ", "LIVE")

    private val index: Map<String, List<LiveReference.Ref>> by lazy {
        val m = HashMap<String, MutableList<LiveReference.Ref>>()
        for (r in LiveReference.all) for (a in r.aliases) m.getOrPut(a) { mutableListOf() } += r
        m
    }

    data class Match(val ref: LiveReference.Ref, val region: String?)

    private fun accepts(r: LiveReference.Ref, c: Cand, fr: Boolean): Boolean {
        val country = c.country?.uppercase()
        val okCountry = if (country == null) r.bare else country in r.countries
        return okCountry && (r.fr == null || r.fr == fr)
    }

    /** Chaîne de référence de [c], ou null (nom inconnu, pays ou langue qui ne conviennent pas). */
    fun match(c: Cand): Match? = matchExact(c) ?: matchRadioCanada(c)

    private val RC_CALLS = setOf("CBFT", "CBVT", "CBOFT", "CBLFT", "CBUFT", "CBXFT", "CBWFT", "CBKFT", "CBAFT", "CKTM", "CKSH", "CKTV", "CJBR")
    /** Autres chaînes et services de Radio-Canada : jamais la chaîne généraliste. */
    private val RC_OTHERS = setOf("RDI", "ARTV", "EXPLORA", "MUSIQUE", "PREMIERE", "TOU", "FM", "AUDIO", "PPV", "EVENT")
    private val RC_WORDS = setOf("ICI", "SRC", "CBC", "RADIO", "CANADA", "TELE", "TV") + TRAILING_NOISE
    private const val RC_OTHER_REGION = "REGION"
    private val RC_START = Regex("^(ICI|SRC|CBC) (RADIO CANADA|TELE)\\b|^RADIO CANADA\\b|^(CBC )?SRC\\b|\\bICI RADIO CANADA\\b")

    /**
     * Radio-Canada, écrite de bien des façons par les fournisseurs (« ICI TELE ESTRIE », « ICI TELE CBFT MONTREAL »,
     * « RADIO-CANADA QUEBEC CITY », « SRC MONTREAL »). 31 déc. : introuvable dans le Direct de la maison.
     */
    private fun matchRadioCanada(c: Cand): Match? {
        val country = c.country?.uppercase()
        val key = fold(c.title); val words = key.split(' ')
        if (words.any { it in RC_OTHERS }) return null
        var region = LiveReference.regions.filter { " $key ".contains(" $it ") }.maxByOrNull { it.length }
        val named = RC_START.containsMatchIn(key) || words.any { it in RC_CALLS }
        // Reste du nom inconnu (« ESTRIE », « ACADIE », « 2 ») : poste régional, jamais confondu avec la chaîne principale.
        if (region == null && words.any { it !in RC_WORDS && it !in RC_CALLS }) region = RC_OTHER_REGION
        // « SRC … » seul et indicatifs : pays canadien exigé ; « Radio-Canada » en toutes lettres : sans préfixe ou préfixe français aussi.
        val okCountry = country == "CA" || ((country == null || country == "FR") && "RADIO CANADA" in key)
        if (!named || !okCountry) return null
        return LiveReference.all.firstOrNull { it.key == "ici-tele" }?.let { Match(it, region) }
    }

    private fun matchExact(c: Cand): Match? {
        val fr = frTag(c.name)
        var key = fold(c.title)
        if (key.isEmpty()) return null
        repeat(2) {
            index[key]?.firstOrNull { accepts(it, c, fr) }?.let { return Match(it, null) }
            // Chaîne régionale : « TVA MONTREAL », « CTV TORONTO », « ICI TELE TROIS RIVIERES ».
            val words = key.split(' ')
            for (n in 1..minOf(2, words.size - 1)) {
                val rest = words.takeLast(n).joinToString(" ")
                if (rest !in LiveReference.regions) continue
                val base = words.dropLast(n).joinToString(" ")
                index[base]?.firstOrNull { it.regional && accepts(it, c, fr) }?.let { return Match(it, rest) }
            }
            val last = words.last()
            if (words.size < 2 || last !in TRAILING_NOISE) return null
            key = words.dropLast(1).joinToString(" ")
        }
        return null
    }

    /** Plafond de qualité (réglage « qualité préférée » / box à mémoire basse) : 0 = aucun. */
    fun capOf(pref: String): Int = when (pref) { "fhd" -> ChannelNameParser.Q_FHD; "hd" -> ChannelNameParser.Q_HD; "sd" -> ChannelNameParser.Q_SD; else -> 0 }

    /** Note d'une copie : plus grand = meilleure. */
    fun score(c: Cand, m: Match, cap: Int = 0): Int {
        var s = when (c.quality) {
            ChannelNameParser.Q_8K, ChannelNameParser.Q_4K -> 40
            ChannelNameParser.Q_FHD -> 30
            ChannelNameParser.Q_HD -> 20
            ChannelNameParser.Q_SD -> 10
            else -> 15   // qualité non annoncée : entre SD et HD
        }
        if (cap > 0 && c.quality > cap) s -= 50
        if (c.flags and (ChannelNameParser.F_50FPS or ChannelNameParser.F_60FPS) != 0) s += 4
        if (c.flags and ChannelNameParser.F_RAW != 0) s += 2
        if (c.flags and ChannelNameParser.F_BACKUP != 0) s -= 40   // copie de secours : toujours après les copies principales
        if (c.flags and ChannelNameParser.F_LQ != 0) s -= 20
        if (m.region == null || m.region == LiveReference.PREFERRED_REGION) s += 1
        else if (m.ref.key == "ici-tele") s -= 30   // Radio-Canada : un poste d'une autre province ne passe jamais devant la chaîne principale
        return s
    }

    data class Result(
        /** Catégories non vides, dans l'ordre de [LiveReference.Group], avec la meilleure copie de chaque chaîne. */
        val groups: List<Pair<LiveReference.Group, List<Long>>>,
        /** Pour chaque copie reconnue : toutes les copies de sa chaîne, de la meilleure à la moins bonne. */
        val sources: Map<Long, List<Long>>,
    ) {
        companion object { val EMPTY = Result(emptyList(), emptyMap()) }
    }

    /**
     * Rapproche [cands] de la référence. [hiddenCategory] : catégorie masquée par le profil (ses chaînes ne comptent pas).
     * À score égal, l'identifiant le plus petit gagne (résultat stable d'une synchro à l'autre).
     */
    fun build(cands: List<Cand>, cap: Int = 0, hiddenCategory: (String?) -> Boolean = { false }): Result {
        val byRef = HashMap<String, MutableList<Pair<Cand, Int>>>()
        for (c in cands) {
            if (hiddenCategory(c.categoryId)) continue
            val m = match(c) ?: continue
            byRef.getOrPut(m.ref.key) { mutableListOf() } += c to score(c, m, cap)
        }
        val ordered = byRef.mapValues { (_, l) -> l.sortedWith(compareByDescending<Pair<Cand, Int>> { it.second }.thenBy { it.first.id }).map { it.first.id } }
        val sources = HashMap<Long, List<Long>>()
        for (ids in ordered.values) for (id in ids) sources[id] = ids
        val groups = LiveReference.Group.entries.mapNotNull { g ->
            val best = LiveReference.refsOf(g).mapNotNull { r -> ordered[r.key]?.first() }.distinct()
            if (best.isEmpty()) null else g to best
        }
        return Result(groups, sources)
    }
}
