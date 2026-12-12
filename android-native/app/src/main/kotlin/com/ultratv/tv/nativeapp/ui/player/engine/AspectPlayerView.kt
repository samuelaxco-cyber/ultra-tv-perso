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
        val vs = player?.videoSize
        sourceRatio = if (vs != null && vs.width > 0 && vs.height > 0) AspectPolicy.sourceRatio(vs.width, vs.height, vs.pixelWidthHeightRatio) else aspectRatio
        if (vs != null && vs.width > 0 && kotlin.math.abs(vs.pixelWidthHeightRatio - 1f) > 0.01f)
            com.ultratv.tv.nativeapp.RemoteLog.warn("play", "aspect source ${vs.width}x${vs.height} par=${vs.pixelWidthHeightRatio} media3=$aspectRatio used=$sourceRatio")
        val aspectRatio = sourceRatio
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
    /**
     * Format de l'image à afficher. Media3 applique le rapport de pixel (« par ») déclaré par le conteneur. Constat
     * (12 déc., film « Sonnet », 3840x1608 HEVC HDR10) : « Ajuster » et « Remplir » donnaient la même image plein écran,
     * signe d'un format déclaré 16:9 sur une image 2,39:1 (taille d'affichage MKV mal remplie). Une image d'au moins
     * 1920 de large a toujours des pixels carrés en pratique (l'anamorphose réelle : DVD 720 de large, HDV 1440) : le
     * rapport déclaré y est ignoré. En dessous, il est appliqué comme le fait Media3.
     */
    fun sourceRatio(width: Int, height: Int, pixelRatio: Float): Float {
        if (width <= 0 || height <= 0) return 0f
        val par = if (width >= 1920 || pixelRatio <= 0f) 1f else pixelRatio
        return width * par / height
    }

    data class Spec(val resizeMode: Int, val ratio: Float?, val videoScale: Float = 1f)
    fun forMode(mode: AspectMode): Spec = when (mode) {
        AspectMode.FIT -> Spec(AspectRatioFrameLayout.RESIZE_MODE_FIT, null)
        AspectMode.FILL -> Spec(AspectRatioFrameLayout.RESIZE_MODE_FILL, null)
        AspectMode.ZOOM -> Spec(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, null, videoScale = 1.2f)
        AspectMode.R16_9 -> Spec(AspectRatioFrameLayout.RESIZE_MODE_FIT, 16f / 9f)
        AspectMode.R4_3 -> Spec(AspectRatioFrameLayout.RESIZE_MODE_FIT, 4f / 3f)
    }
}
