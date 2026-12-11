package cam.caesar.vn.data.repository

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.edit
import cam.caesar.vn.ui.theme.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.topjohnwu.superuser.ShellUtils
import cam.caesar.vn.Cam
import cam.caesar.vn.camApp
import cam.caesar.vn.jailbreak.CamBootReceiver
import cam.caesar.vn.ui.screen.modulerepo.RepoSort
import cam.caesar.vn.ui.util.execCamd
import cam.caesar.vn.ui.util.getFeaturePersistValue
import cam.caesar.vn.ui.util.getFeatureValue
import cam.caesar.vn.ui.util.getFeatureStatus
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.security.SecureRandom

private const val SETTINGS_PREFS = "settings"
private const val KEY_USE_SOFT_REBOOT = "soft_reboot"

/** Prefer soft reboot: always in jailbreak mode, or when the setting is enabled. */
fun isSoftRebootPreferred(): Boolean =
    Cam.isLateLoadMode || camApp.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_USE_SOFT_REBOOT, false)

class SettingsRepositoryImpl : SettingsRepository {

    private companion object {
        private const val INTENT_TOKEN_KEY = "intent_token"
        private const val KEY_CHECK_MODULE_UPDATE = "module_check_update"
        private val secureRandom = SecureRandom()
    }

    private val prefs by lazy {
        camApp.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
    }

    override var checkUpdate: Boolean
        get() = prefs.getBoolean("check_update", true)
        set(value) = prefs.edit { putBoolean("check_update", value) }

    // also offer pre-releases (cam-vX.Y.Z-beta.N) as Manager updates
    override var betaUpdates: Boolean
        get() = prefs.getBoolean("beta_updates", false)
        set(value) = prefs.edit { putBoolean("beta_updates", value) }

    override var checkModuleUpdate: Boolean
        get() = prefs.getBoolean(KEY_CHECK_MODULE_UPDATE, true)
        set(value) = prefs.edit { putBoolean(KEY_CHECK_MODULE_UPDATE, value) }

    override val checkModuleUpdateChanges: Flow<Boolean>
        get() = callbackFlow {
            // SharedPreferences keeps listeners weakly: this flow holds it while collected
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                // null: the whole file was cleared
                if (key == null || key == KEY_CHECK_MODULE_UPDATE) trySend(checkModuleUpdate)
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }

    // newest Manager versionCode already announced by a notification
    override var notifiedVersionCode: Long
        get() = prefs.getLong("notified_version_code", 0L)
        set(value) = prefs.edit { putLong("notified_version_code", value) }

    // version whose "What's new" was shown (or skipped, on a fresh install)
    override var lastSeenVersion: String?
        get() = prefs.getString("last_seen_version", null)
        set(value) = prefs.edit { putString("last_seen_version", value) }

    override var askedNotificationPermission: Boolean
        get() = prefs.getBoolean("asked_notification_permission", false)
        set(value) = prefs.edit { putBoolean("asked_notification_permission", value) }

    override var themeMode: Int
        get() = prefs.getInt("color_mode", 0)
        set(value) = prefs.edit { putInt("color_mode", value) }

    override var miuixMonet: Boolean
        get() = prefs.getBoolean("miuix_monet", false)
        set(value) = prefs.edit { putBoolean("miuix_monet", value) }

    override var keyColor: Int
        get() = prefs.getInt("key_color", 0)
        set(value) = prefs.edit { putInt("key_color", value) }

    override var colorStyle: String
        get() = prefs.getString("color_style", PaletteStyle.TonalSpot.name) ?: PaletteStyle.TonalSpot.name
        set(value) = prefs.edit { putString("color_style", value) }

    override var colorSpec: String
        get() = prefs.getString("color_spec", ColorSpec.SpecVersion.SPEC_2025.name) ?: ColorSpec.SpecVersion.SPEC_2025.name
        set(value) = prefs.edit { putString("color_spec", value) }

    override var enablePredictiveBack: Boolean
        get() = prefs.getBoolean("enable_predictive_back", true)
        set(value) = prefs.edit { putBoolean("enable_predictive_back", value) }

    override var enableSwipeDismiss: Boolean
        get() = prefs.getBoolean("enable_swipe_dismiss", true)
        set(value) = prefs.edit { putBoolean("enable_swipe_dismiss", value) }

    override var pagerInterceptionMode: Int
        get() = prefs.getInt("pager_interception_mode", 1)
        set(value) = prefs.edit { putInt("pager_interception_mode", value.coerceIn(0, 2)) }

    override var enableBlur: Boolean
        get() = prefs.getBoolean("enable_blur", false)
        set(value) = prefs.edit { putBoolean("enable_blur", value) }

