package com.ultratv.tv.nativeapp.ui.settings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1920dp-h1080dp-xhdpi")
class BackupPasswordDialogTest {
    @get:Rule val rule = createComposeRule()

    @Test fun exportRequiertDeuxMotsDePasseIdentiques() {
        var result: String? = null
        rule.setContent { BackupPasswordDialog(exporting = true, onDismiss = {}, onConfirm = { result = it }) }
        rule.onNodeWithTag("dialog-submit").performClick()
        assertNull(result)
        rule.onNodeWithTag("backup-password").performTextInput("secret-test")
        rule.onNodeWithTag("backup-confirmation").performTextInput("different")
        rule.onNodeWithTag("dialog-submit").performClick()
        assertNull(result)
        rule.onNodeWithTag("backup-confirmation").performTextClearance()
        rule.onNodeWithTag("backup-confirmation").performTextInput("secret-test")
        rule.onNodeWithTag("dialog-submit").performClick()
        assertEquals("secret-test", result)
    }

    @Test fun importAccepteAncienneSauvegardeSansMotDePasse() {
        var result: String? = null
        rule.setContent { BackupPasswordDialog(exporting = false, onDismiss = {}, onConfirm = { result = it }) }
        rule.onNodeWithTag("dialog-submit").performClick()
        assertEquals("", result)
    }
}
