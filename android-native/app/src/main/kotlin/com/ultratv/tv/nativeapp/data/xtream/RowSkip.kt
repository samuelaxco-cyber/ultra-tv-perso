package com.ultratv.tv.nativeapp.data.xtream

import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Saut des titres INCHANGÉS d'une grosse liste Xtream (films, séries) quand la liste a changé ailleurs (1.5.24).
 *
 * Mesuré sur Fire Stick (10 déc.) : une liste de 30 000 films où 100 titres changent coûtait 1 min 50 s, presque tout en
 * lecture (analyse JSON + nettoyage des titres + langue), l'écriture SQL ne prenant que 12 s. Ici, chaque objet de la
 * liste est repéré dans les octets bruts et résumé par une empreinte de 64 bits. Si cette empreinte est celle d'un titre
 * ÉCRIT à la dernière synchro (et encore présent en base), le titre n'est ni analysé ni converti : seul son identifiant est
 * marqué « vu » (la passe incrémentale ne le supprime pas, ne le réécrit pas). Tout le reste suit la voie normale.
 *
 * [known] : empreinte → identifiant distant, tels que retenus après la dernière synchro réussie (réglages identiques).
 * Rempli pendant la lecture : [skipped] (identifiants sautés, à marquer « vus ») et, par [accept], [next] — la table de
 * la prochaine synchro, limitée aux titres réellement écrits (catégories désactivées exclues).
 */
class RowSkip(private val known: Map<Long, String>, internal val idKey: String) {
    /** Identifiants sautés, pas encore marqués « vus » par l'écriture. */
    private val skipped = ConcurrentLinkedQueue<String>()
    /** Titres analysés : identifiant → empreinte, en attente de [accept] (titre réellement écrit). */
    private val pending = ConcurrentHashMap<String, Long>()
    /** Table de la prochaine synchro. */
    val next = ConcurrentHashMap<Long, String>()
    @Volatile var skippedTotal = 0; private set

    /** Identifiant connu pour cette empreinte (titre inchangé), sinon null. */
    internal fun knownId(h: Long): String? = known[h]

    internal fun skip(h: Long, id: String) { next[h] = id; skipped.add(id); skippedTotal++ }

    internal fun parsed(id: String, h: Long) { pending[id] = h }

    /** Le titre [id] (analysé) a été écrit : retenu pour la prochaine synchro. */
    fun accept(id: String) { pending.remove(id)?.let { next[it] = id } }

    /** Identifiants sautés depuis le dernier appel. */
    fun drainSkipped(): List<String> {
        val out = ArrayList<String>()
        while (true) out += skipped.poll() ?: break
        return out
    }

    companion object {
        /** FNV-1a 64 bits : rapide, et 2^64 rend une collision entre deux titres négligeable. */
        fun hash(b: ByteArray): Long {
            var h = -0x340d631b7bdddcdbL
            for (x in b) { h = h xor (x.toLong() and 0xff); h *= 0x100000001b3L }
            return h
        }

        /** Le contenu commence-t-il par un tableau JSON (`[`) ? Sinon (objet d'erreur, autre format) : voie normale. */
        fun startsWithArray(input: InputStream): Boolean {
            while (true) {
                val b = input.read()
                if (b < 0) return false
                if (b == ' '.code || b == '\n'.code || b == '\r'.code || b == '\t'.code || b == 0xEF || b == 0xBB || b == 0xBF) continue
                return b == '['.code
            }
        }

        /**
         * Objets `{…}` d'un tableau JSON de premier niveau, en octets bruts (UTF-8 : un octet de caractère multioctet est
         * ≥ 0x80, jamais une accolade ni un guillemet). Chaînes et échappements suivis ; éléments non-objets ignorés.
         * Tableau commencé mais jamais fermé : [java.io.EOFException].
         */
        fun rawObjects(input: InputStream): Sequence<ByteArray> = sequence {
            val buf = ByteArray(64 * 1024)
            var cur = ByteArray(4096)
            var len = 0
            var started = false
            var depth = 0
            var inStr = false
            var esc = false
            while (true) {
                val n = input.read(buf)
                // Liste coupée en route : la prendre pour complète supprimerait du catalogue tous les titres manquants.
                if (n < 0) { if (started) throw java.io.EOFException("list cut before its end"); break }
                var i = 0
                while (i < n) {
                    val b = buf[i++].toInt()
                    if (!started) { if (b == '['.code) started = true; continue }
                    if (depth == 0) {
                        if (b == '{'.code) { depth = 1; len = 0; cur[len++] = b.toByte() }
                        else if (b == ']'.code) return@sequence
                        continue
                    }
                    if (len == cur.size) cur = cur.copyOf(cur.size * 2)
                    cur[len++] = b.toByte()
                    if (inStr) {
                        if (esc) esc = false else if (b == '\\'.code) esc = true else if (b == '"'.code) inStr = false
                    } else when (b) {
                        '"'.code -> inStr = true
                        '{'.code, '['.code -> depth++
                        '}'.code, ']'.code -> { depth--; if (depth == 0) yield(cur.copyOf(len)) }
                    }
                }
            }
        }
    }
}
