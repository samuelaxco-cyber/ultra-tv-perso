package com.ultratv.tv.nativeapp.ui.player.engine

/**
 * Direct dont le son et l'image n'ont pas la même heure dans le signal (chaîne Disney, 27 déc. : 25 s d'écart). Le lecteur
 * jette alors au départ tout le son daté d'avant la première image, sans jeter d'images. Un démarrage normal jette au plus
 * quelques blocs de son (20 au plus sur les relevés du Fire Stick, moins d'une seconde). Logique pure, testée.
 */
object AudioOffset {
    /** Son jeté au départ à partir duquel la source est jugée décalée. */
    const val MIN_SKIPPED_MS = 5_000L
    /** Images jetées aussi : départ au milieu d'un segment ou déplacement, pas un décalage de la source. */
    const val MAX_SKIPPED_FRAMES = 25

    /** Échantillons par bloc compressé ; [rate] est la fréquence annoncée du flux (24 000 pour le HE-AAC, bloc de 1 024). */
    private fun samplesPerBuffer(mime: String?): Int = when (mime) {
        "audio/mp4a-latm" -> 1_024
        "audio/ac3", "audio/eac3", "audio/eac3-joc" -> 1_536
        "audio/mpeg", "audio/mpeg-L2" -> 1_152
        else -> 0
    }

    /** Durée du son jeté, en ms ; 0 si le format est inconnu (on ne conclut rien). */
    fun skippedMs(buffers: Int, mime: String?, rate: Int): Long =
        if (buffers <= 0 || rate <= 0) 0L else buffers.toLong() * samplesPerBuffer(mime) * 1_000L / rate

    fun isOffset(audioSkippedMs: Long, videoSkippedFrames: Int): Boolean =
        audioSkippedMs >= MIN_SKIPPED_MS && videoSkippedFrames <= MAX_SKIPPED_FRAMES
}
