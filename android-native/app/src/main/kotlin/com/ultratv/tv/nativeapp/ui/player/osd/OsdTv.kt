package com.ultratv.tv.nativeapp.ui.player.osd

import com.ultratv.tv.nativeapp.i18n.favoritesShort
import com.ultratv.tv.nativeapp.i18n.locale
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ultratv.tv.nativeapp.ui.design.Text
import com.ultratv.tv.nativeapp.ui.common.LocalLowRam
import com.ultratv.tv.nativeapp.ui.common.design
import com.ultratv.tv.nativeapp.ui.design.DarkPalette
import com.ultratv.tv.nativeapp.ui.design.FocusSurface
import com.ultratv.tv.nativeapp.ui.design.LocalAnimations
import com.ultratv.tv.nativeapp.ui.design.LogoBox
import com.ultratv.tv.nativeapp.ui.design.Manrope
import com.ultratv.tv.nativeapp.ui.design.Sora
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.design.spx

/**
 * OSD du Direct, disposition TV : en bas, UNE rangée (boutons nommés, ou chaînes récentes) puis la carte compacte
 * (chaîne, programme, « Ensuite », heure).
 * La surcouche est posée sur la vidéo : elle utilise TOUJOURS la palette sombre, quel que soit le thème choisi.
 * Mêmes touches et même logique que l'ancienne disposition ([LiveOsdLogic] inchangée) ; seul le rendu change.
 */
private val P = DarkPalette

/** Fonds translucides de la maquette (posés sur la vidéo). */
private val CHIP_BG = Color(0xE61C2029)
private val PILL_EDGE = Color(0x59F4F5F7)

private fun letter(px: Float) = (px / 2f).sp

