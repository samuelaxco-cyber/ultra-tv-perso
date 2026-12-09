package com.ultratv.tv.nativeapp.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.LocalStrings

/** Les nouveaux exports sont chiffrés ; l'import accepte encore les anciens fichiers en clair. */
@Composable
fun BackupPasswordDialog(exporting: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val s = LocalStrings.current
    val d = LocalDs.current
    var password by remember(exporting) { mutableStateOf("") }
    var confirmation by remember(exporting) { mutableStateOf("") }
    AddProviderDialog(
        title = if (exporting) d.exportBackup else d.importBackup,
        onDismiss = onDismiss,
        onSubmit = { onConfirm(password) },
        canSubmit = !exporting || (password.isNotBlank() && password == confirmation),
        submitLabel = s.confirm,
    ) {
        FormField(s.fieldPassword, password, { password = it }, password = true, autoFocus = true,
            required = exporting, last = !exporting, placeholder = if (exporting) null else s.backupEncryptFieldPlaceholder,
            testTag = "backup-password")
        if (exporting) FormField("${s.confirm} · ${s.fieldPassword}", confirmation, { confirmation = it },
            password = true, required = true, last = true, testTag = "backup-confirmation",
            error = if (confirmation.isNotEmpty() && confirmation != password) "${s.fieldPassword} ≠ ${s.confirm}" else null)
    }
}
