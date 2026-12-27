package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.ultratv.tv.nativeapp.data.player.VoiceBoost
import java.nio.ByteBuffer

/**
 * « Voix plus fortes », placé APRÈS la réduction en stéréo ([StereoDownmixProcessor]).
 *
 * Toujours actif pour les formats gérés (PCM 16 bits ou float, 1, 2, 6 ou 8 canaux), avec copie directe octet pour
 * octet quand le réglage est « Non » : Media3 ne réévalue l'activité d'un processeur qu'à une nouvelle configuration,
 * un processeur inactif ne pourrait donc pas être allumé en cours de lecture sans relancer le flux.
 */
@UnstableApi
class VoiceBoostProcessor : BaseAudioProcessor() {
    /** Écrit par le fil principal, lu par le fil de lecture. */
    @Volatile var level: VoiceBoost = VoiceBoost.OFF
    private var mix: VoiceMix? = null
    private var frame = FloatArray(0)
    private var applied = VoiceBoost.OFF

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if (!VoiceMix.handles(inputAudioFormat.channelCount) || (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT)) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        val ch = inputAudioFormat.channelCount
        if (!VoiceMix.handles(ch)) { mix = null; return }
        mix = VoiceMix(ch, inputAudioFormat.sampleRate)
        frame = FloatArray(ch)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val lv = level
        val m = mix
        if (lv == VoiceBoost.OFF || m == null) {
            applied = VoiceBoost.OFF
            replaceOutputBuffer(size).put(inputBuffer).flip()
            return
        }
        if (applied == VoiceBoost.OFF) m.reset()   // filtres repartis de zéro : pas de reste d'un ancien passage
        applied = lv
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val ch = frame.size
        val bytes = if (float) 4 else 2
        val frames = size / (ch * bytes)
        val out = replaceOutputBuffer(frames * ch * bytes)
        for (i in 0 until frames) {
            for (c in 0 until ch) frame[c] = if (float) inputBuffer.getFloat() else inputBuffer.getShort() / 32768f
            m.process(frame, lv)
            for (c in 0 until ch) if (float) out.putFloat(frame[c]) else out.putShort((frame[c] * 32767f).toInt().toShort())
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}

/**
 * Mélange « voix plus fortes » (pur, testé).
 *  - Mono / stéréo : la voix est au milieu ((G + D) / 2) ; sa bande (~300 à 3400 Hz) est ajoutée aux deux canaux et le
 *    reste est un peu baissé (Un peu : +3 dB / -1 dB ; Beaucoup : +9 dB / -6 dB, soit +4 et +15 dB d'écart).
 *  - 5.1 / 7.1 : seul le canal central (index 2) monte, les autres baissent un peu.
 * Limiteur doux à la sortie ([StereoDownmix.limit]) : jamais au-delà de ±1.
 */
class VoiceMix(private val channels: Int, rate: Int) {
    private val high = Biquad(highPass = true, hz = 300.0, rate = rate)
    private val low = Biquad(highPass = false, hz = kotlin.math.min(3400.0, rate * 0.45), rate = rate)

    fun reset() { high.reset(); low.reset() }

    /** Traite la trame [f] sur place ; sans effet quand [level] vaut « Non ». */
    fun process(f: FloatArray, level: VoiceBoost) {
        val voice: Float
        val rest: Float
        when (level) {
            VoiceBoost.OFF -> return
            VoiceBoost.LIGHT -> { voice = LIGHT_VOICE; rest = LIGHT_REST }
            VoiceBoost.STRONG -> { voice = STRONG_VOICE; rest = STRONG_REST }
        }
        if (channels > 2) {
            for (c in 0 until channels) f[c] = StereoDownmix.limit(f[c] * if (c == 2) voice else rest)
            return
        }
        val mid = if (channels == 2) (f[0] + f[1]) * 0.5f else f[0]
        val band = low.next(high.next(mid)) * (voice - rest)
        for (c in 0 until channels) f[c] = StereoDownmix.limit(f[c] * rest + band)
    }

    /** Filtre du second ordre (Butterworth). */
    private class Biquad(highPass: Boolean, hz: Double, rate: Int) {
        private val b0: Float
        private val b1: Float
        private val b2: Float
        private val a1: Float
        private val a2: Float
        private var z1 = 0f
        private var z2 = 0f

        init {
            val w = 2 * Math.PI * hz / rate
            val cos = kotlin.math.cos(w)
            val alpha = kotlin.math.sin(w) / (2 * 0.7071)
            val a0 = 1 + alpha
            val edge = if (highPass) (1 + cos) / 2 else (1 - cos) / 2
            b0 = (edge / a0).toFloat()
            b1 = ((if (highPass) -(1 + cos) else 1 - cos) / a0).toFloat()
            b2 = b0
            a1 = (-2 * cos / a0).toFloat()
            a2 = ((1 - alpha) / a0).toFloat()
        }

        fun reset() { z1 = 0f; z2 = 0f }

        fun next(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    companion object {
        private const val LIGHT_VOICE = 1.4125f   // +3 dB
        private const val LIGHT_REST = 0.8913f    // -1 dB
        private const val STRONG_VOICE = 2.8184f  // +9 dB
        private const val STRONG_REST = 0.5012f   // -6 dB

        fun handles(channelCount: Int): Boolean = channelCount == 1 || channelCount == 2 || channelCount == 6 || channelCount == 8
    }
}
