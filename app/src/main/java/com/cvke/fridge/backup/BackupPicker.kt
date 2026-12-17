package com.cvke.fridge.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts

/** Use Android's document picker for one local file. Do not request access to the folder. */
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
