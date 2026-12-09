package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Context

/**
 * Direct figé en décodage matériel (Fire Stick AFTMM : l'image gèle, le logiciel lit bien ; films et séries en matériel
 * fonctionnent). Au premier gel d'images d'un direct en matériel, réglage « auto », l'appareil passe le DIRECT en
 * logiciel et s'en souvient POUR CETTE VERSION : chaque nouvelle version réessaie le matériel (et journalise le gel
 * s'il revient), pour qu'une correction du matériel soit reprise d'elle-même. Films et séries restent en matériel ; un
 * décodeur choisi à la main est respecté (« Auto » choisi à la main laisse l'appli décider).
 */
object LiveHardwareFreeze {
    private const val PREFS = "live_decoder"
    private const val KEY = "hw_freeze_version"

    fun knownBad(ctx: Context, versionCode: Int = com.ultratv.tv.nativeapp.BuildConfig.VERSION_CODE): Boolean =
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, -1) == versionCode }.getOrDefault(false)

    fun remember(ctx: Context, versionCode: Int = com.ultratv.tv.nativeapp.BuildConfig.VERSION_CODE) {
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, versionCode).apply() }
    }

    /** Gel d'images d'un direct : passer en logiciel ? */
    fun shouldSwitch(isLive: Boolean, preference: DecoderMode, manual: Boolean, current: Combo, protectedStream: Boolean): Boolean =
        isLive && preference == DecoderMode.AUTO && !manual && !protectedStream && current.decoder != DecoderMode.SOFTWARE

    /** Combinaison de départ d'un direct quand le matériel a déjà gelé sur cet appareil. */
    fun initial(isLive: Boolean, preference: DecoderMode, knownBad: Boolean, c: Combo, protectedStream: Boolean): Combo =
        if (isLive && preference == DecoderMode.AUTO && knownBad && !protectedStream && c.decoder != DecoderMode.SOFTWARE) c.copy(decoder = DecoderMode.SOFTWARE) else c
}
