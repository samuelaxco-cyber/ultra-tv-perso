package com.ultratv.tv.nativeapp.ui.detail

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseDateTest {
    @Test fun dateComplete_dansLaLangue() {
        assertEquals("15 mars 2024", fullDate("2024-03-15", Locale.FRANCE))
        assertEquals("March 15, 2024", fullDate("2024-03-15T00:00:00Z", Locale.US))
    }

    @Test fun anneeSeuleOuValeurFausse_rienAAfficher() {
        for (raw in listOf(null, "", "2024", "0000-00-00", "2024-13-40", "N/A")) assertNull(fullDate(raw, Locale.FRANCE))
    }
}
