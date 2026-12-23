package com.ultratv.tv.nativeapp.data.config

import com.ultratv.tv.nativeapp.data.prefs.HiddenChannel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Partage des catégories entre la télé et le téléphone : première publication, réception, règles du serveur. */
@RunWith(RobolectricTestRunner::class)
class PrefsShareTest {
    private val connues = setOf("1", "2", "3", "4")

    /** Un appareil réduit à ses catégories désactivées, avec les mêmes calculs que [CloudSyncManager]. */
    private class Appareil(var off: Set<String>, val connues: Set<String>) {
        var partagees: List<String> = emptyList()
        var prefsAt = 0L
        var print: String? = null

        fun etat(at: Long) = DisplayPrefs.toCloud(
            LocalDisplayPrefs(emptySet(), true, true, mapOf("LIVE" to PrefsShare.garderInconnues(off, partagees, connues))), at,
        )

        fun publier(at: Long): String {
            val s = etat(at)
            val json = DisplayPrefs.toJson(PrefsShare.conforme(s))
            partagees = s.disabled.getValue("live"); prefsAt = at; print = DisplayPrefs.fingerprint(s)
            return json
        }

        fun recevoir(json: String) {
            val r = DisplayPrefs.parse(JSONObject(json))!!
            partagees = r.disabled.getValue("live")
            off = connues.filter { it in partagees }.toSet()
            prefsAt = r.updatedAt; print = DisplayPrefs.fingerprint(etat(0))
        }

        fun aRepublier() = DisplayPrefs.fingerprint(etat(0)) != print
    }

    @Test fun premiere_publication_seulement_par_la_reference() {
        assertEquals(Reconciliation.PREMIERE, PrefsShare.reconciliation(0, false, reference = true, catalogueCharge = true))
        assertEquals(Reconciliation.RIEN, PrefsShare.reconciliation(0, false, reference = false, catalogueCharge = true))
        assertEquals(Reconciliation.RIEN, PrefsShare.reconciliation(0, false, reference = true, catalogueCharge = false))
        assertEquals(Reconciliation.RIEN, PrefsShare.reconciliation(0, true, reference = true, catalogueCharge = true))
        assertEquals(Reconciliation.PUBLIER, PrefsShare.reconciliation(5, false, reference = false, catalogueCharge = true))
    }

    @Test fun jamais_par_dessus_un_reglage_existant() {
        val remote = CloudPrefs(null, emptyMap(), 10)
        assertEquals(Premiere.APPLIQUER, PrefsShare.premiere(remote))
        assertEquals(Premiere.PUBLIER, PrefsShare.premiere(null))
    }

    @Test fun tele_et_telephone_finissent_pareils_sans_rebond() {
        val tele = Appareil(setOf("1", "2"), connues)
        val telephone = Appareil(setOf("3"), connues)
        telephone.recevoir(tele.publier(100))
        assertEquals(tele.off, telephone.off)
        assertTrue(!telephone.aRepublier())
        assertTrue(!tele.aRepublier())
    }

    @Test fun categorie_inconnue_ici_pas_perdue() {
        val tele = Appareil(setOf("1", "9"), connues + "9")
        val telephone = Appareil(emptySet(), connues)
        telephone.recevoir(tele.publier(100))
        assertEquals(setOf("1"), telephone.off)
        assertTrue(!telephone.aRepublier())
        telephone.off = telephone.off + "2"
        tele.recevoir(telephone.publier(200))
        assertEquals(setOf("1", "2", "9"), tele.off)
    }

    private fun etat(vararg off: String, hidden: List<HiddenChannel>? = emptyList(), langs: List<String>? = null, at: Long = 1) =
        CloudPrefs(langs, mapOf("live" to off.toList(), "movie" to emptyList(), "series" to emptyList()), at, hidden = hidden)

    /** Un changement sur la télé puis un autre sur le téléphone avant qu'il l'ait reçu : les deux restent. */
    @Test fun changements_des_deux_cotes_fusionnes() {
        val f = PrefsShare.fusion(base = etat("1", "2"), local = etat("2", "3"), remote = etat("1", "2", "4", at = 9))
        assertEquals(listOf("2", "3", "4"), f.disabled["live"])      // ici : 1 rouverte, 3 coupée ; là-bas : 4 coupée
        assertEquals(9L, f.updatedAt)
    }

    @Test fun fusion_autres_reglages_celui_qui_a_change_gagne() {
        val x = listOf(HiddenChannel("7", null, "n")); val y = listOf(HiddenChannel("8", null, "n"))
        assertEquals("rien changé ici : le compte", x, PrefsShare.fusion(etat(), etat(), etat(hidden = x)).hidden)
        assertEquals("changé ici", y, PrefsShare.fusion(etat(), etat(hidden = y), etat(hidden = x)).hidden)
        assertEquals("non transmis par le compte : gardé", y, PrefsShare.fusion(etat(hidden = y), etat(hidden = y), etat(hidden = null)).hidden)
        assertEquals(listOf("en"), PrefsShare.fusion(etat(langs = listOf("fr")), etat(langs = listOf("fr")), etat(langs = listOf("en"))).langs)
        assertNull("toutes les langues choisies ici", PrefsShare.fusion(etat(langs = listOf("fr")), etat(langs = null), etat(langs = listOf("fr"))).langs)
    }

