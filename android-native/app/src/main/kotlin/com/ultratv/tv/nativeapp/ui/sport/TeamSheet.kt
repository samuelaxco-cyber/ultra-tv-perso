package com.ultratv.tv.nativeapp.ui.sport

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ultratv.tv.nativeapp.data.sport.HockeyClock
import com.ultratv.tv.nativeapp.data.sport.LeagueMatch
import com.ultratv.tv.nativeapp.data.sport.MatchState
import com.ultratv.tv.nativeapp.data.sport.SplitRecord
import com.ultratv.tv.nativeapp.data.sport.SportLogic
import com.ultratv.tv.nativeapp.data.sport.SpoilerLogic
import com.ultratv.tv.nativeapp.data.sport.TeamSheet
import com.ultratv.tv.nativeapp.i18n.DesignStrings
import com.ultratv.tv.nativeapp.i18n.sportBack
import com.ultratv.tv.nativeapp.i18n.sportLgLive
import com.ultratv.tv.nativeapp.i18n.sportMyTeamHidden
import com.ultratv.tv.nativeapp.i18n.sportMyTeamPoints
import com.ultratv.tv.nativeapp.i18n.sportSpoilerShowAll
import com.ultratv.tv.nativeapp.i18n.sportTeamAtHome
import com.ultratv.tv.nativeapp.i18n.sportTeamFaceoffs
import com.ultratv.tv.nativeapp.i18n.sportTeamGamesPlayed
import com.ultratv.tv.nativeapp.i18n.sportTeamGoalsAgainst
import com.ultratv.tv.nativeapp.i18n.sportTeamGoalsFor
import com.ultratv.tv.nativeapp.i18n.sportTeamLast
import com.ultratv.tv.nativeapp.i18n.sportTeamLossStreak
import com.ultratv.tv.nativeapp.i18n.sportTeamNext
import com.ultratv.tv.nativeapp.i18n.sportTeamOnRoad
import com.ultratv.tv.nativeapp.i18n.sportTeamPenaltyKill
import com.ultratv.tv.nativeapp.i18n.sportTeamPowerPlay
import com.ultratv.tv.nativeapp.i18n.sportTeamRank
import com.ultratv.tv.nativeapp.i18n.sportTeamRecord
import com.ultratv.tv.nativeapp.i18n.sportTeamSave
import com.ultratv.tv.nativeapp.i18n.sportTeamSeason
import com.ultratv.tv.nativeapp.i18n.sportTeamSheet
import com.ultratv.tv.nativeapp.i18n.sportTeamShotsAgainst
import com.ultratv.tv.nativeapp.i18n.sportTeamShotsFor
import com.ultratv.tv.nativeapp.i18n.sportTeamUnavailable
import com.ultratv.tv.nativeapp.i18n.sportTeamWinStreak
import com.ultratv.tv.nativeapp.ui.common.EpgClock
import com.ultratv.tv.nativeapp.ui.common.ModalFocusScope
import com.ultratv.tv.nativeapp.ui.common.design
import com.ultratv.tv.nativeapp.ui.common.uniqueItems
import com.ultratv.tv.nativeapp.ui.design.FocusSurface
import com.ultratv.tv.nativeapp.ui.design.Manrope
import com.ultratv.tv.nativeapp.ui.design.Sora
import com.ultratv.tv.nativeapp.ui.design.Text
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.design.spx
import com.ultratv.tv.nativeapp.ui.mobile.LocalTouch
import java.util.Locale

/**
 * Fiche d'une équipe de la LNH (plein écran) : classement et bilan, statistiques de la saison, derniers résultats et
 * prochains matchs (OK ouvre la feuille du match). Une valeur absente est omise.
 * Télé : trois colonnes ; téléphone : une seule colonne qui défile.
 */
