package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingExtractorsFactory
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.TrackOutput

/**
 * Départ d'un film retenu le temps d'adapter la fréquence de la télé. La cadence n'était connue qu'après 48 images
 * AFFICHÉES : la bascule HDMI noircissait donc l'écran environ 2 s après le début de chaque film (télémétrie Fire TV,
 * 27 déc. 2026). Ici elle est mesurée pendant le téléchargement ([CadenceSampler]), la bascule se fait sous l'écran de
 * chargement, et la lecture part quand la télé a repris l'image.
 *
 * Logique pure : lue par le fil de lecture, écrite par le fil principal et celui de chargement. Attente toujours bornée.
 */
class FrameRateHold(private val nowMs: () -> Long) {
    private enum class Step { OFF, ARMED, MEASURING, SWITCHING }
    private var step = Step.OFF
    private var untilMs = 0L
    private var soundUntilMs = Long.MIN_VALUE
    /** Numéro du flux en cours : une mesure du flux précédent est ignorée. */
    var generation = 0; @Synchronized get
        private set

    /** Nouveau flux ; [enabled] : film sur une télé, avec l'option « fréquence automatique ». */
    @Synchronized fun arm(enabled: Boolean) { generation++; soundUntilMs = Long.MIN_VALUE; step = if (enabled) Step.ARMED else Step.OFF }

    /** Une piste vidéo mesurable existe. Sans elle (HLS…), rien n'est retenu. */
    @Synchronized fun measuring(gen: Int) { if (gen == generation && step == Step.ARMED) { step = Step.MEASURING; untilMs = 0L } }

    /** Cadence évaluée : bascule demandée ([switched]) ou inutile. Sans effet si le film est déjà parti. */
    @Synchronized fun decided(gen: Int, switched: Boolean) {
        if (gen != generation || step != Step.MEASURING) return
        if (switched) { step = Step.SWITCHING; untilMs = nowMs() + SETTLE_MS; soundUntilMs = untilMs } else step = Step.OFF
    }

    /** Le lecteur est prêt à partir : faut-il encore attendre ? La mesure n'a droit qu'à [MEASURE_MS] de plus que le chargement. */
    @Synchronized fun holds(): Boolean {
        when (step) {
            Step.OFF, Step.ARMED -> return false
            Step.MEASURING -> { if (untilMs == 0L) untilMs = nowMs() + MEASURE_MS }
            Step.SWITCHING -> {}
        }
        if (nowMs() < untilMs) return true
        step = Step.OFF
        return false
    }

    /** Le film est parti : plus rien à retenir (un saut dans le film ne doit pas attendre). */
    @Synchronized fun started() { step = Step.OFF }

    /** Retenue possible : la première image, déjà décodée, ne doit pas encore retirer l'écran de chargement. */
    @Synchronized fun active(): Boolean = step == Step.MEASURING || step == Step.SWITCHING

    /**
     * La sortie audio doit-elle rester fermée ? Le lecteur la remplit AVANT le départ ; la bascule coupe la prise HDMI, donc
     * la sortie, et le son déjà écrit peut être perdu sans que l'horloge le sache : film décalé jusqu'à la fin, ou pas, selon
     * l'instant (27 déc. 2026). Vaut jusqu'au retour de la télé, même si le lecteur est parti plus tôt (réserve pleine).
     */
    @Synchronized fun soundWaits(): Boolean = active() || nowMs() < soundUntilMs

    companion object {
        const val MEASURE_MS = 1_500L
        /** Durée habituelle du noir d'une télé qui change de fréquence (1 à 3 s) ; Android n'annonce pas le retour de l'image. */
        const val SETTLE_MS = 2_500L
    }
}

/**
 * Cadence d'après les horodatages TÉLÉCHARGÉS (ordre de décodage : images B dans le désordre). [SAMPLES] images, triées ;
 * les dernières sont écartées, il peut y manquer des images pas encore reçues.
 */
class CadenceSampler {
    private val times = ArrayList<Long>()
    private var done = false

    /** Rend la cadence une seule fois, quand elle est connue. */
    fun add(timeUs: Long): Float? {
        if (done) return null
        // Reprise au milieu du film : la lecture du fichier saute du début à la position de reprise.
        if (times.isNotEmpty() && kotlin.math.abs(timeUs - times.last()) > JUMP_US) times.clear()
        times += timeUs
        if (times.size < SAMPLES) return null
        val estimator = FrameRateEstimator(KEPT - 1)
        times.sorted().take(KEPT).forEach(estimator::add)
        val fps = estimator.estimate()
        if (fps == null) times.clear() else done = true
        return fps
    }

    private companion object {
        const val SAMPLES = 60
        const val KEPT = 49
        const val JUMP_US = 1_000_000L
    }
}

/** Extracteurs de [inner] dont la piste vidéo alimente un [CadenceSampler]. [onFps] : fil de chargement. */
@UnstableApi
internal class CadenceExtractorsFactory(inner: ExtractorsFactory, private val hold: FrameRateHold, private val onFps: (Int, Float) -> Unit) : ForwardingExtractorsFactory(inner) {
    override fun createExtractors(): Array<Extractor> = wrap(super.createExtractors())
    override fun createExtractors(uri: android.net.Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        wrap(super.createExtractors(uri, responseHeaders))

    private fun wrap(all: Array<Extractor>): Array<Extractor> {
        val gen = hold.generation
        return Array(all.size) { i -> CadenceExtractor(all[i], gen) }
    }

    private inner class CadenceExtractor(delegate: Extractor, private val gen: Int) : ForwardingExtractor(delegate) {
        override fun init(output: ExtractorOutput) = super.init(object : ForwardingExtractorOutput(output) {
            private var video: TrackOutput? = null
            private var videoId = -1
            override fun track(id: Int, type: Int): TrackOutput {
                val out = super.track(id, type)
                if (type != C.TRACK_TYPE_VIDEO) return out
                video?.let { return if (id == videoId) it else out }   // première piste vidéo seulement
                hold.measuring(gen)
                val sampler = CadenceSampler()
                return object : ForwardingTrackOutput(out) {
                    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                        super.sampleMetadata(timeUs, flags, size, offset, cryptoData)
                        sampler.add(timeUs)?.let { onFps(gen, it) }
                    }
                }.also { video = it; videoId = id }
            }
        })
    }
}
