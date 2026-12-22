package cam.caesar.vn.ui.screen.install

import androidx.compose.runtime.Immutable
import cam.caesar.vn.gki.GkiChoices
import cam.caesar.vn.gki.GkiVariant
import cam.caesar.vn.ui.util.LkmSelection

@Immutable
internal data class InstallUiState(
    val installMethod: InstallMethod?,
    val lkmSelection: LkmSelection,
    val partitionSelectionIndex: Int,
    val displayPartitions: List<String>,
    val remotePartitionSelectionIndex: Int,
    val remoteDisplayPartitions: List<String>,
    val currentKmi: String,
    val slotSuffix: String,
    val installMethodOptions: List<InstallMethod>,
    /** custom AVB key: direct install hidden, warning shown */
    val directInstallBlocked: Boolean = false,
    val canSelectPartition: Boolean,
    val advancedOptionsShown: Boolean,
    val allowShell: Boolean,
    val enableAdb: Boolean,
    val forceBackup: Boolean,
    val canForceBackup: Boolean,
    val blockModulesEnabled: Boolean,
    val blockModules: String,
    val blockModulesValid: Boolean,
    /** GKI choices for this device (Y700 Gen5, Y900), or null while loading or without camd gki */
    val gki: GkiChoices? = null,
    /** this device has a GKI side: show the LKM | GKI switch */
    val hasGkiSide: Boolean = false,
    /** the GKI side is open */
    val gkiSide: Boolean = false,
    val gkiMethod: GkiMethod? = null,
    /** there is a fixed kernel beside the standard one: show the choice */
    val hasGkiVariants: Boolean = false,
    /** the kernel every method of the GKI side takes */
    val gkiVariant: GkiVariant = GkiVariant.Standard,
)

@Immutable
internal data class InstallScreenActions(
    val onBack: () -> Unit,
    val onSelectMethod: (InstallMethod) -> Unit,
    val onDownloadFile: () -> Unit,
    val onSelectBootImage: () -> Unit,
    val onUploadLkm: () -> Unit,
    val onClearLkm: () -> Unit,
    val onSelectPartition: (Int) -> Unit,
    val onNext: () -> Unit,
    val onAdvancedOptionsClicked: () -> Unit,
    val onSelectAllowShell: (Boolean) -> Unit,
    val onSelectEnableAdb: (Boolean) -> Unit,
    val onSelectForceBackup: (Boolean) -> Unit,
    val onSelectBlockModules: (Boolean) -> Unit,
    val onBlockModulesChange: (String) -> Unit,
    val onSelectSide: (gki: Boolean) -> Unit = {},
    val onSelectGkiVariant: (GkiVariant) -> Unit = {},
    val onSelectGkiDirect: () -> Unit = {},
    val onSelectGkiBootImage: () -> Unit = {},
    val onInstallGki: () -> Unit = {},
    val onPatchGki: () -> Unit = {},
    val onMessage: (String) -> Unit = {},
    val onUninstallGki: () -> Unit = {},
    val onRemoveGkiLkm: () -> Unit = {},
)
