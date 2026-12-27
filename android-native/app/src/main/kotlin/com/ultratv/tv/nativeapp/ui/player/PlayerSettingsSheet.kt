package com.ultratv.tv.nativeapp.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ultratv.tv.nativeapp.data.player.AudioDelay
import com.ultratv.tv.nativeapp.data.player.AudioTuning
import com.ultratv.tv.nativeapp.data.player.VoiceBoost
import com.ultratv.tv.nativeapp.ui.common.ModalFocusScope
import com.ultratv.tv.nativeapp.ui.player.engine.AspectMode
import com.ultratv.tv.nativeapp.ui.player.engine.BufferPreset
import com.ultratv.tv.nativeapp.ui.common.design
import com.ultratv.tv.nativeapp.ui.design.ChoiceRow
import com.ultratv.tv.nativeapp.ui.design.DIcon
import com.ultratv.tv.nativeapp.ui.design.FocusSurface
import com.ultratv.tv.nativeapp.ui.design.Icons
import com.ultratv.tv.nativeapp.ui.design.Manrope
import com.ultratv.tv.nativeapp.ui.design.PillButton
import com.ultratv.tv.nativeapp.ui.design.Sora
import com.ultratv.tv.nativeapp.ui.design.Text
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.design.spx

/*
 * Menu « Réglages de lecture » du lecteur (direct, films, séries) — 1.5.37.
 *
 * Avant : un volet de 640 à onglets (Pistes · Affichage · Lecteur · Stats), où l'onglet « Lecteur » empilait une quinzaine
 * de lignes (moteur, décodage, mémoire tampon, lecteur externe…) à faire défiler, sans jamais montrer d'un coup d'œil ce
 * qui était choisi. Maintenant : un menu à deux niveaux, comme les grands services de vidéo.
 *  1. Une ligne par réglage, avec sa valeur actuelle (« Audio — Français », « Lecteur — Automatique · ExoPlayer »).
 *  2. OK ouvre ses choix dans le même volet (focus sur le choix coché) ; un choix ou Retour revient à la ligne.
 * Ouvert directement sur un réglage (pastille « Format » ou « Vitesse ») : un choix ou Retour ferme le menu, comme avant.
 * Page « Son » (bouton « Son » de la barre) : pistes audio, décalage et voix sur une seule page, qui reste ouverte.
 */

internal enum class SettingsPage { MAIN, AUDIO, SOUND, ASPECT, SPEED, PLAYER, STATS }

/** Page « Son » : décalage (synchro des lèvres) et voix plus fortes, textes déjà traduits. */
internal class SoundModel(
    val label: String,
    /** Valeur affichée sous la ligne du menu. */
    val summary: String,
    val delayTitle: String, val delayMs: Int, val delayHint: String, val delaySupported: Boolean,
    val voiceTitle: String, val voice: VoiceBoost, val voices: List<SettingsChoice<VoiceBoost>>,
    /** Décalage d'une chaîne en direct : bornes élargies. */
    val live: Boolean = false,
)

/** « +100 ms · Voix plus fortes : Un peu » ; [off] quand rien n'est réglé. */
internal fun soundSummary(v: AudioTuning.Values, off: String, voiceTitle: String, light: String, strong: String, colon: String): String = listOfNotNull(
    v.delayMs.takeIf { it != 0 }?.let(AudioDelay::label),
    when (v.voice) { VoiceBoost.OFF -> null; VoiceBoost.LIGHT -> voiceTitle + colon + light; VoiceBoost.STRONG -> voiceTitle + colon + strong },
).joinToString(" · ").ifEmpty { off }

internal data class SettingsChoice<T>(val value: T, val label: String)

/** Textes du menu (déjà traduits). */
internal class SettingsLabels(
    val audio: String, val subtitles: String, val format: String, val speed: String, val player: String, val stats: String,
    val engine: String, val decoding: String, val buffer: String, val backToAuto: String, val external: String,
    val handoff: String, val statsOnVideo: String,
)

