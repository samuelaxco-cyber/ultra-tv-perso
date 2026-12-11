package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Context

/**
 * Confiance en la copie d'écran d'une SurfaceView (PixelCopy) sur CET appareil. Sur Fire TV / box, la vidéo matérielle passe parfois
 * par un plan d'affichage que la copie ne voit pas : elle revient noire alors que l'image s'affiche. Une copie noire ne prouve donc
 * « image noire » que si, sur cet appareil, la copie a déjà rendu une image NON noire du même genre (SDR ou HDR / Dolby Vision :
 * deux chemins d'affichage différents). Mémorisé ; une copie noire non fiable est seulement journalisée.
 */
object FrameCopyTrust {
    const val SDR = "sdr"
    const val HDR = "hdr"
    private const val PREFS = "ultra_framecopy"
    private val loggedBlack = HashSet<String>()

    fun trusted(ctx: Context, kind: String): Boolean =
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(kind, false) }.getOrDefault(false)

    /** La copie vient de montrer une vraie image de ce genre : une copie noire ultérieure sera crue. */
    fun proved(ctx: Context, kind: String) {
        if (trusted(ctx, kind)) return
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(kind, true).apply() }
        com.ultratv.tv.nativeapp.RemoteLog.warn("play", "framecopy trusted kind=$kind (la copie d'écran a montré une vraie image)")
    }

    /** Copie noire sans preuve de fiabilité : ignorée, journalisée une fois par genre et par séance. */
    fun blackUntrusted(kind: String) {
        if (synchronized(loggedBlack) { loggedBlack.add(kind) })
            com.ultratv.tv.nativeapp.RemoteLog.warn("play", "framecopy black but untrusted kind=$kind (aucune image réelle encore vue par la copie : pas de conclusion)")
    }
}
