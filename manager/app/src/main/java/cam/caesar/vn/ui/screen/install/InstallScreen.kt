package cam.caesar.vn.ui.screen.install

import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import cam.caesar.vn.R
import cam.caesar.vn.getKernelVersion
import cam.caesar.vn.gki.GkiLookup
import cam.caesar.vn.gki.GkiRepository
import cam.caesar.vn.gki.GkiStatus
import cam.caesar.vn.gki.GkiVariant
import cam.caesar.vn.gki.gkiInstall
import cam.caesar.vn.gki.gkiInstallChoices
import cam.caesar.vn.gki.opensOnGki
import cam.caesar.vn.gki.shown
import cam.caesar.vn.gki.showsVariants
import cam.caesar.vn.ui.component.choosekmidialog.ChooseKmiDialog
import cam.caesar.vn.ui.component.dialog.DownloadDialog
import cam.caesar.vn.ui.component.dialog.rememberLoadingDialog
import cam.caesar.vn.ui.navigation3.LocalNavigator
import cam.caesar.vn.ui.navigation3.Route
import cam.caesar.vn.ui.screen.flash.FlashIt
import cam.caesar.vn.ui.util.LkmSelection
import cam.caesar.vn.ui.util.getAvailablePartitions
import cam.caesar.vn.ui.util.getCurrentKmi
import cam.caesar.vn.ui.util.getDefaultPartition
import cam.caesar.vn.ui.util.getFileName
import cam.caesar.vn.ui.util.getLoadedBlockableModules
import cam.caesar.vn.ui.util.isBlockModulesValid
import cam.caesar.vn.ui.util.getSlotSuffix
import cam.caesar.vn.ui.util.isAbDevice
import cam.caesar.vn.ui.util.isCustomAvbKey
import cam.caesar.vn.ui.util.probeRemoteBootPartitions
import cam.caesar.vn.ui.util.rootAvailable
import top.yukonga.miuix.kmp.basic.SnackbarHostState as MiuixSnackbarHostState

