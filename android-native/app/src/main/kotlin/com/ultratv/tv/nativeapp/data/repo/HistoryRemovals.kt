package com.ultratv.tv.nativeapp.data.repo

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** Titre retiré de l'historique d'un profil : quand, et de quoi l'annoncer aux autres appareils. */
data class RemovedEntry(
    val providerId: Long, val profileId: Long, val kind: String, val remoteId: String,
    val at: Long, val title: String = "", val parent: String? = null,
)

/**
 * Retraits de l'historique, gardés à part de la base. Sans eux, l'échange avec le compte réinsérait quelques minutes plus
 * tard chaque titre retiré de « Continuer à regarder » (le serveur l'a encore), et tout l'historique après un effacement.
 * Les plus anciens sont oubliés au-delà de [MAX].
 */
@Singleton
class HistoryRemovals @Inject constructor(@ApplicationContext private val ctx: Context) {
    private val sp by lazy { ctx.getSharedPreferences("history_removed", Context.MODE_PRIVATE) }

    private fun key(pid: Long, profile: Long, kind: String, rid: String) = "e|$pid|$profile|$kind|$rid"

    @Synchronized fun removed(e: RemovedEntry) {
        val o = JSONObject().put("p", e.providerId).put("u", e.profileId).put("k", e.kind).put("r", e.remoteId)
            .put("at", e.at).put("t", e.title).put("par", e.parent ?: JSONObject.NULL)
        val edit = sp.edit().putString(key(e.providerId, e.profileId, e.kind, e.remoteId), o.toString())
        val all = entries()
        if (all.size >= MAX) all.sortedBy { it.at }.take(all.size - MAX + MAX / 10).forEach { edit.remove(key(it.providerId, it.profileId, it.kind, it.remoteId)) }
        edit.apply()
    }

    /** Historique effacé en entier : celui de [profileId], ou de tous les profils si nul. */
    fun cleared(profileId: Long?, at: Long) { sp.edit().putLong("c|${profileId ?: "*"}", at).apply() }

    /** Date du dernier retrait de ce titre (seul ou avec tout l'historique) ; 0 = jamais. */
    fun at(pid: Long, profile: Long, kind: String, rid: String): Long = maxOf(
        sp.getString(key(pid, profile, kind, rid), null)?.let { parse(it)?.at } ?: 0L,
        sp.getLong("c|$profile", 0L), sp.getLong("c|*", 0L),
    )

    /** Titres de cette source retirés un par un après [since]. */
    fun since(pid: Long, since: Long): List<RemovedEntry> = entries().filter { it.providerId == pid && it.at > since }

    private fun entries(): List<RemovedEntry> = sp.all.mapNotNull { (k, v) -> if (k.startsWith("e|")) (v as? String)?.let(::parse) else null }

    private fun parse(s: String): RemovedEntry? = runCatching {
        val o = JSONObject(s)
        RemovedEntry(o.getLong("p"), o.getLong("u"), o.getString("k"), o.getString("r"), o.getLong("at"), o.optString("t"), if (o.isNull("par")) null else o.optString("par"))
    }.getOrNull()

    companion object { const val MAX = 500 }
}
