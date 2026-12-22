package cam.caesar.vn.ui.viewmodel

import android.os.Build
import android.system.Os
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import cam.caesar.vn.BuildConfig
import cam.caesar.vn.Cam
import cam.caesar.vn.CamNative
import cam.caesar.vn.data.repository.HidingHistoryRepository
import cam.caesar.vn.data.repository.HidingRulesRepository
import cam.caesar.vn.data.repository.SettingsRepository
import cam.caesar.vn.data.repository.SettingsRepositoryImpl
import cam.caesar.vn.data.repository.UpdateRepository
import cam.caesar.vn.data.repository.UpdateRepositoryImpl
import cam.caesar.vn.getKernelVersion
import cam.caesar.vn.gki.GkiRepository
import cam.caesar.vn.gki.gkiChoices
import cam.caesar.vn.camApp
import cam.caesar.vn.ui.screen.home.HidingSummary
import cam.caesar.vn.ui.screen.home.HomeUiState
import cam.caesar.vn.ui.screen.home.SystemInfo
import cam.caesar.vn.ui.screen.home.getManagerVersion
import cam.caesar.vn.ui.util.clearBootGuard
import cam.caesar.vn.ui.util.enableBootGuardInitrc
import cam.caesar.vn.ui.util.reenableBootGuardOthers
import cam.caesar.vn.ui.util.getBootGuardStatus
import cam.caesar.vn.ui.util.getHideBootloaderStatus
import cam.caesar.vn.ui.util.getSELinuxStatusRaw
import cam.caesar.vn.ui.util.resolveDeviceName
import cam.caesar.vn.ui.util.rootAvailable
import cam.caesar.vn.ui.util.toggleModule
import cam.caesar.vn.update.ChangelogParser
import cam.caesar.vn.update.UpdateInstaller
import cam.caesar.vn.update.decideWhatsNew
import cam.caesar.vn.update.keepKnownUpdate

