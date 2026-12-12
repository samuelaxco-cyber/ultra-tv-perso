package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Son 5.1 / 7.1 décodé par l'app (FFmpeg) ramené en STÉRÉO par l'app, avec la voix (canal central) gardée forte.
 *
 * Constat (12 déc., A Frozen Christmas 2, Fire Stick 4K + télé Samsung + barre de son) : son « dans une boîte de conserve, et moins
 * fort ». Le PCM multicanal était remis tel quel au système, qui le réduisait lui-même en stéréo (télé / ARC) en perdant la voix du
 * centre. Ici la réduction est faite avant la sortie, selon la matrice habituelle (ITU-R BS.775) : gauche = avant gauche + 0,707 ×
 * centre + 0,707 × arrière gauche (idem à droite), caisson de basses omis, gain 0,7 puis écrêtage. Mono, stéréo, PCM autre que 16 bits
 * ou flottant, et dispositions autres que 6 ou 8 canaux : inchangés.
 */
@UnstableApi
class StereoDownmixProcessor : BaseAudioProcessor() {
    private var channels = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if (!StereoDownmix.handles(inputAudioFormat.channelCount) || (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT)) {
            channels = 0
            return AudioProcessor.AudioFormat.NOT_SET
        }
        if (channels != inputAudioFormat.channelCount) com.ultratv.tv.nativeapp.RemoteLog.warn("play", "audio downmix ${inputAudioFormat.channelCount}ch -> stereo rate=${inputAudioFormat.sampleRate} enc=$enc")
        channels = inputAudioFormat.channelCount
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, enc)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytes = if (float) 4 else 2
        val frames = inputBuffer.remaining() / (channels * bytes)
        val out = replaceOutputBuffer(frames * 2 * bytes)
        val frame = FloatArray(channels)
        val lr = FloatArray(2)
        repeat(frames) {
            for (c in 0 until channels) frame[c] = if (float) inputBuffer.getFloat() else inputBuffer.getShort() / 32768f
            StereoDownmix.mix(frame, channels, lr)
            for (v in lr) if (float) out.putFloat(v) else out.putShort((v * 32767f).toInt().toShort())
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}

/** Matrice de réduction en stéréo (pure, testée). Ordre des canaux Android : AG, AD, C, LFE, ArG, ArD, (CôtéG, CôtéD). */
object StereoDownmix {
    private const val K = 0.7071f
    const val GAIN = 0.7f

    fun handles(channelCount: Int): Boolean = channelCount == 6 || channelCount == 8

    /** Écrit dans [out] (gauche, droite) la trame [f] de [ch] canaux, écrêtée à ±1. */
    fun mix(f: FloatArray, ch: Int, out: FloatArray) {
        var l = f[0] + K * f[2] + K * f[4]
        var r = f[1] + K * f[2] + K * f[5]
        if (ch == 8) { l += K * f[6]; r += K * f[7] }
        out[0] = (l * GAIN).coerceIn(-1f, 1f)
        out[1] = (r * GAIN).coerceIn(-1f, 1f)
    }
}
