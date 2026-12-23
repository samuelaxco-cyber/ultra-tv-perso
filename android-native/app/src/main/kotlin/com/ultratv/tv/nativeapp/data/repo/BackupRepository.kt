package com.ultratv.tv.nativeapp.data.repo

import com.ultratv.tv.nativeapp.data.db.FavoriteDao
import com.ultratv.tv.nativeapp.data.db.FavoriteEntity
import com.ultratv.tv.nativeapp.data.db.ProviderDao
import com.ultratv.tv.nativeapp.data.db.ProviderEntity
import com.ultratv.tv.nativeapp.data.db.WatchHistoryDao
import com.ultratv.tv.nativeapp.data.db.WatchHistoryEntity
import com.ultratv.tv.nativeapp.data.profile.ProfileColors
import com.ultratv.tv.nativeapp.data.profile.ProfileRules
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Backup / restore of the user's state. The encrypted export bundles providers,
 * favorites, and recent watch history. Catalogs (channels /
 * movies / series / episodes / EPG) are NOT backed up: re-syncing pulls
 * them fresh and they're orders of magnitude larger.
 *
 * Format version is bumped when the schema changes; restore refuses unknown
 * versions to avoid silently dropping data.
 */
@Singleton
class BackupRepository @Inject constructor(
    private val providerDao: ProviderDao,
    private val favoriteDao: FavoriteDao,
    private val historyDao: WatchHistoryDao,
    private val profiles: com.ultratv.tv.nativeapp.data.profile.ProfileRepository,
) {
    @Serializable
    data class Bundle(
        val version: Int = CURRENT_VERSION,
        val exportedAt: Long = System.currentTimeMillis(),
        val providers: List<Provider> = emptyList(),
        val favorites: List<Favorite> = emptyList(),
        val history: List<History> = emptyList(),
        /** Profils à recréer sur un appareil neuf ; vide dans les anciennes sauvegardes. */
        val profiles: List<Profile> = emptyList(),
    )

    @Serializable
    data class Profile(
        val name: String, val color: Int, val isKids: Boolean = false,
        /** Empreinte du code (jamais le code) : un profil protégé le reste après restauration. */
        val pinHash: String? = null,
    )

    @Serializable
    data class Provider(
        val name: String, val kind: String, val baseUrl: String,
        val username: String, val password: String, val active: Boolean,
    )

    @Serializable
    data class Favorite(
        val providerKey: String, val kind: String, val remoteId: String,
        /** Nom du profil ; absent des anciennes sauvegardes (profil courant). */
        val profile: String? = null,
    )

    @Serializable
    data class History(
        val providerKey: String, val kind: String, val remoteId: String,
        val title: String, val poster: String?, val streamUrl: String,
        val positionMs: Long, val durationMs: Long, val watchedAt: Long,
        val parentRemoteId: String?,
        val profile: String? = null,
    )

    companion object {
        const val CURRENT_VERSION = 1
    }

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    /**
     * Export an encrypted snapshot. Provider credentials must never be written in a plaintext export.
     */
    suspend fun export(password: String): String {
        require(password.isNotBlank()) { "A backup password is required." }
        val plain = exportPlain()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { BackupCrypto.wrap(plain, password) }
    }

    private suspend fun exportPlain(): String {
        val providers = providerDao.observeAll().first()
        // Provider key = (kind|baseUrl|username) — stable across re-installs, lets
        // us re-link favorites/history without relying on local ids.
        fun keyFor(p: ProviderEntity) = "${p.kind}|${p.baseUrl}|${p.username}"
        val idToKey = providers.associate { it.id to keyFor(it) }

        val favs = mutableListOf<Favorite>()
        val hist = mutableListOf<History>()
        // Tous les profils et tous les types (chaînes comprises) : une restauration rend l'appareil tel qu'il était.
        val allProfiles = profiles.all()
        val names = allProfiles.associate { it.id to it.name }
        for (p in providers) {
            favoriteDao.allForProvider(p.id).forEach { favs += Favorite(keyFor(p), it.kind, it.remoteId, names[it.profileId]) }
            for (profile in names.keys.ifEmpty { setOf(profiles.currentIdNow) }) historyDao.observeRecent(profile, p.id, 200).first().forEach { h ->
                val key = idToKey[h.providerId] ?: return@forEach
                hist += History(
                    providerKey = key,
                    kind = h.kind, remoteId = h.remoteId,
                    title = h.title, poster = h.poster, streamUrl = h.streamUrl,
                    positionMs = h.positionMs, durationMs = h.durationMs,
                    watchedAt = h.watchedAt, parentRemoteId = h.parentRemoteId, profile = names[h.profileId],
                )
            }
        }

        val bundle = Bundle(
            providers = providers.map {
                Provider(it.name, it.kind, it.baseUrl, it.username, it.password, it.active)
            },
            favorites = favs,
            history = hist,
            profiles = allProfiles.map { Profile(it.name, it.color, it.isKids, it.pinHash) },
        )
        return json.encodeToString(Bundle.serializer(), bundle)
    }

    /**
     * Restore a backup. If [password] is provided and [text] is an encrypted
     * envelope, decrypt first; plain backups are passed through unchanged.
     * Returns RestoreResult with counters; throws on bad input or wrong
     * password (AEADBadTagException).
     */
    suspend fun import(text: String, password: String? = null): RestoreResult {
        val plain = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { BackupCrypto.unwrap(text, password) }
        val bundle = json.decodeFromString(Bundle.serializer(), plain)
        require(bundle.version == CURRENT_VERSION) {
            "Unsupported backup version ${bundle.version}"
        }

        // Insert / dedup providers, build (key → new id) map.
        val newIds = mutableMapOf<String, Long>()
        for (p in bundle.providers) {
            val existing = providerDao.findByIdentity(p.kind, p.baseUrl, p.username)
            val id = existing?.id ?: providerDao.upsert(
                ProviderEntity(
                    name = p.name, kind = p.kind, baseUrl = p.baseUrl,
                    username = p.username, password = p.password, active = p.active,
                )
            )
            newIds["${p.kind}|${p.baseUrl}|${p.username}"] = id
        }

        // Profils d'abord : sinon les favoris d'« Enfants » finissaient dans le profil courant d'un appareil neuf.
        val ids = restoreProfiles(bundle)
        // Null : profil nommé qui n'a pas pu être créé (limite atteinte), ses lignes ne vont chez personne d'autre.
        fun profileOf(name: String?): Long? = if (name.isNullOrBlank()) profiles.currentIdNow else ids[profileKey(name)]

        var favs = 0
        for (f in bundle.favorites) {
            val pid = newIds[f.providerKey]
            if (pid == null) continue
            val profile = profileOf(f.profile) ?: continue
            favoriteDao.add(FavoriteEntity(providerId = pid, kind = f.kind, remoteId = f.remoteId, profileId = profile))
            favs++
        }
        var hist = 0
        for (h in bundle.history) {
            val pid = newIds[h.providerKey]
            if (pid == null) continue
            val profile = profileOf(h.profile) ?: continue
            // Regardé plus loin depuis la sauvegarde : la progression actuelle reste.
            if ((historyDao.get(profile, pid, h.kind, h.remoteId)?.watchedAt ?: 0L) >= h.watchedAt) continue
            historyDao.upsert(
                WatchHistoryEntity(
                    providerId = pid, kind = h.kind, remoteId = h.remoteId,
                    title = h.title, poster = h.poster, streamUrl = h.streamUrl,
                    positionMs = h.positionMs, durationMs = h.durationMs,
                    watchedAt = h.watchedAt, parentRemoteId = h.parentRemoteId,
                    profileId = profile,
                )
            )
            hist++
        }
        return RestoreResult(
            providers = bundle.providers.size,
            favorites = favs,
            historyEntries = hist,
        )
    }

    private fun profileKey(name: String) = ProfileRules.cleanName(name).lowercase()

    /** Crée les profils absents d'ici (un profil existant n'est jamais modifié) ; renvoie nom -> identifiant. */
    private suspend fun restoreProfiles(bundle: Bundle): Map<String, Long> {
        val ids = profiles.all().associate { profileKey(it.name) to it.id }.toMutableMap()
        // Ceux seulement cités par une ligne viennent après : la fiche complète (code, Enfants) passe toujours d'abord.
        val cited = (bundle.favorites.map { it.profile } + bundle.history.map { it.profile }).filterNotNull()
            .filter { name -> bundle.profiles.none { profileKey(it.name) == profileKey(name) } }
        val wanted = bundle.profiles + cited.map { Profile(it, color = 0) }
        for (p in wanted) {
            val key = profileKey(p.name)
            if (key.isEmpty() || key in ids) continue
            val color = p.color.takeIf { it != 0 } ?: ProfileColors.forIndex(profiles.all().size)
            profiles.create(p.name, color, p.isKids, pinHash = p.pinHash)?.let { ids[key] = it }
        }
        return ids
    }

    data class RestoreResult(val providers: Int, val favorites: Int, val historyEntries: Int)
}
