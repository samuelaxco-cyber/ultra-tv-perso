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
    private var meter: VoiceMeter? = null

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
        if (applied != lv) meter = VoiceMeter(frame.size, inputAudioFormat.sampleRate * METER_S)
        applied = lv
        val mt = meter
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val ch = frame.size
        val bytes = if (float) 4 else 2
        val frames = size / (ch * bytes)
        val out = replaceOutputBuffer(frames * ch * bytes)
        for (i in 0 until frames) {
            for (c in 0 until ch) frame[c] = if (float) inputBuffer.getFloat() else inputBuffer.getShort() / 32768f
            mt?.before(frame)
            m.process(frame, lv)
            if (mt != null && mt.after(frame)) {
                meter = null
                com.ultratv.tv.nativeapp.RemoteLog.warn("play", "voice boost $lv ch=$ch ${mt.report()} front=${"%.2f".format(java.util.Locale.ROOT, m.front)}")
            }
            for (c in 0 until ch) if (float) out.putFloat(frame[c]) else out.putShort((frame[c] * 32767f).toInt().toShort())
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    private companion object { const val METER_S = 20L }
}

/** Niveau de chaque canal (dBFS) avant et après « voix plus fortes », pour le journal : dit si la voix a vraiment monté. */
internal class VoiceMeter(private val ch: Int, private val frames: Long) {
    private val a = DoubleArray(ch)
    private val b = DoubleArray(ch)
    private var n = 0L

    fun before(f: FloatArray) { for (c in 0 until ch) a[c] += (f[c] * f[c]).toDouble() }
    /** Vrai une seule fois, quand la mesure est complète. */
    fun after(f: FloatArray): Boolean { for (c in 0 until ch) b[c] += (f[c] * f[c]).toDouble(); return ++n == frames }

    private fun db(v: DoubleArray) = v.joinToString(" ", "[", "]") {
        if (n == 0L || it <= 0.0) "-120" else "%.0f".format(java.util.Locale.ROOT, 10 * kotlin.math.log10(it / n))
    }
    fun report() = "in=${db(a)} out=${db(b)}"
}

/**
 * Mélange « voix plus fortes » (pur, testé).
 *  - Mono / stéréo : la voix est au milieu ((G + D) / 2) ; sa bande (~300 à 3400 Hz) est ajoutée aux deux canaux et le
 *    reste est un peu baissé (Un peu : +3 dB / -1 dB ; Beaucoup : +9 dB / -6 dB, soit +4 et +15 dB d'écart).
 *  - 5.1 / 7.1 : le canal central (index 2) monte, les autres baissent un peu. Centre presque vide (faux 5.1, doublage
 *    placé dans l'avant gauche / droit) : la voix est alors cherchée au milieu de l'avant, comme en stéréo. Sans cela elle
 *    BAISSAIT avec le reste.
 * Limiteur doux à la sortie ([StereoDownmix.limit]) : jamais au-delà de ±1.
 */
class VoiceMix(private val channels: Int, rate: Int) {
    private val high = Biquad(highPass = true, hz = 300.0, rate = rate)
    private val low = Biquad(highPass = false, hz = kotlin.math.min(3400.0, rate * 0.45), rate = rate)

    private val cHigh = Biquad(highPass = true, hz = 300.0, rate = rate)
    private val cLow = Biquad(highPass = false, hz = kotlin.math.min(3400.0, rate * 0.45), rate = rate)
    /** Énergie de la bande de la voix au centre et au milieu de l'avant, sur ~[MEMORY_S] secondes. */
    private var centre = 0.0
    private var middle = 0.0
    private var seen = 0L
    private val fade = 1.0 / (MEMORY_S * rate)
    private val settle = 1f / rate
    private val minSeen = rate.toLong()
    /** Part de la voix prise dans l'avant : 0 = tout au centre, 1 = centre vide. Glisse en ~1 s, sans à-coup. */
    var front = 0f
        private set

    fun reset() { high.reset(); low.reset(); cHigh.reset(); cLow.reset(); centre = 0.0; middle = 0.0; seen = 0L; front = 0f }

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
            val band = low.next(high.next((f[0] + f[1]) * 0.5f))
            val cBand = cLow.next(cHigh.next(f[2]))
            centre += (cBand * cBand - centre) * fade
            middle += (band * band - middle) * fade
            val empty = ++seen > minSeen && centre < middle * EMPTY_CENTRE
            front += ((if (empty) 1f else 0f) - front) * settle
            val add = band * (voice - rest) * front
            for (c in 0 until channels) f[c] = StereoDownmix.limit(if (c == 2) f[c] * voice else if (c < 2) f[c] * rest + add else f[c] * rest)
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
        private const val MEMORY_S = 15.0
        /** Centre au moins 15 dB sous l'avant dans la bande de la voix : il ne porte pas les dialogues. */
        private const val EMPTY_CENTRE = 0.0316
        private const val LIGHT_VOICE = 1.4125f   // +3 dB
        private const val LIGHT_REST = 0.8913f    // -1 dB
        private const val STRONG_VOICE = 2.8184f  // +9 dB
        private const val STRONG_REST = 0.5012f   // -6 dB

        fun handles(channelCount: Int): Boolean = channelCount == 1 || channelCount == 2 || channelCount == 6 || channelCount == 8
    }
}
