package com.ultratv.tv.nativeapp.ui.player.engine

import java.util.concurrent.atomic.AtomicLong

/** Compte les images signalées au rendu et gère les décodeurs qui n'exposent pas leurs compteurs. */
internal class VideoFrameProgress {
    private val callbacks = AtomicLong()
    private var previousCallbacks = 0L
    private var previousDecoder = 0L
    private var progress = 0L

    fun onFrame() { callbacks.incrementAndGet() }
    @Synchronized fun reset() {
        callbacks.set(0)
        previousCallbacks = 0
        previousDecoder = 0
        progress = 0
    }

    @Synchronized fun count(decoderCount: Long?): Long {
        val seen = callbacks.get()
        val decoder = decoderCount?.coerceAtLeast(0)
        val callbackDelta = (seen - previousCallbacks).coerceAtLeast(0)
        val decoderDelta = decoder?.let { (it - previousDecoder).coerceAtLeast(0) } ?: 0L
        previousCallbacks = seen
        if (decoder != null) previousDecoder = decoder
        // Les deux compteurs décrivent souvent les mêmes images : retenir le plus grand progrès, sans les additionner.
        progress += maxOf(callbackDelta, decoderDelta)
        return if (progress > 0) progress else -1L
    }
}
