package com.ultratv.tv.nativeapp.perf

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.ultratv.tv.nativeapp.RemoteLog

/**
 * Appli figée (image affichée, télécommande sans effet, seul le bouton Accueil répond) : le fil principal est bloqué et
 * rien n'est journalisé, ni même envoyé à la fermeture (onStop passe par ce fil). Un fil de garde vérifie chaque seconde
 * que le fil principal répond ; bloqué depuis [FIRST_MS], puis [SECOND_MS], il envoie aussitôt la pile du fil principal
 * (où il est coincé) et celle des fils du lecteur, sans aucune donnée personnelle.
 */
object MainThreadWatchdog {
    private const val FIRST_MS = 5_000L
    private const val SECOND_MS = 20_000L
    private const val TICK_MS = 1_000L

    @Volatile private var lastBeat = SystemClock.uptimeMillis()
    @Volatile private var started = false

    fun start() {
        if (started || "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return
        started = true
        val main = Handler(Looper.getMainLooper())
        val beat = object : Runnable {
            override fun run() { lastBeat = SystemClock.uptimeMillis(); main.postDelayed(this, TICK_MS) }
        }
        main.post(beat)
        Thread({
            var reported = 0
            while (true) {
                try { Thread.sleep(TICK_MS) } catch (_: InterruptedException) { return@Thread }
                val blocked = SystemClock.uptimeMillis() - lastBeat
                when {
                    blocked < FIRST_MS -> reported = 0
                    reported == 0 -> { report(blocked); reported = 1 }
                    reported == 1 && blocked >= SECOND_MS -> { report(blocked); reported = 2 }
                }
            }
        }, "utv-main-watchdog").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }.start()
    }

    private fun report(blockedMs: Long) {
        runCatching {
            val mainThread = Looper.getMainLooper().thread
            val sb = StringBuilder("main thread blocked ${blockedMs}ms state=${mainThread.state} | main: ")
            sb.append(stack(mainThread.stackTrace, 30))
            // Fils du lecteur (VLC, ExoPlayer) : un interblocage avec le fil principal se lit des deux côtés.
            Thread.getAllStackTraces().entries
                .filter { (t, _) -> t !== mainThread && t.name.let { n -> n.contains("ExoPlayer", true) || n.contains("vlc", true) || n.contains("Playback", true) } }
                .take(4)
                .forEach { (t, st) -> sb.append(" | ").append(t.name).append(" [").append(t.state).append("]: ").append(stack(st, 12)) }
            RemoteLog.error("hang", sb.toString().take(3_900))
            RemoteLog.flushNow()
        }
    }

    private fun stack(st: Array<StackTraceElement>, max: Int) =
        st.take(max).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
}
