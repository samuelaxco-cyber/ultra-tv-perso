package com.ultratv.tv.nativeapp.data.repo

/**
 * Clé de nom pour rattacher au guide une chaîne en double (1.5.39) : « CA: TVA HD RAW 60FPS », « CA FR: TVA HD » et
 * « TVA (FHD) » donnent tous « TVA ». Préfixe de pays (« CA: », « CA FR | »), qualité (HD, FHD, UHD, 4K, SD, HEVC, H265,
 * RAW, 50/60 FPS), signes et parenthèses retirés. null si moins de 2 lettres ou chiffres restent (trop vague).
 * Les chaînes décalées (« TVA +1 ») gardent leur « +1 » : jamais rattachées à la chaîne de base par cette voie.
 */
object GuideNameKey {
    private val PREFIX = Regex("""^\s*[A-Z]{2,3}(\s+[A-Z]{2,3})?\s*[:|\-]\s*""")
    private val QUALITY = Regex("""\b(F?HD|UHD|4K|8K|SD|HEVC|H\.?26[45]|RAW|HDR|(?:25|30|50|60)\s*FPS|FPS|BACKUP|VIP)\b""")
    private val NOISE = Regex("""[\[\](){}*•·|_]+""")

    fun of(name: String?): String? {
        if (name.isNullOrBlank()) return null
        var s = name.uppercase().replace(PREFIX, "")
        s = s.replace(NOISE, " ").replace(QUALITY, " ").replace(Regex("""\s+"""), " ").trim().trimEnd(':', '-', '.').trim()
        return s.takeIf { t -> t.count { it.isLetterOrDigit() } >= 2 }
    }
}