    @Test fun catalogue_pret() {
        val cats = mapOf("LIVE" to 3, "MOVIE" to 0, "SERIES" to 0)
        fun pret(sorte: String, sync: Long, actif: Boolean) = PrefsShare.catalogueCharge(sorte, { cats[it] ?: 0 }, { sync }, { actif })
        assertTrue(pret("M3U", 0, true))
        assertTrue(!pret("XTREAM", 0, true))
        assertTrue(pret("XTREAM", 1, true))
        assertTrue(pret("XTREAM", 0, false))
        assertTrue(!PrefsShare.catalogueCharge("XTREAM", { 0 }, { 1 }, { true }))
    }

    /** Chaque règle de `parsePrefs` (cloudflare-config/src/store.js), vérifiée sur le JSON produit. */
    @Test fun json_conforme_au_serveur() {
        val long = "x".repeat(129)
        val p = CloudPrefs(
            langs = listOf("fr", "pas une langue", "x".repeat(17)),
            disabled = mapOf("live" to listOf("1", "", long, "a\nb"), "movie" to emptyList(), "series" to emptyList()),
            updatedAt = 5,
            order = mapOf("live" to listOf("", "2")),
            hidden = listOf(HiddenChannel("", null, "n"), HiddenChannel("7", "", "n")),
            chOrder = listOf(ChannelOrderShare(" ", "s", listOf("1")), ChannelOrderShare("A", "", listOf("1")), ChannelOrderShare("A", "s", listOf("", "1"))),
            pHidden = listOf(ProfileHiddenShare("", "live", listOf("1")), ProfileHiddenShare("A", "live", listOf("", "1"))),
            pHiddenCh = listOf(ProfileChannelsShare("A", listOf(HiddenChannel("", null, "")))),
            pOrder = List(401) { ProfileHiddenShare("p$it", "live", listOf("1")) },
            favCats = mapOf("live" to listOf("", "3")),
        )
        val o = JSONObject(DisplayPrefs.toJson(PrefsShare.conforme(p)))
        fun liste(a: org.json.JSONArray) = (0 until a.length()).map { a.getString(it) }
        assertEquals(listOf("fr"), liste(o.getJSONArray("langs")))
        assertEquals(listOf("1"), liste(o.getJSONObject("disabled").getJSONArray("live")))
        assertEquals(listOf("2"), liste(o.getJSONObject("order").getJSONArray("live")))
        assertEquals(1, o.getJSONArray("hidden").length())
        assertTrue(o.getJSONArray("hidden").getJSONObject(0).isNull("c"))
        assertEquals(1, o.getJSONArray("chOrder").length())
        assertEquals(1, o.getJSONArray("pHidden").length())
        assertEquals(0, o.getJSONArray("pHiddenCh").getJSONObject(0).getJSONArray("ch").length())
        assertTrue("trop long : omis", !o.has("pOrder"))
        assertEquals(listOf("3"), liste(o.getJSONObject("favCats").getJSONArray("live")))
    }

    @Test fun limites_du_serveur_champ_omis() {
        val p = CloudPrefs(null, emptyMap(), 1, hidden = List(3001) { HiddenChannel("$it", null, "") })
        assertNull(PrefsShare.conforme(p).hidden)
        val gros = CloudPrefs(null, emptyMap(), 1, chOrder = List(100) { ChannelOrderShare("p", "$it", List(1000) { i -> "identifiant$i" }) })
        val r = PrefsShare.conforme(gros)
        assertNull(r.chOrder)
        assertTrue(DisplayPrefs.toJson(r).length <= PrefsShare.MAX_BODY)
    }

    @Test fun profil_au_nom_coupe_par_le_serveur() {
        val nom = "Un profil au nom vraiment très long"
        assertEquals(PrefsShare.cleProfil(nom), PrefsShare.cleProfil(nom.take(24)))
    }

    /** 404 et 409 illisible étaient pris pour des réussites. */
    @Test fun echec_signale() {
        val server = MockWebServer().apply { start() }
        try {
            val client = CloudSyncClient(OkHttpClient())
            val base = server.url("/").toString().trimEnd('/')
            for (code in listOf(400, 404, 409, 413)) {
                server.enqueue(MockResponse().setResponseCode(code).setBody("{}"))
                val r = runCatching { runBlocking { client.putPrefs(base, "t", "0123abcd", "{}") } }
                assertEquals(EnvoiResult.REFUSE, PrefsShare.resultatDe(r.exceptionOrNull()!!))
            }
        } finally { server.shutdown() }
        assertEquals(EnvoiResult.PAS_DE_RESEAU, PrefsShare.resultatDe(java.io.IOException()))
    }
}
