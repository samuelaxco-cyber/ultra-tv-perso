package com.ultratv.tv.nativeapp.ui.player.engine

import android.content.Context

/**
 * Sortie HDR (pur, testé). Une TextureView est composée par le GPU en SDR : un flux HDR10 / HLG / Dolby Vision y paraît
 * terne. Sur un écran HDR, il faut une SurfaceView (couche matérielle) pour que l'image soit envoyée en HDR.
 */
object HdrOutput {
    // Valeurs de C.COLOR_TRANSFER_ST2084 / C.COLOR_TRANSFER_HLG (Media3), recopiées pour garder cette logique sans dépendance.
    const val TRANSFER_ST2084 = 6
    const val TRANSFER_HLG = 7
    const val MIME_DOLBY_VISION = "video/dolby-vision"

    /** « hdr10 », « hlg » ou « dv » ; null = contenu SDR (ou inconnu). */
    fun contentKind(colorTransfer: Int?, mime: String?): String? = when {
        mime.equals(MIME_DOLBY_VISION, ignoreCase = true) -> "dv"
        colorTransfer == TRANSFER_ST2084 -> "hdr10"
        colorTransfer == TRANSFER_HLG -> "hlg"
        else -> null
    }

    fun isHdrContent(colorTransfer: Int?, mime: String?): Boolean = contentKind(colorTransfer, mime) != null

    /** Écran HDR : types HDR pris en charge (Display.HdrCapabilities) non vides, ou Display.isHdr. */
    fun displayHdrCapable(supportedHdrTypes: IntArray?, isHdr: Boolean?): Boolean =
        (supportedHdrTypes?.isNotEmpty() == true) || isHdr == true

    /**
     * Faut-il relancer la lecture en SurfaceView pour cet élément ? Seulement si : contenu HDR, écran HDR, rendu actuel en
     * TextureView, réglage « auto » (un choix imposé n'est jamais contourné), pas déjà tenté pour cet élément, et la
     * SurfaceView n'a pas déjà échoué (image invisible) sur cet appareil.
     */
    fun shouldSwitchToSurface(
        contentHdr: Boolean, displayHdr: Boolean, currentlyTexture: Boolean,
        userPref: String, alreadySwitched: Boolean, surfaceKnownBad: Boolean,
    ): Boolean = contentHdr && displayHdr && currentlyTexture && userPref == "auto" && !alreadySwitched && !surfaceKnownBad

    /** Ligne de journal (jamais d'adresse). */
    fun describe(kind: String, displayHdr: Boolean, texture: Boolean, engine: EngineKind): String =
        "hdr content=$kind display=${if (displayHdr) "hdr" else "sdr"} surface=${if (texture) "texture" else "surface"} engine=${engine.name}"

    /**
     * Dolby Vision profil 8 (`dvhe.08`, `dvh1.08`) ou AV1 profil 10 (`dav1.10`) : couche de base COMPATIBLE (HDR10, HLG ou SDR), donc
     * lisible par le décodeur HEVC / AV1 ordinaire. Les profils 4, 5 et 7 n'ont pas de base lisible seule : décodeur Dolby obligatoire.
     */
    fun dvBaseLayerCompatible(codecs: String?): Boolean {
        val c = codecs?.trim()?.lowercase() ?: return false
        return c.startsWith("dvhe.08") || c.startsWith("dvh1.08") || c.startsWith("dav1.10")
    }

    /**
     * Faut-il décoder la couche de base d'un flux Dolby Vision au lieu de passer par le décodeur Dolby ? Oui si la base est lisible ET
     * que l'écran ne sait pas afficher le Dolby Vision : sinon le décodeur Dolby sort une image que l'écran ne comprend pas
     * (Fire Stick 4K + télé Samsung : image NOIRE sous Exo, son normal, 10 déc.).
     */
    fun preferDvBaseLayer(codecs: String?, displayDolbyVision: Boolean): Boolean = !displayDolbyVision && dvBaseLayerCompatible(codecs)

    /** L'écran par défaut annonce le Dolby Vision (Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION = 1). Faux en cas d'échec. */
    fun displayDolbyVision(ctx: Context): Boolean = runCatching {
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        val d = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return@runCatching false
        @Suppress("DEPRECATION") val types = d.hdrCapabilities?.supportedHdrTypes
        types?.contains(android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) == true
    }.getOrDefault(false)

    /** Lecture de l'écran par défaut. Faux en cas d'échec. */
    fun displayHdrCapable(ctx: Context): Boolean = runCatching {
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        val d = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return@runCatching false
        @Suppress("DEPRECATION") val types = d.hdrCapabilities?.supportedHdrTypes
        displayHdrCapable(types, if (android.os.Build.VERSION.SDK_INT >= 26) d.isHdr else null)
    }.getOrDefault(false)

    /**
     * Fenêtre en mode couleur HDR pendant la lecture d'un contenu HDR par LibVLC (Android 8+, écran HDR) : LibVLC ne transmet pas les
     * métadonnées HDR10 au décodeur, l'affichage restait en SDR (couleurs ternes / bizarres, 10 déc.) ; Exo n'en a pas besoin.
     * Remis par défaut à la sortie du lecteur ([FrameRatePolicy]).
     */
    fun setWindowHdr(ctx: Context, on: Boolean): Boolean = runCatching {
        if (android.os.Build.VERSION.SDK_INT < 26) return@runCatching false
        var c: Context? = ctx
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        val w = (c as? android.app.Activity)?.window ?: return@runCatching false
        val want = if (on) android.content.pm.ActivityInfo.COLOR_MODE_HDR else android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT
        if (w.colorMode != want) w.colorMode = want
        true
    }.getOrDefault(false)

    private const val PREFS = "ultra_hdr_output"
    private const val KEY_SURFACE_BAD = "surface_bad"

    /** SurfaceView sans image sur cet appareil (mémorisé : on ne réessaie pas à chaque lecture HDR). */
    fun surfaceKnownBad(ctx: Context): Boolean =
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SURFACE_BAD, false) }.getOrDefault(false)

    fun rememberSurfaceBad(ctx: Context) {
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SURFACE_BAD, true).apply() }
    }
}
