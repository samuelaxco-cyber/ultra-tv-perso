package com.ultratv.tv.nativeapp.data.repo

import com.ultratv.tv.nativeapp.data.repo.LiveReference.Group
import com.ultratv.tv.nativeapp.ui.live.CATEGORY_ALL
import com.ultratv.tv.nativeapp.ui.live.CATEGORY_FAVORITES
import com.ultratv.tv.nativeapp.ui.live.DirectCategory
import com.ultratv.tv.nativeapp.ui.live.UltraLive
import com.ultratv.tv.nativeapp.ui.live.withUltraCategories
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveUltraTest {
    private var next = 1L
    private fun cand(raw: String, cat: String = "c1"): LiveUltra.Cand {
        val p = ChannelNameParser.parse(raw)
        return LiveUltra.Cand(next++, raw, p.displayName, p.country, p.quality, p.flags, cat)
    }
    private fun key(raw: String) = LiveUltra.match(cand(raw))?.ref?.key

    @Test fun pliage_accentsPlusChiffres() {
        assertEquals("RDS 2", LiveUltra.fold("RDS2"))
        assertEquals("CANAL PLUS SPORT", LiveUltra.fold("Canal+ Sport"))
        assertEquals("TELE QUEBEC", LiveUltra.fold("Télé-Québec"))
        assertEquals("MOI ET CIE", LiveUltra.fold("Moi&Cie"))
    }

    @Test fun nomsReelsDuFournisseur_reconnus() {
        // Noms relevés sur la source (télémétrie « chanlist », noms seulement).
        assertEquals("rds", key("CA FR: RDS HD"))
        assertEquals("rds", key("CA: RDS 1"))
        assertEquals("rds2", key("CA FR: RDS2 HD"))
        assertEquals("rds-info", key("CA: RDS INFO"))
        assertEquals("tva-sports", key("CA: TVA SPORTS"))
        assertEquals("tva-sports2", key("CA FR: TVA SPORTS 2 HD"))
        // Ni les canaux d'événements, ni « TSN/RDS EXTRA », ni les matchs datés.
        assertNull(key("CA FR: TSN/RDS EXTRA 1"))
        assertNull(key("CA: SOCCER PPV 72"))
    }

    @Test fun regionales_paysEtLangue() {
        assertEquals("tva", key("CA FR: TVA MONTREAL HD"))
        assertEquals("tva", key("CA: TVA QUEBEC"))
        assertEquals("ici-tele", key("CA FR: ICI Radio-Canada Télé"))
        assertEquals("tva", key("CA: TVA"))
        // Même nom, deux langues au Canada.
        assertEquals("teletoon-fr", key("CA FR: TELETOON"))
        assertEquals("teletoon-en", key("CA: TELETOON"))
        // Pays : beIN de France ≠ beIN des États-Unis ; un nom ambigu sans pays est refusé.
        assertEquals("bein1-fr", key("FR: BEIN SPORTS 1 HD"))
        assertEquals("bein-us", key("US: BEIN SPORTS"))
        assertNull(key("BEIN SPORTS"))
        assertNull(key("AR: BEIN SPORTS 1"))
        // Fin de nom sans valeur.
        assertEquals("tva-sports", key("TVA SPORTS (CA)"))
        assertFalse(LiveUltra.frTag("CA: RDS"))
        assertTrue(LiveUltra.frTag("CA FR: RDS"))
    }

    @Test fun radioCanada_toutesLesEcritures() {
        for (n in listOf(
            "CA FR: ICI RADIO-CANADA HD", "CA FR: ICI TELE HD", "CA FR: ICI TELE ESTRIE HD", "CA FR: ICI RADIO-CANADA TÉLÉ TORONTO  HD", "CA FR: ICI TELE CBFT MONTREAL", "CA: CBFT MONTREAL",
            "CA FR: SRC MONTREAL HD", "CA FR: CBC RADIO-CANADA", "CA FR: RADIO-CANADA (MONTREAL) FHD", "CA: RADIO CANADA QUEBEC CITY",
            "ICI RADIO-CANADA TÉLÉ MONTRÉAL", "FR: RADIO CANADA", "CA FR: ICI TELE OTTAWA-GATINEAU",
        )) assertEquals(n, "ici-tele", key(n))
        assertEquals("rdi", key("CA FR: ICI RDI"))
        assertEquals("artv", key("CA FR: ICI ARTV HD"))
        for (n in listOf("CA FR: ICI RADIO-CANADA PREMIERE", "CA FR: ICI MUSIQUE", "CA: CBC TORONTO", "FR: ICI PARIS", "FR: SRC", "CA: ICI TOU.TV", "CA FR: ICI MONTREAL", "CA FR: ICI TELEVISION HD"))
            assertFalse(n, key(n) == "ici-tele")
    }

    /** Noms relevés sur la source le 31 déc. : la chaîne principale passe avant les postes régionaux, affichée « RADIO-CANADA ». */
    @Test fun radioCanada_principaleEtNom() {
        val raws = listOf("CA FR: ICI TELE 2 HD", "CA FR: ICI TELE ACADIE HD", "CA FR: ICI TELE EST-QUEBEC HD", "CA FR: ICI RADIO-CANADA TELE TORONTO FHD", "CA FR: ICI TELE HD", "CA FR: ICI MONTREAL", "CA FR: ICI RDI HD")
        val cands = raws.map { cand(it) }
        val qc = LiveUltra.build(cands).groups.first { it.first == Group.QC }.second
        assertEquals("CA FR: ICI TELE HD", cands.first { it.id == qc.first() }.name)
        fun title(r: String) = ChannelNameParser.parse(r).displayName
        assertEquals("RADIO-CANADA", title("CA FR: ICI TELE HD"))
        assertEquals("RADIO-CANADA ESTRIE", title("CA FR: ICI TELE ESTRIE HD"))
        assertEquals("RADIO-CANADA TORONTO", title("CA FR: ICI RADIO TELE TORONTO HD"))
        assertEquals("RADIO-CANADA MONCTON", title("CA FR: ICI RADIO CANADA TELE MONCTON HD"))
        for (n in listOf("ICI TELEVISION", "ICI MONTREAL", "ICI RDI", "ICI EXPLORA")) assertEquals(n, title("CA FR: $n HD"))
        assertEquals("ici tele", RadioCanada.extraQuery("Radio-Canada"))
        assertEquals("ici tele", RadioCanada.extraQuery("radio can"))
        assertEquals("ici tele estrie", RadioCanada.extraQuery("radio canada estrie"))
        assertNull(RadioCanada.extraQuery("radio"))
        assertNull(RadioCanada.extraQuery("canada"))
    }

    @Test fun meilleureCopie_etAutresSources() {
        val sd = cand("CA: RDS SD")
        val bare = cand("CA: RDS")
        val fhd = cand("CA FR: RDS FHD")
        val backup = cand("CA FR: RDS 4K BACKUP")
        val other = cand("CA: TVA SPORTS HD")
        val r = LiveUltra.build(listOf(sd, bare, fhd, backup, other))
        val qc = r.groups.first { it.first == Group.QC }.second
        assertEquals(listOf(fhd.id, other.id), qc)       // ordre de la référence : RDS avant TVA Sports
        assertEquals(listOf(fhd.id, bare.id, sd.id, backup.id), r.sources[sd.id])
        assertEquals(listOf(other.id), r.sources[other.id])
        // Sports FR reprend les mêmes meilleures copies.
        assertEquals(qc, r.groups.first { it.first == Group.SPORT_FR }.second)
    }

    @Test fun plafondDeQualite_boxBasse() {
        val uhd = cand("CA: RDS 4K")
        val fhd = cand("CA: RDS FHD")
        assertEquals(uhd.id, LiveUltra.build(listOf(uhd, fhd)).sources[uhd.id]!!.first())
        assertEquals(fhd.id, LiveUltra.build(listOf(uhd, fhd), cap = LiveUltra.capOf("fhd")).sources[uhd.id]!!.first())
    }

    @Test fun categorieMasquee_ignoree() {
        val a = cand("CA: RDS HD", cat = "masquee")
        val b = cand("CA: RDS SD", cat = "visible")
        val r = LiveUltra.build(listOf(a, b)) { it == "masquee" }
        assertEquals(listOf(b.id), r.sources[b.id])
        assertNull(r.sources[a.id])
    }

    @Test fun colonneDuDirect_categoriesMaisonApresTout() {
        val base = listOf(DirectCategory(CATEGORY_FAVORITES, null, 3), DirectCategory(CATEGORY_ALL, null, 100), DirectCategory("7", "Sports", 20))
        val u = UltraLive(LiveUltra.Result.EMPTY, mapOf(LiveUltra.categoryId(Group.SPORT_FR) to emptyList(), LiveUltra.categoryId(Group.QC) to listOf(
            com.ultratv.tv.nativeapp.data.db.ChannelEntity(id = 1, providerId = 1, remoteId = "1", name = "CA: RDS", logo = null, categoryId = "7", streamUrl = "x"),
        )))
        val out = withUltraCategories(base, u)
        assertEquals(listOf(CATEGORY_FAVORITES, CATEGORY_ALL, "__u:qc", "7"), out.map { it.id })
        assertEquals(1, out[2].count)
        assertEquals(base, withUltraCategories(base, UltraLive.EMPTY))
        assertEquals(Group.QC, LiveUltra.groupOf("__u:qc"))
        assertFalse(LiveUltra.isUltra("7"))
    }

    @Test fun reference_aliasUniquesParPays() {
        // Deux chaînes de référence ne doivent jamais se disputer le même nom pour le même pays et la même langue.
        val seen = HashMap<Triple<String, String, Boolean?>, String>()
        for (r in LiveReference.all) for (a in r.aliases) for (c in r.countries) {
            val k = Triple(a, c, r.fr)
            val prev = seen.put(k, r.key)
            assertTrue("$a ($c) : ${prev} et ${r.key}", prev == null || prev == r.key)
        }
    }
}
