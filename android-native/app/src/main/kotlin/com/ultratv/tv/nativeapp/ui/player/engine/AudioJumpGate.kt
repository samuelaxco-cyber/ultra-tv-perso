package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/**
 * Flux dont les horodatages repartent en ARRIÈRE (fournisseur qui relance son flux : journal « Unexpected audio track
 * timestamp discontinuity: expected 1000024808333, got 1000000019000 »).
 *
 * Media3 1.11 : la sortie audio signale la discontinuité (onPositionDiscontinuity) au moment où elle ÉCRIT le tampon
 * décalé ; le moteur audio s'autorise alors UN recul de position, consommé dès le relevé suivant. Mais la position de la
 * sortie ne recule qu'une fois ce tampon réellement joué (point de reprise mis en file, quelques centaines de ms plus
 * tard) : l'autorisation est déjà perdue, et `max(ancienne, nouvelle)` garde l'ancienne position pendant toute la durée
 * du recul (10 à 25 s). Position figée, images jugées en retard et jetées : image gelée, son qui continue, puis
 * « live frozen (position) » et reconnexion.
 *
 * Cette porte (logique pure, testée) dit QUAND annoncer le recul : au premier relevé où la position recule vraiment de
 * plus de [thresholdUs] après un signal encore frais. La lecture continue alors sur le nouveau minutage.
 */
class AudioJumpGate(private val thresholdUs: Long = 200_000L, private val expiryUs: Long = 5_000_000L) {
    private var pending = false
    private var lastUs = UNSET
    private var signalAtUs = UNSET

    /** La sortie a signalé une discontinuité (tampon décalé écrit, pas encore joué). */
    fun onDiscontinuity() { pending = true; signalAtUs = lastUs }

    /** Relevé de position de la sortie ; vrai = annoncer maintenant le recul au moteur audio. */
    fun onPosition(us: Long): Boolean {
        if (us == UNSET) return false
        val prev = lastUs
        lastUs = us
        if (!pending || prev == UNSET) return false
        if (us < prev - thresholdUs) { pending = false; return true }
        // Saut en avant (accepté tel quel par Media3) ou recul jamais venu : le signal expire.
        if (signalAtUs != UNSET && us - signalAtUs > expiryUs) pending = false
        return false
    }

    fun reset() { pending = false; lastUs = UNSET; signalAtUs = UNSET }

    private companion object { const val UNSET = Long.MIN_VALUE }   // = AudioSink.CURRENT_POSITION_NOT_SET
}

/** Ligne de journal d'un saut d'horodatage du flux (pure, testée). Jamais d'adresse. */
internal object TimestampJumpLog {
    fun line(expectedUs: Long, actualUs: Long, n: Long, live: Boolean): String {
        val deltaMs = (actualUs - expectedUs) / 1_000
        val dir = if (deltaMs < 0) "back" else "forward"
        val s = kotlin.math.abs(deltaMs) / 100 / 10.0
        return "${if (live) "live " else ""}timestamp jump $dir=${s}s n=$n engine=EXO -> keep playing"
    }
}

/**
 * Sortie audio qui ré-annonce le recul de position au moment où il se produit vraiment (voir [AudioJumpGate]).
 *
 * Elle porte aussi deux réglages de l'utilisateur :
 *  - décalage du son ([delayUs]) : la position rendue est avancée du décalage, l'image passe donc plus tôt et le son
 *    paraît plus tard (négatif : l'inverse). La porte, elle, ne voit que la position BRUTE ;
 *  - « voix plus fortes » ([ownDecode]) : la sortie refuse les formats compressés que l'app sait décoder, pour que le
 *    son ne parte pas brut vers la télé (aucun processeur ne s'y appliquerait). Sinon, rien ne change.
 *
 * Elle protège aussi la synchro quand la télé change de fréquence (coupure de la prise HDMI) : rien n'est écrit tant que
 * [wait] est vrai, et [reopen] rouvre la sortie si la coupure arrive en pleine lecture.
 *
 * Tout le reste est délégué à la sortie de Media3. Appelée sur le fil de lecture d'ExoPlayer uniquement.
 */
