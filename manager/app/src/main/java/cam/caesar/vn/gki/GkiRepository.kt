package cam.caesar.vn.gki

import android.os.Build
import android.util.Log
import cam.caesar.vn.BuildConfig
import cam.caesar.vn.account.Account
import cam.caesar.vn.camApp
import cam.caesar.vn.data.repository.SettingsRepositoryImpl
import cam.caesar.vn.ui.util.camdStdout
import cam.caesar.vn.ui.util.isNetworkAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Reads the GKI state from camd and finds this device's kernel in the release feed. The feed and
 * the files come from caesarvn.xyz with the account token, like the APK update.
 */
object GkiRepository {
    private const val TAG = "CamGki"
    private const val OTA_URL = "${Account.SITE}/api/ota/releases"

    fun device() = GkiDevice(
        model = Build.MODEL,
        displayId = Build.DISPLAY,
        release = System.getProperty("os.version").orEmpty(),
    )

    /** `camd gki status`, or null when camd has no gki command or root is missing. */
    suspend fun status(): GkiStatus? = withContext(Dispatchers.IO) {
        runCatching { parseGkiStatus(camdStdout("gki status")) }.getOrNull()
    }

    /** This device's kernel of this Manager's version (else the newest older one), or why not. */
    suspend fun lookup(): GkiLookup = withContext(Dispatchers.IO) {
        val device = device()
        lookup(sharesKernel = { it.sharesKernelWith(device) }) { it.matches(device) }
    }

    suspend fun findOffer(): GkiOffer? = lookup().offer

    /** The kernel for a stock boot image, by its sha256 or that of the kernel in it, whatever this device is. Blocking. */
    fun findForBoot(sha256: String, kernelSha256: String?): GkiLookup =
        lookup(sharesKernel = { kernelSha256 != null && it.stockKernelSha256.equals(kernelSha256, ignoreCase = true) }) {
            it.stockBootSha256.equals(sha256, ignoreCase = true)
        }

    private fun lookup(sharesKernel: (GkiKernelInfo) -> Boolean, fits: (GkiKernelInfo) -> Boolean): GkiLookup {
        if (!Account.isLinked()) return GkiLookup(null, GkiProblem.NotLinked)
        if (!isNetworkAvailable(camApp)) return GkiLookup(null, GkiProblem.Offline)
        return runCatching {
            val feed = get(OTA_URL, noCache = true) ?: throw IOException("no release feed")
            lookupGki(
                parseGkiBuilds(feed, includePrereleases = true),
                BuildConfig.VERSION_CODE.toLong(),
                SettingsRepositoryImpl().betaUpdates,
                infoOf = { get(it.infoUrl)?.let(::parseGkiKernelInfo) },
                sharesKernel = sharesKernel,
                fits = fits,
            )
        }.getOrElse {
            Log.w(TAG, "find GKI kernel failed", it)
            GkiLookup(null, GkiProblem.FeedFailed)
        }
    }

    private fun get(url: String, noCache: Boolean = false): String? {
        val builder = Request.Builder().url(url)
        if (noCache) builder.cacheControl(CacheControl.Builder().noCache().build())
        Account.authorize(builder, url)
        camApp.okhttpClient.newCall(builder.build()).execute().use { response ->
            return when (response.code) {
                200 -> response.body.string()
                401, 403, 404 -> null
                else -> throw IOException("HTTP ${response.code} for $url")
            }
        }
    }

    /**
     * Downloads [url] into [dest] with the account token, printing progress. Checks the file
     * against [sha256] when the feed gave one.
     */
    fun download(url: String, dest: File, sha256: String?, onProgress: (String) -> Unit) {
        val builder = Request.Builder().url(url)
        Account.authorize(builder, url)
        val digest = MessageDigest.getInstance("SHA-256")
        camApp.okhttpClient.newCall(builder.build()).execute().use { response ->
            if (response.code != 200) throw IOException("HTTP ${response.code} for ${dest.name}")
            val total = response.body.contentLength()
            var done = 0L
            var lastStep = -1L
            response.body.byteStream().use { input ->
                dest.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val step = done * 10 / total
                            if (step != lastStep) {
                                lastStep = step
                                onProgress("  ${step * 10}% (${done / 1024 / 1024} / ${total / 1024 / 1024} MB)")
                            }
                        }
                    }
                }
            }
        }
        if (sha256 != null) {
            val got = digest.digest().joinToString("") { "%02x".format(it) }
            if (!got.equals(sha256, ignoreCase = true)) {
                dest.delete()
                throw IOException("${dest.name}: sha256 $got, the feed says $sha256: download it again")
            }
        }
    }
}
