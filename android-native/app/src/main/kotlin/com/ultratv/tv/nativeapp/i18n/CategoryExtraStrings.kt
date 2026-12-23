package com.ultratv.tv.nativeapp.i18n

import com.ultratv.tv.nativeapp.R

/** Gérer les catégories : tri, chaînes masquées. Fichier à part : [DesignStrings] reste intact. */
val DesignStrings.catSortAz get() = tx(R.string.cat_sort_az)
val DesignStrings.catChannels get() = tx(R.string.cat_channels)
fun DesignStrings.catChannelsTitle(name: String) = I18n.string(lang, R.string.cat_channels_title, name)
val DesignStrings.catChannelsHint get() = tx(R.string.cat_channels_hint)
val DesignStrings.catChannelsProfileHint get() = tx(R.string.cat_channels_profile_hint)
val DesignStrings.catChannelShown get() = tx(R.string.cat_channel_shown)
val DesignStrings.catChannelHidden get() = tx(R.string.cat_channel_hidden)
val DesignStrings.catOrderHint get() = tx(R.string.cat_order_hint)

/** Bouton d'envoi des catégories aux autres appareils, et son résultat. */
val DesignStrings.catSend get() = tx(R.string.cat_send)
fun DesignStrings.catSendResult(r: com.ultratv.tv.nativeapp.data.config.EnvoiResult): String = tx(
    when (r) {
        com.ultratv.tv.nativeapp.data.config.EnvoiResult.OK -> R.string.cat_send_ok
        com.ultratv.tv.nativeapp.data.config.EnvoiResult.PAS_DE_RESEAU -> R.string.cat_send_offline
        com.ultratv.tv.nativeapp.data.config.EnvoiResult.REFUSE -> R.string.cat_send_refused
        com.ultratv.tv.nativeapp.data.config.EnvoiResult.PARTAGE_DESACTIVE -> R.string.cat_send_disabled
        com.ultratv.tv.nativeapp.data.config.EnvoiResult.NON_RELIE -> R.string.cat_send_unlinked
        com.ultratv.tv.nativeapp.data.config.EnvoiResult.CATALOGUE -> R.string.cat_send_loading
    },
)