/** Tout ce que le menu affiche, sans lien avec le moteur : rendu et testé seul. */
internal class PlayerSettingsModel(
    val title: String,
    val audio: List<SettingsChoice<String>>, val audioSelected: String?,
    val subtitleValue: String,
    val aspect: AspectMode, val aspects: List<SettingsChoice<AspectMode>>,
    /** null : direct (pas de vitesse). */
    val speed: Float?, val speeds: List<SettingsChoice<Float>>,
    val engine: String, val engines: List<SettingsChoice<String>>, val engineCaption: String?,
    val decoder: String, val decoders: List<SettingsChoice<String>>, val decoderCaption: String?,
    val buffer: BufferPreset, val buffers: List<SettingsChoice<BufferPreset>>,
    val playerValue: String, val statsValue: String, val statsOnVideo: Boolean,
    /** false : flux protégé (pas de lecteur externe). */
    val canExternal: Boolean,
    val handoff: List<SettingsChoice<Int>>,
    val labels: SettingsLabels,
    /** Actions sorties de la barre du lecteur (favori, enregistrer, veille, raccourcis…), sous les réglages. */
    val extras: List<SettingsExtra> = emptyList(),
    /** Ligne « Son », sous « Audio » ; null : pas de ligne. */
    val sound: SoundModel? = null,
)

/** Action du menu : [newGroup] = petit espace avant (début des raccourcis vers les autres écrans). */
internal data class SettingsExtra(val key: String, val icon: String, val label: String, val detail: String? = null, val active: Boolean = false, val newGroup: Boolean = false)

internal class PlayerSettingsActions(
    val onAudio: (String) -> Unit, val onSubtitles: () -> Unit, val onAspect: (AspectMode) -> Unit, val onSpeed: (Float) -> Unit,
    val onEngine: (String) -> Unit, val onDecoder: (String) -> Unit, val onBuffer: (BufferPreset) -> Unit,
    val onBackToAuto: () -> Unit, val onExternal: () -> Unit, val onHandoff: (Int) -> Unit, val onStatsOnVideo: () -> Unit,
    val onClose: () -> Unit,
    val onExtra: (String) -> Unit = {},
    /** Nouveau décalage du son (ms), déjà borné. */
    val onDelay: (Int) -> Unit = {},
    val onVoice: (VoiceBoost) -> Unit = {},
)

internal fun speedLabel(v: Float): String = if (v % 1f == 0f) "${v.toInt()}x" else "${v}x"

private const val I_AUDIO = "M4 6h16M4 12h10M4 18h6"
private const val I_SOUND = "M4 9h4l5-4v14l-5-4H4zM16 9a4 4 0 0 1 0 6M19 6a8 8 0 0 1 0 12"
private const val I_SUBS = "M4 6h16v12H4zM8 14h3M13 14h3"
private const val I_FORMAT = "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"
private const val I_SPEED = "M12 12l4-4M4 18a9 9 0 1 1 16 0"
private const val I_PLAYER = "M3 5h18v12H3zM8 21h8M12 17v4"
private const val I_STATS = "M5 20V11M11 20V5M17 20v-6"

@Composable
internal fun PlayerSettingsSheet(
    model: PlayerSettingsModel, actions: PlayerSettingsActions, start: SettingsPage = SettingsPage.MAIN,
    /** Contenu de la page « Infos du flux » (mesures relues en direct par l'appelant). */
    statsContent: @Composable () -> Unit = {},
) {
    var page by remember { mutableStateOf(start) }
    // Ouvert directement sur un réglage : un choix ou Retour ferme. Dès qu'on passe par la liste, on y revient.
    var direct by remember { mutableStateOf(start != SettingsPage.MAIN) }
    // Ligne à refocaliser au retour sur la liste.
    var lastPage by remember { mutableStateOf(if (start == SettingsPage.MAIN) SettingsPage.PLAYER else start) }
    fun open(p: SettingsPage) { lastPage = p; page = p }
    fun done() { if (direct) actions.onClose() else page = SettingsPage.MAIN }
    val touch = com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current
    val L = model.labels
    ModalFocusScope(onBack = { if (page == SettingsPage.MAIN) actions.onClose() else done() }, modifier = Modifier.background(Color.Transparent), contentAlignment = Alignment.CenterEnd) {
        // Voile à gauche du volet : la vidéo reste visible, le menu se détache.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.35f to Color.Transparent, 1f to Color(0x99000000))))
        if (touch) Box(Modifier.matchParentSize().clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = actions.onClose))
        Column(
            Modifier.fillMaxHeight().then(if (touch) Modifier.width(360.dp) else Modifier.width(600.design)).background(Ux.Rail).border(1.design, Ux.Surface2)
                .padding(start = 48.design, end = 48.design, top = 56.design, bottom = 48.design),
            verticalArrangement = Arrangement.spacedBy(28.design),
        ) {
            SheetHeader(model.title, if (page == SettingsPage.MAIN) null else pageTitle(page, model))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.design)) {
                when (page) {
                    SettingsPage.MAIN -> MainPage(model, lastPage, ::open, actions)
                    // Avec la page « Son », pistes, décalage et voix sont ensemble (AUDIO et SOUND y mènent toutes les deux).
                    SettingsPage.AUDIO, SettingsPage.SOUND -> model.sound.let { sound ->
                        if (sound != null) SoundPage(sound, model.audio, model.audioSelected, actions)
                        else ChoicePage(model.audio, model.audioSelected) { actions.onAudio(it); done() }
                    }
                    SettingsPage.ASPECT -> ChoicePage(model.aspects, model.aspect) { actions.onAspect(it); done() }
                    SettingsPage.SPEED -> ChoicePage(model.speeds, model.speed) { actions.onSpeed(it); done() }
                    SettingsPage.PLAYER -> PlayerPage(model, actions)
                    SettingsPage.STATS -> {
                        ChoiceRow("${L.stats} · ${L.statsOnVideo}", model.statsOnVideo, actions.onStatsOnVideo, modifier = Modifier.firstFocus())
                        statsContent()
                    }
                }
            }
        }
    }
}

