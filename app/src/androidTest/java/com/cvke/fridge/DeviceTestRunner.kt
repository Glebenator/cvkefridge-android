// Start the app for device tests with controlled network responses and scan input.
package com.cvke.fridge

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.graphics.createBitmap
import androidx.test.runner.AndroidJUnitRunner
import com.cvke.fridge.backup.BackupPicker
import com.cvke.fridge.lookup.HttpResponse
import com.cvke.fridge.lookup.HttpTransport
import com.cvke.fridge.scan.ScanRead
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

class DeviceTestRunner : AndroidJUnitRunner() {
    override fun newApplication(classLoader: ClassLoader, className: String, context: Context): Application =
        super.newApplication(classLoader, DeviceTestApplication::class.java.name, context)
}

class DeviceTestApplication : FridgeApplication() {
    override fun httpTransport(): HttpTransport = FakeServer

    override fun photoPicker(): ActivityResultContract<Unit, Uri?> = TestPhotoPicker

    override fun photoCamera(): ActivityResultContract<Uri, Boolean> = TestPhotoCamera

    override fun backupPicker() = BackupPicker(TestBackupFiles.create, TestBackupFiles.open)

    override fun scanReadsWithoutCamera(): Flow<ScanRead> = TestScanReads.reads
}

object TestScanReads {
    private val flow = MutableSharedFlow<ScanRead>(extraBufferCapacity = 16)
    val reads: Flow<ScanRead> = flow

    fun read(read: ScanRead) = repeat(2) { check(flow.tryEmit(read)) }
}

object TestPhotoCamera : ActivityResultContract<Uri, Boolean>() {
    override fun createIntent(context: Context, input: Uri): Intent = Intent()

    override fun getSynchronousResult(context: Context, input: Uri): SynchronousResult<Boolean> {
        val picture = createBitmap(1200, 1600).apply { eraseColor(Color.rgb(60, 120, 200)) }
        checkNotNull(context.contentResolver.openOutputStream(input)).use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        picture.recycle()
        return SynchronousResult(true)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Boolean = false
}

object TestPhotoPicker : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit): Intent = Intent()

    override fun getSynchronousResult(context: Context, input: Unit): SynchronousResult<Uri?> {
        val file = File(context.cacheDir, "test-picture.jpg")
        val picture = createBitmap(1600, 1200).apply { eraseColor(Color.rgb(200, 60, 60)) }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        picture.recycle()
        return SynchronousResult(Uri.fromFile(file))
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = null
}

object FakeServer : HttpTransport {
    val requests = CopyOnWriteArrayList<Pair<String, Map<String, String>>>()

    @Volatile
    var answer: (url: String) -> HttpResponse = { throw java.net.UnknownHostException("No answer in this test") }

    override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
        requests += url to headers
        return answer(url)
    }

    fun reset() {
        requests.clear()
        answer = { throw java.net.UnknownHostException("No answer in this test") }
    }
}
