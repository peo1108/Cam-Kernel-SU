package cam.caesar.vn.ui.screen.home

import androidx.compose.runtime.Immutable
import cam.caesar.vn.KernelVersion
import cam.caesar.vn.data.model.BootGuardStatus
import cam.caesar.vn.gki.GkiChoices
import cam.caesar.vn.update.ChangelogEntry
import cam.caesar.vn.account.LockedRelease
import cam.caesar.vn.update.UpdateInfo
import cam.caesar.vn.update.UpdateState

@Immutable
data class HomeUiState(
    val kernelVersion: KernelVersion,
    val camVersion: Int?,
    val managerUAPIVersion: Int,
    val kernelUAPIVersion: Int?,
    val lkmMode: Boolean?,
    val isLkmBundled: Boolean,
    val isManager: Boolean,
    val isManagerPrBuild: Boolean,
    val isKernelPrBuild: Boolean,
    val requiresNewKernel: Boolean,
    val requiresNewManager: Boolean,
    val isRootAvailable: Boolean,
    val isSafeMode: Boolean,
    val isLateLoadMode: Boolean,
    val checkUpdateEnabled: Boolean,
    val update: UpdateInfo? = null,
    /** A newer release this account may install only after the waiting days: early access offer. */
    val offer: LockedRelease? = null,
    val installState: UpdateState = UpdateState.Idle,
    val whatsNew: List<ChangelogEntry> = emptyList(),
    val currentManagerVersionCode: Long,
    // Kernel sources of the running LKM and of the LKM this Manager bundles; "" when unknown
    val lkmSourceId: String = "",
    val bundledLkmSourceId: String = "",
    val systemInfo: SystemInfo,
    val bootGuard: BootGuardStatus = BootGuardStatus.Empty,
    /** null without root: the card is not shown */
    val hiding: HidingSummary? = null,
    /** Cam's GKI kernel for this device (Y700 Gen5, Y900; gki/); null without root or camd gki */
    val gki: GkiChoices? = null,
) {
    val showBootGuardNotice: Boolean
        get() = bootGuard.hasNotice

    val isSELinuxPermissive: Boolean
        get() = systemInfo.selinuxStatus == "Permissive"

    // Built into the kernel but not Cam's own GKI install (which keeps the stock boot to go back to)
    val showGkiWarning: Boolean
        get() = camVersion != null && lkmMode == false && gki?.canUninstall != true

    val showGkiUpdate: Boolean
        get() = gki?.canUpdate == true

    val showGkiCheckFailed: Boolean
        get() = gki?.checkFailed != null

    val showLkmUpdate: Boolean
        get() = isManager &&
                lkmMode == true &&
                isLkmBundled &&
                lkmDiffers &&
                !requiresNewKernel &&
                !requiresNewManager

    // Both source ids known: reinstall only when the kernel sources changed. Otherwise (module
    // older than KSU_IOCTL_GET_SOURCE_ID, or built from uncommitted sources) fall back to the
    // version number, which differs after every update.
    val lkmDiffers: Boolean
        get() = if (lkmSourceId.isNotEmpty() && bundledLkmSourceId.isNotEmpty()) {
            lkmSourceId != bundledLkmSourceId
        } else {
            camVersion?.toLong() != currentManagerVersionCode
        }

    // Jailbreak mode runs on locked bootloaders, so flashing a boot image would brick the device.
    val canInstallKernelUpdate: Boolean
        get() = lkmMode == true && !isLateLoadMode

    val showCustomLkmBadge: Boolean
        get() = lkmMode == true && !isLkmBundled

    val showRootWarning: Boolean
        get() = camVersion != null && !isRootAvailable

    val showManagerPrBuildWarning: Boolean
        get() = isManager && isManagerPrBuild

    val showKernelPrBuildWarning: Boolean
        get() = isManager && !isManagerPrBuild && isKernelPrBuild

    val hasUpdate: Boolean
        get() = update != null
}

/**
 * The root hiding card: the last device check the hiding check page saved (read, never run from
 * here) and the switches that hide root.
 */
@Immutable
data class HidingSummary(
    /** null when the device was never checked */
    val scanTime: Long?,
    /** findings of that check, ignored ones left out, and how many of them are leaks */
    val findings: Int,
    val leaks: Int,
    val kernelUmount: Boolean,
    val selinuxHide: Boolean,
    val hideBootloader: Boolean,
    /** false when the ROM has no bootloader property to hide (the switch is not offered) */
    val bootloaderAvailable: Boolean,
    val rulesVersion: Int,
    /** bootloader properties apps can still read the truth from, the switch on or not */
    val bootloaderLeaks: Int = 0,
)

@Immutable
data class HomeActions(
    val onInstallClick: () -> Unit,
    val onOpenUrl: (String) -> Unit,
    val onUpdateClick: () -> Unit = {},
    val onSystemInstallClick: () -> Unit = {},
    val onDismissWhatsNew: () -> Unit = {},
    val onJailbreakClick: () -> Unit = {},
    val onReenableModule: (String) -> Unit = {},
    val onReenableInitrc: (String) -> Unit = {},
    /** every module the boot guard turned off but the likely causes */
    val onReenableOtherModules: () -> Unit = {},
    val onDismissBootGuard: () -> Unit = {},
    val onOpenHidingCheck: () -> Unit = {},
)
