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
 * négative : plus tôt. Pas de 50 ms, borné à ±500 ms.
 */
object AudioDelay {
    const val STEP_MS = 50
    const val MAX_MS = 500

    fun clamp(ms: Int): Int = ms.coerceIn(-MAX_MS, MAX_MS)
    fun step(ms: Int, step: Int): Int = clamp(ms + step * STEP_MS)
    fun label(ms: Int): String = (if (ms > 0) "+" else if (ms < 0) "−" else "") + "${kotlin.math.abs(ms)} ms"
}

/** Réglages du son de l'appareil, gardés d'une lecture à l'autre (direct, films, séries, aperçu). */
@Singleton
class AudioTuning @Inject constructor(@ApplicationContext ctx: Context) {
    data class Values(val delayMs: Int = 0, val voice: VoiceBoost = VoiceBoost.OFF)

    private val sp = ctx.getSharedPreferences("audio_tuning", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Values> = _state.asStateFlow()

    private fun read() = Values(
        delayMs = AudioDelay.clamp(sp.getInt("delay_ms", 0)),
        voice = VoiceBoost.entries.firstOrNull { it.name == sp.getString("voice", null) } ?: VoiceBoost.OFF,
    )

    fun setDelayMs(v: Int) { sp.edit().putInt("delay_ms", AudioDelay.clamp(v)).apply(); _state.value = read() }
    fun setVoice(v: VoiceBoost) { sp.edit().putString("voice", v.name).apply(); _state.value = read() }
}
