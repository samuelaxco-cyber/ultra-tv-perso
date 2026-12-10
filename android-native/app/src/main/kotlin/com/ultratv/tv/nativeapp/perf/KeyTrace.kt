package com.ultratv.tv.nativeapp.perf

import com.ultratv.tv.nativeapp.RemoteLog

/**
 * Télécommande sans effet (image affichée, seul le bouton Accueil répond, fil principal libre) : pour les premières
 * touches de chaque lancement, on journalise où va la touche — traitée ou non, fenêtre de l'appli au premier plan ou
 * pas, vue qui a le focus, écran du lecteur ouvert. Aucune donnée personnelle. Envoi immédiat par paquets.
 */
object KeyTrace {
    private const val MAX = 30
    private const val FLUSH_EVERY = 6
    @Volatile private var count = 0

    fun key(keyCode: Int, down: Boolean, handled: Boolean, windowFocus: Boolean, focusView: String?, playerShown: Boolean) {
        if (count >= MAX) return
        val n = ++count
        RemoteLog.warn("keys", "trace#$n code=$keyCode ${if (down) "down" else "up"} handled=$handled winFocus=$windowFocus focus=${focusView ?: "none"} player=$playerShown")
        if (n % FLUSH_EVERY == 0 || n == MAX || keyCode == android.view.KeyEvent.KEYCODE_BACK) RemoteLog.flushNow()
    }

    /** Nouveau moteur de lecture (Exo / VLC) : les touches suivantes sont de nouveau tracées (20 de plus). */
    @Volatile private var rearms = 0
    fun rearm(reason: String) {
        if (count < MAX || rearms >= 5) return
        rearms++
        count = MAX - 20
        RemoteLog.warn("keys", "trace rearmed: $reason")
    }

    /** Vue vidéo native (surface, LibVLC) : jamais destinataire des touches de la télécommande. */
    fun isVideoView(v: android.view.View): Boolean =
        v is android.view.SurfaceView || v is android.view.TextureView || v.javaClass.name.startsWith("org.videolan.") ||
            (v.javaClass.simpleName != "AndroidComposeView" && generateSequence(v.parent) { it.parent }.any { it.javaClass.name.startsWith("org.videolan.") })

    fun windowFocus(has: Boolean, playerShown: Boolean) {
        if (count >= MAX) return
        RemoteLog.warn("keys", "window focus=$has player=$playerShown")
        if (!has) RemoteLog.flushNow()
    }
}
