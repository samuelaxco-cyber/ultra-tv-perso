package com.ultratv.tv.nativeapp.tvbutton

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.ultratv.tv.nativeapp.RemoteLog
import java.lang.ref.WeakReference

/**
 * Bouton « Direct » (icône de télé) de la télécommande Fire TV → guide d'Ultra TV (1.5.41).
 *
 * Fire OS garde ce bouton pour lui (onglet Direct d'Amazon) : il n'arrive jamais à l'appli. Le seul moyen de le reprendre est un
 * service d'accessibilité qui filtre les touches, comme les applis de réassignation de boutons. Il ne lit AUCUN contenu d'écran
 * et ne retient aucune touche : il ne garde que ce bouton (et la touche Guide), laisse passer tout le reste.
 * Appli au premier plan : la touche Guide est rejouée dans l'appli (lecteur : guide par-dessus l'image ; ailleurs : écran Guide).
 * Appli fermée ou en arrière-plan : l'appli s'ouvre sur `ultratv://guide`.
 */
object TvButton {
    /** KEYCODE_TV (170) et KEYCODE_GUIDE (172) ; d'autres codes s'ajoutent ici quand le journal montre ce qu'envoie le bouton. */
    val CODES = setOf(KeyEvent.KEYCODE_TV, KeyEvent.KEYCODE_GUIDE)

    /** Activité principale au premier plan (null sinon). */
    @Volatile var foreground: WeakReference<android.app.Activity>? = null

    private var lastOpenMs = 0L

    fun open(ctx: Context) {
        val now = SystemClock.uptimeMillis()
        if (now - lastOpenMs < 600) return   // un seul appui, même si la télécommande répète
        lastOpenMs = now
        val act = foreground?.get()
        if (act != null && !act.isFinishing) {
            RemoteLog.info("keys", "tv button -> guide (in app)")
            act.runOnUiThread {
                val t = SystemClock.uptimeMillis()
                act.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_GUIDE, 0))
                act.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_GUIDE, 0))
            }
        } else {
            RemoteLog.info("keys", "tv button -> guide (launch)")
            runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("ultratv://guide")).setPackage(ctx.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }.onFailure { RemoteLog.warn("keys", "tv button launch failed: ${it.javaClass.simpleName}") }
        }
    }

    /** Le service est-il activé dans les réglages d'accessibilité du système ? */
    fun enabled(ctx: Context): Boolean {
        val me = ComponentName(ctx, TvButtonService::class.java)
        val list = android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return list.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    /** Ouvre les réglages d'accessibilité du système (sinon les réglages généraux). */
    fun openSystemSettings(ctx: Context) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(flags)) }
            .recoverCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(flags)) }
    }

    /**
     * Codes inconnus (ni flèches, ni chiffres, ni lettres) : notés une fois chacun, code et code matériel seulement, pour
     * savoir ce qu'envoie le bouton si ce n'est ni 170 ni 172. Jamais de texte.
     */
    private val noted = HashSet<Int>()
    fun noteUnknown(e: KeyEvent) {
        if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount != 0) return
        val c = e.keyCode
        if (c in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 || c in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z || c in COMMON) return
        if (noted.add(c * 10_000 + (e.scanCode and 0x1FFF))) RemoteLog.warn("keys", "tv service key code=$c scan=${e.scanCode}")
    }
    private val COMMON = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
    )
}

/** Service d'accessibilité : filtre des touches seulement (voir [TvButton]). */
class TvButtonService : AccessibilityService() {
    override fun onServiceConnected() { RemoteLog.info("keys", "tv service connected") }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode !in TvButton.CODES) { runCatching { TvButton.noteUnknown(event) }; return false }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) TvButton.open(applicationContext)
        return true   // appui et relâchement avalés : l'onglet Direct d'Amazon ne s'ouvre plus
    }
}
