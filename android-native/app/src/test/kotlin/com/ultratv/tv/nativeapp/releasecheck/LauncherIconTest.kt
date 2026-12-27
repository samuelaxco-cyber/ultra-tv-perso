package com.ultratv.tv.nativeapp.releasecheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * Icône du menu Fire TV : pour une appli installée hors Appstore, le menu d'Amazon peut ignorer les icônes rangées dans
 * `mipmap` et montrer une case grise. L'icône reste donc un PNG dans `drawable`, assez grand pour la tuile de la télé.
 */
class LauncherIconTest {
    private val res = File("src/main/res")
    private val manifest = File("src/main/AndroidManifest.xml").readText()

    @Test
    fun icones_du_manifeste_dans_drawable() {
        val refs = Regex("""android:(?:icon|roundIcon)="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.filter { "app_icon" in it || "launcher" in it }.toList()
        assertEquals("application et activité, icône et icône ronde", 4, refs.size)
        refs.forEach { assertTrue("$it doit être un drawable", it.startsWith("@drawable/")) }
        assertFalse("aucun dossier mipmap", res.listFiles().orEmpty().any { it.name.startsWith("mipmap") })
    }

    @Test
    fun png_de_la_tuile_tv_carre_et_net() {
        val img = ImageIO.read(File(res, "drawable-xhdpi/app_icon.png"))
        assertEquals(img.width, img.height)
        assertTrue("au moins 256 px : ${img.width}", img.width >= 256)
    }
}