@UnstableApi
internal class JumpTolerantAudioSink(
    sink: AudioSink,
    private val delayUs: () -> Long = { 0L },
    private val ownDecode: () -> Boolean = { false },
    private val decodable: (String) -> Boolean = ::appDecodes,
    private val wait: () -> Boolean = { false },
) : ForwardingAudioSink(sink) {
    /** Décalage appliqué au dernier relevé ; [Long.MIN_VALUE] : aucun relevé depuis le dernier vidage. */
    private var appliedDelayUs = Long.MIN_VALUE
    /** La sortie joue en ce moment un format compressé (brut vers la télé) que l'app saurait décoder. */
    @Volatile var bypassing = false
        private set

    /** Une sortie est ouverte et a déjà reçu du son. */
    @Volatile private var opened = false
    @Volatile private var reopenAsked = false
    /** Du son est prêt mais retenu par [wait]. */
    @Volatile private var held = false
    /** Bloc refusé par la sortie, à lui représenter tel quel. */
    private var retry: java.nio.ByteBuffer? = null

    /**
     * Rouvre la sortie au prochain bloc (tout fil) : l'horloge repart de l'heure exacte de ce bloc, l'image suit. Coûte la
     * fraction de seconde de son déjà écrite. Sans effet si rien n'est ouvert.
     */
    fun reopen(): Boolean = opened.also { if (it) reopenAsked = true }

    override fun handleBuffer(buffer: java.nio.ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (!opened && wait()) { held = true; return false }
        if (held) { held = false; com.ultratv.tv.nativeapp.RemoteLog.warn("play", "audio output opened after display switch sinceSwitch=${System.currentTimeMillis() - DisplayModeGate.lastSwitchMs}") }
        // Entre deux blocs seulement : un bloc à moitié écrit fausserait l'heure de départ.
        if (reopenAsked && retry !== buffer) { flush(); com.ultratv.tv.nativeapp.UtvLog.i(com.ultratv.tv.nativeapp.UtvLog.PLAY, "sortie audio rouverte") }
        opened = true
        val done = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        retry = if (done) null else buffer
        return done
    }

    /** Son retenu = son en attente : sinon Media3 ne déclare jamais le lecteur prêt, et le film ne part pas. */
    override fun hasPendingData(): Boolean = held || super.hasPendingData()

    private fun clear() { gate.reset(); appliedDelayUs = Long.MIN_VALUE; opened = false; reopenAsked = false; retry = null; held = false }

    private val gate = AudioJumpGate()
    private var listener: AudioSink.Listener? = null

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
        super.setListener(GateListener(listener))
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val p = super.getCurrentPositionUs(sourceEnded)
        // Annoncé AVANT que le moteur audio ne compare la position (il lit son autorisation juste après cet appel).
        if (gate.onPosition(p)) listener?.onPositionDiscontinuity()
        if (p == AudioSink.CURRENT_POSITION_NOT_SET) return p
        val d = delayUs()
        // Décalage diminué en pleine lecture : la position recule, le moteur audio doit l'accepter.
        if (d < appliedDelayUs) listener?.onPositionDiscontinuity()
        appliedDelayUs = d
        return p + d
    }

    override fun flush() { clear(); super.flush() }
    override fun reset() { clear(); super.reset() }

    override fun supportsFormat(format: androidx.media3.common.Format): Boolean =
        !(ownDecode() && compressed(format)) && super.supportsFormat(format)

    override fun getFormatSupport(format: androidx.media3.common.Format): Int =
        if (ownDecode() && compressed(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        super.configure(audioSinkConfig)
        bypassing = compressed(audioSinkConfig.format)
    }

    private fun compressed(format: androidx.media3.common.Format): Boolean {
        val mime = format.sampleMimeType ?: return false
        return mime != androidx.media3.common.MimeTypes.AUDIO_RAW && decodable(mime)
    }

    private inner class GateListener(private val inner: AudioSink.Listener) : AudioSink.Listener {
        override fun onPositionDiscontinuity() { gate.onDiscontinuity(); inner.onPositionDiscontinuity() }
        override fun onPositionAdvancing(playoutStartSystemTimeMs: Long) = inner.onPositionAdvancing(playoutStartSystemTimeMs)
        override fun onUnderrun(bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) = inner.onUnderrun(bufferSize, bufferSizeMs, elapsedSinceLastFeedMs)
        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) = inner.onSkipSilenceEnabledChanged(skipSilenceEnabled)
        override fun onOffloadBufferEmptying() = inner.onOffloadBufferEmptying()
        override fun onOffloadBufferFull() = inner.onOffloadBufferFull()
        override fun onAudioSinkError(audioSinkError: Exception) = inner.onAudioSinkError(audioSinkError)
        override fun onAudioCapabilitiesChanged() = inner.onAudioCapabilitiesChanged()
        override fun onAudioTrackInitialized(audioTrackConfig: AudioSink.AudioTrackConfig) = inner.onAudioTrackInitialized(audioTrackConfig)
        override fun onAudioTrackReleased(audioTrackConfig: AudioSink.AudioTrackConfig) = inner.onAudioTrackReleased(audioTrackConfig)
        override fun onSilenceSkipped() = inner.onSilenceSkipped()
        override fun onAudioSessionIdChanged(audioSessionId: Int) = inner.onAudioSessionIdChanged(audioSessionId)
    }
}

/** Le décodeur FFmpeg de l'app sait lire ce format : lui seul permet de le refuser en sortie sans perdre le son. */
@UnstableApi
private fun appDecodes(mime: String): Boolean =
    runCatching { androidx.media3.decoder.ffmpeg.FfmpegLibrary.supportsFormat(mime) }.getOrDefault(false)
