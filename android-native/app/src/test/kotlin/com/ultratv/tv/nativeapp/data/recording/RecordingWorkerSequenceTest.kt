package com.ultratv.tv.nativeapp.data.recording

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ultratv.tv.nativeapp.data.db.ProviderDao
import com.ultratv.tv.nativeapp.data.db.RecordingEntity
import com.ultratv.tv.nativeapp.data.db.UltraDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Travail d'enregistrement relancé par WorkManager : les segments déjà écrits ne le sont pas une deuxième fois. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class RecordingWorkerSequenceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, UltraDb::class.java).allowMainThreadQueries().build()
    private val sp = ctx.getSharedPreferences(RecordingWorker.SEQUENCES, Context.MODE_PRIVATE)
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return if (p == "/live.m3u8") MockResponse().setBody("#EXTM3U\n#EXT-X-TARGETDURATION:0.05\n#EXTINF:0.05,\nseg0\n#EXTINF:0.05,\nseg1\n#EXT-X-ENDLIST\n")
                else MockResponse().setBody(p.removePrefix("/seg") + ";")
            }
        }
        start()
    }

    @After fun tearDown() { server.shutdown(); db.close() }

    /** Services de WorkManager jamais utiles ici : un appel lève (le premier plan est protégé par runCatching). */
    private inline fun <reified T> inutile(): T = java.lang.reflect.Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ ->
        throw UnsupportedOperationException()
    } as T

    private fun worker(id: Long, maxMs: Long) = RecordingWorker(
        ctx,
        WorkerParameters(
            java.util.UUID.randomUUID(), workDataOf(RecordingWorker.KEY_RECORDING_ID to id, RecordingWorker.KEY_MAX_DURATION_MS to maxMs),
            emptyList(), WorkerParameters.RuntimeExtras(), 0, 0, java.util.concurrent.Executors.newSingleThreadExecutor(), Dispatchers.Default,
            inutile(), object : WorkerFactory() { override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) = null }, inutile(), inutile(),
        ),
        OkHttpClient(), db.recordingDao(),
        object : com.ultratv.tv.nativeapp.data.stalker.StreamUrlResolver { override suspend fun resolve(url: String) = url },
        ProviderDao(db.providerDao()), com.ultratv.tv.nativeapp.data.nas.NasSmb(),
    )

    @Test fun travailRelance_pasDeDoublon_puisNumeroOublie() = runBlocking<Unit> {
        val file = File(ctx.filesDir, "rec.ts")
        val id = db.recordingDao().upsert(
            RecordingEntity(providerId = 1, kind = "LIVE", remoteId = "1", title = "T", sourceUrl = server.url("/live.m3u8").toString(), filePath = file.path, status = "queued"),
        )
        // Première exécution interrompue pendant l'attente avant réouverture.
        val first = launch(Dispatchers.IO) { worker(id, 60_000).doWork() }
        withTimeout(20_000) { while (!sp.contains("$id")) delay(20) }
        first.cancelAndJoin()
        assertEquals("0;1;", file.readText())
        assertEquals(1L, sp.getLong("$id", -1))

        worker(id, 1_000).doWork()
        assertEquals("0;1;", file.readText())
        assertEquals("done", db.recordingDao().byId(id)!!.status)
        assertFalse(sp.contains("$id"))
    }
}
