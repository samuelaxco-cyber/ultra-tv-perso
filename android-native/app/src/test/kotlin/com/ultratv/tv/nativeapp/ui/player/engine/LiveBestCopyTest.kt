package com.ultratv.tv.nativeapp.ui.player.engine

import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** Retour sur une chaîne : la copie la plus nette déjà vue est reprise. */
class LiveBestCopyTest {
    private var now = 0L
    private val failures = LiveCopyMemory(nowMs = { now })
    private val b = LiveBestCopy(failures)
    private fun ch(id: String, name: String) = ChannelEntity(id = id.hashCode().toLong(), providerId = 1, remoteId = id, name = name, logo = null, categoryId = "c", streamUrl = "http://x/$id")
    private val full = ch("a", "CA FR: RDS HD")
    private val low = ch("b", "CA: RDS")
    private fun LiveBestCopy.pick(c: ChannelEntity, cap: Int = 0, locked: Set<String> = emptySet()) = best(c, cap = cap, locked = locked) { null }.remoteId

    @Test fun retourParUneAutreLigne_reprendLe1080p() {
        assertEquals("b", b.pick(low))
        b.played(full, 3060); b.played(low, 2060)
        assertEquals("a", b.pick(low)); assertEquals("a", b.pick(full))
    }

    @Test fun autreChaine_pasDeMelange() {
        b.played(full, 3060)
        assertEquals("c", b.pick(ch("c", "CA FR: RDS 2 HD"))); assertEquals("d", b.pick(ch("d", "CA FR: TVA SPORTS HD")))
        b.played(ch("m", "CA FR: TVA MONTREAL"), 3060)
        assertEquals("q", b.pick(ch("q", "CA FR: TVA QUEBEC")))
    }

    @Test fun plafondVerrouPanneEtChoixManuel_respectes() {
        b.played(full, 3060)
        assertEquals("b", b.pick(low, cap = 2)); assertEquals("b", b.pick(low, locked = setOf("1:a")))
        failures.next("1:a", emptyList()); assertEquals("b", b.pick(low))
        now += 16 * 60_000L; assertEquals("a", b.pick(low))
        b.choose(low); assertEquals("b", b.pick(low))
    }

    @Test fun autresQualites_mesureEnregistree() {
        val hd = ch("h", "FR: CHAINE X HD"); val fhd = ch("f", "FR: CHAINE X FHD")
        assertEquals("f", b.best(hd, listOf(hd, fhd)) { if (it == "1:f") 3050 else null }.remoteId)
        assertEquals("h", b.best(hd, listOf(hd, fhd)) { null }.remoteId)
    }
}
