package cam.caesar.vn

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import android.os.UserManager
import android.system.Os
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import cam.caesar.vn.data.repository.SettingsRepositoryImpl
import cam.caesar.vn.update.UpdateInstaller
import cam.caesar.vn.update.UpdateNotifier
import cam.caesar.vn.update.UpdateScheduler
import cam.caesar.vn.ui.viewmodel.SuperUserViewModel
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.util.Locale

lateinit var camApp: CamApplication

class CamApplication : Application(), ViewModelStoreOwner {

    companion object {
        fun setEnableOnBackInvokedCallback(appInfo: ApplicationInfo, enable: Boolean) {
            try {
                val applicationInfoClass = ApplicationInfo::class.java
                val method = applicationInfoClass.getDeclaredMethod("setEnableOnBackInvokedCallback", Boolean::class.javaPrimitiveType)
                method.isAccessible = true
                method.invoke(appInfo, enable)
            } catch (error: ReflectiveOperationException) {
                Log.w("CamApplication", "Could not configure predictive back", error)
            }
        }
    }

    lateinit var okhttpClient: OkHttpClient
    val updateHttpClient: OkHttpClient by lazy {
        okhttpClient.newBuilder().dispatcher(Dispatcher()).build()
    }
    private val appViewModelStore by lazy { ViewModelStore() }

    private fun isUserUnlocked(): Boolean =
        getSystemService(UserManager::class.java)?.isUserUnlocked == true

    override fun onCreate() {
        super.onCreate()
        camApp = this

        // isolated services (the hiding probe, jailbreak) have no app data and no root: set up nothing
        if (Process.isIsolated() || !isUserUnlocked()) {
            return
        }
        // the live wallpaper only draws the bunker
        if (getProcessName().endsWith(":wallpaper")) return

        // the boot receiver was renamed, so its enabled state starts over; restore it from the setting
        SettingsRepositoryImpl().run { if (autoJailbreak) autoJailbreak = true }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val enable = SettingsRepositoryImpl().enablePredictiveBack
            HiddenApiBypass.addHiddenApiExemptions("Landroid/content/pm/ApplicationInfo;->setEnableOnBackInvokedCallback")
            setEnableOnBackInvokedCallback(applicationInfo, enable)
        }

        // Only the main process: the app list goes through the root service, and the process that
        // binds it first launches it inside its own cgroup. Started from :jailbreak_boot, the root
        // service was frozen with it once that process went cached, and the UI's first root call
        // hung the main thread (ANR on the emulator, 2026-11-09).
        if (getProcessName() == packageName) {
            ViewModelProvider(this)[SuperUserViewModel::class.java].loadAppList()
        }

        val webroot = File(dataDir, "webroot")
        if (!webroot.exists()) {
            webroot.mkdir()
        }

        // a finished or abandoned update download is never needed again; only the main process
        // downloads, so another process (:jailbreak_boot) must not delete its file
        if (getProcessName() == packageName) {
            UpdateInstaller.cleanup(this)
            UpdateNotifier.createChannel(this)
            UpdateScheduler.apply(this, SettingsRepositoryImpl().checkUpdate)
        }

        // Provide working env for rust's temp_dir()
        Os.setenv("TMPDIR", cacheDir.absolutePath, true)

        okhttpClient =
            OkHttpClient.Builder().cache(Cache(File(cacheDir, "okhttp"), 10 * 1024 * 1024))
                .addInterceptor { block ->
                    block.proceed(
                        block.request().newBuilder()
                            .header("User-Agent", "CamSU/${BuildConfig.VERSION_CODE}")
                            .header("Accept-Language", Locale.getDefault().toLanguageTag()).build()
                    )
                }.build()
    }

    override val viewModelStore: ViewModelStore
        get() = appViewModelStore
}
