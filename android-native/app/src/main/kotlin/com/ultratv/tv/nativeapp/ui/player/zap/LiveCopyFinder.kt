package com.ultratv.tv.nativeapp.ui.player.zap

import com.ultratv.tv.nativeapp.adaptive.AdaptiveProfile
import com.ultratv.tv.nativeapp.data.db.ChannelDao
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.parental.ParentalGuard
import com.ultratv.tv.nativeapp.data.prefs.HiddenCategoriesStore
import com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore
import com.ultratv.tv.nativeapp.data.repo.LiveUltra
import com.ultratv.tv.nativeapp.ui.live.effectiveQualityPref
import com.ultratv.tv.nativeapp.ui.player.engine.LiveCopyMemory
import com.ultratv.tv.nativeapp.ui.player.engine.LiveCopyPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Copie suivante d'une chaîne du direct en panne : même chaîne, autre source du même fournisseur. */
class LiveCopyFinder @Inject constructor(
    private val channelDao: ChannelDao,
    private val hiddenStore: HiddenCategoriesStore,
    private val prefs: UserPreferencesStore,
    private val adaptive: AdaptiveProfile,
    private val guard: ParentalGuard,
) {
    private val memory = LiveCopyMemory.session

    /** Meilleure copie pas encore essayée, ou null. Une copie verrouillée par le code parental est sautée (jamais de fenêtre de code). */
    suspend fun next(providerId: Long, remoteId: String): ChannelEntity? = withContext(Dispatchers.IO) {
        val current = channelDao.byRemoteId(providerId, remoteId) ?: return@withContext null
        val hidden = hiddenStore.hidden.first()
        val cap = LiveUltra.capOf(effectiveQualityPref(prefs.flow.first().preferredQuality, adaptive.state.value.auto.lowRam))
        val ids = LiveUltra.build(channelDao.ultraCandidates(providerId), cap) { cat -> "LIVE:$providerId:$cat" in hidden }.sources[current.id].orEmpty()
        val byId = ids.chunked(400).flatMap { channelDao.byIds(it) }.associateBy { it.id }
        val copies = LiveCopyPlan.order(current, ids.mapNotNull { byId[it] }, channelDao.variantsOf(providerId, current.title, current.lang), hidden)
            .filter { guard.admit(it) }
        val key = memory.next(LiveCopyPlan.keyOf(current), copies.map(LiveCopyPlan::keyOf)) ?: return@withContext null
        copies.first { LiveCopyPlan.keyOf(it) == key }
    }

    fun forgetFailures() = memory.clear()
}