@Composable
internal fun TeamSheetScreen(
    D: DesignStrings, t: TeamState, noSpoiler: Boolean, revealed: Boolean, revealedMatches: Set<String>,
    onReveal: () -> Unit, onOpenMatch: (LeagueMatch) -> Unit, onClose: () -> Unit,
    nowMs: Long = remember { System.currentTimeMillis() },
) {
    val touch = LocalTouch.current
    val hidden = noSpoiler && !revealed
    ModalFocusScope(onBack = onClose, modifier = Modifier.background(Ux.Bg)) {
        val pad = if (touch) 16.dp else 72.design
        if (touch) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad), verticalArrangement = Arrangement.spacedBy(16.design)) {
            SportPill(D.sportBack, onClose)
            TeamHead(D, t, hidden, touch = true)
            if (hidden) HiddenPanel(D, onReveal, Modifier.fillMaxWidth())
            else {
                RecordPanel(D, t, Modifier.fillMaxWidth())
                SeasonPanel(D, t.sheet, Modifier.fillMaxWidth())
            }
            Panel(D.sportTeamLast + " · " + D.sportTeamNext, Modifier.fillMaxWidth()) {
                if (t.loadingGames) Waiting()
                else if (t.games.isEmptyGames()) Note(D.sportTeamUnavailable)
                else {
                    val games = t.games!!
                    if (games.recent.isNotEmpty()) SubHead(D.sportTeamLast)
                    for (m in games.recent) GameRow(D, m, noSpoiler && !revealed && m.id !in revealedMatches, nowMs, onOpenMatch)
                    if (games.next.isNotEmpty()) SubHead(D.sportTeamNext)
                    for (m in games.next) GameRow(D, m, noSpoiler && !revealed && m.id !in revealedMatches, nowMs, onOpenMatch)
                }
            }
        } else Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = 44.design), verticalArrangement = Arrangement.spacedBy(28.design)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.design)) {
                SportPill(D.sportBack, onClose)
                TeamHead(D, t, hidden, touch = false)
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.design)) {
                if (hidden) HiddenPanel(D, onReveal, Modifier.weight(1f).fillMaxHeight())
                else {
                    RecordPanel(D, t, Modifier.weight(0.8f).fillMaxHeight())
                    SeasonPanel(D, t.sheet, Modifier.weight(1f).fillMaxHeight())
                }
                Panel(D.sportTeamLast, Modifier.weight(1.1f).fillMaxHeight()) {
                    if (t.loadingGames) Waiting()
                    else if (t.games.isEmptyGames()) Note(D.sportTeamUnavailable)
                    else LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.design), contentPadding = PaddingValues(bottom = 8.design)) {
                        val games = t.games!!
                        uniqueItems(games.recent, key = { "r-${it.id}" }) { m -> GameRow(D, m, noSpoiler && !revealed && m.id !in revealedMatches, nowMs, onOpenMatch) }
                        if (games.next.isNotEmpty()) item(key = "next-head") { SubHead(D.sportTeamNext) }
                        uniqueItems(games.next, key = { "n-${it.id}" }) { m -> GameRow(D, m, noSpoiler && !revealed && m.id !in revealedMatches, nowMs, onOpenMatch) }
                    }
                }
            }
        }
    }
}

private fun com.ultratv.tv.nativeapp.data.sport.TeamGames?.isEmptyGames() = this == null || (recent.isEmpty() && next.isEmpty())

/** Écusson, nom, puis « rang · conférence · V-D-DP · points » (masqué en mode sans spoiler). */
@Composable
private fun TeamHead(D: DesignStrings, t: TeamState, hidden: Boolean, touch: Boolean) {
    val row = t.row
    val line = if (hidden) "" else listOfNotNull(
        (t.sheet?.rank ?: row?.rank)?.let { D.sportTeamRank(it) },
        row?.group?.let { D.sportConference(it) },
        recordText(t.sheet?.wins ?: row?.win, t.sheet?.losses ?: row?.loss, t.sheet?.otLosses ?: row?.draw),
        (t.sheet?.points ?: row?.points)?.let { D.sportMyTeamPoints(it) },
    ).joinToString(" · ")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.design)) {
        TeamCrest(t.name, t.badge, if (touch) 56.dp else 96.design)
        Column {
            Text(t.name, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.ExtraBold, fontSize = (if (touch) 28 else 46).spx, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, color = Ux.Text2, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = (if (touch) 18 else 24).spx, maxLines = 3)
        }
    }
}

private fun recordText(w: Int?, l: Int?, ot: Int?): String? = if (w != null && l != null && ot != null) "$w-$l-$ot" else null
private fun recordText(s: SplitRecord?): String? = s?.let { recordText(it.wins, it.losses, it.otLosses) }

@Composable
private fun HiddenPanel(D: DesignStrings, onReveal: () -> Unit, modifier: Modifier) {
    Panel(D.sportTeamSheet, modifier) {
        Note(D.sportMyTeamHidden)
        SportPill(D.sportSpoilerShowAll, onReveal)
    }
}

@Composable
private fun RecordPanel(D: DesignStrings, t: TeamState, modifier: Modifier) {
    val s = t.sheet
    Panel(D.sportTeamRecord, modifier) {
        if (s == null) { if (t.loadingSheet) Waiting() else Note(D.sportTeamUnavailable) }
        else {
            StatLine(D.sportTeamRecord, recordText(s.wins, s.losses, s.otLosses))
            StatLine(D.sportTeamAtHome, recordText(s.home))
            StatLine(D.sportTeamOnRoad, recordText(s.away))
            val streak = s.streak
            if (streak != null && streak != 0) StatLine(if (streak > 0) D.sportTeamWinStreak else D.sportTeamLossStreak, kotlin.math.abs(streak).toString())
            StatLine(D.sportTeamGamesPlayed, s.gamesPlayed?.toString())
        }
    }
}