@Composable
internal fun TvOsd(
    state: LiveOsdState, focus: LiveOsdFocus, onAction: (OsdActionId) -> Unit, onRecent: (String) -> Unit, onStage: (OsdStage) -> Unit,
) {
    // Une seule rangée au-dessus de la carte : les boutons, ou les chaînes récentes à leur place (bouton « Récentes »).
    val recentsOpen = focus.recentsOpen && state.recents.isNotEmpty()
    val recentsButton = androidx.compose.runtime.remember { FocusRequester() }
    val dockList = androidx.compose.foundation.lazy.rememberLazyListState()
    var wasOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(recentsOpen) }
    androidx.compose.runtime.LaunchedEffect(state.expanded) { if (!state.expanded) { focus.recentsOpen = false; wasOpen = false } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { focus.recentsOpen = false } }
    // Le focus suit la rangée affichée : première récente à l'ouverture, bouton « Récentes » au retour.
    androidx.compose.runtime.LaunchedEffect(recentsOpen) {
        if (recentsOpen == wasOpen || !state.expanded) return@LaunchedEffect
        wasOpen = recentsOpen
        val target = if (recentsOpen) focus.recents else recentsButton
        repeat(30) { if (runCatching { target.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; androidx.compose.runtime.withFrameNanos { } }
        runCatching { focus.bar.requestFocus() }
    }
    Box(Modifier.fillMaxSize()) {
        // Voile du bas : juste assez pour lire la carte sur n'importe quelle image.
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(480.design)
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color(0x990A0C10), 1f to Color(0xCC0A0C10))),
        )
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 72.design, end = 72.design, bottom = 48.design)
                .onPreviewKeyEvent { ev ->
                    if (recentsOpen && (ev.key == androidx.compose.ui.input.key.Key.Back || ev.key == androidx.compose.ui.input.key.Key.Escape)) {
                        if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) focus.recentsOpen = false
                        true
                    } else false
                },
            verticalArrangement = Arrangement.spacedBy(20.design),
        ) {
            if (state.expanded) {
                if (recentsOpen) TvRecents(state, focus, onRecent, onStage)
                else TvDock(state, focus, recentsButton, dockList, onStage) { id ->
                    if (id == OsdActionId.HISTORY) focus.recentsOpen = true else onAction(id)
                }
            }
            CompactCard(state)
            if (!state.expanded) state.hint?.let {
                Text(it, color = P.text3, fontFamily = Manrope, fontSize = 18.spx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

/**
 * Carte compacte : [numéro · logo · chaîne] | [programme : titre, état + horaires + progression + reste, résumé sur une
 * ligne, « Ensuite »] | [heure, date, qualité]. Non focalisable.
 */
@Composable
private fun CompactCard(state: LiveOsdState) {
    val ch = state.channel
    val prog = state.programme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.design)).background(CHIP_BG).border(1.design, Color(0x14F4F5F7), RoundedCornerShape(28.design))
            .padding(horizontal = 36.design, vertical = 26.design),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.design),
    ) {
        ch.number?.takeIf { it > 0 }?.let {
            Text(it.toString(), color = P.text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 44.spx, maxLines = 1, softWrap = false)
        }
        if (!ch.logo.isNullOrBlank()) LogoBox(ch.logo, ch.name, Modifier.size(width = 120.design, height = 72.design), radius = 14, pad = 8, bg = P.text)
        else Box(Modifier.size(72.design).clip(RoundedCornerShape(14.design)).background(P.text), contentAlignment = Alignment.Center) {
            Text(OsdText.initials(ch.name), color = P.focusText, fontFamily = Sora, fontWeight = FontWeight.ExtraBold, fontSize = 22.spx, maxLines = 1)
        }
        Column(Modifier.widthIn(max = 380.design), verticalArrangement = Arrangement.spacedBy(6.design)) {
            Text(ch.name, color = P.text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 28.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tags = listOfNotNull(ch.badge, if (state.favorite && state.favoriteWord.isNotBlank()) state.favoriteWord else null)
            if (tags.isNotEmpty()) Text(tags.joinToString(" · "), color = P.text3, fontFamily = Manrope, fontSize = 18.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.width(1.design).height(110.design).background(P.line))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.design)) {
            if (prog != null) Text(prog.title, color = P.text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 30.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.design)) {
                if (state.badge.timeshift) OutlinePill(state.badge.text) else LivePill(state.badge.text)
                prog?.timeRange?.let { Text(it, color = P.text2, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 20.spx, maxLines = 1, softWrap = false) }
                prog?.progress?.let { p ->
                    Box(Modifier.width(140.design).height(6.design).clip(CircleShape).background(Color(0x33F4F5F7))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(p.fraction.coerceIn(0f, 1f)).background(Ux.Accent))
                    }
                    p.remainingLabel?.let { Text(it, color = P.text2, fontFamily = Manrope, fontSize = 20.spx, maxLines = 1, softWrap = false) }
                }
            }
            prog?.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = P.text2, fontFamily = Manrope, fontSize = 19.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Programme suivant : libellé « ENSUITE » marqué, horaires puis titre (lisible d'un coup d'œil).
            val next = state.next
            if (next != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.design)) {
                if (state.nextWord.isNotBlank()) Text(
                    state.nextWord.uppercase(), color = P.text3, fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 15.spx, letterSpacing = letter(1.5f), maxLines = 1, softWrap = false,
                    modifier = Modifier.clip(RoundedCornerShape(8.design)).background(Color(0x1FF4F5F7)).padding(horizontal = 10.design, vertical = 3.design),
                )
                Text(next.range, color = P.text2, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 19.spx, maxLines = 1, softWrap = false)
                Text(next.title, color = P.text, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 20.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else prog?.thenLine?.takeIf { it.isNotBlank() }?.let { Text(it, color = P.text3, fontFamily = Manrope, fontSize = 19.spx, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.design)) {
            Text(state.clock, color = P.text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 44.spx, maxLines = 1, softWrap = false)
            val dateLocale = com.ultratv.tv.nativeapp.i18n.LocalDs.current.locale
            val date = androidx.compose.runtime.remember(state.clock, dateLocale) { osdDate(dateLocale, System.currentTimeMillis()) }
            if (date.isNotBlank()) Text(date, color = P.text3, fontFamily = Manrope, fontSize = 18.spx, maxLines = 1, softWrap = false)
            val tech = listOfNotNull(ch.quality, OsdText.hdrLabel(ch.hdr))
            if (tech.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.design)) { tech.forEach { OutlinePill(it) } }
        }
    }
}

/** Pastille « EN DIRECT » : fond accent, point blanc qui respire (isolé dans [LiveDot] : l'OSD ne se recompose pas à chaque image). */
@Composable
private fun LivePill(text: String) {
    Row(
        Modifier.clip(CircleShape).background(Ux.Accent).padding(horizontal = 14.design, vertical = 5.design),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.design),
    ) {
        LiveDot(9.design, Color.White)
        Text(text, color = Color.White, fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 17.spx, letterSpacing = letter(1.5f), maxLines = 1)
    }
}

@Composable
private fun OutlinePill(text: String) {
    Text(
        text, color = P.text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 16.spx, maxLines = 1,
        modifier = Modifier.border(0.75.dp, PILL_EDGE, CircleShape).padding(horizontal = 12.design, vertical = 5.design),
    )
}

/**
 * Point « en direct » qui respire. État d'animation lu uniquement dans la couche graphique (graphicsLayer) : aucune
 * recomposition, seul le dessin de ce point est relancé. Fixe si les animations sont coupées ou sur une box à faible mémoire.
 */
@Composable
internal fun LiveDot(size: Dp, color: Color, modifier: Modifier = Modifier) {
    val still = LocalAnimations.current.off || LocalLowRam.current
    if (still) {
        Box(modifier.size(size).clip(CircleShape).background(color))
        return
    }
    val alpha = rememberInfiniteTransition(label = "liveDot").animateFloat(
        initialValue = 1f, targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "liveDotAlpha",
    )
    Box(modifier.size(size).graphicsLayer { this.alpha = alpha.value }.clip(CircleShape).background(color))
}

