package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.TrackOutput

/**
 * Recalage du son d'un direct dont le fournisseur date le son bien AVANT l'image (chaîne Disney, 27 déc. : 25 s et 30 s
 * selon la source ; on entendait les paroles 25 s avant la scène). Son et image qui ARRIVENT ensemble vont ensemble :
 * l'écart entre leurs heures est mesuré sur les premières images, puis ajouté une fois pour toutes aux heures du son.
 * L'heure zéro est celle du premier paquet reçu : si c'est du son, c'est l'image qui part 25 s trop loin (figée) ; elle est
 * alors d'abord ramenée à zéro. Seul un son en retard d'horloge de 5 s à 2 min est corrigé ; tout autre flux passe tel quel.
 * Logique pure, testée ; appelée par le seul fil de chargement.
 */
class AudioRealign {
    private var firstVideoUs = C.TIME_UNSET
    private var lastAudioUs = C.TIME_UNSET
    private val gaps = ArrayList<Long>(SAMPLES)
    private var decided = false
    /** Ajouté aux heures de l'image (et des sous-titres) quand le premier paquet reçu était du son. */
    private var videoShiftUs = 0L

    /** Décalage ajouté aux heures du son, en µs ; 0 = rien à corriger (ou pas encore mesuré). */
    var shiftUs = 0L
        private set
    /** Écart mesuré dans le signal, pour le journal. */
    var gapUs = 0L
        private set

    fun reset() { firstVideoUs = C.TIME_UNSET; lastAudioUs = C.TIME_UNSET; gaps.clear(); decided = false; shiftUs = 0L; videoShiftUs = 0L }

    /** Heure à donner à un bloc de son. */
    fun audio(timeUs: Long): Long {
        lastAudioUs = timeUs
        return timeUs + shiftUs
    }

    /** Heure à donner à une image ou à un sous-titre. */
    fun picture(timeUs: Long): Long = timeUs + videoShiftUs

    /** Image reçue, heure d'origine ; à appeler avant [picture] ; vrai quand un écart vient d'être retenu. Médiane : les images B et les paquets de son groupés varient. */
    fun video(timeUs: Long): Boolean {
        if (decided) return false
        if (firstVideoUs == C.TIME_UNSET) {
            firstVideoUs = timeUs
            if (timeUs in MIN_US..MAX_US && (lastAudioUs == C.TIME_UNSET || timeUs - lastAudioUs >= MIN_US)) videoShiftUs = -timeUs
        }
        if (lastAudioUs == C.TIME_UNSET) return false
        gaps += timeUs - lastAudioUs
        if (gaps.size < SAMPLES) return false
        decided = true
        val gap = gaps.sorted()[gaps.size / 2]
        if (gap !in MIN_US..MAX_US || kotlin.math.abs(firstVideoUs + videoShiftUs) > START_US) return false
        shiftUs = gap + videoShiftUs
        gapUs = gap
        return true
    }

    companion object {
        /** Images comparées avant de trancher : environ une demi-seconde. */
        const val SAMPLES = 15
        const val MIN_US = AudioOffset.MIN_SKIPPED_MS * 1_000L
        const val MAX_US = 120_000_000L
        /** L'image doit partir du début de la lecture, sinon avancer le son ferait attendre les deux. */
        const val START_US = 3_000_000L
    }
}

/** Extracteur MPEG-TS d'un direct, avec [AudioRealign] ; [onShift] reçoit l'écart corrigé, en ms. */
@UnstableApi
internal class RealigningExtractor(delegate: Extractor, private val onShift: (Long) -> Unit) : ForwardingExtractor(delegate) {
    private val realign = AudioRealign()

    override fun seek(position: Long, timeUs: Long) { realign.reset(); super.seek(position, timeUs) }

    override fun init(output: ExtractorOutput) = super.init(object : ForwardingExtractorOutput(output) {
        override fun track(id: Int, type: Int): TrackOutput {
            val t = super.track(id, type)
            return when (type) {
                C.TRACK_TYPE_AUDIO -> object : ForwardingTrackOutput(t) {
                    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) =
                        super.sampleMetadata(realign.audio(timeUs), flags, size, offset, cryptoData)
                }
                C.TRACK_TYPE_VIDEO -> object : ForwardingTrackOutput(t) {
                    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                        if (realign.video(timeUs)) onShift(realign.gapUs / 1_000L)
                        super.sampleMetadata(realign.picture(timeUs), flags, size, offset, cryptoData)
                    }
                }
                C.TRACK_TYPE_TEXT -> object : ForwardingTrackOutput(t) {
                    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) =
                        super.sampleMetadata(realign.picture(timeUs), flags, size, offset, cryptoData)
                }
                else -> t
            }
        }
    })
}
