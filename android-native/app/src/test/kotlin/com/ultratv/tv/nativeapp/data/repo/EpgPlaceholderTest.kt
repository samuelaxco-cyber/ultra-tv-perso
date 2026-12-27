package com.ultratv.tv.nativeapp.data.repo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Faux programmes du fournisseur : reconnus sur le titre entier, jamais par « contient ». */
class EpgPlaceholderTest {
    @Test fun fauxProgrammesReconnus() {
        for (t in listOf(
            "Chaîne non disponible", "CHAINE NON DISPONIBLE", "  Chaîne indisponible ", "Cette chaîne n'est plus disponible.",
            "Cette chaîne n’est plus disponible", "Channel No Longer Available", "CHANNEL NOT AVAILABLE.", "This channel is no longer available",
            "- Canal no disponible -",
        )) assertTrue(t, EpgPlaceholder.isPlaceholder(t))
    }

    @Test fun vraiesEmissionsGardees() {
        for (t in listOf(
            "", "Journal de 20h", "Disponible", "Indisponible", "Chaîne non disponible : l'enquête", "La chaîne non disponible",
            "Available", "Channel No Longer Available - The Story",
        )) assertFalse(t, EpgPlaceholder.isPlaceholder(t))
    }
}
