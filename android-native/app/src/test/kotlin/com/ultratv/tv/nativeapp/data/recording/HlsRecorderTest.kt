package com.ultratv.tv.nativeapp.data.recording

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Enregistrement d'un direct HLS : ni trou, ni doublon, ni fin prématurée. */
class HlsRecorderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private var playlist: (Int) -> String? = { null }
    private var polls = 0
    private val failOnce = mutableSetOf<String>()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                if (p == "/live.m3u8") return playlist(polls++)?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(403)
                return if (failOnce.remove(p)) MockResponse().setResponseCode(503) else MockResponse().setBody(p.removePrefix("/seg") + ";")
            }
        }
        server.start()
    }

    @After fun stop() { server.shutdown() }

    private fun list(first: Int, count: Int, end: Boolean = false) = buildString {
        append("#EXTM3U\n#EXT-X-TARGETDURATION:0.05\n#EXT-X-MEDIA-SEQUENCE:$first\n")
        for (i in first until first + count) append("#EXTINF:0.05,\nseg$i\n")
        if (end) append("#EXT-X-ENDLIST\n")
    }

    private fun recorder(f: File, append: Boolean = false, after: Long = -1L, max: Long = 5_000) =
        HlsRecorder(OkHttpClient(), server.url("/live.m3u8").toString(), f, max, append, after, { false }, { _, _ -> })

    @Test fun listeTerminee_finImmediate_tousLesSegments() = runBlocking {
        playlist = { list(0, 3, end = true) }
        val f = tmp.newFile()
        assertTrue(recorder(f).run())
        assertEquals("0;1;2;", f.readText())
        assertEquals(1, polls)
    }

    @Test fun segmentRate_secondeTentative_pasDeTrou() = runBlocking {
        failOnce += "/seg1"
        playlist = { list(0, 3, end = true) }
        val f = tmp.newFile()
        recorder(f).run()
        assertEquals("0;1;2;", f.readText())
    }

    @Test fun lienRouvert_segmentsDejaEcritsNonRepris() = runBlocking {
        val f = tmp.newFile()
        playlist = { list(10, 3) }
        val first = recorder(f)
        first.run()
        assertEquals(12L, first.lastSequence)
        playlist = { list(11, 4, end = true) }
        recorder(f, append = true, after = first.lastSequence).run()
        assertEquals("10;11;12;13;14;", f.readText())
    }

    @Test fun chaineRedemarree_numerotationPlusBasse_continue() = runBlocking {
        playlist = { n -> if (n == 0) list(500, 2) else list(0, 2, end = true) }
        val f = tmp.newFile()
        recorder(f).run()
        assertEquals("500;501;0;1;", f.readText())
    }

    @Test fun lienExpire_rendLaMain_pourRouvrir() {
        // Un premier manifeste (cible de 0,05 s), puis le lien est refusé.
        playlist = { n -> if (n == 0) list(0, 1) else null }
        assertThrows(IOException::class.java) { runBlocking { HlsRecorder(OkHttpClient(), server.url("/live.m3u8").toString(), tmp.newFile(), 60_000, shouldStop = { polls > 60 }, onProgress = { _, _ -> }).run() } }
    }
}
