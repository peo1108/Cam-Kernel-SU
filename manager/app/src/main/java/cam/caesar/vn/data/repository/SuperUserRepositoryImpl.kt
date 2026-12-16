package cam.caesar.vn.data.repository

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import cam.caesar.vn.ICamRootService
import cam.caesar.vn.Cam
import cam.caesar.vn.CamRootClient
import cam.caesar.vn.data.model.AppInfo
import cam.caesar.vn.data.model.AppList
import cam.caesar.vn.data.model.InstalledPackage
import cam.caesar.vn.data.model.WEBVIEW_ZYGOTE_PROFILE_KEY
import cam.caesar.vn.data.model.WEBVIEW_ZYGOTE_UID
import cam.caesar.vn.camApp
import cam.caesar.vn.ui.util.CamCli

class SuperUserRepositoryImpl : SuperUserRepository {

    companion object {
        private const val TAG = "SuperUserRepository"
    }

    override suspend fun getAppList(): Result<AppList> = withContext(Dispatchers.IO) {
        runCatching {
            if (!CamCli.SHELL.isRoot) {
                return@withContext Result.failure(
                    IllegalStateException("Root access is required")
                )
            }

            run {
                val pm = camApp.packageManager
                val start = SystemClock.elapsedRealtime()

                val idsArray = withService { it.userIds }
                val slice = withService { it.getPackages(0) }

                val webUIPackages = mutableListOf<InstalledPackage>()
                val suApps = mutableListOf<AppInfo>()
                for (pkg in slice.list) {
                    val app = pkg.applicationInfo ?: continue
                    val hasCode = (app.flags and ApplicationInfo.FLAG_HAS_CODE) != 0
                    if (!hasCode && app.isResourceOverlay) continue

                    val installed = InstalledPackage(pkg, app, pm)
                    webUIPackages += installed

                    if (!hasCode || app.uid == WEBVIEW_ZYGOTE_UID) continue
                    suApps += AppInfo(
                        label = installed.label,
                        packageInfo = pkg,
                        profile = Cam.getAppProfile(pkg.packageName, app.uid),
                    )
                }

                // WebView Zygote is a single system UID, not a per-user package. Reuse the system icon.
                val systemInfo = ApplicationInfo(pm.getApplicationInfo("android", 0)).apply {
                    uid = WEBVIEW_ZYGOTE_UID
                }
                val placeholder = PackageInfo().apply {
                    packageName = ""
                    applicationInfo = systemInfo
                }
                suApps += AppInfo(
                    label = "WebView Zygote",
                    packageInfo = placeholder,
                    profile = Cam.getAppProfile(WEBVIEW_ZYGOTE_PROFILE_KEY, WEBVIEW_ZYGOTE_UID),
                    profileKey = WEBVIEW_ZYGOTE_PROFILE_KEY,
                    special = true,
                )

                Log.i(TAG, "load cost: ${SystemClock.elapsedRealtime() - start}")
                AppList(webUIPackages, suApps, idsArray.toList())
            }
        }
    }

    override suspend fun refreshProfiles(currentApps: List<AppInfo>): Result<List<AppInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            if (currentApps.isEmpty()) return@runCatching emptyList()

            currentApps.map {
                val profile = Cam.getAppProfile(it.profileKey, it.uid)
                it.copy(profile = profile)
            }
        }
    }

    private suspend fun <T> withService(block: (ICamRootService) -> T): T {
        repeat(2) { attempt ->
            check(CamRootClient.connect()) { "CamRootService unavailable" }
            val service = CamRootClient.service ?: return@repeat
            try {
                return block(service)
            } catch (e: RemoteException) {
                Log.w(TAG, "CamRootService call failed, attempt $attempt", e)
                if (attempt == 1) throw e
            }
        }
        error("CamRootService unavailable")
    }
}
