package com.ultratv.tv.nativeapp.data.repo

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FlowSettleTest {
    @Test fun `une rafale ne donne qu'une valeur, la derniere`() = runTest {
        val out = flow {
            for (i in 1..17) { emit(i); delay(10) }
            delay(5_000)
        }.settle(200, 700).map { it to currentTime }.toList()
        // Dernière valeur à 160 ms, puis 200 ms de silence.
        assertEquals(listOf(17 to 360L), out)
    }

    @Test fun `un flux continu est emis au plus tard a maxMs`() = runTest {
        val out = flow {
            for (i in 0..19) { emit(i); delay(100) }
        }.settle(200, 700).map { it to currentTime }.toList()
        assertEquals(700L, out.first().second)
        assertEquals(19, out.last().first)
        assertEquals(true, out.zipWithNext().all { (a, b) -> b.second - a.second <= 800L })
    }

    @Test fun `la valeur finale n'est jamais perdue`() = runTest {
        val out = flow { emit(1); delay(1_000); emit(2); delay(1_000); emit(3); delay(1_000) }.settle(200, 700).toList()
        assertEquals(listOf(1, 2, 3), out)
    }

    @Test fun `source terminee - la valeur en attente sort aussitot`() = runTest {
        val out = flow { emit(1); emit(2) }.settle(200, 700).map { it to currentTime }.toList()
        assertEquals(listOf(2 to 0L), out)
    }

    @Test fun `source vide`() = runTest {
        assertEquals(emptyList<Int>(), flow<Int> {}.settle(200, 700).toList())
    }

    @Test fun `une valeur nulle est une valeur`() = runTest {
        assertEquals(listOf<Int?>(null), flow<Int?> { emit(null) }.settle(200, 700).toList())
    }

    @Test fun `l'erreur de la source est propagee`() = runTest {
        val r = runCatching { flow<Int> { emit(1); delay(10); error("panne") }.settle(200, 700).toList() }
        assertEquals("panne", r.exceptionOrNull()?.message)
    }

    @Test fun `l'aval qui s'arrete annule la source`() = runTest {
        val out = flow { var i = 0; while (true) { emit(i++); delay(1_000) } }.settle(200, 700).take(2).toList()
        assertEquals(listOf(0, 1), out)
    }
}
