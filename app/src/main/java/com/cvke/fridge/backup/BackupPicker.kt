// Select a local backup file with the Android document picker.
package com.cvke.fridge.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts

class BackupPicker(
    val create: ActivityResultContract<String, Uri?> = CreateBackup(),
    val open: ActivityResultContract<Array<String>, Uri?> = OpenBackup(),
) {
    companion object {
        const val ZIP = "application/zip"
    }
}

private class CreateBackup : ActivityResultContracts.CreateDocument(BackupPicker.ZIP) {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private class OpenBackup : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}