@Composable
private fun SeasonPanel(D: DesignStrings, s: TeamSheet?, modifier: Modifier) {
    Panel(D.sportTeamSeason, modifier) {
        if (s == null) return@Panel
        StatLine(D.sportTeamGoalsFor, s.goalsFor?.let { decimal(D, it, 2) })
        StatLine(D.sportTeamGoalsAgainst, s.goalsAgainst?.let { decimal(D, it, 2) })
        StatLine(D.sportTeamShotsFor, s.shotsFor?.let { decimal(D, it, 1) })
        StatLine(D.sportTeamShotsAgainst, s.shotsAgainst?.let { decimal(D, it, 1) })
        StatLine(D.sportTeamPowerPlay, s.powerPlayPct?.let { decimal(D, it, 1) + " %" })
        StatLine(D.sportTeamPenaltyKill, s.penaltyKillPct?.let { decimal(D, it, 1) + " %" })
        StatLine(D.sportTeamFaceoffs, s.faceoffPct?.let { decimal(D, it, 1) + " %" })
        StatLine(D.sportTeamSave, s.savePct?.let { decimal(D, it, 1) + " %" })
    }
}

/** Nombre avec la virgule ou le point de la langue choisie, chiffres latins. */
@Composable
private fun decimal(D: DesignStrings, v: Double, digits: Int): String {
    val locale: Locale = remember(D.lang) { com.ultratv.tv.nativeapp.i18n.DisplayFormats.sportLocale(D.lang) }
    return String.format(com.ultratv.tv.nativeapp.i18n.DisplayLocale.latin(locale), "%.${digits}f", v)
}

/** Une statistique « libellé … valeur » ; rien si la valeur manque. */
@Composable
private fun StatLine(label: String, value: String?) {
    if (value == null) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.design)) {
        Text(label, color = Ux.Text2, fontFamily = Manrope, fontSize = 21.spx, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(value, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 23.spx, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun SubHead(title: String) = Text(title, color = Ux.Text2, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 22.spx, maxLines = 1)

@Composable
private fun Note(text: String) = Text(text, color = Ux.Text2, fontFamily = Manrope, fontSize = 21.spx)

@Composable
private fun Waiting() = Note("…")

/** Un match de l'équipe : jour, équipes, puis score (terminé ou en cours) ou heure (à venir) ; OK ouvre sa feuille. */
@Composable
private fun GameRow(D: DesignStrings, m: LeagueMatch, hideScore: Boolean, nowMs: Long, onOpen: (LeagueMatch) -> Unit) {
    val locale: Locale = remember(D.lang) { com.ultratv.tv.nativeapp.i18n.DisplayFormats.sportLocale(D.lang) }
    val day = m.startMs?.let { shortDay(D, SportLogic.dayStart(it), nowMs, locale) }.orEmpty()
    val title = if (m.home != null && m.away != null) "${m.home} – ${m.away}" else m.title
    val show = !(hideScore && SpoilerLogic.hasSpoiler(m))
    val end = when {
        m.state == MatchState.PRE -> m.startMs?.let { EpgClock.hm(it) }
        !show -> null
        m.hasScore -> "${m.homeScore} – ${m.awayScore}"
        else -> null
    }
    val after = m.progress?.takeIf { show && m.state == MatchState.POST && it.startsWith(HockeyClock.PREFIX) }?.let { D.sportClock(it) }
    val sub = listOfNotNull(day.takeIf { it.isNotEmpty() }, D.sportLgLive.takeIf { m.state == MatchState.LIVE }, after).joinToString(" · ")
    FocusSurface(onClick = { onOpen(m) }, shape = RoundedCornerShape(16.design), bg = Ux.Button, focusedBg = Ux.Cta, focusedScale = 1f, ringWidth = 4.design, modifier = Modifier.fillMaxWidth()) { f ->
        val c1 = if (f) Ux.TextOnLight else Ux.Text
        val c2 = if (f) Ux.OnFocus2 else Ux.Text2
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.design, vertical = 12.design), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.design)) {
            Column(Modifier.weight(1f)) {
                Text(title, color = c1, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 20.spx, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (sub.isNotEmpty()) Text(sub, color = c2, fontFamily = Manrope, fontSize = 17.spx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (end != null) Text(end, color = c1, fontFamily = Sora, fontWeight = FontWeight.ExtraBold, fontSize = 24.spx, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        }
    }
}
