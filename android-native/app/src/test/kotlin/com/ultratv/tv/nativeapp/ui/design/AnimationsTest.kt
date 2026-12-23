package com.ultratv.tv.nativeapp.ui.design

import com.ultratv.tv.nativeapp.adaptive.UiEffects
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationsTest {
    @Test fun `le bandeau a la une ne defile qu'au niveau complet`() {
        assertTrue(Animations(AnimationLevel.NORMAL).rotateHero)
        assertFalse(Animations(AnimationLevel.SUBTLE).rotateHero)
        assertFalse(Animations(AnimationLevel.OFF).rotateHero)
    }

    @Test fun `automatique suit le profil de l'appareil`() {
        assertTrue(Animations.resolve(AnimationLevel.AUTO, UiEffects.FULL).rotateHero)
        assertFalse(Animations.resolve(AnimationLevel.AUTO, UiEffects.REDUCED).rotateHero)
        assertFalse(Animations.resolve(AnimationLevel.AUTO, UiEffects.NONE).rotateHero)
    }

    @Test fun `le bandeau change seul, meme sur un appareil modeste, sauf animations desactivees a la main`() {
        for (e in UiEffects.entries) assertTrue("$e", Animations.resolve(AnimationLevel.AUTO, e).autoHero)
        assertTrue(Animations.resolve(AnimationLevel.SUBTLE, UiEffects.NONE).autoHero)
        assertFalse(Animations.resolve(AnimationLevel.OFF, UiEffects.FULL).autoHero)
        // Appareil modeste : ni agrandissement ni fondu, seul le changement de titre reste.
        assertFalse(Animations.resolve(AnimationLevel.AUTO, UiEffects.NONE).rotateHero)
    }

    @Test fun `un choix manuel l'emporte sur le profil`() {
        assertTrue(Animations.resolve(AnimationLevel.NORMAL, UiEffects.NONE).rotateHero)
        assertFalse(Animations.resolve(AnimationLevel.OFF, UiEffects.FULL).rotateHero)
    }
}