private fun pageTitle(p: SettingsPage, m: PlayerSettingsModel) = m.labels.let { L -> when (p) {
    SettingsPage.MAIN -> ""; SettingsPage.AUDIO -> m.sound?.label ?: L.audio; SettingsPage.SOUND -> m.sound?.label.orEmpty(); SettingsPage.ASPECT -> L.format; SettingsPage.SPEED -> L.speed
    SettingsPage.PLAYER -> L.player; SettingsPage.STATS -> L.stats
} }

/** Titre de l'œuvre (petit) puis, dans une page, « ‹ Audio » (gros). Sur la liste, le titre de l'œuvre est le titre. */
@Composable
private fun SheetHeader(title: String, page: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.design)) {
        if (page == null) {
            Text(title, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 34.spx, lineHeight = 40.spx, maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else {
            Text(title, color = Ux.Text3, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 20.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.design)) {
                DIcon(Icons.Chevron, 30.design, Ux.Text2, strokeWidth = 2.6f)
                Text(page, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 34.spx, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MainPage(m: PlayerSettingsModel, focusOn: SettingsPage, open: (SettingsPage) -> Unit, a: PlayerSettingsActions) {
    val L = m.labels
    val audio = m.audio.firstOrNull { it.value == m.audioSelected }?.label ?: "—"
    val aspect = m.aspects.firstOrNull { it.value == m.aspect }?.label ?: "—"
    // Une seule entrée « Son » : langue (s'il y en a plusieurs) et réglages.
    val sound = m.sound
    if (sound == null) SettingRow(I_AUDIO, L.audio, audio, focusOn == SettingsPage.AUDIO) { open(SettingsPage.AUDIO) }
    else {
        val tuned = sound.delayMs != 0 || sound.voice != VoiceBoost.OFF
        val value = listOfNotNull(audio.takeIf { m.audio.size > 1 }, sound.summary.takeIf { tuned }).joinToString(" · ").ifEmpty { sound.summary }
        SettingRow(I_SOUND, sound.label, value, focusOn == SettingsPage.SOUND || focusOn == SettingsPage.AUDIO) { open(SettingsPage.SOUND) }
    }
    SettingRow(I_SUBS, L.subtitles, m.subtitleValue, false, a.onSubtitles)
    SettingRow(I_FORMAT, L.format, aspect, focusOn == SettingsPage.ASPECT) { open(SettingsPage.ASPECT) }
    m.speed?.let { SettingRow(I_SPEED, L.speed, speedLabel(it), focusOn == SettingsPage.SPEED) { open(SettingsPage.SPEED) } }
    SettingRow(I_PLAYER, L.player, m.playerValue, focusOn == SettingsPage.PLAYER) { open(SettingsPage.PLAYER) }
    SettingRow(I_STATS, L.stats, m.statsValue, focusOn == SettingsPage.STATS) { open(SettingsPage.STATS) }
    if (m.extras.isNotEmpty()) Spacer(Modifier.height(10.design))
    m.extras.forEach { x ->
        if (x.newGroup) Spacer(Modifier.height(10.design))
        ExtraRow(x) { a.onExtra(x.key) }
    }
}

/** Action (favori, enregistrer…) : ligne plus basse que les réglages, icône accent si active, valeur à droite. */
@Composable
private fun ExtraRow(x: SettingsExtra, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick, shape = RoundedCornerShape(18.design), bg = Ux.Surface, focusedScale = 1f, ringWidth = 0.dp,
        modifier = Modifier.fillMaxWidth().height(68.design),
    ) { f ->
        val ink = if (f) Ux.TextOnLight else Ux.Text
        Row(Modifier.fillMaxSize().padding(horizontal = 24.design), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.design), contentAlignment = Alignment.Center) {
                if (x.icon.isNotEmpty()) DIcon(x.icon, 26.design, if (x.active && !f) Ux.AccentInk else ink, strokeWidth = 2f, fill = x.active)
            }
            Spacer(Modifier.width(18.design))
            Text(x.label, color = ink, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 22.spx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            x.detail?.let { Text(it, color = if (f) ink.copy(alpha = 0.7f) else Ux.Text3, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 19.spx, maxLines = 1) }
        }
    }
}

/** Ligne du menu : icône, nom du réglage, valeur actuelle dessous, chevron. Focus = fond clair (comme partout). */
@Composable
private fun SettingRow(icon: String, label: String, value: String, focusFirst: Boolean, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick, shape = RoundedCornerShape(20.design), bg = Ux.Surface, focusedScale = 1f, ringWidth = 0.dp,
        modifier = Modifier.fillMaxWidth().height(92.design).then(if (focusFirst) Modifier.firstFocus() else Modifier),
    ) { f ->
        val ink = if (f) Ux.TextOnLight else Ux.Text
        Row(Modifier.fillMaxSize().padding(horizontal = 24.design), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.design), contentAlignment = Alignment.Center) { DIcon(icon, 28.design, ink, strokeWidth = 2f) }
            Spacer(Modifier.width(18.design))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.design)) {
                Text(label, color = ink, fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 24.spx, maxLines = 1)
                Text(value, color = if (f) ink.copy(alpha = 0.7f) else Ux.Text3, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 20.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DIcon(Icons.Chevron, 24.design, if (f) ink else Ux.Text3, strokeWidth = 2.4f, modifier = Modifier.graphicsLayer { scaleX = -1f })
        }
    }
}