    override var enableFloatingBottomBar: Boolean
        get() = prefs.getBoolean("enable_floating_bottom_bar", true)
        set(value) = prefs.edit { putBoolean("enable_floating_bottom_bar", value) }

    override var navBarPosition: Int
        get() = prefs.getInt("nav_bar_position", 0).coerceIn(0, 3)
        set(value) = prefs.edit { putInt("nav_bar_position", value.coerceIn(0, 3)) }

    override var enableFloatingBottomBarBlur: Boolean
        get() = prefs.getBoolean("enable_floating_bottom_bar_blur", false)
        set(value) = prefs.edit { putBoolean("enable_floating_bottom_bar_blur", value) }

    override var glassBackgroundType: Int
        get() = prefs.getInt("glass_background_type", 0).coerceIn(0, 3)
        set(value) = prefs.edit { putInt("glass_background_type", value.coerceIn(0, 3)) }

    override var glassBackgroundBlur: Float
        get() = prefs.getFloat("glass_background_blur", 0f).coerceIn(0f, 40f)
        set(value) = prefs.edit { putFloat("glass_background_blur", value.coerceIn(0f, 40f)) }

    override var glassBackgroundDim: Float
        get() = prefs.getFloat("glass_background_dim", 0.2f).coerceIn(0f, 0.6f)
        set(value) = prefs.edit { putFloat("glass_background_dim", value.coerceIn(0f, 0.6f)) }

    override var glassImageVersion: Long
        get() = prefs.getLong("glass_background_image_version", 0L)
        set(value) = prefs.edit { putLong("glass_background_image_version", value) }

    override var enableNavigationBadge: Boolean
        get() = prefs.getBoolean("enable_navigation_badge", true)
        set(value) = prefs.edit { putBoolean("enable_navigation_badge", value) }

    override var navigationRailExpanded: Boolean
        get() = prefs.getBoolean("nav_rail_expanded", false)
        set(value) = prefs.edit { putBoolean("nav_rail_expanded", value) }

    override var pageScale: Float
        get() = prefs.getFloat("page_scale", 1.0f)
        set(value) = prefs.edit { putFloat("page_scale", value) }

    override var moduleDescriptionMaxLines: Int
        get() = prefs.getInt("module_description_max_lines", 5)
        set(value) = prefs.edit { putInt("module_description_max_lines", value) }

    override var enableWebDebugging: Boolean
        get() = prefs.getBoolean("enable_web_debugging", false)
        set(value) = prefs.edit { putBoolean("enable_web_debugging", value) }

    override var moduleSortEnabledFirst: Boolean
        get() = prefs.getBoolean("module_sort_enabled_first", false)
        set(value) = prefs.edit { putBoolean("module_sort_enabled_first", value) }

    override var moduleSortActionFirst: Boolean
        get() = prefs.getBoolean("module_sort_action_first", false)
        set(value) = prefs.edit { putBoolean("module_sort_action_first", value) }

    override var moduleRepoSortOrder: Int
        get() = prefs.getInt("module_repo_sort_order", RepoSort.UPDATED.ordinal)
        set(value) = prefs.edit { putInt("module_repo_sort_order", value) }

    override var superuserShowSystemApps: Boolean
        get() = prefs.getBoolean("show_system_apps", false)
        set(value) = prefs.edit { putBoolean("show_system_apps", value) }

    override var superuserShowOnlyPrimaryUserApps: Boolean
        get() = prefs.getBoolean("show_only_primary_user_apps", false)
        set(value) = prefs.edit { putBoolean("show_only_primary_user_apps", value) }

    override var superuserSortOption: Int
        get() = prefs.getInt("superuser_sort_option", 0)
        set(value) = prefs.edit { putInt("superuser_sort_option", value) }

    override var suLogFilters: Set<String>?
        get() = prefs.getStringSet("sulog_filters", null)?.toSet()
        set(filters) = prefs.edit { putStringSet("sulog_filters", filters) }

