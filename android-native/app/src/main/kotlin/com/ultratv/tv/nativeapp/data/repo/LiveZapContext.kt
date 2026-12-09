package com.ultratv.tv.nativeapp.data.repo

import com.ultratv.tv.nativeapp.data.db.ChannelDao
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.profile.ProfileRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Contexte de lecture d'une chaîne lancée hors de l'écran Direct (accueil, mode simple) : élément « LIVE » (le lecteur
 * affiche alors l'OSD du direct et OK ouvre la liste) et file de zapping. File : les favoris si la chaîne en fait partie,
 * sinon SA catégorie dans l'ordre du Direct (fenêtre centrée sur la chaîne).
 */
@Singleton
class LiveZapContext @Inject constructor(
    private val channelDao: ChannelDao,
    private val queue: LivePlaybackQueue,
    private val playback: PlaybackContext,
    private val profiles: ProfileRepository,
    private val order: ChannelOrderRepository,
) {
    /** Ouvre immédiatement la chaîne ; une file complète peut être préparée ensuite. */
    fun prepareImmediate(channel: ChannelEntity) {
        queue.set(listOf(channel), channel)
        playback.set(PlaybackContext.Item(channel.providerId, "LIVE", channel.remoteId, channel.title, channel.logo, channel.streamUrl))
    }

    /** Ne remplace jamais le contexte d'une chaîne ou d'un titre ouvert entre-temps. */
    suspend fun expandQueue(channel: ChannelEntity) {
        val favs = runCatching { order.favorites(channel.providerId) }.getOrDefault(emptyList())
        val current = favs.firstOrNull { it.remoteId == channel.remoteId }
        val list = if (current != null) favs else channel.categoryId?.let { cat ->
            runCatching { order.categoryWindow(channel.providerId, cat, channel, QUEUE_WINDOW) }.getOrDefault(emptyList())
        }.orEmpty()
        val active = playback.current.value
        val q = queue.state.value
        val queued = q?.channels?.getOrNull(q.index)
        if (active?.kind == "LIVE" && active.providerId == channel.providerId && active.remoteId == channel.remoteId &&
            queued?.providerId == channel.providerId && queued.remoteId == channel.remoteId && list.any { it.id == channel.id }) {
            queue.set(list, channel)
        }
    }

    suspend fun prepare(providerId: Long, remoteId: String, title: String, logo: String?, streamUrl: String) {
        val favs = runCatching { order.favorites(providerId) }.getOrDefault(emptyList())
        val cur = favs.firstOrNull { it.remoteId == remoteId }
        if (cur != null) queue.set(favs, cur)
        else {
            val ch = runCatching { channelDao.byRemoteId(providerId, remoteId) }.getOrNull()
            val cat = ch?.categoryId
            val list = if (ch == null || cat == null) emptyList() else runCatching {
                // Une catégorie peut compter des milliers de chaînes : fenêtre autour de la chaîne.
                order.categoryWindow(providerId, cat, ch, QUEUE_WINDOW)
            }.getOrDefault(emptyList())
            if (ch != null && list.any { it.id == ch.id }) queue.set(list, ch) else queue.clear()
        }
        playback.set(PlaybackContext.Item(providerId, "LIVE", remoteId, title, logo, streamUrl))
    }

    private companion object { const val QUEUE_WINDOW = 300 }
}