@Composable
fun InstallScreen() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val miuixSnackbarHost = remember { MiuixSnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var probeJob by remember { mutableStateOf<Job?>(null) }
    val loadingDialog = rememberLoadingDialog()

    var installMethod by rememberSaveable { mutableStateOf<InstallMethod?>(null) }
    var downloadDialogShown by rememberSaveable { mutableStateOf(false) }
    var remotePartitions by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var remotePartitionSelectionIndex by rememberSaveable { mutableIntStateOf(0) }
    var lkmSelection by rememberSaveable { mutableStateOf<LkmSelection>(LkmSelection.KmiNone) }
    var partitionSelectionIndex by rememberSaveable { mutableIntStateOf(0) }
    var hasCustomSelected by rememberSaveable { mutableStateOf(false) }
    val showChooseKmiDialog = rememberSaveable { mutableStateOf(false) }
    var advancedOptionsShown by rememberSaveable { mutableStateOf(false) }
    var allowShell by rememberSaveable { mutableStateOf(false) }
    var enableAdb by rememberSaveable { mutableStateOf(false) }
    var forceBackup by rememberSaveable { mutableStateOf(false) }
    var seedPickerShown by rememberSaveable { mutableStateOf(false) }
    var blockModulesEnabled by rememberSaveable { mutableStateOf(false) }
    var blockModules by rememberSaveable { mutableStateOf("") }
    var blockModulesPrefilled by rememberSaveable { mutableStateOf(false) }
    // Blocking a module the device needs can bootloop it, so nothing is
    // blocked unless the user explicitly opts in.
    val effectiveBlockModules = if (blockModulesEnabled) blockModules else ""

    // Pre-fill the block list with the known anti-root modules actually loaded
    // on this device, once. It only takes effect once the user opts in.
    LaunchedEffect(Unit) {
        if (!blockModulesPrefilled) {
            blockModulesPrefilled = true
            val detected = getLoadedBlockableModules()
            if (detected.isNotEmpty() && blockModules.isBlank()) {
                blockModules = detected.joinToString(",")
            }
        }
    }

    val currentKmi by produceState(initialValue = "") { value = getCurrentKmi() }
    val partitions by produceState(initialValue = emptyList()) { value = getAvailablePartitions() }
    val defaultPartition by produceState(initialValue = "") { value = getDefaultPartition() }
    val rootAvailable by produceState(initialValue = false) { value = rootAvailable() }
    val isAbDevice by produceState(initialValue = false) { value = isAbDevice() }
    val isGkiDevice by produceState(initialValue = false) { value = getKernelVersion().isGKI() }
    val customAvbKey by produceState(initialValue = false, rootAvailable) {
        value = rootAvailable && withContext(Dispatchers.IO) { isCustomAvbKey() }
    }
    // Y700 Gen5, Y900: a GKI kernel with Cam built in, from the release feed (gki/)
    // read again on the way back from the Flash screen, which may have changed boot or init_boot
    var resumeCount by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumeCount++
        onPauseOrDispose {}
    }
    var gkiLookups by remember { mutableStateOf(emptyMap<GkiVariant, GkiLookup>()) }
    val gkiStatus by produceState<GkiStatus?>(initialValue = null, rootAvailable, resumeCount) {
        val status = if (rootAvailable) GkiRepository.status() else null
        // the switch shows at once; the feed answers later
        value = status
        if (status != null) gkiLookups = GkiRepository.lookup(status)
    }
    // the standard and the fixed kernel: only a choice where the feed or boot has the fixed one
    var selectedGkiVariant by rememberSaveable { mutableStateOf<GkiVariant?>(null) }
    val hasGkiVariants = gkiStatus?.let { showsVariants(it, gkiLookups) } == true
    val gkiVariant = selectedGkiVariant?.takeIf { hasGkiVariants }
        ?: gkiStatus?.gkiInstall()?.variant
        ?: GkiVariant.Standard
    val gkiChoices = remember(gkiStatus, gkiLookups, gkiVariant) {
        gkiStatus?.let { gkiInstallChoices(it, gkiLookups[gkiVariant]) }
    }
    var selectedGkiSide by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var gkiMethod by rememberSaveable { mutableStateOf<GkiMethod?>(null) }
    val hasGkiSide = gkiChoices?.shown(Build.MODEL) == true
    val gkiSide = hasGkiSide && (selectedGkiSide ?: gkiChoices.opensOnGki())
    // stay on the side that opened: installing or uninstalling must not swap the options underneath
    LaunchedEffect(hasGkiSide) {
        if (hasGkiSide && selectedGkiSide == null) selectedGkiSide = gkiSide
    }

    val selectFileTip = stringResource(id = R.string.select_file_tip, defaultPartition)
    val selectFileTipNoGki = stringResource(id = R.string.select_file_tip_nogki)
    val downloadFileMsg = stringResource(id = R.string.download_dialog_msg)
    val installMethodOptions = remember(rootAvailable, isAbDevice, isGkiDevice, customAvbKey, selectFileTip, selectFileTipNoGki, downloadFileMsg) {
        buildList {
            add(InstallMethod.SelectFile(summary = if (isGkiDevice) selectFileTip else selectFileTipNoGki))
            add(InstallMethod.DownloadFile(summary = downloadFileMsg))
            // a user-set AVB key needs the patched image re-signed off the device
            if (rootAvailable && isGkiDevice && !customAvbKey) {
                add(InstallMethod.DirectInstall)
                if (isAbDevice) add(InstallMethod.DirectInstallToInactiveSlot)
            }
        }
    }

    val isOta = installMethod is InstallMethod.DirectInstallToInactiveSlot
    val slotSuffix by produceState(initialValue = "", isOta) { value = getSlotSuffix(isOta) }
    val defaultIndex = remember(partitions, defaultPartition) {
        partitions.indexOf(defaultPartition).coerceAtLeast(0)
    }

    LaunchedEffect(partitions, defaultIndex, hasCustomSelected) {
        if (partitions.isEmpty()) return@LaunchedEffect
        if (!hasCustomSelected) {
            partitionSelectionIndex = defaultIndex.coerceIn(0, partitions.lastIndex)
        } else if (partitionSelectionIndex > partitions.lastIndex) {
            partitionSelectionIndex = partitions.lastIndex
        }
    }

    val displayPartitions = remember(partitions, defaultPartition) {
        partitions.map { name -> if (defaultPartition == name) "$name (default)" else name }
    }
    val remoteDisplayPartitions = remember(remotePartitions, defaultPartition) {
        remotePartitions.map { name -> if (defaultPartition == name) "$name (default)" else name }
    }

    fun showMessage(message: String) {
        scope.launch {
            miuixSnackbarHost.showSnackbar(message)
        }
    }

    val blockModulesInvalidMessage = stringResource(R.string.install_block_modules_invalid)
    val onInstall = {
        if (!isBlockModulesValid(effectiveBlockModules)) {
            showMessage(blockModulesInvalidMessage)
        } else {
            seedPickerShown = true
        }
    }

    val startFlash = { seeds: List<SeedApp> ->
        installMethod?.let { method ->
            navigator.push(
                Route.Flash(
                    when (method) {
                        is InstallMethod.DownloadFile -> FlashIt.DownloadBoot(
                            url = method.url ?: return@let,
                            partition = method.partition ?: return@let,
                            lkm = lkmSelection,
                            allowShell = allowShell,
                            enableAdb = enableAdb,
                            backup = forceBackup,
                            seeds = seeds,
                            blockModules = effectiveBlockModules,
                        )
                        else -> FlashIt.FlashBoot(
                            boot = if (method is InstallMethod.SelectFile) method.uri else null,
                            lkm = lkmSelection,
                            ota = method is InstallMethod.DirectInstallToInactiveSlot,
                            partition = partitions.getOrNull(partitionSelectionIndex),
                            allowShell = allowShell,
                            enableAdb = enableAdb,
                            backup = method is InstallMethod.SelectFile && forceBackup,
                            seeds = seeds,
                            blockModules = effectiveBlockModules,
                        )
                    }
                )
            )
        }
    }

    SeedPickerDialog(
        show = seedPickerShown,
        onDismissRequest = { seedPickerShown = false },
        onConfirm = { seeds ->
            seedPickerShown = false
            startFlash(seeds)
        }
    )

    ChooseKmiDialog(
        show = showChooseKmiDialog.value,
        onDismissRequest = { showChooseKmiDialog.value = false },
        onSelected = { kmi ->
            kmi?.let {
                lkmSelection = LkmSelection.KmiString(it)
                onInstall()
            }
        }
    )

    DownloadDialog(
        show = downloadDialogShown,
        onConfirm = { url ->
            downloadDialogShown = false
            probeJob?.cancel()
            probeJob = scope.launch {
                try {
                    loadingDialog.showLoading()
                    val result = probeRemoteBootPartitions(url)
                    if (gkiSide) {
                        if ("boot" in result.partitions) {
                            gkiMethod = GkiMethod.PatchDownload(url)
                        } else {
                            showMessage(resources.getString(R.string.gki_download_no_boot))
                        }
                    } else if (result.partitions.isEmpty()) {
                        showMessage(resources.getString(R.string.download_no_boot_partition))
                    } else {
                        val defaultIdx = result.partitions.indexOf(defaultPartition).coerceAtLeast(0)
                        remotePartitions = result.partitions
                        remotePartitionSelectionIndex = defaultIdx
                        installMethod = InstallMethod.DownloadFile(
                            url = url,
                            partition = result.partitions[defaultIdx],
                            summary = downloadFileMsg,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showMessage(
                        resources.getString(R.string.download_probe_failed, e.message ?: "")
                    )
                } finally {
                    loadingDialog.hide()
                }
            }
        },
        onDismiss = { downloadDialogShown = false }
    )

    val selectLkmLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (it.resultCode == Activity.RESULT_OK) {
            it.data?.data?.let { uri ->
                if (isKoFile(context, uri)) {
                    lkmSelection = LkmSelection.LkmUri(uri)
                } else {
                    lkmSelection = LkmSelection.KmiNone
                    showMessage(resources.getString(R.string.install_only_support_ko_file))
                }
            }
        }
    }
    val selectImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (it.resultCode == Activity.RESULT_OK) {
            it.data?.data?.let { uri ->
                installMethod = InstallMethod.SelectFile(uri, summary = if (isGkiDevice) selectFileTip else selectFileTipNoGki)
            }
        }
    }

    val selectGkiBootLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (it.resultCode == Activity.RESULT_OK) {
            it.data?.data?.let { uri ->
                gkiMethod = GkiMethod.PatchFile(uri, runCatching { uri.getFileName(context) }.getOrNull())
            }
        }
    }

    val state = InstallUiState(
        installMethod = installMethod,
        lkmSelection = lkmSelection,
        partitionSelectionIndex = partitionSelectionIndex,
        displayPartitions = displayPartitions,
        remoteDisplayPartitions = remoteDisplayPartitions,
        remotePartitionSelectionIndex = remotePartitionSelectionIndex,
        currentKmi = currentKmi,
        slotSuffix = slotSuffix,
        installMethodOptions = installMethodOptions,
        directInstallBlocked = customAvbKey,
        canSelectPartition = installMethod is InstallMethod.DirectInstall ||
            installMethod is InstallMethod.DirectInstallToInactiveSlot ||
            installMethod is InstallMethod.DownloadFile,
        advancedOptionsShown = advancedOptionsShown,
        allowShell = allowShell,
        enableAdb = enableAdb,
        forceBackup = forceBackup,
        canForceBackup = installMethod is InstallMethod.SelectFile,
        blockModulesEnabled = blockModulesEnabled,
        blockModules = blockModules,
        blockModulesValid = isBlockModulesValid(effectiveBlockModules),
        gki = gkiChoices,
        hasGkiSide = hasGkiSide,
        gkiSide = gkiSide,
        gkiMethod = gkiMethod,
        hasGkiVariants = hasGkiVariants,
        gkiVariant = gkiVariant,
    )
    val actions = InstallScreenActions(
        onBack = dropUnlessResumed { navigator.pop() },
        onSelectMethod = { method -> installMethod = method },
        onDownloadFile = { downloadDialogShown = true },
        onSelectBootImage = {
            selectImageLauncher.launch(Intent(Intent.ACTION_GET_CONTENT).apply { type = "application/octet-stream" })
        },
        onUploadLkm = {
            selectLkmLauncher.launch(Intent(Intent.ACTION_GET_CONTENT).apply { type = "application/octet-stream" })
        },
        onClearLkm = { lkmSelection = LkmSelection.KmiNone },
        onSelectPartition = { index ->
            hasCustomSelected = true
            val method = installMethod
            if (method is InstallMethod.DownloadFile) {
                remotePartitionSelectionIndex = index
                installMethod = method.copy(partition = remotePartitions.getOrNull(index))
            } else {
                partitionSelectionIndex = index
            }
        },
        onNext = {
            val isLkmSelected = lkmSelection != LkmSelection.KmiNone
            val isKmiUnknown = currentKmi.isBlank()
            val isKmiUnresolved = when (installMethod) {
                // The download flow extracts the KMI itself; no manual
                // selection needed.
                is InstallMethod.DownloadFile -> false
                is InstallMethod.SelectFile -> true
                else -> isKmiUnknown
            }
            if (!isLkmSelected && isKmiUnresolved) {
                showChooseKmiDialog.value = true
            } else {
                onInstall()
            }
        },
        onAdvancedOptionsClicked = {
            advancedOptionsShown = !advancedOptionsShown
        },
        onSelectAllowShell = {
            allowShell = it
        },
        onSelectEnableAdb = {
            enableAdb = it
        },
        onSelectForceBackup = {
            forceBackup = it
        },
        onSelectBlockModules = {
            blockModulesEnabled = it
        },
        onBlockModulesChange = {
            blockModules = it
        },
        onMessage = ::showMessage,
        onSelectSide = { selectedGkiSide = it },
        onSelectGkiVariant = { selectedGkiVariant = it },
        onSelectGkiDirect = { gkiMethod = GkiMethod.Direct },
        onSelectGkiBootImage = {
            selectGkiBootLauncher.launch(Intent(Intent.ACTION_GET_CONTENT).apply { type = "application/octet-stream" })
        },
        onPatchGki = {
            when (val method = gkiMethod) {
                is GkiMethod.PatchFile -> navigator.push(Route.Flash(FlashIt.PatchGki(boot = method.uri, variant = gkiVariant)))
                is GkiMethod.PatchDownload -> navigator.push(Route.Flash(FlashIt.PatchGki(url = method.url, variant = gkiVariant)))
                else -> Unit
            }
        },
        onInstallGki = {
            gkiChoices?.offer?.build?.let { build ->
                navigator.push(
                    Route.Flash(FlashIt.InstallGki(build.imageUrl, build.imageSha256, build.infoUrl))
                )
            }
        },
        onUninstallGki = { navigator.push(Route.Flash(FlashIt.UninstallGki)) },
        onRemoveGkiLkm = { navigator.push(Route.Flash(FlashIt.RemoveGkiLkm)) },
    )

    InstallScreenMiuix(state, actions, miuixSnackbarHost)
}
