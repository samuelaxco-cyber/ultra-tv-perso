package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Son 5.1 / 7.1 décodé par l'app (FFmpeg) ramené en STÉRÉO par l'app, voix (centre) et basses (caisson) gardées.
 *
 * Constat (12 déc., Frozen 2 : trois pistes AAC 7.1 / 5.1, Fire Stick 4K + télé Samsung) : son « dans une boîte de conserve,
 * et moins fort », déjà avant que l'app fasse elle-même la réduction (1.5.27, réduction par le système). 1.5.32 :
 *  - le caisson de basses entre dans le mélange (il était omis : son creux sur les haut-parleurs d'une télé) ;
 *  - gain plein (1,0) avec un limiteur doux au lieu d'un gain 0,7 et d'un écrêtage (son plus faible) ;
 *  - mesure sur 20 s de son : niveau de chaque canal et corrélation avant / arrière, au journal (« audio levels »).
 *    Une corrélation négative entre l'avant et l'arrière signale des canaux en opposition de phase, qui s'annulent une
 *    fois additionnés (son creux et faible) : l'arrière est alors retiré du mélange (« surround dropped »).
 * Seul l'AAC à 6 ou 8 canaux est touché (1.5.34), et seulement quand la sortie HDMI ne prend que la stéréo ; tout le reste
 * (stéréo, mono, AC-3, E-AC-3, DTS…) passe inchangé, comme avant 1.5.30.
 */
@UnstableApi
class StereoDownmixProcessor(private val context: android.content.Context? = null) : BaseAudioProcessor() {
    /**
     * Vrai quand la piste qui joue est CONNUE comme un multicanal autre que l'AAC (AC-3, E-AC-3, DTS…), renseigné par le
     * moteur dès la sélection des pistes : ce son passe sans aucun changement, comme avant 1.5.30 (les films qui sonnaient
     * bien ne sont pas touchés, demande du 12 déc.). Inconnu ou AAC : réduit par l'app (cas de Frozen 2).
     * 1.5.34 faisait l'inverse (réduit seulement si l'AAC était CONFIRMÉ, et seulement si la sortie HDMI ne déclarait pas
     * 8 canaux) : sur le Fire Stick, Frozen 2 n'était plus réduit (aucune ligne « audio downmix »), son « en canne » revenu.
     */
    @Volatile var otherMultichannel = false
    private var channels = 0
    private var stats: StereoDownmix.Stats? = null
    private var surround = true
    private var bass: StereoDownmix.Bass? = null

    override fun onFlush() { bass?.reset() }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if (!StereoDownmix.handles(inputAudioFormat.channelCount) || (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT)) {
            channels = 0
            return AudioProcessor.AudioFormat.NOT_SET
        }
        if (otherMultichannel) {
            if (channels != -1) com.ultratv.tv.nativeapp.RemoteLog.warn("play", "audio downmix skipped ${inputAudioFormat.channelCount}ch (non-AAC) hdmiCh=${StereoDownmix.hdmiChannels(context)}")
            channels = -1
            return AudioProcessor.AudioFormat.NOT_SET
        }
        if (channels != inputAudioFormat.channelCount) {
            com.ultratv.tv.nativeapp.RemoteLog.warn("play", "audio downmix ${inputAudioFormat.channelCount}ch -> stereo rate=${inputAudioFormat.sampleRate} enc=$enc hdmiCh=${StereoDownmix.hdmiChannels(context)}")
            stats = StereoDownmix.Stats(inputAudioFormat.channelCount, inputAudioFormat.sampleRate * 20L, inputAudioFormat.sampleRate)
            surround = true
        }
        channels = inputAudioFormat.channelCount
        bass = StereoDownmix.Bass(inputAudioFormat.sampleRate)
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, enc)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytes = if (float) 4 else 2
        val frames = inputBuffer.remaining() / (channels * bytes)
        val out = replaceOutputBuffer(frames * 2 * bytes)
        val frame = FloatArray(channels)
        val lr = FloatArray(2)
        val st = stats
        repeat(frames) {
            for (c in 0 until channels) frame[c] = if (float) inputBuffer.getFloat() else inputBuffer.getShort() / 32768f
            if (st != null && st.add(frame)) {
                surround = st.keepSurround()
                com.ultratv.tv.nativeapp.RemoteLog.warn("play", "audio levels ${st.report()}" + if (surround) "" else " surround dropped")
                com.ultratv.tv.nativeapp.RemoteLog.flushNow()
            }
            StereoDownmix.mix(frame, channels, lr, surround, bass)
            for (v in lr) if (float) out.putFloat(v) else out.putShort((v * 32767f).toInt().toShort())
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}

/** Matrice de réduction en stéréo (pure, testée). Ordre des canaux Android : AG, AD, C, LFE, ArG, ArD, (CôtéG, CôtéD). */
object StereoDownmix {
    private const val K = 0.7071f
    private const val LFE = 0.5f
    const val GAIN = 1.0f
    private const val KNEE = 0.85f

    fun handles(channelCount: Int): Boolean = channelCount == 6 || channelCount == 8

    /** AAC (LC, HE, LATM) à 6 ou 8 canaux. */
    fun isAacMultichannel(mime: String?, channelCount: Int): Boolean =
        (mime == androidx.media3.common.MimeTypes.AUDIO_AAC || mime == androidx.media3.common.MimeTypes.AUDIO_MP4 ||
            mime == "audio/mp4a-latm") && handles(channelCount)

    /** Multicanal connu et autre que l'AAC (AC-3, E-AC-3, DTS…) : laissé tel quel. Mime inconnu : faux (réduit). */
    fun isOtherMultichannel(mime: String?, channelCount: Int): Boolean =
        mime != null && handles(channelCount) && !isAacMultichannel(mime, channelCount)

    /** Canaux déclarés par la sortie HDMI (journal seulement : le Fire Stick peut en déclarer 8 sur une télé stéréo). */
    fun hdmiChannels(context: android.content.Context?): String = runCatching {
        val am = context?.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return "-"
        am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type == android.media.AudioDeviceInfo.TYPE_HDMI || it.type == android.media.AudioDeviceInfo.TYPE_HDMI_ARC }
            .joinToString("/") { d -> if (d.channelCounts.isEmpty()) "any" else d.channelCounts.max().toString() }.ifEmpty { "none" }
    }.getOrDefault("?")

    /** Écrit dans [out] (gauche, droite) la trame [f] de [ch] canaux ; au-delà de ±0,85, limiteur doux (jamais au-delà de ±1). */
    fun mix(f: FloatArray, ch: Int, out: FloatArray, surround: Boolean = true, bass: Bass? = null) {
        val common = K * f[2] + LFE * f[3]
        var l = f[0] + common
        var r = f[1] + common
        if (surround) {
            l += K * f[4]; r += K * f[5]
            if (ch == 8) { l += K * f[6]; r += K * f[7] }
        }
        if (bass != null) { l = bass.left(l); r = bass.right(r) }
        out[0] = limit(l * GAIN)
        out[1] = limit(r * GAIN)
    }

    /** Filtre passe-bas à un pôle (coefficient pour [hz] à [rate]). */
    fun lowPassCoef(hz: Double, rate: Int): Float = (1 - kotlin.math.exp(-2 * Math.PI * hz / rate)).toFloat()

    /**
     * Renfort des basses (+6 dB sous ~150 Hz) sur la stéréo réduite. Mesure Frozen 2 (12 déc., 1.5.32) : caisson à -61 dB,
     * avant gauche / droit à -41 / -45 dB, centre à -27 dB : presque tout le son passe par le centre, presque sans basses.
     */
    class Bass(rate: Int) {
        private val a = lowPassCoef(150.0, rate)
        private var yl = 0f
        private var yr = 0f
        fun reset() { yl = 0f; yr = 0f }
        fun left(x: Float): Float { yl += a * (x - yl); return x + yl }
        fun right(x: Float): Float { yr += a * (x - yr); return x + yr }
    }

    /** Limiteur doux : linéaire jusqu'à [KNEE], puis courbe vers ±1 sans jamais l'atteindre brutalement. */
    fun limit(x: Float): Float {
        val a = kotlin.math.abs(x)
        if (a <= KNEE) return x
        val room = 1f - KNEE
        val y = KNEE + room * kotlin.math.tanh((a - KNEE) / room)
        return if (x < 0) -y else y
    }

    /** Mesure sur [frames] trames : niveau par canal (dBFS) et corrélations avant / arrière. */
    class Stats(private val ch: Int, private val frames: Long, rate: Int = 48000) {
        private val sq = DoubleArray(ch)
        // Répartition des fréquences par canal : part sous 200 Hz (graves) et au-dessus de 4 kHz (aigus). Une voix
        // « en canne » (téléphone) n'a presque ni l'un ni l'autre.
        private val aLow = lowPassCoef(200.0, rate)
        private val aHigh = lowPassCoef(4000.0, rate)
        private val yLow = FloatArray(ch)
        private val yHigh = FloatArray(ch)
        private val sqLow = DoubleArray(ch)
        private val sqHigh = DoubleArray(ch)
        private val pairs = listOf(0 to 1, 0 to 4, 1 to 5, 2 to 0, 2 to 1, 4 to 5) + (if (ch == 8) listOf(0 to 6, 1 to 7) else emptyList())
        private val cross = DoubleArray(pairs.size)
        private var n = 0L
        private var done = false

        /** Vrai une seule fois, quand la mesure est complète. */
        fun add(f: FloatArray): Boolean {
            if (done) return false
            for (c in 0 until ch) {
                val x = f[c]
                sq[c] += (x * x).toDouble()
                yLow[c] += aLow * (x - yLow[c]); sqLow[c] += (yLow[c] * yLow[c]).toDouble()
                yHigh[c] += aHigh * (x - yHigh[c]); val h = x - yHigh[c]; sqHigh[c] += (h * h).toDouble()
            }
            for ((i, p) in pairs.withIndex()) cross[i] += (f[p.first] * f[p.second]).toDouble()
            if (++n < frames) return false
            done = true
            return true
        }

        fun db(c: Int): Double = if (n == 0L || sq[c] <= 0.0) -120.0 else 10 * kotlin.math.log10(sq[c] / n)
        fun corr(a: Int, b: Int): Double {
            val i = pairs.indexOf(a to b); if (i < 0) return 0.0
            val d = kotlin.math.sqrt(sq[a] * sq[b]); return if (d <= 0.0) 0.0 else cross[i] / d
        }

        /** L'arrière est gardé sauf s'il est franchement en opposition de phase avec l'avant (il annulerait la voix). */
        fun keepSurround(): Boolean = !(corr(0, 4) < -0.3 && corr(1, 5) < -0.3)

        fun report(): String = (0 until ch).joinToString(" ", prefix = "db=[", postfix = "]") { "%.0f".format(java.util.Locale.ROOT, db(it)) } +
            pairs.joinToString(" ", prefix = " corr=") { (a, b) -> "$a$b:" + "%.2f".format(java.util.Locale.ROOT, corr(a, b)) } +
            (0 until ch).joinToString(" ", prefix = " low%=[", postfix = "]") { pct(sqLow[it], sq[it]) } +
            (0 until ch).joinToString(" ", prefix = " high%=[", postfix = "]") { pct(sqHigh[it], sq[it]) }

        private fun pct(part: Double, all: Double): String = if (all <= 0.0) "-" else "%.0f".format(java.util.Locale.ROOT, 100 * part / all)
    }
}