@Composable
private fun <T> ChoicePage(options: List<SettingsChoice<T>>, selected: T?, onPick: (T) -> Unit) {
    if (options.isEmpty()) { ChoiceRow("—", false, {}, modifier = Modifier.firstFocus()); return }
    val sel = options.indexOfFirst { it.value == selected }.coerceAtLeast(0)
    options.forEachIndexed { i, o ->
        ChoiceRow(o.label, o.value == selected, { onPick(o.value) }, heightPx = 72, fontPx = 24, bg = Ux.Surface, selectedBg = Ux.Surface2,
            modifier = if (i == sel) Modifier.firstFocus() else Modifier)
    }
}

/**
 * « Son » : le menu reste ouvert pendant les réglages, l'effet s'entend tout de suite. Les pistes ne sont listées que s'il
 * y a un choix ; sinon on arrive directement sur le décalage.
 */
@Composable
private fun SoundPage(s: SoundModel, tracks: List<SettingsChoice<String>>, selected: String?, a: PlayerSettingsActions) {
    // Décidé à l'ouverture : des pistes découvertes ensuite ne reprennent pas le focus au décalage.
    val focusTracks = remember { tracks.size > 1 }
    Column(verticalArrangement = Arrangement.spacedBy(26.design)) {
        if (tracks.size > 1) Column(verticalArrangement = Arrangement.spacedBy(12.design)) {
            val sel = tracks.indexOfFirst { it.value == selected }.coerceAtLeast(0)
            tracks.forEachIndexed { i, o ->
                ChoiceRow(o.label, o.value == selected, { a.onAudio(o.value) }, heightPx = 72, fontPx = 24, bg = Ux.Surface, selectedBg = Ux.Surface2,
                    modifier = if (focusTracks && i == sel) Modifier.firstFocus() else Modifier)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.design)) {
            GroupTitle(s.delayTitle)
            DelayStepper(s, a, first = !focusTracks)
            Text(s.delayHint, color = Ux.Text3, fontFamily = Manrope, fontSize = 19.spx, maxLines = 3)
        }
        SegGroup(s.voiceTitle, s.voices, s.voice, null, first = false, a.onVoice)
    }
}

/**
 * « −  +100 ms  + » : un seul arrêt de la télécommande (◄ ► changent la valeur, OK remet à zéro). Au doigt, − et +
 * se touchent, et la valeur remet à zéro. En arabe la rangée est en miroir : les flèches suivent ce qu'on voit.
 */
