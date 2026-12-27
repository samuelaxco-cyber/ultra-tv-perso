package com.ultratv.tv.nativeapp.ui.player.engine

import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Choix de la copie suivante d'une chaîne en panne : ordre d'essai, copies écartées, limite. */
class LiveCopiesTest {
    private var now = 1_000L
    private val memory = LiveCopyMemory(forgetMs = 60_000, maxSwitches = 3) { now }

    private fun ch(id: String, title: String = "RDS", country: String? = "CA", category: String = "c", url: String = "http://s.invalid/$id.ts", provider: Long = 1) =
        ChannelEntity(id = id.hashCode().toLong(), providerId = provider, remoteId = id, name = title, logo = null, categoryId = category, streamUrl = url, title = title, country = country)

    private fun order(current: ChannelEntity, known: List<ChannelEntity>, variants: List<ChannelEntity> = emptyList(), hidden: Set<String> = emptySet()) =
        LiveCopyPlan.order(current, known, variants, hidden).map { it.remoteId }

    @Test
    fun copiesEssayeesUneSeuleFois_dansLOrdre_puisPlusRien() {
        val l = listOf("a", "b", "c")
        assertEquals("b", memory.next("a", l))
        assertEquals("c", memory.next("b", l))
        assertNull(memory.next("c", l))
    }

    @Test
    fun copieEnPanne_oublieeApresLeDelai() {
        val l = listOf("a", "b")
        assertEquals("b", memory.next("a", l))
        assertNull(memory.next("b", l))
        now += 60_000
        assertEquals("a", memory.next("b", l))
    }

    @Test
    fun tropDeChangements_onArrete_autreChaineEncorePossible() {
        val l = listOf("a", "b", "c", "d", "e", "f")
        assertEquals("b", memory.next("a", l)); assertEquals("c", memory.next("b", l)); assertEquals("d", memory.next("c", l))
        assertNull(memory.next("d", l))
        assertEquals("y", memory.next("x", listOf("x", "y")))
    }

    @Test
    fun reessayer_rendToutesLesCopies() {
        val l = listOf("a", "b")
        memory.next("a", l); memory.clear()
        assertEquals("a", memory.next("b", l))
    }

    @Test
    fun ordre_memeTitreDAbord_puisQualite_puisVariantes() {
        val cur = ch("1", "TVA QUEBEC")
        assertEquals(listOf("3", "2", "4"), order(cur, listOf(ch("2", "TVA MONTREAL"), cur, ch("3", "TVA Quebec")), listOf(ch("3", "TVA QUEBEC"), ch("4", "TVA QUEBEC"))))
    }

    @Test
    fun ecartees_memeAdresse_autrePays_categorieMasquee_autreFournisseur() {
        val cur = ch("1")
        val l = listOf(ch("2", url = cur.streamUrl), ch("3", country = "US"), ch("4", category = "x"), ch("5", provider = 2), ch("6", country = null), ch("7", url = "http://s.invalid/6.ts"))
        assertEquals(listOf("6"), order(cur, emptyList(), l, hidden = setOf("LIVE:1:x")))
    }
}
