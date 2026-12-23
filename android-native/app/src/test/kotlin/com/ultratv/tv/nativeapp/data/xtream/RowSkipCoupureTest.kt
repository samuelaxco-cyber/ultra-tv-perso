package com.ultratv.tv.nativeapp.data.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.EOFException

/** Catalogue coupé en route : la liste ne doit jamais passer pour complète (les titres manquants étaient supprimés). */
class RowSkipCoupureTest {
    private fun read(s: String) = RowSkip.rawObjects(s.byteInputStream()).map { String(it) }.toList()

    @Test fun listeComplete_tousLesObjets() {
        assertEquals(listOf("""{"a":"]"}""", """{"b":2}"""), read("""[{"a":"]"},{"b":2}]"""))
        assertEquals(emptyList<String>(), read("[]"))
    }

    @Test fun listeCoupee_erreur() {
        assertThrows(EOFException::class.java) { read("""[{"a":1},{"b":2}""") }
        assertThrows(EOFException::class.java) { read("""[{"a":1},{"b":""") }
    }
}
