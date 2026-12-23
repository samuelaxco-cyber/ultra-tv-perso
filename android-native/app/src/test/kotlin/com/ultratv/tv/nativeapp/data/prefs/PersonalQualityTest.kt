package com.ultratv.tv.nativeapp.data.prefs

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonalQualityTest {
    private val quality = stringPreferencesKey("video_quality")
    private val height = stringPreferencesKey("max_video_height")

    @Test fun activatesOnceAndRespectsSubsequentUserChanges() {
        val p = mutablePreferencesOf(quality to "max", height to "720")
        UserPreferencesStore.applyPersonalQuality(p, "AFTMM")
        assertEquals("auto", p[quality])
        assertEquals("2160", p[height])
        p[quality] = "max"; p[height] = "1080"
        UserPreferencesStore.applyPersonalQuality(p, "AFTMM")
        assertEquals("max", p[quality])
        assertEquals("1080", p[height])
    }

    @Test fun leavesOtherDevicesAlone() {
        val p = mutablePreferencesOf()
        UserPreferencesStore.applyPersonalQuality(p, "other")
        assertNull(p[quality])
        assertNull(p[height])
    }

    @Test
    fun revenirEnAutomatique_gardeLa4KSurLeFireStick() {
        org.junit.Assert.assertEquals("2160", UserPreferencesStore.automaticMaxHeight("AFTMM"))
        org.junit.Assert.assertEquals("auto", UserPreferencesStore.automaticMaxHeight("SM-S928W"))
    }
}
