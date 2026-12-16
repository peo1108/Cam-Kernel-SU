package cam.caesar.vn.ui.util

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import cam.caesar.vn.camApp

/**
 * @author weishu
 * @date 2023/6/22.
 */
suspend fun download(
    url: String,
    fileName: String,
    onDownloaded: (Uri) -> Unit = {},
    onDownloading: () -> Unit = {},
    onProgress: (Int) -> Unit = {}
) {
    onDownloading()

    // No onCompleted: enqueue hands back an unfinished download of the same file without
    // keeping a second caller's callback, so that caller never learnt it was done. The final
    // state in the flow tells every caller.
    val downloadId = DownloadManager.enqueue(
        context = camApp,
        url = url,
        fileName = fileName,
    )

    val done = DownloadManager.downloads
        .onEach { map -> map[downloadId]?.let { onProgress(it.progress) } }
        .first { map ->
            val status = map[downloadId]?.status
            status == DownloadManager.Status.COMPLETED ||
                status == DownloadManager.Status.FAILED
        }[downloadId]
    val uri = done?.resultUri
    if (done?.status == DownloadManager.Status.COMPLETED && uri != null) {
        withContext(Dispatchers.Main) { onDownloaded(uri) }
    }
}

internal suspend fun isDownloadAvailable(uri: Uri): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        camApp.contentResolver.openFileDescriptor(uri, "r").use { it != null }
    }.getOrDefault(false)
}
