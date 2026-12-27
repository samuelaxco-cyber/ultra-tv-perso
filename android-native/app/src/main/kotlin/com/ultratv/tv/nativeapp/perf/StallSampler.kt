package com.ultratv.tv.nativeapp.perf

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.ultratv.tv.nativeapp.RemoteLog

/**
 * Blocages courts du démarrage (0,7 à 1,7 s, sous le seuil de [MainThreadWatchdog]) : pendant les [WINDOW_MS] premières
 * secondes du processus, la pile du fil principal est échantillonnée quand il ne répond plus, puis résumée. Ensuite le fil
 * de mesure se termine et le battement s'arrête. Noms de classes et de méthodes seulement, aucune donnée personnelle.
 */
object StallSampler {
    private const val WINDOW_MS = 90_000L
    private const val BEAT_MS = 100L
    private const val CHECK_MS = 150L
    private const val BLOCKED_MS = 400L
    private const val REPORT_MS = 700L
    private const val MAX_SAMPLES = 12
    private const val MAX_LINES = 5
    private const val MAX_FRAMES = 200
    private const val APP_PACKAGE = "com.ultratv."

    @Volatile private var lastBeat = 0L
    @Volatile private var started = false
    @Volatile private var done = false

    fun start() {
        if (started || "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return
        started = true
        val main = Handler(Looper.getMainLooper())
        val mainThread = Looper.getMainLooper().thread
        lastBeat = SystemClock.uptimeMillis()
        val end = lastBeat + WINDOW_MS
        val beat = object : Runnable {
            override fun run() {
                lastBeat = SystemClock.uptimeMillis()
                if (!done && lastBeat < end) main.postDelayed(this, BEAT_MS)
            }
        }
        main.post(beat)
        Thread({
            val samples = ArrayList<List<String>>()
            var since = 0L   // dernier battement avant le blocage en cours ; 0 = aucun
            var lines = 0
            while (lines < MAX_LINES) {
                try { Thread.sleep(CHECK_MS) } catch (_: InterruptedException) { break }
                val now = SystemClock.uptimeMillis()
                val beatAt = lastBeat
                if (since != 0L && beatAt != since) {
                    val blocked = beatAt - since
                    if (blocked >= REPORT_MS && samples.isNotEmpty()) {
                        runCatching { RemoteLog.warn("perf", StallSummary.of(samples, blocked)) }
                        lines++
                    }
                    samples.clear()
                    since = 0L
                }
                // Un blocage commencé avant la fin de la fenêtre est suivi jusqu'au bout.
                if (since == 0L && now >= end) break
                if (now - beatAt >= BLOCKED_MS && samples.size < MAX_SAMPLES) {
                    since = beatAt
                    samples.add(frames(mainThread.stackTrace))
                }
            }
            done = true
        }, "utv-stall-sampler").apply { isDaemon = true }.start()
    }

    private fun frames(st: Array<StackTraceElement>): List<String> = st.take(MAX_FRAMES).map {
        val mark = if (it.className.startsWith(APP_PACKAGE)) StallSummary.APP_MARK else ""
        "$mark${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
    }
}

/** Résumé d'un blocage à partir des piles échantillonnées (haut de pile en premier). */
object StallSummary {
    /** Préfixe d'un cadre de l'appli (retiré du texte). */
    const val APP_MARK = "*"
    private const val MAX_CHARS = 1_500
    private const val TOPS = 3
    private const val APP_FRAMES = 5

    fun of(samples: List<List<String>>, blockedMs: Long): String {
        val tops = samples.mapNotNull { it.firstOrNull()?.removePrefix(APP_MARK) }
        // Un cadre de l'appli compte une fois par échantillon (récursion, recomposition imbriquée).
        val app = samples.flatMap { s -> s.filter { it.startsWith(APP_MARK) }.map { it.removePrefix(APP_MARK) }.distinct() }
        return "stall stack ${blockedMs}ms n=${samples.size} | top: ${most(tops, TOPS)} | app: ${most(app, APP_FRAMES)}".take(MAX_CHARS)
    }

    /** Les [max] éléments les plus fréquents avec leur compte ; à égalité, le premier vu. */
    private fun most(items: List<String>, max: Int): String =
        items.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(max)
            .joinToString(", ") { "${it.key} x${it.value}" }.ifEmpty { "-" }
}
