package com.ultratv.tv.nativeapp.ui.player.engine

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class VlcViewZoomTest {
    @Test fun zoomRogneLesBandesInclusesEtLesAutresModesRetablissentLaVue() {
        val view = View(RuntimeEnvironment.getApplication())
        applyVlcViewZoom(view, AspectMode.ZOOM)
        assertEquals(1.2f, view.scaleX, 0.001f)
        assertEquals(1.2f, view.scaleY, 0.001f)
        for (mode in AspectMode.entries.filter { it != AspectMode.ZOOM }) {
            applyVlcViewZoom(view, mode)
            assertEquals(1f, view.scaleX, 0.001f)
            assertEquals(1f, view.scaleY, 0.001f)
        }
    }
}
