package com.ultratv.tv.nativeapp.ui.sport

import com.ultratv.tv.nativeapp.R
import com.ultratv.tv.nativeapp.data.sport.HockeyClock
import com.ultratv.tv.nativeapp.data.sport.StatKeys
import com.ultratv.tv.nativeapp.i18n.DesignStrings
import com.ultratv.tv.nativeapp.i18n.tx

/** Textes propres à la LNH et à l'UFC (temps de jeu, statistiques, conférences). */
private class HockeyLabels(private val D: DesignStrings) : HockeyClock.Labels {
    override fun period(n: Int) = D.tx(when (n) { 1 -> R.string.sport_hk_p1; 2 -> R.string.sport_hk_p2; else -> R.string.sport_hk_p3 })
    override fun endOf(period: String) = D.tx(R.string.sport_hk_end, period)
    override val overtime get() = D.tx(R.string.sport_hk_ot)
    override val shootout get() = D.tx(R.string.sport_hk_so)
    override fun finalIn(how: String) = D.tx(R.string.sport_hk_final, how)
}

/** Temps de jeu affiché : code du hockey traduit, minute de football telle quelle (« 63' »). */
internal fun DesignStrings.sportClock(raw: String): String = HockeyClock.format(raw, HockeyLabels(this))

/** Intitulé d'une statistique : clé du hockey traduite, sinon le texte de la source (football). */
internal fun DesignStrings.sportStatLabel(label: String): String = when (label) {
    StatKeys.SHOTS -> tx(R.string.sport_st_shots)
    StatKeys.POWER_PLAY -> tx(R.string.sport_st_pp)
    StatKeys.FACEOFFS -> tx(R.string.sport_st_faceoffs)
    StatKeys.FACEOFF_PCT -> tx(R.string.sport_st_faceoff_pct)
    StatKeys.HITS -> tx(R.string.sport_st_hits)
    StatKeys.BLOCKED -> tx(R.string.sport_st_blocked)
    StatKeys.PIM -> tx(R.string.sport_st_pim)
    StatKeys.TAKEAWAYS -> tx(R.string.sport_st_takeaways)
    StatKeys.GIVEAWAYS -> tx(R.string.sport_st_giveaways)
    else -> label
}

internal fun DesignStrings.sportConference(group: String): String = when {
    group.contains("East", true) -> tx(R.string.sport_conf_east)
    group.contains("West", true) -> tx(R.string.sport_conf_west)
    else -> group
}

/** Défaites en prolongation (colonne du classement de la LNH, à la place des nuls). */
internal val DesignStrings.sportTblOtl get() = tx(R.string.sport_tbl_otl)
internal val DesignStrings.sportByPeriod get() = tx(R.string.sport_by_period)
internal val DesignStrings.sportFightCard get() = tx(R.string.sport_fight_card)
internal val DesignStrings.sportFightMain get() = tx(R.string.sport_fight_main)
