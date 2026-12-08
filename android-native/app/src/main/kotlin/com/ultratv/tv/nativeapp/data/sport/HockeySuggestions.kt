package com.ultratv.tv.nativeapp.data.sport

import com.ultratv.tv.nativeapp.data.db.ChannelEntity

/** Candidates à vérifier : un titre générique ou une seule équipe ne prouve pas la diffusion du match. */
object HockeySuggestions {
    private val hockey = Regex("\\b(?:hockey|nhl|lnh)\\b|\\bl\\s+n\\s+h\\b")
    private val noise = setOf("montreal", "canadiens", "new", "york", "saint", "saints", "hockey", "club")
    private const val MARGIN = 30L * 60_000L

    fun channels(m: LeagueMatch, entries: List<SportEntry>, allChannels: List<ChannelEntity>, confirmed: Set<Long>): List<ChannelEntity> {
        if (m.state == MatchState.POST) return emptyList()
        val start = m.startMs ?: return emptyList()
        val tokens = listOfNotNull(m.home, m.away).flatMap { SportDetector.tokens(SportDetector.fold(it)) }
            .filter { it.length >= 5 && it !in noise }.toSet()
        val cities = listOfNotNull(m.home, m.away).flatMap { SportDetector.tokens(SportDetector.fold(it)) }
            .filter { it.length >= 5 && it !in setOf("hockey", "saints") }.toSet()
        val nearby = entries.filter { it.prog.startMs <= start + MARGIN && it.prog.endMs > start - MARGIN }
        val byChannel = nearby.groupBy { it.channel.id }
        return (allChannels + nearby.map { it.channel }).distinctBy { it.id }.asSequence()
            .filter { it.id !in confirmed }
            .mapNotNull { channel ->
                val programmes = byChannel[channel.id].orEmpty()
                val best = programmes.maxOfOrNull { entry ->
                    val title = SportDetector.fold(entry.prog.title)
                    val titleWords = SportDetector.tokens(title).toSet()
                    when {
                        tokens.any { it in titleWords } || cities.any { it in titleWords } -> 3
                        hockey.containsMatchIn(title) -> 2
                        else -> 0
                    }
                } ?: 0
                // Sans horaire identifiable, suggérer seulement les diffuseurs de hockey connus, sans les présenter comme confirmés.
                val score = if (best > 0) best else if (programmes.isEmpty() && SportDetector.isHockeyNetwork(channel.name)) 1 else 0
                if (score == 0) null else channel to score
            }
            .sortedWith(compareByDescending<Pair<ChannelEntity, Int>> { it.second }.thenByDescending { it.first.quality }.thenBy { it.first.title })
            .take(5).map { it.first }.toList()
    }
}
