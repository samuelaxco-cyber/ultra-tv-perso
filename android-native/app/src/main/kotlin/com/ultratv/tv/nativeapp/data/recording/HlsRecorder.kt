package com.ultratv.tv.nativeapp.data.recording

import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI

/**
 * Records a single live HLS stream segment-by-segment into a flat .ts file.
 * MPEG-TS segments can be concatenated raw, so we just append each downloaded
 * segment's bytes to the output. Re-polls the manifest on a cadence derived
 * from `#EXT-X-TARGETDURATION`.
 *
 * Stop conditions, in order:
 *  - [shouldStop] returns true (caller cancellation)
 *  - max duration reached
 *  - `#EXT-X-ENDLIST`: the playlist is complete
 *  - manifest stops producing new segments for ~3× target duration (silence). For a live recording the caller reopens
 *    the link and carries on from [lastSequence]; a short hiccup no longer ends the recording
 *
 * The output file is written incrementally; partial recordings remain
 * playable.
 */
class HlsRecorder(
    private val ok: OkHttpClient,
    private val sourceM3u8: String,
    private val outFile: File,
    private val maxDurationMs: Long,
    /** Nouvelle tentative : compléter le fichier existant au lieu de l'écraser. */
    private val append: Boolean = false,
    /** Dernier segment déjà écrit par la tentative précédente (-1 : aucun) : la liste rouverte le contient encore. */
    startAfter: Long = -1L,
    private val shouldStop: () -> Boolean,
    private val onProgress: (downloadedBytes: Long, elapsedMs: Long) -> Unit,
) {
    /** Numéro absolu du dernier segment écrit. */
    var lastSequence: Long = startAfter
        private set

    suspend fun run(): Boolean {
        outFile.parentFile?.mkdirs()
        // Dedupe by absolute HLS media-sequence number, NOT by segment URI.
        // Sliding live playlists recycle segment file names (seg00.ts, seg01.ts,
        // …) so a URI-keyed set both leaks memory unboundedly and wrongly skips
        // a *new* segment that happens to reuse an old name (causing gaps).
        // #EXT-X-MEDIA-SEQUENCE is the sequence number of the first segment in
        // the current playlist; segment N's absolute sequence is
        // mediaSequence + N. We just track the highest sequence we've written
        // and append anything beyond it — O(1) memory regardless of duration.
        var totalBytes = if (append) outFile.length() else 0L
        val startMs = System.currentTimeMillis()
        var lastNewSegmentMs = startMs
        var targetSec = 6.0   // sensible default before we see #EXT-X-TARGETDURATION

        java.io.FileOutputStream(outFile, append).use { sink ->
            while (true) {
                if (shouldStop()) return false
                val elapsed = System.currentTimeMillis() - startMs
                if (elapsed >= maxDurationMs) return true

                val manifest = try {
                    fetchManifest(sourceM3u8)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Liste illisible trop longtemps (lien expiré, coupure) : à l'appelant de rouvrir le lien.
                    if (System.currentTimeMillis() - lastNewSegmentMs > silenceMs(targetSec)) throw java.io.IOException("playlist unavailable: ${e.message}", e)
                    delay((targetSec * 1000).toLong())
                    continue
                }
                val segments = manifest.segments
                if (manifest.targetDuration > 0) targetSec = manifest.targetDuration

                // Chaîne redémarrée côté fournisseur : la numérotation repart de plus bas, et plus rien n'était enregistré.
                if (segments.isNotEmpty() && manifest.mediaSequence + segments.size - 1 < lastSequence - SEQUENCE_SLACK) lastSequence = -1L

                var sawNew = false
                segments.forEachIndexed { idx, seg ->
                    if (shouldStop() || System.currentTimeMillis() - startMs >= maxDurationMs) {
                        return true
                    }
                    val seq = manifest.mediaSequence + idx
                    if (seq <= lastSequence) return@forEachIndexed
                    lastSequence = seq
                    sawNew = true
                    // Segment raté : une seconde tentative (en repartant de son début), sinon un trou dans l'image.
                    val before = sink.channel.position()
                    if (!writeSegment(seg, sink)) {
                        sink.channel.truncate(before)
                        writeSegment(seg, sink)
                    }
                    val written = sink.channel.position() - before
                    if (written > 0) lastNewSegmentMs = System.currentTimeMillis()
                    totalBytes += written
                    onProgress(totalBytes, System.currentTimeMillis() - startMs)
                }

                if (manifest.ended) return true
                // Manifest silent for too long: provider stopped publishing
                // segments. Bail out gracefully.
                if (!sawNew && System.currentTimeMillis() - lastNewSegmentMs > silenceMs(targetSec)) {
                    return true
                }
                // Sleep half a target-duration before re-polling.
                delay((targetSec * 500).toLong())
            }
        }
    }

    private fun silenceMs(targetSec: Double) = (targetSec * 3000).toLong()

    /** Vrai si le segment a été écrit en entier ; une écriture impossible (stockage plein) remonte telle quelle. */
    private fun writeSegment(url: String, sink: java.io.FileOutputStream): Boolean = try {
        ok.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            val input = if (resp.isSuccessful) resp.body?.byteStream() else null
            input?.use { it.copyChunks(sink); true } ?: false
        }
    } catch (_: java.io.IOException) {
        false
    }

    /** Parsed live playlist: ordered segment URLs plus the playlist-level
     *  #EXT-X-MEDIA-SEQUENCE (sequence of segments[0]) and #EXT-X-TARGETDURATION. */
    private data class Manifest(
        val segments: List<String>,
        val mediaSequence: Long,
        val targetDuration: Double,
        val ended: Boolean,
    )

    private fun fetchManifest(url: String): Manifest {
        val req = Request.Builder().url(url).build()
        val text = ok.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("manifest HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val segments = mutableListOf<String>()
        var targetDuration = 0.0
        var mediaSequence = 0L   // defaults to 0 when the tag is absent (per RFC 8216)
        val base = URI.create(url)
        var lastWasExtinf = false
        var ended = false
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#EXT-X-TARGETDURATION")) {
                targetDuration = line.substringAfter(":").toDoubleOrNull() ?: targetDuration
            } else if (line.startsWith("#EXT-X-MEDIA-SEQUENCE")) {
                mediaSequence = line.substringAfter(":").trim().toLongOrNull() ?: mediaSequence
            } else if (line.startsWith("#EXT-X-ENDLIST")) {
                ended = true
            } else if (line.startsWith("#EXTINF")) {
                lastWasExtinf = true
            } else if (line.isNotBlank() && !line.startsWith("#")) {
                if (lastWasExtinf) {
                    val abs = if (line.startsWith("http")) line else base.resolve(line).toString()
                    segments.add(abs)
                    lastWasExtinf = false
                }
            }
        }
        return Manifest(segments, mediaSequence, targetDuration, ended)
    }

    private companion object {
        /** Recul de numérotation toléré (deux serveurs du fournisseur légèrement décalés) avant de conclure à un redémarrage. */
        const val SEQUENCE_SLACK = 3L
    }
}

/** Écriture impossible (stockage plein, retiré) : réessayer ne sert à rien, contrairement à une coupure du réseau. */
class RecordingStorageException(cause: Throwable) : IllegalStateException(cause.message ?: "storage", cause)

internal fun java.io.OutputStream.writeOrFail(buf: ByteArray, n: Int) {
    try { write(buf, 0, n) } catch (e: java.io.IOException) { throw RecordingStorageException(e) }
}

private fun java.io.InputStream.copyChunks(out: java.io.OutputStream) {
    val buf = ByteArray(64 * 1024)
    while (true) {
        val n = read(buf)
        if (n < 0) return
        out.writeOrFail(buf, n)
    }
}
