package cam.caesar.vn.ui.screen.module

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.basicMarquee
import cam.caesar.vn.ui.component.listdetail.FlightPart
import cam.caesar.vn.ui.component.listdetail.ListDetailLayout
import cam.caesar.vn.ui.component.listdetail.ListPaneWidth
import cam.caesar.vn.ui.component.listdetail.LocalListDetail
import cam.caesar.vn.ui.component.listdetail.PaneDetail
import cam.caesar.vn.ui.component.listdetail.PaneDropOverlay
import cam.caesar.vn.ui.component.listdetail.PaneMotion
import cam.caesar.vn.ui.component.listdetail.PaneMotionFollows
import cam.caesar.vn.ui.component.listdetail.flightSource
import cam.caesar.vn.ui.component.listdetail.pageHorizontalInsets
import cam.caesar.vn.ui.component.listdetail.paneRow
import cam.caesar.vn.ui.component.listdetail.rememberPaneMotion
import cam.caesar.vn.ui.component.search.LocalMainSearch
import cam.caesar.vn.ui.bunker.BunkerSignals
import cam.caesar.vn.ui.bunker.ReportPullToBunker
import cam.caesar.vn.ui.component.glass.GlassTextField
import cam.caesar.vn.ui.component.glass.IosRefreshTexts
import cam.caesar.vn.ui.component.CamToast
import cam.caesar.vn.ui.component.glass.GlassSwitch
import cam.caesar.vn.ui.component.glass.GlassFab
import cam.caesar.vn.ui.component.glass.MorphIcon
import cam.caesar.vn.ui.component.glass.morphAnchor
import cam.caesar.vn.ui.component.glass.rememberMorphPopupState
import cam.caesar.vn.ui.component.glass.GlassMenuColumn
import cam.caesar.vn.ui.component.glass.GlassMenuItem
import androidx.compose.material.icons.rounded.ToggleOn
import cam.caesar.vn.ui.component.glass.GlassListPopup
import cam.caesar.vn.ui.component.glass.GlassDialog
import cam.caesar.vn.ui.component.glass.GlassButtonGroup
import cam.caesar.vn.ui.component.glass.GlassListCard
import cam.caesar.vn.ui.component.glass.GlassIconButton
import android.annotation.SuppressLint
import android.app.Activity.RESULT_OK
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import cam.caesar.vn.ui.component.motion.cardEntrance
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FixedScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import cam.caesar.vn.R
import cam.caesar.vn.data.model.Module
import cam.caesar.vn.data.model.ModuleUpdateInfo
import cam.caesar.vn.data.repository.isSoftRebootPreferred
import cam.caesar.vn.ui.component.ListPopupDefaults
import cam.caesar.vn.ui.component.ObserveAsEvents
import cam.caesar.vn.ui.component.ScrollToTopOnChange
import cam.caesar.vn.ui.component.dialog.rememberConfirmDialog
import cam.caesar.vn.ui.component.dialog.rememberLoadingDialog
import cam.caesar.vn.ui.component.skeleton.SkeletonKind
import cam.caesar.vn.ui.component.skeleton.SkeletonOverlay
import cam.caesar.vn.ui.component.skeleton.rememberSkeletonShown
import cam.caesar.vn.ui.theme.LocalEnableBlur
import cam.caesar.vn.ui.theme.LocalModuleDescriptionMaxLines
import cam.caesar.vn.ui.theme.isInDarkTheme
import cam.caesar.vn.ui.util.BlurredBar
import cam.caesar.vn.ui.util.getFileName
import cam.caesar.vn.ui.util.reboot
import cam.caesar.vn.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.FabPosition
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cam.caesar.vn.ui.viewmodel.ModuleInstallStage
import kotlinx.coroutines.Dispatchers
import cam.caesar.vn.ui.util.module.pickedUris
import cam.caesar.vn.ui.screen.flash.FlashingStatus
import cam.caesar.vn.ui.screen.flash.FlashStatusCard
import cam.caesar.vn.ui.component.listdetail.LocalDetailNotice
import cam.caesar.vn.ui.component.listdetail.DetailNotice
import cam.caesar.vn.ui.component.bottombar.BottomBarDestination
import cam.caesar.vn.ui.LocalMainPagerState
import cam.caesar.vn.ui.viewmodel.ModuleInstallViewModel
import top.yukonga.miuix.kmp.basic.FloatingActionButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppUninstall
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Sort
import top.yukonga.miuix.kmp.icon.symbol.Undo
import top.yukonga.miuix.kmp.icon.symbol.UploadCloud
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import top.yukonga.miuix.kmp.symbol.toImageVector
import cam.caesar.vn.ui.component.expand.expandClick
import cam.caesar.vn.ui.component.expand.expandSource
import cam.caesar.vn.ui.component.glass.GlassDefaults

