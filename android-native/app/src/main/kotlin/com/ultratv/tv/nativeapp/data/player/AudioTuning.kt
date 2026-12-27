package com.ultratv.tv.nativeapp.data.player

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** « Voix plus fortes » : les dialogues montés sans monter le reste. */
enum class VoiceBoost { OFF, LIGHT, STRONG }

/**
 * Décalage du son (synchro des lèvres), logique pure. Valeur POSITIVE : le son arrive plus tard ;
 * négative : plus tôt. Films et séries : ±500 ms. Direct : de −5 s à +15 s, car certains fournisseurs sont décalés de
 * plusieurs secondes. Pas de 50 ms jusqu'à 500 ms, de 100 ms jusqu'à 2 s, de 500 ms au-delà.
 *
 * Limites du direct : le lecteur doit tenir en mémoire tampon autant de secondes que le décalage.
 *  - son plus tard : un seul chargement d'à peu près cette durée (le délai de reconnexion en tient compte) ;
 *  - son plus tôt : l'image reste fixe cette durée au départ ; à 10 s elle serait prise pour un gel, et l'image en
 *    attente ne tiendrait pas dans le tampon d'une petite box.
 * La réserve à télécharger suit le décalage : voir DelayLoadControl.
 */
object AudioDelay {
    const val STEP_MS = 50
    const val MAX_MS = 500
    const val LIVE_MIN_MS = -5_000
    const val LIVE_MAX_MS = 15_000

    fun clamp(ms: Int, live: Boolean = false): Int = if (live) ms.coerceIn(LIVE_MIN_MS, LIVE_MAX_MS) else ms.coerceIn(-MAX_MS, MAX_MS)

    /** [step] crans vers le + (positif) ou le − ; le pas grandit en s'éloignant de zéro et rétrécit au retour. */
    fun step(ms: Int, step: Int, live: Boolean = false): Int {
        var v = ms
        repeat(kotlin.math.abs(step)) {
            val up = step > 0
            val away = if (up) v >= 0 else v <= 0
            val a = kotlin.math.abs(v)
            val size = when {
                if (away) a >= 2_000 else a > 2_000 -> 500
                if (away) a >= 500 else a > 500 -> 100
                else -> STEP_MS
            }
            v = clamp(v + if (up) size else -size, live)
        }
        return v
    }

    /** Au-delà d'une seconde, en secondes : « +2.5 s » se lit mieux que « +2500 ms ». */
    fun label(ms: Int): String {
        val a = kotlin.math.abs(ms)
        val n = if (a < 1_000) "$a ms" else "${a / 1_000}${if (a % 1_000 == 0) "" else ".${a % 1_000 / 100}"} s"
        return (if (ms > 0) "+" else if (ms < 0) "−" else "") + n
    }
}

/**
 * Réglages du son de l'appareil, gardés d'une lecture à l'autre (direct, films, séries, aperçu). En direct le décalage est
 * propre à la chaîne ; une chaîne jamais réglée suit le réglage général, qui reste celui des films et séries.
 */
@Singleton
class AudioTuning @Inject constructor(@ApplicationContext ctx: Context) {
    data class Values(val delayMs: Int = 0, val voice: VoiceBoost = VoiceBoost.OFF)

    private val sp = ctx.getSharedPreferences("audio_tuning", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Values> = _state.asStateFlow()
    private val _revision = MutableStateFlow(0)
    /** Change à chaque réglage, y compris celui d'une chaîne (que [state] ne montre pas) : l'écran se redessine. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun read() = Values(
        delayMs = AudioDelay.clamp(sp.getInt("delay_ms", 0)),
        voice = VoiceBoost.entries.firstOrNull { it.name == sp.getString("voice", null) } ?: VoiceBoost.OFF,
    )

    /** La clé de chaîne peut contenir une adresse ou un identifiant : seule son empreinte est écrite. */
    // « live_delay_ » (1.5.80) abandonné : ces valeurs ont été choisies pendant que le réglage figeait l'image.
    private fun channelPref(channelKey: String): String = "live_delay2_" +
        java.security.MessageDigest.getInstance("SHA-256").digest(channelKey.toByteArray())
            .take(16).joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }

    /** Réglages à appliquer ; [channelKey] = chaîne en direct, null pour un film ou une série. */
    fun values(channelKey: String?): Values {
        val general = _state.value
        val name = channelKey?.let(::channelPref)?.takeIf { sp.contains(it) } ?: return general
        return general.copy(delayMs = AudioDelay.clamp(sp.getInt(name, 0), live = true))
    }

    fun setDelayMs(v: Int, channelKey: String? = null) {
        if (channelKey == null) sp.edit().putInt("delay_ms", AudioDelay.clamp(v)).apply()
        else sp.edit().putInt(channelPref(channelKey), AudioDelay.clamp(v, live = true)).apply()
        changed()
    }

    fun setVoice(v: VoiceBoost) { sp.edit().putString("voice", v.name).apply(); changed() }

    private fun changed() { _state.value = read(); _revision.value++ }
}
