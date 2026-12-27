package com.ultratv.tv.nativeapp.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StallSummaryTest {
    @Test fun `hauts de pile et cadres de l'appli les plus frequents`() {
        val a = listOf("Paint.measure:1", "Text.layout:2", "*HomeScreen.Section:10", "*HomeScreen.HomeTvContent:20")
        val b = listOf("Paint.measure:1", "*HomeScreen.HomeTvContent:20")
        val c = listOf("*Titles.clean:5", "*Titles.clean:5")
        assertEquals(
            "stall stack 900ms n=3 | top: Paint.measure:1 x2, Titles.clean:5 x1" +
                " | app: HomeScreen.HomeTvContent:20 x2, HomeScreen.Section:10 x1, Titles.clean:5 x1",
            StallSummary.of(listOf(a, b, c), 900),
        )
    }

    @Test fun `trois hauts et cinq cadres au plus`() {
        val samples = (1..8).map { listOf("*A.m$it:$it") }
        val line = StallSummary.of(samples, 700)
        assertEquals("stall stack 700ms n=8 | top: A.m1:1 x1, A.m2:2 x1, A.m3:3 x1 | app: A.m1:1 x1, A.m2:2 x1, A.m3:3 x1, A.m4:4 x1, A.m5:5 x1", line)
    }

    @Test fun `sans cadre de l'appli`() {
        assertEquals("stall stack 800ms n=1 | top: Looper.loop:1 x1 | app: -", StallSummary.of(listOf(listOf("Looper.loop:1")), 800))
    }

    @Test fun `longueur limitee`() {
        val long = "x".repeat(900)
        assertTrue(StallSummary.of(listOf(listOf("*$long.a:1", "*$long.b:2")), 700).length <= 1_500)
    }
}