class HomeViewModel(
    private val settingsRepo: SettingsRepository = SettingsRepositoryImpl(),
    private val updateRepo: UpdateRepository = UpdateRepositoryImpl(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(buildState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            UpdateInstaller.state.collect { state -> _uiState.update { it.copy(installState = state) } }
        }
    }

    private var whatsNewChecked = false

    /** Shows the packed changelog once after an update (spec 6.2). */
    private fun checkWhatsNew() {
        if (whatsNewChecked) return
        whatsNewChecked = true
        val markdown = runCatching {
            camApp.assets.open(ChangelogParser.ASSET_PATH).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return
        val decision = decideWhatsNew(settingsRepo.lastSeenVersion, BuildConfig.VERSION_NAME, ChangelogParser.parse(markdown))
        decision.saveLastSeen?.let { settingsRepo.lastSeenVersion = it }
        if (decision.show.isNotEmpty()) _uiState.update { it.copy(whatsNew = decision.show) }
    }

    fun dismissWhatsNew() {
        _uiState.update { it.copy(whatsNew = emptyList()) }
    }

    /** Asks for the notification permission once, so background update checks can notify. */
    fun shouldAskNotificationPermission(): Boolean {
        if (!settingsRepo.checkUpdate || settingsRepo.askedNotificationPermission) return false
        settingsRepo.askedNotificationPermission = true
        return true
    }

    fun startUpdate() {
        val update = _uiState.value.update ?: return
        UpdateInstaller.start(camApp, update)
    }

    fun installWithSystemInstaller() {
        UpdateInstaller.installWithSystemInstaller(camApp)
    }

    fun refresh() {
        viewModelScope.launch {
            val baseState = withContext(Dispatchers.IO) {
                val state = buildState()
                if (state.isManager && state.isRootAvailable) state.copy(bootGuard = getBootGuardStatus()) else state
            }
            _uiState.update {
                baseState.copy(update = it.update, offer = it.offer, installState = it.installState, whatsNew = it.whatsNew, hiding = it.hiding, gki = it.gki)
            }
            refreshHiding()
            refreshGki(baseState)
            withContext(Dispatchers.IO) { checkWhatsNew() }
            if (baseState.checkUpdateEnabled) {
                val result = updateRepo.fetchLatest()
                _uiState.update { it.copy(update = keepKnownUpdate(it.update, result)) }
                val offer = updateRepo.fetchOffer(_uiState.value.update?.versionCode ?: 0)
                _uiState.update { it.copy(offer = offer.getOrElse { _ -> it.offer }) }
            }
        }
    }

    /** camd's GKI state at once, then this device's kernel from the feed when updates are checked. */
    private fun refreshGki(state: HomeUiState) {
        viewModelScope.launch {
            if (!state.isManager || !state.isRootAvailable) {
                _uiState.update { it.copy(gki = null) }
                return@launch
            }
            val status = GkiRepository.status()
            _uiState.update { it.copy(gki = gkiChoices(status, it.gki?.offer)) }
            if (status != null && state.checkUpdateEnabled) {
                val offer = GkiRepository.findOffer(status)
                _uiState.update { it.copy(gki = gkiChoices(status, offer)) }
            }
        }
    }

    /** The root hiding card alone, as the hiding check page left it (it signals when it changes). */
    fun refreshHiding() {
        viewModelScope.launch {
            val state = _uiState.value
            val hiding = if (state.isManager && state.isRootAvailable) withContext(Dispatchers.IO) { hidingSummary() } else null
            _uiState.update { it.copy(hiding = hiding) }
        }
    }

    private fun hidingSummary(): HidingSummary {
        val history = HidingHistoryRepository()
        val scan = history.load().first
        val ignored = history.ignored
        val findings = scan?.audit?.findings.orEmpty().filter { it.id !in ignored }
        val bootloader = getHideBootloaderStatus()
        return HidingSummary(
            scanTime = scan?.time,
            findings = findings.size,
            leaks = findings.count { it.leak },
            kernelUmount = settingsRepo.isKernelUmountEnabled(),
            selinuxHide = settingsRepo.isSelinuxHideEnabled(),
            hideBootloader = bootloader.enabled,
            // as the hiding check page offers the switch: camd answers for itself, empty without it
            bootloaderAvailable = bootloader.props.isNotEmpty() || bootloader.enabled,
            rulesVersion = HidingRulesRepository().current().version,
            bootloaderLeaks = bootloader.leaks,
        )
    }

    fun reenableModule(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { toggleModule(id, true) }
            ModuleListSignal.invalidate()
            refresh()
        }
    }

    fun reenableInitrc(name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { enableBootGuardInitrc(name) }
            refresh()
        }
    }

    fun reenableOtherModules() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { reenableBootGuardOthers() }
            ModuleListSignal.invalidate()
            refresh()
        }
    }

    fun dismissBootGuard() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { clearBootGuard() }
            refresh()
        }
    }

    private fun buildState(): HomeUiState {
        val kernelVersion = getKernelVersion()
        val isManager = Cam.isAvailable
        val camVersion = if (isManager) Cam.version else null
        val kernelUAPIVersion = if (isManager) Cam.kernelUAPIVersion else null
        val managerUAPIVersion = CamNative.managerUAPIVersion
        val lkmMode = camVersion?.let { if (kernelVersion.isGKI()) Cam.isLkmMode else null }
        val isRootAvailable = rootAvailable()
        val managerVersion = getManagerVersion(camApp)

        return HomeUiState(
            kernelVersion = kernelVersion,
            camVersion = camVersion,
            lkmMode = lkmMode,
            isLkmBundled = lkmMode == true && Cam.isLkmBundled,
            isManager = isManager,
            isManagerPrBuild = BuildConfig.IS_PR_BUILD,
            isKernelPrBuild = Cam.isPrBuild,
            requiresNewKernel = isManager && CamNative.managerUAPIVersion > Cam.kernelUAPIVersion,
            requiresNewManager = isManager && CamNative.managerUAPIVersion < Cam.kernelUAPIVersion,
            kernelUAPIVersion = kernelUAPIVersion,
            managerUAPIVersion = managerUAPIVersion,
            isRootAvailable = isRootAvailable,
            isSafeMode = Cam.isSafeMode,
            isLateLoadMode = Cam.isLateLoadMode,
            checkUpdateEnabled = settingsRepo.checkUpdate,
            currentManagerVersionCode = managerVersion.versionCode,
            lkmSourceId = if (lkmMode == true) Cam.sourceId else "",
            bundledLkmSourceId = BuildConfig.KERNEL_SOURCE_ID,
            systemInfo = SystemInfo(
                kernelVersion = Os.uname().release,
                managerVersion = "${managerVersion.versionName} (${managerVersion.versionCode}-${managerUAPIVersion})",
                deviceModel = resolveDeviceName(),
                fingerprint = Build.FINGERPRINT,
                selinuxStatus = getSELinuxStatusRaw(),
                seccompStatus = runCatching {
                    Os.prctl(21 /* PR_GET_SECCOMP */, 0, 0, 0, 0)
                }.getOrDefault(-1),
            ),
        )
    }
}
