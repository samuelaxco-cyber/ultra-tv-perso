package com.ultratv.tv.nativeapp.ui.player.engine

import android.view.View

/** Mise à l'échelle sur le fil de l'interface ; les autres modes rétablissent la taille originale. */
internal fun applyVlcViewZoom(view: View, mode: AspectMode) {
    val scale = if (mode == AspectMode.ZOOM) 1.2f else 1f
    view.scaleX = scale
    view.scaleY = scale
}
