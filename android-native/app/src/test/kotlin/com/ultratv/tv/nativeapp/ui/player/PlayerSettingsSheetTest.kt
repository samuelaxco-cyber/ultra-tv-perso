package com.ultratv.tv.nativeapp.ui.player

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.player.VoiceBoost
import com.ultratv.tv.nativeapp.i18n.AppLang
import com.ultratv.tv.nativeapp.i18n.I18n
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.LocalStrings
import com.ultratv.tv.nativeapp.i18n.designStringsFor
import com.ultratv.tv.nativeapp.i18n.stringsFor
import com.ultratv.tv.nativeapp.ui.mobile.LocalTouch
import com.ultratv.tv.nativeapp.ui.player.engine.AspectMode
import com.ultratv.tv.nativeapp.ui.player.engine.BufferPreset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Menu « Réglages de lecture » (1.5.37) : liste des réglages avec leur valeur, pages de choix, retour ; rendus en PNG. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class PlayerSettingsSheetTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    internal fun sample(live: Boolean, sound: SoundModel? = null, tracks: Int = 3) = PlayerSettingsModel(
        title = if (live) "RDS" else "Sonnet",
        audio = listOf(SettingsChoice("a1", "Français · AAC 5.1"), SettingsChoice("a2", "English · AAC 5.1"), SettingsChoice("a3", "English · AAC stéréo")).take(tracks),
        audioSelected = "a1", subtitleValue = "Désactivés",
        aspect = AspectMode.FIT,
        aspects = listOf(SettingsChoice(AspectMode.FIT, "Ajusté"), SettingsChoice(AspectMode.FILL, "Remplir"), SettingsChoice(AspectMode.ZOOM, "Zoom"), SettingsChoice(AspectMode.R16_9, "16:9"), SettingsChoice(AspectMode.R4_3, "4:3")),
        speed = if (live) null else 1f, speeds = listOf(0.5f, 1f, 1.25f, 1.5f, 2f).map { SettingsChoice(it, speedLabel(it)) },
        engine = "auto", engines = listOf(SettingsChoice("auto", "Automatique"), SettingsChoice("exo", "ExoPlayer"), SettingsChoice("vlc", "VLC")), engineCaption = "Automatique → ExoPlayer",
        decoder = "auto", decoders = listOf(SettingsChoice("auto", "Automatique"), SettingsChoice("hw", "Matériel"), SettingsChoice("sw", "Logiciel")), decoderCaption = "Automatique → Matériel",
        buffer = BufferPreset.AUTO, buffers = listOf(SettingsChoice(BufferPreset.AUTO, "Automatique"), SettingsChoice(BufferPreset.LOW_LATENCY, "Faible délai"), SettingsChoice(BufferPreset.BALANCED, "Équilibrée"), SettingsChoice(BufferPreset.STABLE, "Stable")),
        playerValue = "Automatique · ExoPlayer · Matériel", statsValue = "3840×1608 · HEVC · 18,2 Mb/s", statsOnVideo = false,
        canExternal = true, handoff = emptyList(),
        labels = SettingsLabels("Audio", "Sous-titres", "Format", "Vitesse", "Lecteur", "Statistiques", "Moteur de lecture", "Décodage", "Mémoire tampon",
            "Revenir en automatique", "Lecteur externe", "Envoyer vers", "sur la vidéo"),
        sound = sound,
    )

    internal fun sound(delayMs: Int = 100) = SoundModel(
        label = "Son", summary = "+100 ms · Voix plus fortes : Un peu",
        delayTitle = "Décalage du son", delayMs = delayMs, delayHint = "La voix arrive après les lèvres : −. La voix arrive avant : +.", delaySupported = true,
        voiceTitle = "Voix plus fortes", voice = VoiceBoost.LIGHT,
        voices = listOf(SettingsChoice(VoiceBoost.OFF, "Non"), SettingsChoice(VoiceBoost.LIGHT, "Un peu"), SettingsChoice(VoiceBoost.STRONG, "Beaucoup")),
    )

    private val picked = mutableListOf<String>()
    private var closed = 0
    internal val noActions = PlayerSettingsActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    private val actions = PlayerSettingsActions(
        onAudio = { picked += "audio:$it" }, onSubtitles = { picked += "subs" }, onAspect = { picked += "aspect:$it" }, onSpeed = { picked += "speed:$it" },
        onEngine = { picked += "engine:$it" }, onDecoder = { picked += "dec:$it" }, onBuffer = { picked += "buf:$it" },
        onBackToAuto = { picked += "auto" }, onExternal = { picked += "ext" }, onHandoff = {}, onStatsOnVideo = {}, onClose = { closed++ },
    )

    private fun show(live: Boolean, start: SettingsPage, sound: SoundModel? = null, rtl: Boolean = false, tracks: Int = 3, a: PlayerSettingsActions = actions) {
        I18n.init(ApplicationProvider.getApplicationContext())
        rule.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.French), LocalStrings provides stringsFor(AppLang.French), LocalTouch provides false) {
                val overlays = androidx.compose.runtime.remember { com.ultratv.tv.nativeapp.ui.common.OverlayHost() }
                CompositionLocalProvider(
                    com.ultratv.tv.nativeapp.ui.common.LocalOverlayHost provides overlays,
                    androidx.compose.ui.platform.LocalLayoutDirection provides if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF3A5A7A), Color(0xFF1B2735), Color(0xFF6B4A3A))))) {
                        PlayerSettingsSheet(sample(live, sound, tracks), a, start)
                        com.ultratv.tv.nativeapp.ui.common.OverlayLayer(overlays)
                    }
                }
            }
        }
        settle()
    }

    /** Laisse passer les essais de focus initial (relancés toutes les 40 ms). */
    private fun settle() { rule.waitForIdle(); rule.mainClock.advanceTimeBy(600); rule.waitForIdle() }

    private fun shot(name: String) {
        File("build/outputs/ui-v2").mkdirs()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File("build/outputs/ui-v2/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun key(k: Key) {
        // Retour passe par l'activité (BackHandler), comme sur la télé.
        if (k == Key.Back) rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        else rule.onRoot().performKeyInput { pressKey(k) }
        settle()
    }

    @Test fun liste_puisLecteur_puisRetour() {
        show(live = false, start = SettingsPage.MAIN)
        // Valeurs visibles d'un coup d'œil ; focus sur « Lecteur ».
        rule.onNodeWithText("Français · AAC 5.1").assertExists()
        rule.onNodeWithText("Automatique · ExoPlayer · Matériel").assertExists()
        key(Key.Enter)
        rule.onNodeWithText("Moteur de lecture".uppercase()).assertExists()
        key(Key.DirectionRight); key(Key.Enter)
        assertEquals("engine:exo", picked.last())
        // Retour : la liste, focus revenu sur la ligne « Lecteur ».
        key(Key.Back)
        rule.onNodeWithText("Automatique · ExoPlayer · Matériel").assertExists()
        assertEquals(0, closed)
        key(Key.Back)
        assertEquals(1, closed)
    }

    private val soundActions = PlayerSettingsActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, onDelay = { picked += "delay:$it" }, onVoice = { picked += "voice:$it" })

    @Test fun son_reglagesAuDPad_leMenuResteOuvert_retourSurSon() {
        show(live = false, start = SettingsPage.MAIN, sound = sound(), a = soundActions, tracks = 1)
        rule.onNodeWithText("Son").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        key(Key.Enter)
        key(Key.DirectionRight)
        assertEquals("delay:150", picked.last())
        key(Key.DirectionLeft)
        assertEquals("delay:50", picked.last())
        key(Key.Enter)
        assertEquals("delay:0", picked.last())
        key(Key.DirectionDown); key(Key.Enter)
        assertEquals(true, picked.last().startsWith("voice:"))
        key(Key.Back)
        rule.onNodeWithText("Son").assertIsFocused()
        rule.onNodeWithText("Automatique · ExoPlayer · Matériel").assertExists()
    }

    @Test fun son_enArabe_lesFlechesSuiventLeMiroir() {
        show(live = false, start = SettingsPage.SOUND, sound = sound(), rtl = true, a = soundActions, tracks = 1)
        key(Key.DirectionRight)
        assertEquals("delay:50", picked.last())
    }

    @Test fun ouvertSurAudio_unChoixFerme() {
        show(live = true, start = SettingsPage.AUDIO)
        rule.onNodeWithText("Français · AAC 5.1").assertIsFocused()
        key(Key.DirectionDown); key(Key.Enter)
        assertEquals("audio:a2", picked.last())
        assertEquals(1, closed)
    }

    /** Bouton « Son » de la barre, sans choix de piste : pas de liste, on arrive sur le décalage. */
    private fun sansChoixDePiste(tracks: Int) {
        show(live = true, start = SettingsPage.AUDIO, sound = sound(), a = soundActions, tracks = tracks)
        rule.onNodeWithText("Français · AAC 5.1").assertDoesNotExist()
        rule.onNodeWithText("—").assertDoesNotExist()
        key(Key.DirectionRight)
        assertEquals("delay:150", picked.last())
    }

    @Test fun pageSon_aucunePiste() = sansChoixDePiste(0)
    @Test fun pageSon_uneSeulePiste() = sansChoixDePiste(1)

    @Test fun pageSon_plusieursPistes_unChoixLaisseAtteindreLeDecalage() {
        show(live = true, start = SettingsPage.AUDIO, sound = sound(), a = PlayerSettingsActions(
            onAudio = { picked += "audio:$it" }, onSubtitles = {}, onAspect = {}, onSpeed = {}, onEngine = {}, onDecoder = {}, onBuffer = {},
            onBackToAuto = {}, onExternal = {}, onHandoff = {}, onStatsOnVideo = {}, onClose = { closed++ }, onDelay = { picked += "delay:$it" },
        ))
        rule.onNodeWithText("Français · AAC 5.1").assertIsFocused()
        key(Key.DirectionDown); key(Key.Enter)
        assertEquals("audio:a2", picked.last())
        assertEquals(0, closed)
        key(Key.DirectionDown); key(Key.DirectionDown); key(Key.DirectionRight)
        assertEquals("delay:150", picked.last())
        key(Key.Back)
        assertEquals(1, closed)
    }

    @Test fun directSansVitesse() {
        show(live = true, start = SettingsPage.MAIN)
        rule.onNodeWithText("Vitesse").assertDoesNotExist()
        rule.onNodeWithText("Lecteur").assertExists()
    }
}

