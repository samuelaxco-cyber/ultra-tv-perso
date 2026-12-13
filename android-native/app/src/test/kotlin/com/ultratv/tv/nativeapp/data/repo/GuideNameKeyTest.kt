package com.ultratv.tv.nativeapp.data.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuideNameKeyTest {
    @Test fun variantes_memeCle() {
        assertEquals("TVA", GuideNameKey.of("CA: TVA HD RAW 60FPS"))
        assertEquals("TVA", GuideNameKey.of("CA FR: TVA HD"))
        assertEquals("TVA", GuideNameKey.of("TVA (FHD)"))
        assertEquals("RDS 2", GuideNameKey.of("CA FR: RDS 2 HD"))
        assertEquals("BLOOMBERG TV", GuideNameKey.of("US: Bloomberg TV 60 FPS"))
    }
    @Test fun bouquetEtLettresSurelevees() {
        assertEquals("AMC CANADA", GuideNameKey.of("PRIME: AMC CANADA ᴿᴬᵂ"))
        assertEquals("ADULT SWIM", GuideNameKey.of("PRIME: ADULT SWIM ᴿᴬᵂ"))
        assertEquals("ADULT SWIM", GuideNameKey.of("CA: ADULT SWIM HD"))
        assertEquals("BLOOMBERG TV+", GuideNameKey.of("PRIME: BLOOMBERG TV+ ᴿᴬᵂ"))
    }
    @Test fun decalee_distincte() { assertEquals("TVA +1", GuideNameKey.of("CA: TVA +1 HD")) }
    @Test fun tropVague() { assertNull(GuideNameKey.of("CA: HD")); assertNull(GuideNameKey.of("")) }
}
