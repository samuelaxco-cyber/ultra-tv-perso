package com.ultratv.tv.nativeapp.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.ultratv.tv.nativeapp.ui.common.design
import com.ultratv.tv.nativeapp.ui.design.BackdropImage
import com.ultratv.tv.nativeapp.ui.design.Manrope
import com.ultratv.tv.nativeapp.ui.design.Sora
import com.ultratv.tv.nativeapp.ui.design.Text
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.design.spx

/** Titre de l'affiche ciblée, montré en grand au-dessus des rangées (télé). */
@Immutable
data class CatalogPreview(val id: Long, val title: String, val meta: String, val image: String?, val synopsis: String?)

/** Ce qu'on sait tout de suite, sans lire la fiche : titre, année, note. */
internal fun previewOf(p: PosterItem) = CatalogPreview(
    p.id, p.title, listOfNotNull(p.year?.toString(), p.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(java.util.Locale.ROOT, it) }).joinToString(" · "), null, null,
)

/** Grande image à la Netflix : texte à gauche, image paysage à droite. Hauteur fixe (les rangées ne sautent pas) ; jamais ciblable. */
@Composable
internal fun CatalogPreviewPanel(p: CatalogPreview?) {
    val bg = Ux.Bg
    Box(Modifier.fillMaxWidth().height(300.design).testTag("catalog-preview")) {
        if (p == null) return@Box
        if (p.image != null) {
            Box(Modifier.align(Alignment.CenterEnd).width(620.design).fillMaxHeight()) {
                BackdropImage(p.image, Modifier.fillMaxSize(), decodeSize = DpSize(310.dp, 150.dp))
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to bg, 0.45f to bg.copy(alpha = 0f))))
            }
        }
        Column(Modifier.align(Alignment.CenterStart).width(820.design), verticalArrangement = Arrangement.spacedBy(12.design)) {
            Text(p.title, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.ExtraBold, fontSize = 46.spx, lineHeight = 52.spx, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (p.meta.isNotBlank()) Text(p.meta, color = Ux.Text2, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 22.spx, maxLines = 1)
            p.synopsis?.let { Text(it, color = Ux.Text2, fontFamily = Manrope, fontSize = 22.spx, lineHeight = 31.spx, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
    }
}