/** Rendus PNG du menu (le mode graphique natif ne donne pas le focus clavier : on le pose par la sémantique). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class PlayerSettingsSheetRenderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun render(name: String, live: Boolean, start: SettingsPage, focus: String, sound: SoundModel? = null) {
        I18n.init(ApplicationProvider.getApplicationContext())
        val t = PlayerSettingsSheetTest()
        rule.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.French), LocalStrings provides stringsFor(AppLang.French), LocalTouch provides false) {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF3A5A7A), Color(0xFF1B2735), Color(0xFF6B4A3A))))) {
                    PlayerSettingsSheet(t.sample(live, sound), t.noActions, start) {}
                }
            }
        }
        rule.waitForIdle()
        runCatching { rule.onNodeWithText(focus).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) }
        rule.waitForIdle()
        File("build/outputs/ui-v2").mkdirs()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File("build/outputs/ui-v2/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun liste() = render("player-settings-main", live = false, start = SettingsPage.MAIN, focus = "Lecteur")
    @Test fun lecteur() = render("player-settings-player", live = false, start = SettingsPage.PLAYER, focus = "VLC")
    @Test fun son() = render("player-settings-sound", live = false, start = SettingsPage.SOUND, focus = "+100 ms", sound = PlayerSettingsSheetTest().sound())
    @Test fun audio() = render("player-settings-audio", live = true, start = SettingsPage.AUDIO, focus = "English · AAC 5.1")
    @Test fun pageSon() = render("player-settings-son-pistes", live = true, start = SettingsPage.AUDIO, focus = "Français · AAC 5.1", sound = PlayerSettingsSheetTest().sound())
}
