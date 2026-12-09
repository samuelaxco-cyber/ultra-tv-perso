package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Context
import android.util.AttributeSet
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** Conserve le format demandé, même lorsque Media3 reçoit de nouvelles dimensions vidéo. */
@UnstableApi
open class AspectPlayerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : PlayerView(context, attrs) {
    private var forcedRatio: Float? = null
    private var sourceRatio: Float = 0f

    override fun onContentAspectRatioChanged(contentFrame: AspectRatioFrameLayout?, aspectRatio: Float) {
        sourceRatio = aspectRatio
        super.onContentAspectRatioChanged(contentFrame, forcedRatio ?: aspectRatio)
    }

    fun applyAspect(mode: AspectMode) {
        val spec = AspectPolicy.forMode(mode)
        forcedRatio = spec.ratio
        resizeMode = spec.resizeMode
        // Même si la vidéo et l'écran sont tous deux en 16:9, les bandes noires peuvent être encodées dans l'image.
        // Le zoom Media3 seul ne change alors rien : agrandir la surface pour rogner ces bandes.
        videoSurfaceView?.apply { scaleX = spec.videoScale; scaleY = spec.videoScale }
        findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
            ?.setAspectRatio(forcedRatio ?: sourceRatio)
    }
}

@UnstableApi
object AspectPolicy {
    data class Spec(val resizeMode: Int, val ratio: Float?, val videoScale: Float = 1f)
    fun forMode(mode: AspectMode): Spec = when (mode) {
        AspectMode.FIT -> Spec(AspectRatioFrameLayout.RESIZE_MODE_FIT, null)
        AspectMode.FILL -> Spec(AspectRatioFrameLayout.RESIZE_MODE_FILL, null)
        AspectMode.ZOOM -> Spec(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, null, videoScale = 1.2f)
        AspectMode.R16_9 -> Spec(AspectRatioFrameLayout.RESIZE_MODE_FIT, 16f / 9f)
        AspectMode.R4_3 -> Spec(AspectRatioFrameLayout.RESIZE_MODE_FIT, 4f / 3f)
    }
}
