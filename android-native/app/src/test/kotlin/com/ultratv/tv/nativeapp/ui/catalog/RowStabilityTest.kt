package com.ultratv.tv.nativeapp.ui.catalog

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RowStabilityTest {
    @Test fun rangee_premiereListeNonVideGardee() = runBlocking {
        val seen = flowOf(emptyList(), listOf(1, 2), listOf(2, 1), emptyList()).firstFilled().toList()
        assertEquals(listOf(emptyList(), listOf(1, 2)), seen)
    }

    @Test fun categories_gardentLeurPlace_nouvellesALaFin() {
        assertEquals(listOf("b", "a", "z"), keepOrder(listOf("b", "a"), listOf("z", "a", "b")) { it })
        assertEquals(listOf("a"), keepOrder(listOf("b", "a"), listOf("a")) { it })
    }
}

class MenuEntriesTest {
    @Test fun menu_coupeLesFamillesEnPetitsGroupes() {
        val chips = (1..14).map { CategoryChip("g$it", "g$it", 1, isGenre = true) }
        val e = menuEntries(listOf("g1" to chips.take(10), null to chips.drop(10)), 6)
        assertEquals(listOf(true, false, false, false), e.map { it.title != null })
        assertEquals(listOf(6, 4), e.filter { it.title == null }.take(2).map { it.chips!!.size })
        assertEquals(14, e.sumOf { it.chips?.size ?: 0 })
        assertEquals(e.size, e.map { it.key }.toSet().size)
    }
}
