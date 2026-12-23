package com.ultratv.tv.nativeapp.update

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.MessageDigest

/** Téléchargement de mise à jour : un seul à la fois, jamais d'APK tronqué installé. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateDownloadTest {
    private val server = MockWebServer()
    private val apk = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val hex = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private var apkRequests = 0
    private var truncateFirst = false
    private val ranges = java.util.Collections.synchronizedList(mutableListOf<String?>())

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/UltraTV-x.apk" -> {
                    apkRequests++
                    val range = request.getHeader("Range").also { ranges += it }
                    val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
                    if (truncateFirst && apkRequests == 1) {
                        // Corps coupé avant la fin : la longueur annoncée n'est pas atteinte.
                        MockResponse().setBody(okio.Buffer().write(apk)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                    } else if (from != null) MockResponse().setResponseCode(206).setBody(okio.Buffer().write(apk, from, apk.size - from))
                    else MockResponse().setBody(okio.Buffer().write(apk)).setBodyDelay(50, java.util.concurrent.TimeUnit.MILLISECONDS)
                }
                "/SHA256SUMS.txt" -> MockResponse().setBody("$hex  UltraTV-x.apk\n")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After fun stop() { server.shutdown() }

    private fun info(v: String) = UpdateChecker.UpdateInfo(
        tag = "v$v", versionName = v, versionCode = 1, apkUrl = server.url("/UltraTV-x.apk").toString(), notes = "",
        apkName = "UltraTV-x.apk", sumsUrl = server.url("/SHA256SUMS.txt").toString(),
    )

    @Test fun deuxTelechargementsSimultanes_unSeulTelechargement_apkIntact() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val i = info("9.9.1")
        val files = listOf(async { UpdateChecker.fetchVerifiedLocked(ctx, i) }, async { UpdateChecker.fetchVerifiedLocked(ctx, i) }).awaitAll()
        assertEquals(files[0], files[1])
        assertEquals(hex, UpdateChecker.sha256Hex(files[0]))
        assertEquals(1, apkRequests)   // le second appel réutilise l'APK déjà vérifié
    }

    @Test fun telechargementCoupe_secondeTentative_apkIntact() = runBlocking {
        truncateFirst = true
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val f = UpdateChecker.fetchVerifiedLocked(ctx, info("9.9.2"))
        assertEquals(hex, UpdateChecker.sha256Hex(f))
        assertEquals(2, apkRequests)
        assertTrue(f.parentFile!!.listFiles()!!.none { it.name.endsWith(".part") })
        // Reprise au point de coupure, pas depuis le début.
        assertTrue(ranges.toString(), ranges[0] == null && ranges[1]?.startsWith("bytes=") == true)
    }

    @Test fun morceauDUnePrecedenteOuverture_estComplete() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = java.io.File(ctx.filesDir, "updates").apply { mkdirs() }
        java.io.File(dir, "ultra-tv-9.9.3.apk.part").writeBytes(apk.copyOf(120_000))
        val f = UpdateChecker.fetchVerifiedLocked(ctx, info("9.9.3"))
        assertEquals(hex, UpdateChecker.sha256Hex(f))
        assertEquals(listOf<String?>("bytes=120000-"), ranges.toList())
    }

    /** Morceau d'un autre fichier (version republiée) : empreinte fausse, puis reprise à zéro. */
    @Test fun morceauInvalide_repartDeZero() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = java.io.File(ctx.filesDir, "updates").apply { mkdirs() }
        java.io.File(dir, "ultra-tv-9.9.4.apk.part").writeBytes(ByteArray(120_000) { 9 })
        assertEquals(hex, UpdateChecker.sha256Hex(UpdateChecker.fetchVerifiedLocked(ctx, info("9.9.4"))))
        assertEquals(listOf<String?>("bytes=120000-", null), ranges.toList())
    }

    /** « Plus tard » pendant le téléchargement : arrêt net, sans seconde tentative. */
    @Test fun annule_aucuneSecondeTentative() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        var asked = 0
        val r = runCatching {
            UpdateChecker.fetchVerified(ctx, info("9.9.5"), active = { if (++asked > 2) throw kotlinx.coroutines.CancellationException("plus tard") })
        }
        assertTrue(r.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertEquals(1, apkRequests)
    }
}