// the button the module library grows out of (expandSource key)
private const val SOURCE_REPO = "module/repo"

/** What the detail pane shows while modules are being installed, in place of a module's id. */
private object InstallPaneKey

/**
 * A module changed and a restart applies it: the look of a flash's result, above the detail or the
 * one list, and not a snackbar over the list's floating button.
 */
@Composable
private fun ModuleNotice(message: String?, onDismiss: () -> Unit) {
    // still shown while it folds away
    var shown by remember { mutableStateOf(message) }
    if (message != null) shown = message
    val scope = rememberCoroutineScope()
    val softReboot = isSoftRebootPreferred()
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        FlashStatusCard(
            status = FlashingStatus.SUCCESS,
            title = shown.orEmpty(),
            // Soft reboot keeps the jailbreak and still applies module changes
            rebootLabel = stringResource(if (softReboot) R.string.reboot_soft else R.string.reboot),
            onReboot = { scope.launch(Dispatchers.IO) { reboot(if (softReboot) "soft_reboot" else "") } },
            onDone = onDismiss,
        )
    }
}

@Composable
fun ModulePagerMiuix(
    uiState: ModuleUiState,
    confirmDialogState: ModuleConfirmDialogState?,
    moduleEvent: Flow<ModuleEffect>,
    actions: ModuleActions,
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
) {
    val context = LocalContext.current
    val split = LocalListDetail.current
    // the module shown beside the list on a wide page
    val selectedId = rememberSaveable { mutableStateOf<String?>(null) }
    val motion = rememberPaneMotion()
    val install = viewModel<ModuleInstallViewModel>()
    val installState by install.uiState.collectAsStateWithLifecycle()
    val closeInstall = {
        // what just went in opens beside the list
        install.close().firstOrNull()?.let { selectedId.value = it }
        Unit
    }
    // the flash outlives the pane: upright it takes the list's place
    val showFlashOnly = !split && installState.open && installState.stage != ModuleInstallStage.Picking
    val paneKey: Any? = if (installState.open) InstallPaneKey else selectedId.value
    PaneMotionFollows(motion.takeIf { split }, paneKey)
    val search = LocalMainSearch.current
    BackHandler(enabled = split && isCurrentPage && selectedId.value != null && !installState.open && !search.active) {
        selectedId.value = null
    }
    BackHandler(enabled = isCurrentPage && installState.open && (split || showFlashOnly) && !search.active) {
        // not while it flashes: the flash page refuses to go back as well
        if (!installState.flashing) closeInstall()
    }
    // a flash that runs on: Back from another tab comes here first, it does not leave the app
    val mainPager = LocalMainPagerState.current
    BackHandler(enabled = !isCurrentPage && installState.flashing) {
        mainPager.animateToPage(BottomBarDestination.Module.ordinal)
    }
    val listAlpha by animateFloatAsState(if (split && installState.flashing) 0.45f else 1f, label = "installList")
    // what went in may have been waiting as an update
    LaunchedEffect(installState.stage) {
        if (installState.stage == ModuleInstallStage.Finished) actions.onRefresh()
    }
    // stays until it is dismissed: a restart it offers is still what applies the change
    var notice by remember { mutableStateOf<String?>(null) }
    val noticeSlot: @Composable () -> Unit = { ModuleNotice(notice) { notice = null } }

    val shortcutState = rememberModuleShortcutState(context)
    val showShortcutDialog = remember { mutableStateOf(false) }

    val pickShortcutIconLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        shortcutState.updateIconUri(uri?.toString())
    }

    val onModuleAddShortcut = { module: Module, type: ShortcutType ->
        shortcutState.bindModule(module)
        shortcutState.selectType(type)
        showShortcutDialog.value = true
    }

    ListDetailLayout(
        split = split,
        listWidth = ListPaneWidth,
        motion = motion,
        flightParts = { key ->
            uiState.modules.find { it.id == key }?.let { module ->
                mapOf<FlightPart, @Composable () -> Unit>(FlightPart.Label to { ModuleName(module, compact = true) })
            }.orEmpty()
        },
        list = {
            if (showFlashOnly) {
                ModuleInstallPane(installState, install, uiState.modules, bottomInnerPadding, closeInstall)
            } else {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = listAlpha }) {
                    ModuleListPane(
                        uiState = uiState,
                        confirmDialogState = confirmDialogState,
                        moduleEvent = moduleEvent,
                        actions = actions,
                        bottomInnerPadding = bottomInnerPadding,
                        onModuleAddShortcut = onModuleAddShortcut,
                        split = split,
                        installOpen = installState.open,
                        onOpenInstall = {
                            selectedId.value = null
                            notice = null
                            search.close()
                            install.open()
                        },
                        notice = notice,
                        noticeSlot = noticeSlot,
                        onNotice = { notice = it },
                        onSelect = { module ->
                            if (installState.open) closeInstall()
                            if (selectedId.value != module.id) {
                                motion.pick(module.id, mapOf(FlightPart.Label to { ModuleName(module, compact = true) }))
                                selectedId.value = module.id
                            }
                        },
                        motion = motion.takeIf { split },
                    )
                    // nothing in the list may change a module while one is being installed
                    if (split && installState.flashing) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                                    }
                                },
                        )
                    }
                }
            }
        },
        detail = {
            PaneDetail(motion, paneKey) { key ->
                if (key == InstallPaneKey) {
                    // closing resets the state while this pane fades out: it keeps what it showed
                    var shown by remember { mutableStateOf(installState) }
                    if (installState.open) shown = installState
                    ModuleInstallPane(shown, install, uiState.modules, bottomInnerPadding, closeInstall)
                    return@PaneDetail
                }
                val module = (key as? String)?.let { picked -> uiState.modules.find { it.id == picked } }
                CompositionLocalProvider(LocalDetailNotice provides DetailNotice(notice != null, noticeSlot)) {
                if (module == null) {
                    ModuleOverview(uiState, bottomInnerPadding)
                } else {
                    ModuleDetailPane(
                        module = module,
                        updateInfo = uiState.updateInfo[module.id] ?: ModuleUpdateInfo.Empty,
                        actions = actions,
                        motion = motion,
                        bottomPadding = bottomInnerPadding,
                        onClose = { selectedId.value = null },
                        onAddShortcut = { type -> onModuleAddShortcut(module, type) },
                    )
                }
                }
            }
        },
    )

    ModuleShortcutDialog(
        show = showShortcutDialog.value,
        onDismissRequest = { showShortcutDialog.value = false },
        shortcutState = shortcutState,
        onPickShortcutIcon = { pickShortcutIconLauncher.launch("image/*") },
        onDeleteShortcut = {
            shortcutState.deleteShortcut(context)
            showShortcutDialog.value = false
        },
        onConfirmShortcut = {
            shortcutState.createShortcut(context)
            showShortcutDialog.value = false
        },
    )
}

