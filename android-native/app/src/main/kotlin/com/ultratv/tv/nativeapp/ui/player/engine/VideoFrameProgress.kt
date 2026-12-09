package com.ultratv.tv.nativeapp.ui.player.engine

import java.util.concurrent.atomic.AtomicLong

/** Compte les images signalées au rendu et gère les décodeurs qui n'exposent pas leurs compteurs. */
internal class VideoFrameProgress {
    private val callbacks = AtomicLong()

    fun onFrame() { callbacks.incrementAndGet() }
    fun reset() { callbacks.set(0) }

    fun count(decoderCount: Long?): Long {
        val seen = callbacks.get()
        // Un décodeur peut renvoyer zéro en permanence malgré une image à l'écran : zéro n'est alors pas une preuve de gel.
        return when {
            seen > 0 -> seen
            decoderCount != null && decoderCount > 0 -> decoderCount
            else -> -1L
        }
    }
}
