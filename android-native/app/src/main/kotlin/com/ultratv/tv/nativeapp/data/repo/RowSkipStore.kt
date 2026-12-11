package com.ultratv.tv.nativeapp.data.repo

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Empreintes des titres écrits à la dernière synchro réussie d'une grosse liste (voir [com.ultratv.tv.nativeapp.data.xtream.RowSkip]),
 * par source et par liste. [stamp] résume tout ce qui, hors du contenu d'un titre, change ce qui est écrit (réglages,
 * format, version de l'app) : un autre tampon = table ignorée, tout est relu.
 */
open class RowSkipStore {
    private val mem = HashMap<String, Pair<String, Map<Long, String>>>()

    open fun load(key: String, stamp: String): Map<Long, String>? = synchronized(mem) { mem[key]?.takeIf { it.first == stamp }?.second }
    open fun save(key: String, stamp: String, map: Map<Long, String>) { synchronized(mem) { mem[key] = stamp to HashMap(map) } }
    /** Oubliée dès qu'elle est lue : si l'enregistrement suivant échoue, aucune table périmée ne pourra resservir. */
    open fun clear(key: String) { synchronized(mem) { mem.remove(key) } }

    /** Fichier par liste dans le stockage de l'app (≈ 15 octets par titre : 500 Ko pour 30 000 films). */
    @Singleton
    class Persistent @Inject constructor(@ApplicationContext ctx: Context) : RowSkipStore() {
        private val dir = File(ctx.filesDir, "rowskip")
        private fun fileOf(key: String) = File(dir, java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(24) + ".bin")

        override fun load(key: String, stamp: String): Map<Long, String>? = runCatching {
            val f = fileOf(key)
            if (!f.exists()) return null
            java.io.DataInputStream(f.inputStream().buffered(64 * 1024)).use { ins ->
                if (ins.readUTF() != stamp) return null
                val n = ins.readInt()
                val m = HashMap<Long, String>(n * 2)
                repeat(n) { m[ins.readLong()] = ins.readUTF() }
                m
            }
        }.getOrNull()

        override fun clear(key: String) { runCatching { fileOf(key).delete() } }

        override fun save(key: String, stamp: String, map: Map<Long, String>) {
            runCatching {
                dir.mkdirs()
                val f = fileOf(key)
                val tmp = File(dir, f.name + ".tmp")
                java.io.DataOutputStream(tmp.outputStream().buffered(64 * 1024)).use { out ->
                    out.writeUTF(stamp)
                    out.writeInt(map.size)
                    for ((h, id) in map) { out.writeLong(h); out.writeUTF(id) }
                }
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }
        }
    }
}
