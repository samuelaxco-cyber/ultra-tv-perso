package com.ultratv.tv.nativeapp.data.xtream

import com.ultratv.tv.nativeapp.data.db.ProviderEntity
import com.ultratv.tv.nativeapp.data.net.HttpStatusException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.UnknownHostException

class XtreamStreamingTest {
    private val provider = ProviderEntity(
        id = 1, name = "fictif", kind = "XTREAM", baseUrl = "http://serveur-fictif.invalid",
        username = "test", password = "test",
    )

    private fun client(code: Int = 200, body: String = "[]", failure: Throwable? = null) =
        XtreamClient(
            OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
                failure?.let { throw it }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(code).message("m").body(body.toResponseBody("application/json".toMediaType())).build()
            }).build(),
        )

    @Test fun flux_grosseListe_estLuParLots_sansTout_materialiser() = runBlocking {
        val sb = StringBuilder("[")
        repeat(60_000) { i ->
            if (i > 0) sb.append(',')
            sb.append("""{"stream_id":$i,"name":"Chaine $i","category_id":"${i % 50}","stream_icon":"","tv_archive":0}""")
        }
        sb.append("]")
        val seen = client(body = sb.toString()).withLiveStreams(provider) { seq ->
            var n = 0
            for (batch in seq.chunked(1_000)) n += batch.size
            n
        }
        assertEquals(60_000, seen)
    }

    @Test fun elementsSansIdentifiant_sontIgnores() = runBlocking {
        val r = client(body = """[{"name":"sans id"},{"stream_id":7,"name":"ok"}]""")
            .withLiveStreams(provider) { it.toList() }
        assertEquals(listOf("7"), r.map { it.remoteId })
        assertTrue(r.single().streamUrl.endsWith("/live/test/test/7.ts"))
    }

    /** Compte refusé (`auth=0`) : exception explicite, plus une liste vide qui effaçait le catalogue (voir CompteExpireCatalogueTest). */
    @Test fun reponseCompteRefuse_leveAccountRefused() {
        try {
            runBlocking { client(body = """{"user_info":{"auth":0}}""").withLiveStreams(provider) { it.toList() } }
            fail("attendu : AccountRefusedException")
        } catch (e: com.ultratv.tv.nativeapp.data.net.AccountRefusedException) {
            assertTrue(!e.expired)
        }
    }

    @Test fun reponseObjetSansCompte_donneListeVide() = runBlocking {
        val r = client(body = """{"error":"inconnu"}""").withLiveStreams(provider) { it.toList() }
        assertTrue(r.isEmpty())
    }

    @Test fun http401_remonteUneHttpStatusException() {
        try {
            runBlocking { client(code = 401).withLiveStreams(provider) { it.toList() } }
            fail("attendu : HttpStatusException")
        } catch (e: HttpStatusException) {
            assertEquals(401, e.code)
            assertTrue("pas d'identifiants dans le message", !(e.message ?: "").contains("test"))
        }
    }

    @Test fun hoteInexistant_remonteUnknownHost_etNeVideRien() {
        try {
            runBlocking { client(failure = UnknownHostException("serveur-fictif.invalid")).fetchLiveCategories(provider) }
            fail("attendu : UnknownHostException")
        } catch (e: UnknownHostException) { /* ok : l'erreur remonte au lieu d'être avalée */ }
    }
}

/** La source réelle renvoie parfois des caractères de contrôle bruts (tabulation, saut de ligne, U+0001) dans les noms de catégories. */
class XtreamControlCharsTest {
    private val provider = ProviderEntity(id = 1, name = "fictif", kind = "XTREAM", baseUrl = "http://serveur-fictif.invalid", username = "test", password = "test")
    private fun client(body: String) = XtreamClient(
        OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("m").body(body.toResponseBody("application/json".toMediaType())).build()
        }).build(),
    )

    @Test fun categories_caracteresDeControleBruts_sontTolerees() = runBlocking {
        val body = "[{\"category_id\":\"1\",\"category_name\":\"FR\tFILMS\",\"parent_id\":0}," +
            "{\"category_id\":\"2\",\"category_name\":\"AR\nSERIES\u0001\",\"parent_id\":0}," +
            "{\"category_id\":\"3\",\"category_name\":\"Normal\",\"parent_id\":0}]"
        val cats = client(body).fetchVodCategories(provider)
        assertEquals(listOf("1", "2", "3"), cats.map { it.remoteId })
        assertTrue(cats.none { c -> c.name.any { it.isISOControl() } })
    }

    @Test fun categories_jsonNormal_inchange() = runBlocking {
        val cats = client("""[{"category_id":"7","category_name":"Sport","parent_id":0}]""").fetchLiveCategories(provider)
        assertEquals("Sport", cats.single().name)
    }
}

