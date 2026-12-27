package com.ultratv.tv.nativeapp.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ultratv.tv.nativeapp.ui.common.design
import com.ultratv.tv.nativeapp.ui.design.DIcon
import com.ultratv.tv.nativeapp.ui.design.FocusSurface
import com.ultratv.tv.nativeapp.ui.design.Manrope
import com.ultratv.tv.nativeapp.ui.design.Text
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.design.spx

/** Largeur et hauteur FIXES d'un bouton de la barre du lecteur (direct, films, séries). */
internal const val TILE_W = 124
internal const val TILE_H = 100

/**
 * Bouton de la barre du lecteur (1.5.38) : icône au-dessus, NOM toujours écrit dessous. Taille fixe : le focus ne change que
 * le fond (accent). Sans icône (−30 / +30, −1 min) : le texte tient lieu d'icône, en plus gros. Actif (favori, veille…) :
 * icône accent.
 */
@Composable
internal fun PlayerTile(
    icon: String, label: String, modifier: Modifier = Modifier, active: Boolean = false, fillIcon: Boolean = false,
    description: String = label, /** Vrai : la tuile s'élargit pour écrire tout son nom. */ grow: Boolean = false, onClick: () -> Unit,
) {
    FocusSurface(
        onClick = onClick, shape = RoundedCornerShape(20.design), bg = Color(0x1FF4F5F7), focusedBg = Ux.Accent, focusedScale = 1f, ringWidth = 0.dp,
        modifier = modifier.then(if (grow) Modifier.widthIn(min = TILE_W.design) else Modifier.width(TILE_W.design)).height(TILE_H.design),
    ) { f ->
        val ink = when { f -> Color.White; active -> Ux.AccentInk; else -> Color(0xFFF4F5F7) }
        Column(
            (if (grow) Modifier.fillMaxHeight().widthIn(min = TILE_W.design) else Modifier.fillMaxSize()).padding(horizontal = if (grow) 18.design else 8.design).semantics { contentDescription = description },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            if (icon.isNotEmpty()) {
                DIcon(icon, 30.design, ink, strokeWidth = 2f, fill = fillIcon)
                Box(Modifier.size(8.design))
                Text(label, color = if (f) Color.White else Color(0xDDF4F5F7), fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 17.spx,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            } else {
                Text(label, color = ink, fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 24.spx, maxLines = 1, textAlign = TextAlign.Center)
            }
        }
    }
}
