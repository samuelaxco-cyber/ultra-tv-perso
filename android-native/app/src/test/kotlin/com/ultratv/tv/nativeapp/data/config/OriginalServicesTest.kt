package com.ultratv.tv.nativeapp.data.config

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Version perso : aucun hôte du développeur d'origine ne doit être joint (ORIGINAL_WORKER_ENABLED = false). */
class OriginalServicesTest {
    @Test fun hotesDuDeveloppeurOrigineBloques() {
        assertTrue(OriginalServices.blocked("tv.weedy.dpdns.org"))
        assertTrue(OriginalServices.blocked("ultratv-config.khalilbenaz.workers.dev"))
        assertTrue(OriginalServices.blocked("utv-backup.vercel.app"))
        assertTrue(OriginalServices.blocked("TV.WEEDY.DPDNS.ORG"))
    }

    @Test fun autresHotesNonBloques() {
        assertFalse(OriginalServices.blocked("macmini-de-samuel.taila32132.ts.net"))
        assertFalse(OriginalServices.blocked("api.themoviedb.org"))
    }
}