/** Tri « derniers ajoutés » : date d'ajout du fournisseur, pas l'identifiant de flux. */
class XtreamAddedKeyTest {
    private val provider = ProviderEntity(id = 1, name = "f", kind = "XTREAM", baseUrl = "http://serveur-fictif.invalid", username = "t", password = "t")
    private fun client(body: String) = XtreamClient(
        OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("m")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }).build(),
    )

    @Test fun vod_idPlusGrandMaisAjoutPlusAncien_nEstPasLePlusRecent() = runBlocking {
        val r = client("""[{"stream_id":9000,"name":"Ancien","added":"1600000000"},{"stream_id":12,"name":"Recent","added":"1760000000"}]""")
            .withVodStreams(provider) { it.toList() }
        val byName = r.associateBy { it.name }
        assertTrue(byName.getValue("Recent").addedKey > byName.getValue("Ancien").addedKey)
        assertEquals(1_760_000_000L, byName.getValue("Recent").addedKey)
    }

    @Test fun vod_sansDateAjout_replieSurIdentifiant() = runBlocking {
        val r = client("""[{"stream_id":42,"name":"X"},{"stream_id":43,"name":"Y","added":"0"}]""").withVodStreams(provider) { it.toList() }
        assertEquals(listOf(42L, 43L), r.map { it.addedKey })
    }

    @Test fun series_lastModified_pilotLeTri() = runBlocking {
        val r = client("""[{"series_id":5,"name":"S","last_modified":"1750000000"}]""").withSeries(provider) { it.toList() }
        assertEquals(1_750_000_000L, r.single().addedKey)
    }

    @Test fun ajoutEnMillisecondesOuEnTexte_memeEchelleQueLesSecondes() = runBlocking {
        val r = client("""[{"stream_id":1,"name":"s","added":"1760000000"},{"stream_id":2,"name":"ms","added":"1700000000000"},
            {"stream_id":3,"name":"texte","added":"2026-12-20 10:00:00"}]""").withVodStreams(provider) { it.toList() }.associateBy { it.name }
        assertEquals(1_700_000_000L, r.getValue("ms").addedKey)
        assertEquals(java.time.LocalDateTime.of(2026, 12, 20, 10, 0).atZone(java.time.ZoneId.systemDefault()).toEpochSecond().toDouble(), r.getValue("texte").addedKey.toDouble(), 86_400.0)
        assertEquals(listOf("texte", "s", "ms"), r.values.sortedByDescending { it.addedKey }.map { it.name })
    }

    @Test fun series_lastModifiedVide_replieSurAdded() = runBlocking {
        val r = client("""[{"series_id":5,"name":"S","last_modified":"","added":"1750000000"},{"series_id":6,"name":"T","last_modified":"0","added":"1751000000"}]""")
            .withSeries(provider) { it.toList() }
        assertEquals(listOf(1_750_000_000L, 1_751_000_000L), r.map { it.addedKey })
    }

    @Test fun dateDeSortieComplete_lueEtInvalideIgnoree() = runBlocking {
        val r = client("""[{"stream_id":1,"name":"a","releaseDate":"2024-05-17"},{"stream_id":2,"name":"b","release_date":"2024-13-01"},
            {"stream_id":3,"name":"c","releaseDate":"2024"},{"stream_id":4,"name":"d","releaseDate":""}]""").withVodStreams(provider) { it.toList() }
        assertEquals(listOf(20240517, 0, 0, 0), r.map { it.providerDate })
        assertEquals(20240517, r.first().sortDate)
        val s = client("""[{"series_id":5,"name":"S","releaseDate":"2023-02-03"}]""").withSeries(provider) { it.toList() }
        assertEquals(20230203, s.single().sortDate)
    }
}