@Composable
private fun DelayStepper(s: SoundModel, a: PlayerSettingsActions, first: Boolean) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun step(n: Int) { if (s.delaySupported) a.onDelay(AudioDelay.step(s.delayMs, n, s.live)) }
    FocusSurface(
        onClick = { if (s.delaySupported) a.onDelay(0) }, shape = RoundedCornerShape(20.design), bg = Ux.Surface, focusedScale = 1f, ringWidth = 0.dp,
        modifier = Modifier.fillMaxWidth().height(92.design).then(if (first) Modifier.firstFocus() else Modifier).onPreviewKeyEvent { ev ->
            if (ev.key != Key.DirectionLeft && ev.key != Key.DirectionRight) false
            else {
                if (ev.type == KeyEventType.KeyDown) step(if ((ev.key == Key.DirectionRight) != rtl) 1 else -1)
                true
            }
        },
    ) { f ->
        val ink = if (!s.delaySupported) Ux.Text3 else if (f) Ux.TextOnLight else Ux.Text
        Row(Modifier.fillMaxSize().padding(horizontal = 12.design), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            StepButton("−", ink) { step(-1) }
            Text(AudioDelay.label(s.delayMs), color = ink, fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 28.spx, maxLines = 1)
            StepButton("+", ink) { step(1) }
        }
    }
}

/** Cible tactile de 72 px, jamais focalisable : la télécommande passe par la rangée. */
@Composable
private fun StepButton(sign: String, ink: Color, onClick: () -> Unit) {
    Box(Modifier.size(88.design).focusProperties { canFocus = false }.clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(sign, color = ink, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 40.spx, maxLines = 1)
    }
}

/** « Lecteur » : trois rangées de choix courts (moteur, décodage, mémoire) visibles d'un coup, puis les actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerPage(m: PlayerSettingsModel, a: PlayerSettingsActions) {
    val L = m.labels
    Column(verticalArrangement = Arrangement.spacedBy(26.design)) {
        SegGroup(L.engine, m.engines, m.engine, m.engineCaption, first = true, a.onEngine)
        SegGroup(L.decoding, m.decoders, m.decoder, m.decoderCaption, first = false, a.onDecoder)
        SegGroup(L.buffer, m.buffers, m.buffer, null, first = false, a.onBuffer)
        Column(verticalArrangement = Arrangement.spacedBy(10.design)) {
            if (m.canExternal) ChoiceRow(L.external, false, a.onExternal, heightPx = 72, fontPx = 22, bg = Ux.Surface)
            if (m.handoff.isNotEmpty()) {
                GroupTitle(L.handoff)
                m.handoff.forEach { d -> ChoiceRow(d.label, false, { a.onHandoff(d.value) }, heightPx = 72, fontPx = 22, bg = Ux.Surface) }
            }
        }
        PillButton(L.backToAuto, onClick = a.onBackToAuto, heightPx = 64, hPadPx = 36, fontPx = 22, weight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun GroupTitle(t: String) =
    Text(t.uppercase(), color = Ux.Text3, fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 18.spx, letterSpacing = androidx.compose.ui.unit.TextUnit(2f, androidx.compose.ui.unit.TextUnitType.Sp), maxLines = 1)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> SegGroup(title: String, options: List<SettingsChoice<T>>, selected: T, caption: String?, first: Boolean, onPick: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.design)) {
        GroupTitle(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.design), verticalArrangement = Arrangement.spacedBy(10.design)) {
            options.forEach { o ->
                val sel = o.value == selected
                FocusSurface(
                    onClick = { onPick(o.value) }, shape = RoundedCornerShape(30.design), bg = if (sel) Ux.Surface2 else Ux.Surface, focusedScale = 1f, ringWidth = 0.dp,
                    modifier = Modifier.height(60.design).then(if (sel) Modifier.border(2.design, Ux.Accent, RoundedCornerShape(30.design)) else Modifier)
                        .then(if (sel && first) Modifier.firstFocus() else Modifier),
                ) { f ->
                    Row(Modifier.height(60.design).padding(horizontal = 22.design), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.design)) {
                        if (sel) DIcon(Icons.Check, 22.design, if (f) Ux.TextOnLight else Ux.AccentInk, strokeWidth = 3f)
                        Text(o.label, color = if (f) Ux.TextOnLight else if (sel) Ux.Text else Ux.Text2, fontFamily = Manrope,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold, fontSize = 21.spx, maxLines = 1)
                    }
                }
            }
        }
        caption?.let { Text(it, color = Ux.Text3, fontFamily = Manrope, fontSize = 19.spx, maxLines = 2) }
    }
}

/** Premier focus d'une page : l'élément marqué le reçoit dès qu'il est placé (quelques essais, la page vient d'apparaître). */
@Composable
private fun Modifier.firstFocus(): Modifier {
    val r = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        for (i in 0 until 10) { if (runCatching { r.requestFocus() }.getOrDefault(false)) break; kotlinx.coroutines.delay(40) }
    }
    return this.focusRequester(r)
}
