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
