package com.ultratv.tv.nativeapp.ui.sport

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ultratv.tv.nativeapp.data.db.ChannelEntity
import com.ultratv.tv.nativeapp.data.sport.FavoriteTeam
import com.ultratv.tv.nativeapp.data.sport.LeagueCatalog
import com.ultratv.tv.nativeapp.data.sport.LeagueChannels
import com.ultratv.tv.nativeapp.data.sport.LeagueMatch
import com.ultratv.tv.nativeapp.data.sport.MyTeamLogic
import com.ultratv.tv.nativeapp.data.sport.MyTeamSummary
import com.ultratv.tv.nativeapp.data.sport.SportEntry
import com.ultratv.tv.nativeapp.data.sport.SportLogic
import com.ultratv.tv.nativeapp.data.sport.TeamOutcome
import com.ultratv.tv.nativeapp.i18n.DesignStrings
import com.ultratv.tv.nativeapp.i18n.DisplayFormats
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.sportTeamSheet
import com.ultratv.tv.nativeapp.i18n.sportLgLive
import com.ultratv.tv.nativeapp.i18n.sportLgUnavailable
import com.ultratv.tv.nativeapp.i18n.sportMatchNoChannel
import com.ultratv.tv.nativeapp.i18n.sportMyTeam
import com.ultratv.tv.nativeapp.i18n.sportMyTeamAway
import com.ultratv.tv.nativeapp.i18n.sportMyTeamDraw
import com.ultratv.tv.nativeapp.i18n.sportMyTeamHidden
import com.ultratv.tv.nativeapp.i18n.sportMyTeamHint
import com.ultratv.tv.nativeapp.i18n.sportMyTeamHome
import com.ultratv.tv.nativeapp.i18n.sportMyTeamLast
import com.ultratv.tv.nativeapp.i18n.sportMyTeamLoss
import com.ultratv.tv.nativeapp.i18n.sportMyTeamNext
import com.ultratv.tv.nativeapp.i18n.sportMyTeamNoGame
import com.ultratv.tv.nativeapp.i18n.sportMyTeamNone
import com.ultratv.tv.nativeapp.i18n.sportMyTeamPoints
import com.ultratv.tv.nativeapp.i18n.sportMyTeamRank
import com.ultratv.tv.nativeapp.i18n.sportMyTeamRecord
import com.ultratv.tv.nativeapp.i18n.sportMyTeamSaved
import com.ultratv.tv.nativeapp.i18n.sportMyTeamWin
import com.ultratv.tv.nativeapp.i18n.sportTeamAlert
import com.ultratv.tv.nativeapp.i18n.sportTeamAlertHint
import com.ultratv.tv.nativeapp.ui.common.EpgClock
import com.ultratv.tv.nativeapp.ui.common.ModalFocusScope
import com.ultratv.tv.nativeapp.ui.common.Toaster
import com.ultratv.tv.nativeapp.ui.common.design
import com.ultratv.tv.nativeapp.ui.common.rememberEpgClock
import com.ultratv.tv.nativeapp.ui.design.FocusSurface
import com.ultratv.tv.nativeapp.ui.design.Icons
import com.ultratv.tv.nativeapp.ui.design.Manrope
import com.ultratv.tv.nativeapp.ui.design.Sora
import com.ultratv.tv.nativeapp.ui.design.SwitchPrefRow
import com.ultratv.tv.nativeapp.ui.design.Text
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.design.designT
import com.ultratv.tv.nativeapp.ui.design.spx
import com.ultratv.tv.nativeapp.ui.mobile.LocalTouch

// ───────────────────────── accueil : carte « Mon équipe » ─────────────────────────

/**
 * Carte « Mon équipe » de l'accueil TV (rubrique Sport activée, équipe choisie) : l'équipe et son classement, le direct
 * ou le prochain match avec ses chaînes, le dernier résultat (masqué en mode sans spoiler). OK sur le match en cours ou à
 * venir lance la meilleure chaîne trouvée ; ailleurs, ouvre l'espace Sport.
 */
@Composable
fun MyTeamHomeSection(onPlayChannel: (ChannelEntity) -> Unit, onOpenSport: () -> Unit, vm: MyTeamViewModel = hiltViewModel(), sportVm: SportViewModel = hiltViewModel()) {
    val summary by vm.summary.collectAsStateWithLifecycle()
    val noSpoiler by vm.noSpoiler.collectAsStateWithLifecycle()
    val st by sportVm.state.collectAsStateWithLifecycle()
    val badges by sportVm.badges.collectAsStateWithLifecycle()
    val s = summary ?: return
    val clock = rememberEpgClock()
    androidx.compose.runtime.CompositionLocalProvider(LocalTeamBadges provides badges) {
        MyTeamCard(s, noSpoiler, st.entries, clock.value, onPlayChannel, onOpenSport)
    }
}