@Composable
private fun ModuleSortButton(uiState: ModuleUiState, actions: ModuleActions) {
    Box {
        val showTopPopup = remember { mutableStateOf(false) }
        val sortMorph = rememberMorphPopupState()
        GlassIconButton(
            onClick = { showTopPopup.value = true },
            modifier = Modifier.morphAnchor(sortMorph),
        ) {
            MorphIcon(sortMorph) { Icon(
                imageVector = MiuixIcons.Symbol.Sort.toImageVector(),
                tint = colorScheme.onSurface,
                contentDescription = null
            ) }
        }
        GlassListPopup(
            show = showTopPopup.value,
            popupPositionProvider = ListPopupDefaults.MenuPositionProvider,
            alignment = PopupPositionProvider.Align.TopEnd,
            morph = sortMorph,
            onDismissRequest = {
                showTopPopup.value = false
            },
            content = {
                GlassMenuColumn {
                    GlassMenuItem(
                        text = stringResource(R.string.module_sort_action_first),
                        icon = Icons.Rounded.PlayArrow,
                        checked = uiState.sortActionFirst,
                        onClick = {
                            actions.onToggleSortActionFirst()
                            showTopPopup.value = false
                        },
                    )
                    GlassMenuItem(
                        text = stringResource(R.string.module_sort_enabled_first),
                        icon = Icons.Rounded.ToggleOn,
                        checked = uiState.sortEnabledFirst,
                        onClick = {
                            actions.onToggleSortEnabledFirst()
                            showTopPopup.value = false
                        },
                    )
                }
            }
        )
    }
}