// ───────────────────────── Récentes ─────────────────────────

@Composable
private fun TvRecents(state: LiveOsdState, focus: LiveOsdFocus, onRecent: (String) -> Unit, onStage: (OsdStage) -> Unit) {
    val shown = state.recents.take(OsdText.RECENTS_SHOWN)
    Column(
        // Navigation 2D : Bas atteint la barre de commandes située dessous (Retour : voir LiveOsdLogic.backEffect).
        Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) onStage(OsdStage.RECENTS) },
        verticalArrangement = Arrangement.spacedBy(12.design),
    ) {
        Text(
            state.recentsShort.ifBlank { state.recentsTitle.uppercase() }, color = P.text3, fontFamily = Manrope, fontWeight = FontWeight.Bold,
            fontSize = 18.spx, letterSpacing = letter(1.5f), maxLines = 1,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.design)) {
            shown.forEachIndexed { i, r ->
                RecentChip(r, if (i == 0) Modifier.focusRequester(focus.recents) else Modifier) { onRecent(r.key) }
            }
            // Cases vides : les puces gardent la largeur d'un cinquième de la rangée.
            repeat(OsdText.RECENTS_SHOWN - shown.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun RowScope.RecentChip(r: OsdRecent, modifier: Modifier, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick, shape = RoundedCornerShape(18.design), bg = CHIP_BG, focusedBg = P.focusFill, focusedScale = 1f, ringWidth = 0.dp,
        modifier = modifier.weight(1f),
    ) { f ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.design, vertical = 10.design), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.design)) {
            LogoBox(r.logo, r.name, Modifier.size(52.design), radius = 14, pad = 6, bg = if (f) P.focusText else P.tile)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.design)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val ink = if (f) P.focusText else P.text
                    // Numéro et nom dans deux textes : le nom seul reste trouvable (accessibilité, tests) et s'abrège seul.
                    if ((r.number ?: 0) > 0) Text("${r.number} · ", color = ink, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 20.spx, maxLines = 1, softWrap = false)
                    Text(r.name, color = ink, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 20.spx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
                Text(r.now.orEmpty(), color = if (f) P.focusText2 else P.text3, fontFamily = Manrope, fontSize = 16.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ───────────────────────── Dock de commandes ─────────────────────────

@Composable
private fun TvDock(
    state: LiveOsdState, focus: LiveOsdFocus, recentsButton: FocusRequester, listState: androidx.compose.foundation.lazy.LazyListState,
    onStage: (OsdStage) -> Unit, onAction: (OsdActionId) -> Unit,
) {
    // Chaque bouton a son NOM écrit dessous, en entier : la tuile s'élargit au besoin.
    val actions = androidx.compose.runtime.remember(state.actions, state.recents.isEmpty()) { OsdActions.dock(state.actions, state.recents.isNotEmpty()) }
    val ds = com.ultratv.tv.nativeapp.i18n.LocalDs.current
    val recentsLabel = state.recentsShort.ifBlank { state.recentsTitle }.lowercase(ds.locale).replaceFirstChar { it.titlecase(ds.locale) }
    androidx.compose.foundation.lazy.LazyRow(
        Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) onStage(OsdStage.CONTROLS) },
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(14.design), verticalAlignment = Alignment.CenterVertically,
    ) {
        items(actions.size, key = { actions[it].id.name }) { i ->
            val a = actions[i]
            val label = when (a.id) {
                OsdActionId.AUDIO -> state.soundWord.ifBlank { a.label }
                OsdActionId.HISTORY -> recentsLabel
                OsdActionId.FAVORITE -> ds.favoritesShort   // « Ajouter aux favoris » est trop long pour un bouton
                else -> a.label
            }
            var mod: Modifier = Modifier
            if (i == 0) mod = mod.focusRequester(focus.bar)
            if (a.id == OsdActionId.HISTORY) mod = mod.focusRequester(recentsButton)
            com.ultratv.tv.nativeapp.ui.player.PlayerTile(
                a.icon, label, mod, active = a.active, fillIcon = a.fillIcon, grow = true,
                description = when (a.id) { OsdActionId.AUDIO, OsdActionId.HISTORY -> label; else -> a.detail?.let { "${a.label}, $it" } ?: a.label },
            ) { onAction(a.id) }
        }
    }
}

/**
 * Date de l'OSD du direct (« ven. 21 nov. ») dans la langue de l'APPLI, chiffres latins : jamais la locale par défaut, que le
 * framework remet sur la langue du système (sans chiffres latins) à chaque changement de configuration. Vide si le format
 * échoue (jamais de plantage de l'OSD).
 */
internal fun osdDate(locale: java.util.Locale, nowMs: Long): String =
    try {
        java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale).format(java.util.Date(nowMs))
    } catch (e: RuntimeException) {
        com.ultratv.tv.nativeapp.RemoteLog.warn("osd", "date : ${e.javaClass.simpleName}")
        ""
    }
