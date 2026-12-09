package com.ultratv.tv.nativeapp.ui.player.engine

/** Déduit seulement les familles de codecs connues ; les autres restent indéterminées. */
internal object DecoderIdentity {
    fun hardware(name: String?): Boolean? {
        val n = name?.lowercase(java.util.Locale.ROOT) ?: return null
        return when {
            n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.startsWith("c2.google.") -> false
            n.startsWith("omx.mtk.") || n.startsWith("c2.mtk.") || n.startsWith("omx.qcom.") ||
                n.startsWith("c2.qti.") || n.startsWith("omx.amlogic.") -> true
            else -> null
        }
    }
}
