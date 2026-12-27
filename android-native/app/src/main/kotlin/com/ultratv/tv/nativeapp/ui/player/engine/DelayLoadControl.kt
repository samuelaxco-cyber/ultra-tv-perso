package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/**
 * Réserve de lecture quand le son est décalé (voir [JumpTolerantAudioSink]). Media3 mesure la réserve depuis l'horloge
 * de l'IMAGE ; un son avancé de 5 s est lu 5 s plus loin. Avec 5 s de réserve affichée le son était donc à sec, l'horloge
 * (qui le suit) s'arrêtait, et comme la réserve dépassait le minimum rien n'était plus téléchargé : image figée pour
 * toujours, puis relances en boucle (Disney, 1.5.80, 27 déc.). Ici la réserve comptée est celle du son.
 */
internal object DelayBuffer {
    /** Réserve réelle : [bufferedUs] moins l'avance du son. */
    fun usable(bufferedUs: Long, delayUs: Long): Long = bufferedUs - (-delayUs).coerceAtLeast(0L)

    /** Au démarrage, un son retardé fait commencer l'image [delayUs] plus loin : il faut déjà l'avoir reçue. */
    fun atStart(bufferedUs: Long, delayUs: Long, rebuffering: Boolean): Long =
        usable(bufferedUs, delayUs) - if (rebuffering) 0L else delayUs.coerceAtLeast(0L)

    /** Le plafond en octets ne doit pas affamer le son : on le dépasse, jusqu'au double, tant qu'il reste moins de [FLOOR_US]. */
    fun mustLoad(usableUs: Long, delayUs: Long, allocated: Int, maxBytes: Int): Boolean =
        delayUs != 0L && usableUs < FLOOR_US && allocated < maxBytes.toLong() * 2

    const val FLOOR_US = 2_000_000L
}

/** [inner] (réglages de l'app), avec la réserve comptée par [DelayBuffer]. Sans décalage : [inner] inchangé. */
@UnstableApi
internal class DelayLoadControl(private val inner: LoadControl, private val maxBytes: Int, private val hold: FrameRateHold? = null, private val delayUs: () -> Long) : LoadControl {
    override fun shouldContinueLoading(p: LoadControl.Parameters): Boolean {
        val d = delayUs()
        if (d == 0L) return inner.shouldContinueLoading(p)
        // Son retardé, pas encore entendu : l'horloge est à zéro mais sautera de d ; viser d de plus.
        val left = DelayBuffer.atStart(p.bufferedDurationUs, d, rebuffering = p.playbackPositionUs >= d)
        return inner.shouldContinueLoading(p.with(left)) || DelayBuffer.mustLoad(left, d, inner.getAllocator(p.playerId).totalBytesAllocated, maxBytes)
    }

    /** Assez de réserve, et départ non retenu par la bascule de fréquence de la télé ([FrameRateHold]). */
    override fun shouldStartPlayback(p: LoadControl.Parameters): Boolean =
        enough(p) && (p.rebuffering || hold?.holds() != true)

    private fun enough(p: LoadControl.Parameters): Boolean {
        val d = delayUs()
        if (d == 0L) return inner.shouldStartPlayback(p)
        return inner.shouldStartPlayback(p.with(DelayBuffer.atStart(p.bufferedDurationUs, d, p.rebuffering)))
    }

    private fun LoadControl.Parameters.with(bufferedUs: Long) = LoadControl.Parameters(
        playerId, timeline, mediaPeriodId, playbackPositionUs, bufferedUs.coerceAtLeast(0L), playbackSpeed, playWhenReady,
        rebuffering, targetLiveOffsetUs, lastRebufferRealtimeMs,
    )

    override fun onPrepared(playerId: PlayerId) = inner.onPrepared(playerId)
    override fun onTracksSelected(parameters: LoadControl.Parameters, trackGroups: TrackGroupArray, trackSelections: Array<out ExoTrackSelection?>) =
        inner.onTracksSelected(parameters, trackGroups, trackSelections)
    override fun onStopped(playerId: PlayerId) = inner.onStopped(playerId)
    override fun onReleased(playerId: PlayerId) = inner.onReleased(playerId)
    override fun getAllocator(playerId: PlayerId): Allocator = inner.getAllocator(playerId)
    override fun getBackBufferDurationUs(playerId: PlayerId): Long = inner.getBackBufferDurationUs(playerId)
    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean = inner.retainBackBufferFromKeyframe(playerId)
    override fun shouldContinuePreloading(playerId: PlayerId, timeline: Timeline, mediaPeriodId: MediaSource.MediaPeriodId, bufferedDurationUs: Long): Boolean =
        inner.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)
}

/**
 * Décalage baissé en pleine lecture : l'horloge recule d'autant et l'image attend, sans que rien soit en panne. Le temps
 * de cette attente, le garde-fou des directs figés ne doit ni relancer la chaîne ni accuser le décodeur. Logique pure.
 */
internal class DelaySettle {
    @Volatile private var untilMs = Long.MIN_VALUE

    fun changed(nowMs: Long, oldMs: Int, newMs: Int) {
        if (newMs < oldMs) untilMs = maxOf(untilMs, nowMs) + (oldMs - newMs)
    }

    fun settling(nowMs: Long): Boolean = nowMs < untilMs
}
