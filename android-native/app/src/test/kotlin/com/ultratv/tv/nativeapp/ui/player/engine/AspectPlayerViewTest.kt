package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Context
import android.view.View
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AspectPlayerViewTest {
    private class TestView(ctx: Context) : AspectPlayerView(ctx) {
        val frame get() = findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)!!
        fun sourceRatio(ratio: Float) = onContentAspectRatioChanged(frame, ratio)
        fun measureFrame(): Pair<Int, Int> {
            frame.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
            return frame.measuredWidth to frame.measuredHeight
        }
    }

    @Test fun forcedRatioSurvivesVideoSizeChangeAndFitRestoresSource() {
        val view = TestView(RuntimeEnvironment.getApplication())
        view.sourceRatio(16f / 9f)
        view.applyAspect(AspectMode.R4_3)
        assertEquals(1440 to 1080, view.measureFrame())
        view.sourceRatio(16f / 9f)
        assertEquals(1440 to 1080, view.measureFrame())
        view.applyAspect(AspectMode.FIT)
        assertEquals(1920 to 1080, view.measureFrame())
    }

    @Test fun fitFillAndZoomResizeA43SourceOn169Screen() {
        val view = TestView(RuntimeEnvironment.getApplication())
        view.sourceRatio(4f / 3f)
        view.applyAspect(AspectMode.FIT)
        assertEquals(1440 to 1080, view.measureFrame())
        view.applyAspect(AspectMode.FILL)
        assertEquals(1920 to 1080, view.measureFrame())
        view.applyAspect(AspectMode.ZOOM)
        assertEquals(1920 to 1440, view.measureFrame())
        view.applyAspect(AspectMode.FIT)
        assertEquals(1440 to 1080, view.measureFrame())
    }

    @Test fun zoomAgranditAussiUnSignal169AvecBandesEtLesAutresModesReinitialisent() {
        val view = TestView(RuntimeEnvironment.getApplication())
        view.sourceRatio(16f / 9f)
        val surface = view.videoSurfaceView!!
        view.applyAspect(AspectMode.ZOOM)
        assertEquals(1.2f, surface.scaleX, 0.001f)
        assertEquals(1.2f, surface.scaleY, 0.001f)
        view.applyAspect(AspectMode.FIT)
        assertEquals(1f, surface.scaleX, 0.001f)
        assertEquals(1f, surface.scaleY, 0.001f)
    }

    /** « Sonnet » : 3840x1608 déclaré 16:9 par le conteneur -> 2,39:1 gardé ; l'anamorphose SD / HDV reste appliquée. */
    @Test fun declaredPixelRatioIgnoredOnWideFrames() {
        assertEquals(3840f / 1608f, AspectPolicy.sourceRatio(3840, 1608, (16f / 9f) / (3840f / 1608f)), 1e-4f)
        assertEquals(1920f / 1080f, AspectPolicy.sourceRatio(1920, 1080, 1f), 1e-4f)
        assertEquals(16f / 9f, AspectPolicy.sourceRatio(720, 576, (16f / 9f) / (720f / 576f)), 1e-3f)
        assertEquals(16f / 9f, AspectPolicy.sourceRatio(1440, 1080, 4f / 3f), 1e-3f)
        assertEquals(0f, AspectPolicy.sourceRatio(0, 0, 1f), 0f)
    }
}
