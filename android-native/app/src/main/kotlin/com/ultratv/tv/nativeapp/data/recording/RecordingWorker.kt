package com.ultratv.tv.nativeapp.data.recording

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.ultratv.tv.nativeapp.data.db.RecordingDao
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import com.ultratv.tv.nativeapp.data.stalker.withStreamHeaders
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException

/**
 * Downloads a recording. Dispatches by URL type:
 *   - `.m3u8` (live HLS): polls the manifest and concatenates segments via
 *     [HlsRecorder] until max duration or user-cancel
 *   - everything else: single OkHttp body stream copy (VOD MP4/MKV/TS)
 *
 * Progress is mirrored into RecordingEntity so the UI can render a percent
 * bar. WorkManager survives the user leaving the app and re-issues on
 * retryable failures.
 */
@HiltWorker
class RecordingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val ok: OkHttpClient,
    private val dao: RecordingDao,
    private val urls: com.ultratv.tv.nativeapp.data.stalker.StreamUrlResolver,
    private val providers: com.ultratv.tv.nativeapp.data.db.ProviderDao,
    private val smb: com.ultratv.tv.nativeapp.data.nas.NasSmb,
) : CoroutineWorker(appContext, params) {

    private val recId: Long get() = inputData.getLong(KEY_RECORDING_ID, -1L)

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(applicationContext, recId)

    /**
     * Enregistrement terminé et partage NAS choisi : copie du fichier sur le partage puis suppression locale ; la ligne
     * pointe alors vers le partage (lu par le relais NAS). Échec (NAS éteint, droits) : le fichier reste en local, lisible.
     */
    private suspend fun moveToNas(id: Long) {
        val nasId = inputData.getLong(KEY_NAS_ID, 0L).takeIf { it > 0 } ?: return
        val r = dao.byId(id)?.takeIf { it.status == "done" } ?: return
        val file = File(r.filePath).takeIf { it.isFile && it.length() > 0 } ?: return
        val p = providers.byId(nasId)?.takeIf { com.ultratv.tv.nativeapp.data.nas.Nas.isNasKind(it.kind) } ?: return
        try {
            val path = withContext(Dispatchers.IO) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    smb.upload(p, RecordingLocation.NAS_DIR, RecordingLocation.nasFileName(file.name), file)
                }
            }
            dao.upsert(r.copy(filePath = com.ultratv.tv.nativeapp.data.nas.Nas.NasLink.build(nasId, path)))
            file.delete()
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            dao.setStatus(id, "done", "nas_copy_failed")
        }
    }

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_RECORDING_ID, -1L)
        if (id < 0) return Result.failure()
        val r = dao.byId(id) ?: return Result.failure()
        var maxDurationMs = inputData.getLong(KEY_MAX_DURATION_MS, 60L * 60 * 1000)
        // Un enregistrement programmé ne dépasse jamais sa fenêtre, même après une nouvelle tentative.
        if (r.scheduledEndMs > 0) {
            val remaining = RecordingPlan.paddedWindow(r.scheduledStartMs, r.scheduledEndMs).second - System.currentTimeMillis()
            if (remaining <= 0) return windowOver(id, r)
            maxDurationMs = minOf(maxDurationMs, remaining)
        }
        // Direct lancé « maintenant » : heure de fin absolue, respectée aussi après une nouvelle tentative (coupure réseau).
        val deadline = inputData.getLong(KEY_DEADLINE_MS, 0L)
        if (deadline > 0) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) return windowOver(id, r)
            maxDurationMs = minOf(maxDurationMs, remaining)
        }
        val live = r.kind == "LIVE"
        // Service de premier plan (dataSync) : une émission de deux heures ne doit pas être tuée par le système.
        runCatching { setForeground(foregroundInfo(applicationContext, id)) }

        return withContext(Dispatchers.IO) {
            val file = File(r.filePath).apply { parentFile?.mkdirs() }
            try {
                dao.updateProgress(id, "running", if (live) file.length() else 0, 0, null, null)
                val cancelled = if (live) runLive(r, file, maxDurationMs) else runOnce(r, file, Long.MAX_VALUE, append = false)
                // The download path may have short-circuited on user cancel and
                // already written the "cancelled" status — don't clobber it with
                // "done".
                if (!cancelled) dao.updateProgress(id, "done", file.length(), file.length(), null, System.currentTimeMillis())
                // Arrêté par l'utilisateur avec un début enregistré (« done ») ou terminé : copie sur le NAS choisi.
                moveToNas(id)
                forgetSequence(id)
                Result.success()
            } catch (t: kotlinx.coroutines.CancellationException) {
                throw t
            } catch (t: Throwable) {
                // Distinguish transient I/O hiccups (worth a WorkManager retry)
                // from terminal errors (bad playlist, 404, disk full) that will
                // never succeed on retry — surface those as "error".
                if (t is IOException || t is InterruptedIOException) {
                    dao.updateProgress(id, "failed", file.length(), 0, t.message, System.currentTimeMillis())
                    Result.retry()
                } else {
                    dao.updateProgress(id, "error", file.length(), 0, t.message, System.currentTimeMillis())
                    forgetSequence(id)
                    Result.failure()
                }
            }
        }
    }

    /** Fenêtre écoulée au moment où le travail (re)démarre : ce qui est déjà enregistré est un enregistrement terminé. */
    private suspend fun windowOver(id: Long, r: com.ultratv.tv.nativeapp.data.db.RecordingEntity): Result {
        val len = File(r.filePath).length()
        forgetSequence(id)
        if (len <= 0) { dao.setStatus(id, "failed", "missed"); return Result.failure() }
        dao.updateProgress(id, "done", len, len, null, System.currentTimeMillis())
        moveToNas(id)
        return Result.success()
    }

    /** Une ouverture du flux, jusqu'à sa fin ou à [maxDurationMs]. Vrai si arrêté par l'utilisateur (statut déjà écrit). */
    private suspend fun runOnce(r: com.ultratv.tv.nativeapp.data.db.RecordingEntity, file: File, maxDurationMs: Long, append: Boolean): Boolean = kotlinx.coroutines.coroutineScope {
        // Portail Stalker : le lien de lecture n'existe qu'au moment de l'enregistrement (create_link).
        val opened = urls.open(r.sourceUrl)
        // En-têtes MAG (User-Agent, Cookie, Bearer) pour l'hôte du flux seulement ; lien neuf à chaque ouverture.
        val http = ok.withStreamHeaders(opened)
        // Un enregistrement de plusieurs heures : sans signal de présence, le portail peut couper le flux.
        val presence = if (opened.stalker) launch { while (true) { urls.presence(r.sourceUrl); delay(120_000) } } else null
        try {
            if (opened.url.contains(".m3u8", ignoreCase = true)) runHls(http, r.id, opened.url, file, maxDurationMs, append)
            else runHttp(http, r.id, opened.url, file, maxDurationMs, append)
        } finally { presence?.cancel() }
    }

    /**
     * Direct : une coupure du fournisseur (fin de flux, lien expiré, erreur passagère) ne termine plus l'enregistrement. Le
     * lien est rouvert et le fichier COMPLÉTÉ (segments TS concaténables) jusqu'à l'heure prévue ; après
     * [LIVE_TRIES] ouvertures sans rien recevoir, WorkManager prend le relais (essais de plus en plus espacés).
     */
    private suspend fun runLive(r: com.ultratv.tv.nativeapp.data.db.RecordingEntity, file: File, maxDurationMs: Long): Boolean {
        val end = System.currentTimeMillis() + maxDurationMs
        var empty = 0
        // Fichier à compléter (travail relancé) : sans le dernier numéro écrit, les segments encore listés étaient doublés.
        hlsSequence = if (file.length() > 0) sequences().getLong("${r.id}", -1L) else -1L
        while (true) {
            val before = file.length()
            val failure = try {
                if (runOnce(r, file, (end - System.currentTimeMillis()).coerceAtLeast(0L), append = before > 0)) return true
                null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: RecordingStorageException) {
                throw e
            } catch (e: Exception) { e }
            if (isStopped) { finishStopped(r.id, file); return true }
            val left = end - System.currentTimeMillis()
            if (left <= LIVE_END_MARGIN_MS) return false
            empty = if (file.length() > before) 0 else empty + 1
            if (empty >= LIVE_TRIES) throw if (file.length() > 0 || failure == null) IOException(failure?.message ?: "live stream ended", failure) else failure
            delay(RecordingPlan.liveRetryDelayMs(empty).coerceAtMost(left))
        }
    }

    /** Dernier segment HLS écrit : la liste rouverte après une coupure le contient encore. Gardé aussi dans [sequences]. */
    private var hlsSequence = -1L

    private fun sequences() = applicationContext.getSharedPreferences(SEQUENCES, Context.MODE_PRIVATE)
    private fun forgetSequence(id: Long) { sequences().edit().remove("$id").apply() }

    /** Returns true if the download was cancelled (status already written). */
    private suspend fun runHttp(ok: OkHttpClient, id: Long, url: String, file: File, maxDurationMs: Long, append: Boolean): Boolean {
        val resp = ok.newCall(Request.Builder().url(url).build()).execute()
        // Non-2xx is terminal (404/410/invalid) — IllegalStateException maps to
        // Result.failure() in doWork, not a retry.
        if (!resp.isSuccessful) error("HTTP ${resp.code}")
        val total = resp.body?.contentLength() ?: -1L
        // Flux continu du direct (.ts) : il ne finit jamais seul ; on s'arrête à la durée demandée. Auparavant cette durée
        // n'était appliquée qu'au HLS, et un direct en .ts s'enregistrait sans fin.
        val startMs = System.currentTimeMillis()
        var down = if (append) file.length() else 0L
        resp.use {
        resp.body?.byteStream()?.use { input ->
            java.io.FileOutputStream(file, append).use { out ->
                val buf = ByteArray(64 * 1024)
                var n: Int
                var lastPct = -1L
                var lastReport = 0L
                while (input.read(buf).also { n = it } > 0) {
                    if (isStopped) { finishStopped(id, file); return true }
                    out.writeOrFail(buf, n)
                    down += n
                    val now = System.currentTimeMillis()
                    // Taille connue (film) : à chaque pour-cent ; direct (taille inconnue) : toutes les 2 s, sinon l'écran
                    // restait à 0 octet pendant tout l'enregistrement.
                    val pct = if (total > 0) (down * 100 / total) else -1
                    if ((total > 0 && pct != lastPct) || (total <= 0 && now - lastReport >= 2_000)) {
                        dao.updateProgress(id, "running", down, total, null, null)
                        lastPct = pct; lastReport = now
                    }
                    if (now - startMs >= maxDurationMs) return false
                }
            }
        }
        }
        return false
    }

    /** Returns true if recording was cancelled (status already written). */
    private suspend fun runHls(ok: OkHttpClient, id: Long, url: String, file: File, maxDurationMs: Long, append: Boolean): Boolean {
        val recorder = HlsRecorder(
            ok = ok,
            sourceM3u8 = url,
            outFile = file,
            maxDurationMs = maxDurationMs,
            append = append,
            startAfter = hlsSequence,
            shouldStop = { isStopped },
            onProgress = { bytes, _ ->
                // The recorder callback isn't suspendable; the DAO write is fine
                // here because we're already on Dispatchers.IO via doWork.
                runBlocking { dao.updateProgress(id, "running", bytes, 0, null, null) }
            },
        )
        // HlsRecorder.run() returns false when it stopped due to a cancel
        // request; in that case mark the row cancelled so doWork doesn't write
        // "done" over it. true means it ran to completion / max duration.
        val completed = try { recorder.run() } finally {
            hlsSequence = recorder.lastSequence
            sequences().edit().putLong("$id", hlsSequence).apply()
        }
        if (!completed) { finishStopped(id, file); return true }
        return false
    }

    /**
     * Arrêt demandé (bouton Arrêter, ou travail interrompu) : ce qui est enregistré est GARDÉ et devient un enregistrement
     * terminé ; « annulé » seulement si rien n'a été écrit. Ne réécrit pas un statut déjà posé par [RecordingRepository.stop].
     */
    private suspend fun finishStopped(id: Long, file: File) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        if (dao.byId(id)?.status == "done") return@withContext
        val len = file.length()
        if (len > 0) dao.updateProgress(id, "done", len, len, null, System.currentTimeMillis())
        else dao.updateProgress(id, "cancelled", 0, 0, "Cancelled", System.currentTimeMillis())
    }

    companion object {
        /** Préférences : dernier numéro de segment HLS écrit, par enregistrement. */
        internal const val SEQUENCES = "recording_hls_seq"
        private const val CHANNEL_ID = "recording_active"
        private const val NOTIF_ID = 4102
        /** Ouvertures de suite sans rien recevoir avant de rendre la main à WorkManager. */
        private const val LIVE_TRIES = 8
        /** Coupé si près de la fin prévue : l'enregistrement est complet. */
        private const val LIVE_END_MARGIN_MS = 5_000L

        /**
         * Une notification PAR enregistrement : avec un identifiant commun, la fin du premier de deux enregistrements
         * simultanés retirait le service de premier plan du second (tué par le système en arrière-plan).
         */
        private fun foregroundInfo(ctx: Context, recordingId: Long): ForegroundInfo {
            val notifId = NOTIF_ID + (recordingId.coerceAtLeast(0) % 10_000).toInt()
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                nm.createNotificationChannel(android.app.NotificationChannel(CHANNEL_ID, "Recording", android.app.NotificationManager.IMPORTANCE_LOW))
            }
            val n = androidx.core.app.NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(ctx.applicationInfo.icon).setContentTitle("REC").setOngoing(true).build()
            return if (android.os.Build.VERSION.SDK_INT >= 29)
                ForegroundInfo(notifId, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else ForegroundInfo(notifId, n)
        }

        const val KEY_RECORDING_ID = "recording_id"
        const val KEY_MAX_DURATION_MS = "max_duration_ms"
        /** Heure de fin absolue (ms) d'un direct lancé maintenant ; 0 = aucune. */
        const val KEY_DEADLINE_MS = "deadline_ms"
        /** Source NAS qui reçoit le fichier à la fin (0 = aucune). */
        const val KEY_NAS_ID = "nas_id"
    }
}