/** Carte « Mon équipe » (sans ViewModel : testable). [entries] : programmes de sport du guide (chaînes du match). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun MyTeamCard(
    s: MyTeamSummary, noSpoiler: Boolean, entries: List<SportEntry>, nowMs: Long,
    onPlayChannel: (ChannelEntity) -> Unit, onOpenSport: () -> Unit,
) {
    val D = LocalDs.current
    val locale = remember(D.lang) { DisplayFormats.sportLocale(D.lang) }
    val league = LeagueCatalog.of(s.team.league)
    val current = s.live ?: s.next
    val channels = remember(current, entries) { current?.let { LeagueChannels.channelsFor(it, entries) }.orEmpty() }
    Column(verticalArrangement = Arrangement.spacedBy(14.design)) {
        Text(D.sportMyTeam, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 26.spx, maxLines = 1)
        // Au téléphone, les trois cartes (≈ 700 dp) défilent de côté au lieu d'être coupées.
        val touch = com.ultratv.tv.nativeapp.ui.mobile.LocalTouch.current
        Row(Modifier.then(if (touch) Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier).focusRestorer().focusGroup(), horizontalArrangement = Arrangement.spacedBy(18.design)) {
            // Équipe : écusson, nom, ligue, rang, fiche, forme.
            Tile(onOpenSport, Modifier.width(470.design)) { f ->
                Row(horizontalArrangement = Arrangement.spacedBy(18.design), verticalAlignment = Alignment.CenterVertically) {
                    TeamCrest(s.team.name, s.badge, 84.design)
                    Column(verticalArrangement = Arrangement.spacedBy(4.design)) {
                        Text(s.team.name, color = ink(f), fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 26.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val row = s.standing
                        val rank = if (row?.rank != null && s.groupSize != null) D.sportMyTeamRank(row.rank, s.groupSize) else null
                        Text(listOfNotNull(league?.name, rank, row?.group?.let { D.sportConference(it) }).joinToString(" · "), color = ink2(f), fontFamily = Manrope, fontSize = 17.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val record = row?.let { MyTeamLogic.record(it, league?.kind) }
                        if (!noSpoiler && (record != null || row?.points != null)) Text(
                            listOfNotNull(record?.let { D.sportMyTeamRecord(it) }, row?.points?.let { D.sportMyTeamPoints(it) }).joinToString(" · "),
                            color = ink(f), fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 18.spx, maxLines = 1,
                        )
                        if (!noSpoiler && s.form.isNotEmpty()) TeamForm(D, s.form)
                    }
                }
            }
            // Direct ou prochain match : heure, adversaire, domicile / extérieur, chaînes ; OK lance la chaîne.
            val first = channels.firstOrNull()
            Tile({ if (first != null) onPlayChannel(first.channel) else onOpenSport() }, Modifier.width(520.design)) { f ->
                Column(verticalArrangement = Arrangement.spacedBy(6.design)) {
                    val live = s.live
                    Text(if (live != null) D.sportLgLive else D.sportMyTeamNext, color = if (live != null && !f) Ux.Accent else ink2(f), fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 17.spx, maxLines = 1)
                    if (current == null) Text(D.sportMyTeamNoGame, color = ink(f), fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 22.spx, maxLines = 2)
                    else {
                        MatchLine(current, s.team.name, f)
                        val where = if (MyTeamLogic.isHome(current, s.team.name)) D.sportMyTeamHome else D.sportMyTeamAway
                        val whenText = if (live != null) {
                            val score = MyTeamLogic.scoreFor(live, s.team.name)
                            listOfNotNull(if (noSpoiler) D.sportMyTeamHidden else score?.let { "${it.first} – ${it.second}" }, live.progress?.let { D.sportClock(it) }).joinToString(" · ")
                        } else current.startMs?.let { "${shortDay(D, SportLogic.dayStart(it), nowMs, locale)} ${EpgClock.hm(it)}" }.orEmpty()
                        Text(listOf(whenText, where).filter { it.isNotEmpty() }.joinToString(" · "), color = ink(f), fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 20.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (channels.isEmpty()) Text(D.sportMatchNoChannel, color = ink2(f), fontFamily = Manrope, fontSize = 16.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        else Row(horizontalArrangement = Arrangement.spacedBy(8.design)) { ChanChips(channels, max = 3, fontSp = 16, focused = f) }
                    }
                }
            }
            // Dernier résultat.
            val last = s.last
            if (last != null) Tile(onOpenSport, Modifier.width(400.design)) { f ->
                Column(verticalArrangement = Arrangement.spacedBy(6.design)) {
                    Text(D.sportMyTeamLast, color = ink2(f), fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 17.spx, maxLines = 1)
                    MatchLine(last, s.team.name, f)
                    val score = MyTeamLogic.scoreFor(last, s.team.name)
                    val verdict = when (MyTeamLogic.outcome(last, s.team.name)) { TeamOutcome.WIN -> D.sportMyTeamWin; TeamOutcome.LOSS -> D.sportMyTeamLoss; TeamOutcome.DRAW -> D.sportMyTeamDraw; null -> null }
                    val result = if (noSpoiler) D.sportMyTeamHidden else listOfNotNull(verdict, score?.let { "${it.first} – ${it.second}" }).joinToString(" ")
                    val color = if (noSpoiler || f) ink(f) else when (MyTeamLogic.outcome(last, s.team.name)) { TeamOutcome.WIN -> WinGreen; TeamOutcome.LOSS -> LossRed; else -> Ux.Text }
                    Text(result, color = color, fontFamily = Sora, fontWeight = FontWeight.ExtraBold, fontSize = 22.spx, maxLines = 1)
                    last.startMs?.let { Text(shortDay(D, SportLogic.dayStart(it), nowMs, locale), color = ink2(f), fontFamily = Manrope, fontSize = 16.spx, maxLines = 1) }
                }
            }
        }
    }
}

/** « Adversaire » précédé de « contre » implicite : écusson et nom de l'adversaire. */
@Composable
private fun MatchLine(m: LeagueMatch, team: String, focused: Boolean) {
    val opp = MyTeamLogic.opponent(m, team)
    val oppBadge = if (MyTeamLogic.isHome(m, team)) m.awayBadge else m.homeBadge
    Row(horizontalArrangement = Arrangement.spacedBy(12.design), verticalAlignment = Alignment.CenterVertically) {
        Text(if (MyTeamLogic.isHome(m, team)) "vs" else "@", color = ink2(focused), fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 20.spx, maxLines = 1)
        TeamCrest(opp, oppBadge, 40.design)
        Text(opp ?: m.title, color = ink(focused), fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 24.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Tile(onClick: () -> Unit, modifier: Modifier, content: @Composable (Boolean) -> Unit) {
    FocusSurface(
        onClick = onClick, shape = RoundedCornerShape(24.design), bg = Ux.Card, focusedBg = Ux.Cta, focusedScale = 1.02f, ringWidth = 0.dp,
        modifier = modifier.height(196.designT),
    ) { f -> Box(Modifier.fillMaxSize().padding(horizontal = 24.design, vertical = 18.design), contentAlignment = Alignment.CenterStart) { content(f) } }
}

private val WinGreen = Color(0xFF22C55E)
private val LossRed = Color(0xFFF0505A)

/** Cinq derniers résultats : vert (victoire), rouge (défaite), gris (nul), initiale du mot dans la langue de l'appli. */
@Composable
private fun TeamForm(D: DesignStrings, form: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.design)) {
        for (c in form) {
            val (bg, word) = when (c) { 'W' -> WinGreen to D.sportMyTeamWin; 'L' -> LossRed to D.sportMyTeamLoss; else -> Ux.Muted to D.sportMyTeamDraw }
            Box(Modifier.width(30.design).height(30.design).background(bg, RoundedCornerShape(8.design)), contentAlignment = Alignment.Center) {
                Text(word.take(1).uppercase(), color = Color(0xFF0A0F1E), fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 14.spx, maxLines = 1)
            }
        }
    }
}

private fun ink(f: Boolean) = if (f) Ux.TextOnLight else Ux.Text
private fun ink2(f: Boolean) = if (f) Ux.OnFocus2 else Ux.Text2

// ───────────────────────── choix de l'équipe ─────────────────────────

/** Pastille « Mon équipe » de l'en-tête Sport : nom de l'équipe choisie, sinon « Mon équipe ». */
@Composable
internal fun MyTeamPill(D: DesignStrings, team: FavoriteTeam?, onClick: () -> Unit) =
    SportPill(team?.name ?: D.sportMyTeam, onClick, active = team != null, icon = Icons.Heart)

/**
 * Sélecteur plein écran : pastilles des ligues, puis la grille des équipes de la ligue affichée (classement, à défaut le
 * calendrier). OK enregistre l'équipe du profil ; « Aucune équipe » retire la carte de l'accueil.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun MyTeamPicker(
    D: DesignStrings, leagues: List<com.ultratv.tv.nativeapp.data.sport.League>, current: FavoriteTeam?,
    pick: PickState, onLeague: (String) -> Unit, onChoose: (FavoriteTeam?) -> Unit, onClose: () -> Unit,
    alertOn: Boolean = true, onAlert: (Boolean) -> Unit = {},
    /** Fiche de l'équipe choisie (LNH seulement) ; null = pas de bouton. */
    onSheet: (() -> Unit)? = null,
) {
    val touch = LocalTouch.current
    val (league, teams) = pick
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    ModalFocusScope(onBack = onClose, modifier = Modifier.background(Ux.Bg)) {
        Column(Modifier.fillMaxSize().padding(horizontal = if (touch) 16.dp else 72.design, vertical = 44.design), verticalArrangement = Arrangement.spacedBy(22.design)) {
            Text(D.sportMyTeam, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.ExtraBold, fontSize = (if (touch) 32 else 48).spx, maxLines = 1)
            Text(D.sportMyTeamHint, color = Ux.Text2, fontFamily = Manrope, fontSize = 21.spx, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Sans équipe, rien à annoncer. Le premier focus reste sur la ligue : l'interrupteur est juste au-dessus.
            if (current != null) SwitchPrefRow(D.sportTeamAlert, alertOn, hint = D.sportTeamAlertHint, onChange = onAlert)
            if (current != null && onSheet != null) Row { SportPill("${D.sportTeamSheet} · ${current.name}", onSheet) }
            LazyRow(Modifier.focusRestorer().focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.design), contentPadding = PaddingValues(vertical = 6.design)) {
                items(leagues.size) { i ->
                    val l = leagues[i]
                    Box(if (l.key == league) Modifier.focusRequester(firstFocus) else Modifier) { SportPill(l.name, { onLeague(l.key) }, active = l.key == league) }
                }
            }
            when {
                teams == null -> Text(D.loading, color = Ux.Text2, fontFamily = Manrope, fontSize = 24.spx)
                teams.isEmpty() -> Text(D.sportLgUnavailable, color = Ux.Text2, fontFamily = Manrope, fontSize = 24.spx)
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(if (touch) 160.dp else 330.design), Modifier.fillMaxWidth().focusRestorer().focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(14.design), verticalArrangement = Arrangement.spacedBy(14.design),
                    contentPadding = PaddingValues(bottom = 40.design),
                ) {
                    if (current != null) item(key = "none") { TeamChoice(D.sportMyTeamNone, null, false) { onChoose(null) } }
                    items(teams, key = { it.first }) { (name, badge) ->
                        val mine = current != null && current.league == league && MyTeamLogic.isTeam(name, current.name)
                        TeamChoice(name, badge, mine) { if (league != null) onChoose(FavoriteTeam(league, name)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TeamChoice(name: String, badge: String?, selected: Boolean, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick, shape = RoundedCornerShape(20.design), bg = if (selected) Ux.NowTint else Ux.Card, focusedBg = Ux.Cta, focusedScale = 1.03f, ringWidth = 0.dp,
        modifier = Modifier.fillMaxWidth().height(84.designT),
    ) { f ->
        Row(Modifier.fillMaxSize().padding(horizontal = 18.design), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.design)) {
            TeamCrest(name, badge, 48.design)
            Text(name, color = if (f) Ux.TextOnLight else if (selected) Ux.AccentInk else Ux.Text, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 19.spx, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
    }
}

/** Branchement du sélecteur dans l'espace Sport : ouvert par la pastille « Mon équipe ». */
@Composable
internal fun MyTeamPickerHost(D: DesignStrings, leagues: List<com.ultratv.tv.nativeapp.data.sport.League>, vm: MyTeamViewModel, onSheet: (String) -> Unit = {}) {
    val pick by vm.pick.collectAsStateWithLifecycle()
    val current by vm.team.collectAsStateWithLifecycle()
    val alertOn by vm.alertOn.collectAsStateWithLifecycle()
    // Android 13+ : sans cette permission, l'alerte ne s'afficherait que dans l'appli ouverte.
    val ctx = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val askNotifications = {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) runCatching { notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }
    // Équipe choisie avant l'arrivée de cette option (active par défaut) : demandée à l'ouverture du sélecteur.
    val open = pick.first != null
    androidx.compose.runtime.LaunchedEffect(open) { if (open && current != null && alertOn) askNotifications() }
    if (!open) return
    MyTeamPicker(
        D, leagues, current, pick, onLeague = vm::showPicker,
        onChoose = { t -> vm.setTeam(t); vm.closePicker(); if (t != null) { if (alertOn) askNotifications(); Toaster.ok(D.sportMyTeamSaved(t.name)) } },
        onClose = vm::closePicker,
        alertOn = alertOn,
        onAlert = { on -> vm.setAlert(on); if (on) askNotifications() },
        onSheet = current?.takeIf { it.league == "nhl" }?.let { t -> { onSheet(t.name) } },
    )
}