    override var autoJailbreak: Boolean
        get() = prefs.getBoolean("auto_jailbreak", false)
        set(value) {
            runCatching {
                camApp.packageManager.setComponentEnabledSetting(
                    ComponentName(camApp, CamBootReceiver::class.java),
                    if (value) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }.onFailure {
                Log.e("Settings", "failed to change boot receiver state to $value", it)
            }
            prefs.edit {
                putBoolean("auto_jailbreak", value)
            }
        }

    override var useSoftReboot: Boolean
        get() = prefs.getBoolean(KEY_USE_SOFT_REBOOT, false)
        set(value) = prefs.edit { putBoolean(KEY_USE_SOFT_REBOOT, value) }

    override var startIntro: Boolean
        get() = prefs.getBoolean("start_intro", true)
        set(value) = prefs.edit { putBoolean("start_intro", value) }

    override var conflictDetection: Boolean
        get() = prefs.getBoolean("conflict_detection", true)
        set(value) = prefs.edit { putBoolean("conflict_detection", value) }

    override var conflictWarnOnFlash: Boolean
        get() = prefs.getBoolean("conflict_warn_on_flash", true)
        set(value) = prefs.edit { putBoolean("conflict_warn_on_flash", value) }

    override var conflictIncludeProps: Boolean
        get() = prefs.getBoolean("conflict_include_props", true)
        set(value) = prefs.edit { putBoolean("conflict_include_props", value) }

    override var moduleRiskBlock: Boolean
        get() = prefs.getBoolean("module_risk_block", true)
        set(value) = prefs.edit { putBoolean("module_risk_block", value) }

    override var moduleHidingScan: Boolean
        get() = prefs.getBoolean("module_hiding_scan", true)
        set(value) = prefs.edit { putBoolean("module_hiding_scan", value) }

    override val intentToken: String
        get() {
        val existing = prefs.getString(INTENT_TOKEN_KEY, null)
        if (!existing.isNullOrBlank()) return existing
        val token = ByteArray(32).also(secureRandom::nextBytes)
            .joinToString(separator = "") { "%02x".format(it) }
        prefs.edit { putString(INTENT_TOKEN_KEY, token) }
        return token
    }

    override suspend fun getSuCompatStatus(): String = getFeatureStatus("su_compat")

    override suspend fun getSuCompatPersistValue(): Long? = getFeaturePersistValue("su_compat")

    override fun isSuEnabled(): Boolean = Cam.isSuEnabled()

    override fun setSuEnabled(enabled: Boolean): Boolean = Cam.setSuEnabled(enabled)

    override fun setSuCompatModePref(mode: Int) = prefs.edit { putInt("su_compat_mode", mode) }

    override fun getSuCompatModePref(): Int = prefs.getInt("su_compat_mode", 0)

    override suspend fun getKernelUmountStatus(): String = getFeatureStatus("kernel_umount")

    override fun isKernelUmountEnabled(): Boolean = Cam.isKernelUmountEnabled()

    override fun setKernelUmountEnabled(enabled: Boolean): Boolean = Cam.setKernelUmountEnabled(enabled)

    override suspend fun getSelinuxHideStatus(): String = getFeatureStatus("selinux_hide")

    override fun isSelinuxHideEnabled(): Boolean = Cam.isSelinuxHideEnabled()

    override fun setSelinuxHideEnabled(enabled: Boolean): Int = Cam.setSelinuxHideEnabled(enabled)

    override suspend fun getSulogStatus(): String = getFeatureStatus("sulog")

    override suspend fun getSulogPersistValue(): Long? = getFeaturePersistValue("sulog")

    override suspend fun getSulogValue(): Long? = getFeatureValue("sulog")

    override fun setSulogEnabled(enabled: Boolean): Boolean = execCamd("feature set sulog ${if (enabled) 1 else 0}", true)

    override suspend fun getAdbRootStatus(): String = getFeatureStatus("adb_root")

    override suspend fun getAdbRootPersistValue(): Long? = getFeaturePersistValue("adb_root")

    override suspend fun getAdbRootValue(): Long? = getFeatureValue("adb_root")

    override fun setAdbRootEnabled(enabled: Boolean): Boolean =
        if (execCamd("feature set adb_root ${if (enabled) 1 else 0}", true)) {
            ShellUtils.fastCmd("setprop ctl.restart adbd")
            true
        } else {
            false
        }

    override suspend fun getShellSuAdbOnlyStatus(): String = getFeatureStatus("shell_su_adb_only")

    override suspend fun getShellSuAdbOnlyPersistValue(): Long? = getFeaturePersistValue("shell_su_adb_only")

    override suspend fun getShellSuAdbOnlyValue(): Long? = getFeatureValue("shell_su_adb_only")

    override fun setShellSuAdbOnlyEnabled(enabled: Boolean): Boolean =
        execCamd("feature set shell_su_adb_only ${if (enabled) 1 else 0}", true)

    override fun isDefaultUmountModules(): Boolean = Cam.isDefaultUmountModules()

    override fun setDefaultUmountModules(enabled: Boolean): Boolean = Cam.setDefaultUmountModules(enabled)

    override fun isLkmMode(): Boolean = Cam.isLkmMode

    override fun execCamdFeatureSave() {
        execCamd("feature save", true)
    }
}