@SuppressLint("StringFormatInvalid", "LocalContextGetResourceValueCall")
@Composable
private fun ModuleListPane(
    uiState: ModuleUiState,
    confirmDialogState: ModuleConfirmDialogState?,
    moduleEvent: Flow<ModuleEffect>,
    actions: ModuleActions,
    bottomInnerPadding: Dp,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    split: Boolean,
    installOpen: Boolean,
    onOpenInstall: () -> Unit,
    notice: String?,
    noticeSlot: @Composable () -> Unit,
    onNotice: (String) -> Unit,
    onSelect: (Module) -> Unit,
    motion: PaneMotion?,
) {
    val searchStatus = uiState.searchStatus
    // the bottom bar's search filters this very list: matches stay in place, top to bottom
    val modules = if (searchStatus.searchText.isNotBlank()) uiState.searchResults else uiState.moduleList

    val context = LocalContext.current
    val density = LocalDensity.current
    val enableBlur = LocalEnableBlur.current

    val installPromptWithName = stringResource(R.string.module_install_prompt_with_name, "%s")
    val confirmDialog = rememberConfirmDialog(
        onConfirm = {
            when (val request = confirmDialogState?.request) {
                is ModuleConfirmRequest.Uninstall -> {
                    actions.onUninstallModule(request.module)
                }

                is ModuleConfirmRequest.Update -> {
                    actions.onConfirmUpdate(request)
                }

                null -> Unit
            }
        },
        onDismiss = actions.onDismissConfirmRequest,
    )

    val scrollBehavior = MiuixScrollBehavior()
    val dynamicTopPadding by remember {
        derivedStateOf { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }

    LaunchedEffect(confirmDialogState) {
        confirmDialogState?.let {
            confirmDialog.showConfirm(
                title = it.title,
                content = it.content,
                markdown = it.markdown,
                html = it.html,
                confirm = it.confirm,
                dismiss = it.dismiss,
            )
        }
    }

    ObserveAsEvents(moduleEvent) { event ->
        when (event) {
            is ModuleEffect.Toast -> {
                CamToast.show(context, event.message)
            }

            is ModuleEffect.SnackBar -> onNotice(event.message)
        }
    }

    val listState = rememberLazyListState()
    // one list only: the notice is on top of it, in sight
    LaunchedEffect(notice) {
        if (!split && notice != null) listState.animateScrollToItem(0)
    }
    val refreshTick = remember { mutableIntStateOf(0) }

    val backdrop = rememberBlurBackdrop(enableBlur)
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else colorScheme.surface

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop, scrollBehavior = scrollBehavior) {
                searchStatus.TopAppBarAnim(backgroundColor = barColor) {
                    TopAppBar(
                        color = barColor,
                        title = stringResource(R.string.module),
                        actions = {
                            if (!split) GlassButtonGroup { ModuleSortButton(uiState, actions) }
                        },
                        navigationIcon = {
                            val repoButton = @Composable {
                                GlassIconButton(
                                    onClick = expandClick(SOURCE_REPO, actions.onOpenRepo),
                                    modifier = Modifier.expandSource(SOURCE_REPO, corner = GlassDefaults.dropletSize / 2),
                                ) {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Download.toImageVector(),
                                        tint = colorScheme.onSurface,
                                        contentDescription = stringResource(R.string.module_repos)
                                    )
                                }
                            }
                            // beside a detail the column's buttons share one bar in its corner
                            if (split) {
                                GlassButtonGroup {
                                    repoButton()
                                    ModuleSortButton(uiState, actions)
                                }
                            } else {
                                repoButton()
                            }
                        },
                        scrollBehavior = scrollBehavior,
                    )
                }
            }
        },
        floatingActionButton = {
            if (uiState.installButtonVisible) {
                val moduleInstall = stringResource(id = R.string.module_install)
                val confirmTitle = stringResource(R.string.module)
                var zipUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
                val confirmDialog = rememberConfirmDialog(
                    onConfirm = {
                        actions.onOpenFlash(zipUris)
                    }
                )
                val selectZipLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { activityResult ->
                    if (activityResult.resultCode != RESULT_OK) {
                        return@rememberLauncherForActivityResult
                    }
                    val uris = activityResult.data?.pickedUris().orEmpty()

                    if (uris.size == 1) {
                        actions.onOpenFlash(listOf(uris.first()))
                    } else if (uris.size > 1) {
                        // multiple files selected
                        zipUris = uris
                        val moduleNames = uris.mapIndexed { index, uri -> "\n${index + 1}. ${uri.getFileName(context)}" }.joinToString("")
                        val confirmContent = installPromptWithName.format(moduleNames)
                        confirmDialog.showConfirm(
                            title = confirmTitle,
                            content = confirmContent
                        )
                    }
                }
                AnimatedVisibility(visible = !(split && installOpen), enter = fadeIn(), exit = fadeOut()) {
                GlassFab(
                    modifier = Modifier
                        .padding(bottom = bottomInnerPadding + 20.dp, start = if (split) 20.dp else 0.dp, end = if (split) 0.dp else 20.dp)
                        .border(0.05.dp, colorScheme.outline.copy(alpha = 0.5f), CircleShape),
                    shadowElevation = 0.dp,
                    onClick = {
                        if (split) {
                            onOpenInstall()
                            return@GlassFab
                        }
                        // Select the zip files to install
                        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                        }
                        selectZipLauncher.launch(intent)
                    },
                    content = {
                        Icon(
                            Icons.Rounded.Add,
                            moduleInstall,
                            modifier = Modifier.size(40.dp),
                            tint = colorScheme.onPrimary
                        )
                    },
                )
                }
            }
        },
        // beside a detail: the screen's corner, not against the divider
        floatingActionButtonPosition = if (split) FabPosition.Start else FabPosition.End,
        popupHost = { },
        contentWindowInsets = pageHorizontalInsets()
    ) { innerPadding ->
        if (uiState.magiskInstalled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.module_magisk_conflict),
                    textAlign = TextAlign.Center,
                )
            }
            return@Scaffold
        }
        val layoutDirection = LocalLayoutDirection.current
        run {
            val pullToRefreshState = rememberPullToRefreshState()
            ReportPullToBunker(pullToRefreshState)
            val contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 6.dp,
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = bottomInnerPadding + FloatingActionButtonDefaults.MinHeight + 20.dp + 12.dp,
            )
            PullToRefresh(
                isRefreshing = uiState.isRefreshing,
                pullToRefreshState = pullToRefreshState,
                onRefresh = {
                    BunkerSignals.discharge()
                    actions.onRefresh()
                    refreshTick.intValue++
                },
                refreshTexts = IosRefreshTexts,
                contentPadding = contentPadding,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (modules.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    top = innerPadding.calculateTopPadding(),
                                    start = innerPadding.calculateStartPadding(layoutDirection),
                                    end = innerPadding.calculateEndPadding(layoutDirection),
                                    bottom = bottomInnerPadding
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            // The refresh indicator doubles as the first-load hint;
                            // only announce emptiness once loading has finished.
                            if (uiState.hasLoaded) {
                                // nothing installed yet: the library is where modules come from
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        stringResource(R.string.module_empty),
                                        textAlign = TextAlign.Center,
                                        color = colorScheme.onSurfaceVariantSummary,
                                    )
                                    TextButton(
                                        text = stringResource(R.string.module_empty_open_repo),
                                        onClick = actions.onOpenRepo,
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        val latestModules = rememberUpdatedState(modules)
                        val latestRefreshing = rememberUpdatedState(uiState.isRefreshing)
                        ScrollToTopOnChange(
                            listState,
                            uiState.sortEnabledFirst,
                            uiState.sortActionFirst,
                            refreshTick.intValue,
                            isBusy = { latestRefreshing.value },
                        ) { latestModules.value }
                        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
                            ModuleList(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .scrollEndHaptic()
                                    .overScrollVertical()
                                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                                modules = modules,
                                updateInfoMap = uiState.updateInfo,
                                actions = actions,
                                onModuleAddShortcut = onModuleAddShortcut,
                                contentPadding = contentPadding,
                                listState = listState,
                                compact = split,
                                // beside a detail it goes above the detail
                                notice = noticeSlot.takeIf { !split },
                                onSelect = onSelect,
                                motion = motion,
                            )
                            PaneDropOverlay(motion, Modifier.matchParentSize())
                        }
                    }
                    SkeletonOverlay(
                        visible = rememberSkeletonShown(loading = !uiState.hasLoaded && modules.isEmpty()),
                        kind = SkeletonKind.Module,
                        contentPadding = contentPadding,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModuleShortcutDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    shortcutState: ModuleShortcutState,
    onPickShortcutIcon: () -> Unit,
    onDeleteShortcut: () -> Unit,
    onConfirmShortcut: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current

    fun copyShortcutUrl() {
        val url = shortcutState.buildShortcutUrl() ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Cam deep link", url))
        CamToast.show(context, resources.getString(R.string.module_shortcut_scheme_copied))
    }

    GlassDialog(
        show = show,
        title = stringResource(R.string.module_shortcut_title),
        onDismissRequest = onDismissRequest,
        content = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .padding(vertical = 16.dp)
                        .size(100.dp)
                        .clip(RoundedCornerShape(25.dp))
                ) {
                    val preview = shortcutState.previewIcon
                    if (preview != null) {
                        Image(
                            bitmap = preview,
                            modifier = Modifier.size(100.dp),
                            contentDescription = null,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(100.dp)
                                .background(Color.White)
                        )
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_foreground),
                            contentDescription = null,
                            contentScale = FixedScale(1.5f)
                        )
                    }
                }
                Row {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        text = stringResource(id = R.string.module_shortcut_icon_pick),
                        onClick = onPickShortcutIcon,
                    )
                    AnimatedVisibility(
                        visible = shortcutState.iconUri != shortcutState.defaultShortcutIconUri,
                        enter = expandHorizontally() + slideInHorizontally(initialOffsetX = { it }),
                        exit = shrinkHorizontally() + slideOutHorizontally(targetOffsetX = { it }),
                        modifier = Modifier.align(Alignment.CenterVertically),
                    ) {
                        GlassIconButton(
                            onClick = shortcutState::resetIconToDefault,
                            modifier = Modifier.padding(start = 12.dp)
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Undo.toImageVector(),
                                contentDescription = null,
                                tint = colorScheme.onSurface,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
                GlassTextField(
                    value = shortcutState.name,
                    onValueChange = shortcutState::updateName,
                    label = stringResource(id = R.string.module_shortcut_name_label),
                )
                if (shortcutState.hasExistingShortcut) {
                    TextButton(
                        text = stringResource(id = R.string.module_shortcut_delete),
                        onClick = onDeleteShortcut,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                TextButton(
                    text = stringResource(id = R.string.module_shortcut_copy_scheme),
                    onClick = ::copyShortcutUrl,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TextButton(
                        text = stringResource(id = android.R.string.cancel),
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = if (shortcutState.hasExistingShortcut) {
                            stringResource(id = R.string.module_update)
                        } else {
                            stringResource(id = android.R.string.ok)
                        },
                        onClick = onConfirmShortcut,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    )
}

@Composable
private fun ModuleList(
    modifier: Modifier = Modifier,
    modules: List<Module>,
    updateInfoMap: Map<String, ModuleUpdateInfo>,
    actions: ModuleActions,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    contentPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    compact: Boolean = false,
    notice: (@Composable () -> Unit)? = null,
    onSelect: (Module) -> Unit = {},
    motion: PaneMotion? = null,
) {
    val loadingDialog = rememberLoadingDialog()
    val scope = rememberCoroutineScope()
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxHeight(),
        contentPadding = contentPadding,
        overscrollEffect = null,
    ) {
        if (notice != null) item(key = "notice") { notice() }
        itemsIndexed(
            items = modules,
            key = { _, it -> it.id },
            contentType = { _, _ -> "module" }
        ) { index, module ->
            val currentModuleState = rememberUpdatedState(module)
            val moduleUpdateInfo = updateInfoMap[module.id] ?: ModuleUpdateInfo.Empty
            val content: @Composable () -> Unit = {
                ModuleItem(
                    module = module,
                    updateUrl = moduleUpdateInfo.downloadUrl,
                    updateVersion = moduleUpdateInfo.version,
                    onUninstall = {
                        actions.onRequestUninstallConfirmation(currentModuleState.value)
                    },
                    onUndoUninstall = {
                        scope.launch {
                            loadingDialog.withLoading { actions.onUndoUninstallModule(module) }
                        }
                    },
                    onCheckChanged = { _: Boolean ->
                        scope.launch {
                            loadingDialog.withLoading {
                                actions.onToggleModule(module)
                            }
                        }
                    },
                    onUpdate = {
                        scope.launch {
                            loadingDialog.withLoading {
                                actions.onRequestUpdateConfirmation(currentModuleState.value, moduleUpdateInfo)
                            }
                        }
                    },
                    onExecuteAction = {
                        actions.onExecuteModuleAction(currentModuleState.value)
                    },
                    onAddActionShortcut = { type: ShortcutType ->
                        onModuleAddShortcut(currentModuleState.value, type)
                    },
                    onOpenWebUi = {
                        if (module.hasWebUi) {
                            actions.onOpenWebUi(module)
                        }
                    },
                    onRestoreBackup = { actions.onRestoreModule(module) },
                    onDisableModule = { id ->
                        scope.launch { loadingDialog.withLoading { actions.onDisableModule(id) } }
                    },
                    compact = compact,
                    onSelect = { onSelect(currentModuleState.value) },
                    modifier = Modifier.paneRow(motion, module.id),
                    nameModifier = Modifier.flightSource(motion, module.id, FlightPart.Label),
                )
            }

            Box(modifier = Modifier.cardEntrance(listState, index)) {
                content()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ModuleItem(
    module: Module,
    updateUrl: String,
    updateVersion: String = "",
    onUndoUninstall: () -> Unit,
    onUninstall: () -> Unit,
    onCheckChanged: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onExecuteAction: () -> Unit,
    onAddActionShortcut: (ShortcutType) -> Unit,
    onOpenWebUi: () -> Unit,
    onRestoreBackup: () -> Unit = {},
    onDisableModule: (String) -> Unit = {},
    /** beside a detail: the name, version, chips and switch only; a tap picks the module */
    compact: Boolean = false,
    onSelect: () -> Unit = {},
    modifier: Modifier = Modifier,
    nameModifier: Modifier = Modifier,
) {
    val secondaryContainer = colorScheme.secondaryContainer.copy(alpha = 0.8f)
    val actionIconTint = colorScheme.onSurface.copy(alpha = if (isInDarkTheme()) 0.7f else 0.9f)
    val updateBg = colorScheme.tertiaryContainer.copy(alpha = 0.6f)
    val updateTint = colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
    val hasUpdate = updateUrl.isNotEmpty()
    val textDecoration = if (module.remove) TextDecoration.LineThrough else null
    val hasDescription = module.description.isNotBlank()
    val maxLinesLimit = LocalModuleDescriptionMaxLines.current
    var expanded by rememberSaveable(module.id) { mutableStateOf(false) }

    GlassListCard(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp)
            .then(modifier),
        insideMargin = PaddingValues(16.dp),
        onClick = when {
            compact -> onSelect
            hasDescription -> {
                { expanded = !expanded }
            }
            else -> null
        }
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp)
            ) {
                val moduleVersion = stringResource(id = R.string.module_version)
                val moduleAuthor = stringResource(id = R.string.module_author)

                SubcomposeLayout { constraints ->
                    val spacingPx = 6.dp.roundToPx()
                    var nameTextLayout: TextLayoutResult? = null
                    val metaPlaceable = if (module.metamodule) {
                        subcompose("meta") {
                            Text(
                                text = "META",
                                fontSize = 12.sp,
                                color = updateTint,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(updateBg)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                fontWeight = FontWeight(750),
                                maxLines = 1,
                                softWrap = false
                            )
                        }.first().measure(Constraints(0, constraints.maxWidth, 0, constraints.maxHeight))
                    } else null

                    val reserved = (metaPlaceable?.width ?: 0) + if (metaPlaceable != null) spacingPx else 0
                    val nameMax = (constraints.maxWidth - reserved).coerceAtLeast(0)
                    val namePlaceable = subcompose("name") {
                        ModuleName(
                            module = module,
                            compact = compact,
                            modifier = if (compact) nameModifier.basicMarquee() else nameModifier,
                            onTextLayout = { nameTextLayout = it },
                        )
                    }.first().measure(Constraints(constraints.minWidth, nameMax, constraints.minHeight, constraints.maxHeight))

                    val width = (namePlaceable.width + reserved).coerceIn(constraints.minWidth, constraints.maxWidth)
                    val height = maxOf(namePlaceable.height, metaPlaceable?.height ?: 0)

                    layout(width, height) {
                        namePlaceable.placeRelative(0, 0)
                        // a one-line name that scrolls is wider than it shows
                        val endX = (nameTextLayout?.let { layoutRes ->
                            val last = (layoutRes.lineCount - 1).coerceAtLeast(0)
                            layoutRes.getLineRight(last).toInt()
                        } ?: namePlaceable.width).coerceAtMost(namePlaceable.width)
                        metaPlaceable?.placeRelative(endX + spacingPx, (height - (metaPlaceable.height)) / 2)
                    }
                }
                Text(
                    text = "$moduleVersion: ${module.version}",
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp),
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurfaceVariantSummary,
                    textDecoration = textDecoration
                )
                Text(
                    text = "$moduleAuthor: ${module.author}",
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 1.dp),
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurfaceVariantSummary,
                    textDecoration = textDecoration
                )
                module.preinitWarning()?.let {
                    Text(
                        text = stringResource(it),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(bottom = 1.dp),
                        fontWeight = FontWeight(550),
                        color = colorScheme.error
                    )
                }
                ModuleStatusBadges(
                    module = module,
                    onRestoreBackup = onRestoreBackup,
                    onDisableModule = onDisableModule,
                    newVersion = updateVersion.takeIf { updateUrl.isNotEmpty() },
                    onUpdate = onUpdate,
                )
            }
            GlassSwitch(
                enabled = !module.update,
                checked = module.enabled,
                onCheckedChange = {
                    if (it != module.enabled) onCheckChanged(it)
                },
            )
        }

        // beside a detail the description and the buttons are in the detail
        if (compact) return@GlassListCard

        if (hasDescription) {
            ExpandableDescriptionText(
                text = module.description,
                expanded = expanded,
                maxLinesLimit = maxLinesLimit,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                fontSize = 14.sp,
                color = colorScheme.onSurfaceVariantSummary,
                textDecoration = textDecoration
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            thickness = 0.5.dp,
            color = colorScheme.outline.copy(alpha = 0.5f)
        )

        Row {
            AnimatedVisibility(
                visible = module.enabled && !module.remove && !module.update,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (module.hasActionScript) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 35.dp)
                                .widthIn(min = 35.dp)
                                .clip(CircleShape)
                                .background(secondaryContainer)
                                .combinedClickable(
                                    onClick = onExecuteAction,
                                    onLongClick = { onAddActionShortcut(ShortcutType.Action) }
                                )
                                .padding(
                                    start = if (!module.hasWebUi && !hasUpdate) 6.dp else 0.dp,
                                    end = if (!module.hasWebUi && !hasUpdate) 8.dp else 0.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                modifier = Modifier.size(24.dp),
                                imageVector = Icons.Rounded.PlayArrow,
                                tint = actionIconTint,
                                contentDescription = stringResource(R.string.action)
                            )
                            if (!module.hasWebUi && !hasUpdate) {
                                Text(
                                    modifier = Modifier.padding(start = 3.dp, end = 4.dp),
                                    text = stringResource(R.string.action),
                                    color = actionIconTint,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp,
                                )
                            }
                        }
                    }
                    if (module.hasWebUi) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 35.dp)
                                .widthIn(min = 35.dp)
                                .clip(CircleShape)
                                .background(secondaryContainer)
                                .combinedClickable(
                                    onClick = onOpenWebUi,
                                    onLongClick = { onAddActionShortcut(ShortcutType.WebUI) }
                                )
                                .padding(horizontal = if (!module.hasActionScript && !hasUpdate) 10.dp else 0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                modifier = Modifier.size(22.dp),
                                imageVector = Icons.Rounded.Code,
                                tint = actionIconTint,
                                contentDescription = stringResource(R.string.open)
                            )
                            if (!module.hasActionScript && !hasUpdate) {
                                Text(
                                    modifier = Modifier.padding(start = 4.dp, end = 2.dp),
                                    text = stringResource(R.string.open),
                                    color = actionIconTint,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            AnimatedVisibility(
                visible = hasUpdate,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                GlassIconButton(
                    modifier = Modifier.padding(end = 8.dp),
                    backgroundColor = updateBg,
                    enabled = !module.remove,
                    minHeight = 35.dp,
                    minWidth = 35.dp,
                    onClick = onUpdate,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            modifier = Modifier.size(20.dp),
                            imageVector = MiuixIcons.Symbol.UploadCloud.toImageVector(),
                            tint = updateTint,
                            contentDescription = stringResource(R.string.module_update),
                        )
                        Text(
                            modifier = Modifier.padding(start = 4.dp, end = 3.dp),
                            text = stringResource(R.string.module_update),
                            color = updateTint,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp
                        )
                    }
                }
            }
            GlassIconButton(
                minHeight = 35.dp,
                minWidth = 35.dp,
                onClick = if (module.remove) onUndoUninstall else onUninstall,
                backgroundColor = if (module.remove) {
                    secondaryContainer.copy(alpha = 0.8f)
                } else {
                    secondaryContainer
                },
            ) {
                val animatedPadding by animateDpAsState(
                    targetValue = if (!hasUpdate) 10.dp else 0.dp,
                    animationSpec = tween(durationMillis = 300)
                )
                Row(
                    modifier = Modifier.padding(horizontal = animatedPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = if (module.remove) {
                            MiuixIcons.Symbol.Undo.toImageVector()
                        } else {
                            MiuixIcons.Symbol.AppUninstall.toImageVector()
                        },
                        tint = actionIconTint,
                        contentDescription = null
                    )
                    AnimatedVisibility(
                        visible = !hasUpdate,
                        enter = expandHorizontally(),
                        exit = shrinkHorizontally()
                    ) {
                        Text(
                            modifier = Modifier.padding(start = 4.dp, end = 3.dp),
                            text = stringResource(
                                if (module.remove) R.string.undo else R.string.uninstall
                            ),
                            color = actionIconTint,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }
}
