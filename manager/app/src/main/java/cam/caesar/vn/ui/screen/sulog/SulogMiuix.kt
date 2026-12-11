package cam.caesar.vn.ui.screen.sulog

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import cam.caesar.vn.ui.component.AppIconImage
import cam.caesar.vn.ui.component.CamToast
import cam.caesar.vn.ui.component.listdetail.DetailPaneScaffold
import cam.caesar.vn.ui.component.listdetail.FlightPart
import cam.caesar.vn.ui.component.listdetail.ListDetailLayout
import cam.caesar.vn.ui.component.listdetail.OverviewCard
import cam.caesar.vn.ui.component.listdetail.OverviewLine
import cam.caesar.vn.ui.component.listdetail.PaneDetail
import cam.caesar.vn.ui.component.listdetail.PaneDropOverlay
import cam.caesar.vn.ui.component.listdetail.PaneHint
import cam.caesar.vn.ui.component.listdetail.PaneMotion
import cam.caesar.vn.ui.component.listdetail.PaneMotionFollows
import cam.caesar.vn.ui.component.listdetail.SulogListPaneWidth
import cam.caesar.vn.ui.component.listdetail.flightSource
import cam.caesar.vn.ui.component.listdetail.flightTarget
import cam.caesar.vn.ui.component.listdetail.pageHorizontalInsets
import cam.caesar.vn.ui.component.listdetail.paneReveal
import cam.caesar.vn.ui.component.listdetail.paneRow
import cam.caesar.vn.ui.component.listdetail.rememberPaneMotion
import cam.caesar.vn.ui.component.listdetail.showListDetail
import cam.caesar.vn.ui.component.listdetail.windowHeightDp
import cam.caesar.vn.ui.component.listdetail.windowWidthDp
import cam.caesar.vn.ui.util.ownerNameForUid
import cam.caesar.vn.ui.viewmodel.SuperUserSignal
import cam.caesar.vn.ui.viewmodel.SuperUserViewModel
import top.yukonga.miuix.kmp.preference.ArrowPreference
import cam.caesar.vn.ui.bunker.BunkerSignals
import cam.caesar.vn.ui.bunker.ReportPullToBunker
import cam.caesar.vn.ui.component.glass.IosRefreshTexts
import cam.caesar.vn.ui.component.glass.GlassDropdownPreference
import cam.caesar.vn.ui.component.glass.MorphIcon
import cam.caesar.vn.ui.component.glass.morphAnchor
import cam.caesar.vn.ui.component.glass.rememberMorphPopupState
import cam.caesar.vn.ui.component.glass.GlassMenuColumn
import cam.caesar.vn.ui.component.glass.GlassMenuItem
import cam.caesar.vn.ui.component.glass.GlassListPopup
import cam.caesar.vn.ui.component.glass.GlassDialog
import cam.caesar.vn.ui.component.glass.GlassButtonGroup
import cam.caesar.vn.ui.component.glass.GlassListCard
import cam.caesar.vn.ui.component.glass.GlassCard
import cam.caesar.vn.ui.component.glass.GlassIconButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cam.caesar.vn.R
import cam.caesar.vn.ui.component.ListPopupDefaults
import cam.caesar.vn.ui.component.ScrollToTopOnChange
import cam.caesar.vn.ui.component.SearchStatus
import cam.caesar.vn.ui.component.miuix.SearchBarFake
import cam.caesar.vn.ui.component.miuix.SearchBox
import cam.caesar.vn.ui.component.miuix.SearchPager
import cam.caesar.vn.ui.component.miuix.WarningCard
import cam.caesar.vn.ui.component.statustag.StatusTag
import cam.caesar.vn.ui.theme.LocalEnableBlur
import cam.caesar.vn.ui.util.BlurredBar
import cam.caesar.vn.ui.util.SulogEntry
import cam.caesar.vn.ui.util.SulogEventFilter
import cam.caesar.vn.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.ButtonDefaults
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
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import top.yukonga.miuix.kmp.symbol.toImageVector
import cam.caesar.vn.ui.component.WarningLevel

@Composable
fun SulogScreenMiuix(
    state: SulogScreenState,
    actions: SulogActions,
) {
    // a wide window shows the picked event's fields beside the list instead of in a dialog
    val split = showListDetail(windowWidthDp(), windowHeightDp())
    var selectedEntry by remember { mutableStateOf<SulogEntry?>(null) }
    val motion = rememberPaneMotion()
    PaneMotionFollows(motion.takeIf { split }, selectedEntry?.rawLine)
    BackHandler(enabled = split && selectedEntry != null) { selectedEntry = null }
    var searchHeight by remember { mutableStateOf(0.dp) }

    SulogDetailDialog(
        // turned to portrait: the picked event's dialog opens once the rotation is over
        show = !split && selectedEntry != null && motion.inlineOpen(split),
        entry = selectedEntry,
        onDismiss = { selectedEntry = null },
    )

    ListDetailLayout(
        split = split,
        listWidth = SulogListPaneWidth,
        motion = motion,
        flightParts = { key ->
            selectedEntry?.takeIf { it.rawLine == key }?.let { entry ->
                mapOf<FlightPart, @Composable () -> Unit>(FlightPart.Label to { SulogTitle(entry) })
            }.orEmpty()
        },
        detailTopExtra = searchHeight,
        list = {
            SulogList(
                state = state,
                actions = actions,
                motion = motion.takeIf { split },
                onSearchHeight = { searchHeight = it },
                onEntryClick = { entry ->
                    if (split && entry.rawLine != selectedEntry?.rawLine) {
                        motion.pick(entry.rawLine, mapOf(FlightPart.Label to { SulogTitle(entry) }))
                    }
                    selectedEntry = entry
                },
            )
        },
        detail = {
            // keyed by the line, as the rows are; the detail leaving still finds its entry
            PaneDetail(motion, selectedEntry?.rawLine) { line ->
                SulogDetailPane(
                    entry = line?.let { picked ->
                        selectedEntry?.takeIf { it.rawLine == picked } ?: state.entries.find { it.rawLine == picked }
                    },
                    state = state,
                    motion = motion,
                    onClose = { selectedEntry = null },
                    onOpenProfile = { uid ->
                        SuperUserSignal.openProfile(uid)
                        actions.onBack()
                    },
                )
            }
        },
    )
}

@Composable
private fun SulogList(
    state: SulogScreenState,
    actions: SulogActions,
    motion: PaneMotion?,
    onSearchHeight: (Dp) -> Unit,
    onEntryClick: (SulogEntry) -> Unit,
) {
    val enableBlur = LocalEnableBlur.current
    val density = LocalDensity.current
    val scrollBehavior = MiuixScrollBehavior()
    val dynamicTopPadding by remember {
        derivedStateOf { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }
    val backdrop = rememberBlurBackdrop(enableBlur)
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else colorScheme.surface
    val pullToRefreshState = rememberPullToRefreshState()
    ReportPullToBunker(pullToRefreshState)
    val listState = rememberLazyListState()
    val fileSelector = buildSulogFileSelector(state.files, state.selectedFilePath)
    var searchStatus by remember { mutableStateOf(SearchStatus("")) }

    LaunchedEffect(state.searchText, state.visibleEntries) {
        searchStatus = searchStatus.copy(
            searchText = state.searchText,
            resultStatus = if (state.searchText.isBlank()) SearchStatus.ResultStatus.DEFAULT else SearchStatus.ResultStatus.SHOW,
        )
    }

    fun onSearchStatusChange(nextStatus: SearchStatus) {
        searchStatus = nextStatus.copy(
            resultStatus = if (nextStatus.searchText.isBlank()) SearchStatus.ResultStatus.DEFAULT else SearchStatus.ResultStatus.SHOW,
        )
        actions.onSearchTextChange(nextStatus.searchText)
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop, scrollBehavior = scrollBehavior) {
                searchStatus.TopAppBarAnim(backgroundColor = barColor) {
                    val tools = @Composable {
                        GlassIconButton(
                            onClick = actions.onCleanFile,
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Delete.toImageVector(),
                                tint = colorScheme.onSurface,
                                contentDescription = stringResource(R.string.sulog_clean_title),
                            )
                        }

                        Box {
                            val showFilterPopup = remember { mutableStateOf(false) }
                            val filterMorph = rememberMorphPopupState()
                            GlassListPopup(
                                show = showFilterPopup.value,
                                popupPositionProvider = ListPopupDefaults.MenuPositionProvider,
                                alignment = PopupPositionProvider.Align.TopEnd,
                                morph = filterMorph,
                                onDismissRequest = {
                                    showFilterPopup.value = false
                                },
                                content = {
                                    GlassMenuColumn {
                                        SulogEventFilter.entries.forEachIndexed { index, filter ->
                                            GlassMenuItem(
                                                text = sulogFilterLabel(filter),
                                                checked = filter in state.selectedFilters,
                                                onClick = {
                                                    actions.onToggleFilter(filter)
                                                },
                                            )
                                        }
                                    }
                                },
                            )
                            GlassIconButton(
                                onClick = { showFilterPopup.value = true },
                                modifier = Modifier.morphAnchor(filterMorph),
                            ) {
                                MorphIcon(filterMorph) { Icon(
                                    imageVector = MiuixIcons.Symbol.Filter.toImageVector(),
                                    tint = colorScheme.onSurface,
                                    contentDescription = stringResource(R.string.sulog_filter_title),
                                ) }
                            }
                        }
                    }
                    TopAppBar(
                        color = barColor,
                        title = stringResource(R.string.settings_sulog),
                        navigationIcon = {
                            val back = @Composable {
                                GlassIconButton(
                                    onClick = actions.onBack,
                                ) {
                                    val layoutDirection = LocalLayoutDirection.current
                                    Icon(
                                        modifier = Modifier.graphicsLayer {
                                            if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                                        },
                                        imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                                        contentDescription = null,
                                        tint = colorScheme.onSurface,
                                    )
                                }
                            }
                            // beside a detail the column's buttons share one bar in its corner
                            if (motion != null) {
                                GlassButtonGroup {
                                    back()
                                    tools()
                                }
                            } else {
                                back()
                            }
                        },
                        actions = {
                            if (motion == null) GlassButtonGroup { tools() }
                        },
                        scrollBehavior = scrollBehavior,
                        bottomContent = {
                            Box(
                                modifier = Modifier
                                    .alpha(if (searchStatus.isCollapsed()) 1f else 0f)
                                    .onSizeChanged {
                                        // its height at rest: the padding above it goes as the bar collapses
                                        if (scrollBehavior.state.collapsedFraction == 0f) {
                                            onSearchHeight(with(density) { it.height.toDp() })
                                        }
                                    }
                                    .onGloballyPositioned { coordinates ->
                                        with(density) {
                                            val newOffsetY = coordinates.positionInWindow().y.toDp()
                                            if (searchStatus.offsetY != newOffsetY) {
                                                onSearchStatusChange(searchStatus.copy(offsetY = newOffsetY))
                                            }
                                        }
                                    }
                                    .then(
                                        if (searchStatus.isCollapsed()) {
                                            Modifier.pointerInput(Unit) {
                                                detectTapGestures {
                                                    onSearchStatusChange(searchStatus.copy(current = SearchStatus.Status.EXPANDING))
                                                }
                                            }
                                        } else Modifier,
                                    ),
                            ) {
                                SearchBarFake(searchStatus.label, dynamicTopPadding)
                            }
                        }
                    )
                }
            }
        },
        popupHost = {
            searchStatus.SearchPager(
                onSearchStatusChange = ::onSearchStatusChange,
                defaultResult = {},
                searchBarTopPadding = dynamicTopPadding,
            ) {
                val imeBottomPadding = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .overScrollVertical(),
                ) {
                    item {
                        Spacer(Modifier.height(6.dp))
                    }
                    sulogEntriesSection(
                        entries = state.visibleEntries,
                        errorMessage = state.errorMessage,
                        onEntryClick = onEntryClick,
                    )
                    item {
                        Spacer(Modifier.height(imeBottomPadding))
                    }
                }
            }
        },
        contentWindowInsets = pageHorizontalInsets(),
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        searchStatus.SearchBox {
            PullToRefresh(
                isRefreshing = state.isLoading || state.isRefreshing,
                pullToRefreshState = pullToRefreshState,
                onRefresh = {
                    BunkerSignals.discharge()
                    actions.onRefresh()
                },
                refreshTexts = IosRefreshTexts,
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 6.dp,
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                ),
            ) {
                val latestVisibleEntries = rememberUpdatedState(state.visibleEntries)
                ScrollToTopOnChange(
                    listState,
                    state.searchText,
                    state.selectedFilters,
                    state.selectedFilePath,
                ) { latestVisibleEntries.value }
                Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxHeight()
                            .scrollEndHaptic()
                            .overScrollVertical()
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(
                            top = innerPadding.calculateTopPadding() + 6.dp,
                            start = innerPadding.calculateStartPadding(layoutDirection),
                            end = innerPadding.calculateEndPadding(layoutDirection),
                        ),
                        overscrollEffect = null,
                    ) {
                        item {
                            SulogStatusSection(state, actions)
                        }

                        item {
                            GlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 12.dp),
                            ) {
                                GlassDropdownPreference(
                                    title = stringResource(R.string.sulog_log_files),
                                    items = fileSelector.items,
                                    enabled = fileSelector.items.isNotEmpty(),
                                    selectedIndex = fileSelector.selectedIndex,
                                    onSelectedIndexChange = { index ->
                                        state.files.getOrNull(index)?.let { file ->
                                            actions.onSelectFile(file.path)
                                        }
                                    },
                                )
                            }
                        }

                        sulogEntriesSection(
                            entries = state.visibleEntries,
                            errorMessage = state.errorMessage,
                            onEntryClick = onEntryClick,
                            motion = motion,
                        )

                        item {
                            Spacer(
                                Modifier.height(
                                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
                                            WindowInsets.captionBar.asPaddingValues().calculateBottomPadding()
                                )
                            )
                        }
                    }
                    PaneDropOverlay(motion, Modifier.matchParentSize())
                }
            }
        }
    }
}

@Composable
private fun SulogStatusSection(
    state: SulogScreenState,
    actions: SulogActions,
) {
    // Skip entirely when no banner is shown; an empty Row would still take up
    // its bottom padding above the file selector.
    val showBanner = when (state.sulogStatus) {
        "unsupported", "managed", "forced" -> true
        "supported" -> !state.isSulogEnabled
        else -> false
    }
    if (!showBanner) return

    Row(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        when (state.sulogStatus) {
            "unsupported" -> {
                WarningCard(
                    message = stringResource(R.string.sulog_unsupported_title),
                )
            }

            "managed" -> {
                WarningCard(
                    message = stringResource(R.string.feature_status_managed_summary),
                )
            }

            "forced" -> {
                WarningCard(
                    message = stringResource(R.string.feature_status_forced_summary),
                )
            }

            "supported" if !state.isSulogEnabled -> {
                // turning the log on is no danger: a notice, not the red of an error
                WarningCard(
                    message = stringResource(R.string.sulog_disabled_title),
                    level = WarningLevel.Notice,
                    action = {
                        TextButton(
                            text = stringResource(R.string.sulog_enable_action),
                            onClick = actions.onEnableSulog,
                            minHeight = 28.dp,
                            cornerRadius = 50.dp,
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                        )
                    },
                )
            }

            else -> Unit
        }
    }
}

private fun LazyListScope.sulogEntriesSection(
    entries: List<SulogEntry>,
    errorMessage: String?,
    onEntryClick: (SulogEntry) -> Unit,
    motion: PaneMotion? = null,
) {
    when {
        errorMessage != null -> item {
            SulogMessageCard(
                modifier = Modifier.fillParentMaxSize(),
                title = stringResource(R.string.sulog_failed_to_load),
                summary = errorMessage,
            )
        }

        else -> itemsIndexed(entries, key = { index, entry -> "$index-${entry.key}" }) { index, entry ->
            SulogEntryCard(
                entry = entry,
                onClick = { onEntryClick(entry) },
                motion = motion,
            )
        }
    }
}

@Composable
private fun SulogEntryCard(
    entry: SulogEntry,
    onClick: () -> Unit,
    motion: PaneMotion?,
) {
    GlassListCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp)
            .paneRow(motion, entry.rawLine),
        onClick = onClick,
        showIndication = true,
        insideMargin = PaddingValues(16.dp),
    ) {
        val layoutDirection = LocalLayoutDirection.current
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SulogTitle(
                    entry = entry,
                    modifier = Modifier
                        .flightSource(motion, entry.rawLine, FlightPart.Label)
                        .basicMarquee(),
                )
                sulogEntryDescription(entry)?.let {
                    Text(
                        text = it,
                        fontSize = 12.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                entry.timestampText?.let {
                    Text(
                        text = it,
                        modifier = Modifier.basicMarquee(),
                        fontSize = 12.sp,
                        fontWeight = FontWeight(550),
                        color = colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val colors = listOf(
                        colorScheme.primary to colorScheme.onPrimary,
                        colorScheme.secondaryContainer to colorScheme.onSecondaryContainer,
                        colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer,
                    )
                    sulogEntrySummaryTags(entry).forEachIndexed { index, tag ->
                        val (bg, fg) = colors.getOrElse(index) { colors.last() }
                        StatusTag(label = tag, backgroundColor = bg, contentColor = fg)
                    }
                }
            }
            sulogEntryStatus(entry)?.let {
                Text(
                    text = it,
                    color = colorScheme.onSurfaceVariantActions,
                    fontSize = 12.sp,
                    fontWeight = FontWeight(550),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 16.dp)
                )
            }
            Image(
                modifier = Modifier
                    .graphicsLayer {
                        if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                    }
                    .padding(start = 8.dp)
                    .size(width = 10.dp, height = 16.dp),
                imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                contentDescription = null,
                colorFilter = ColorFilter.tint(colorScheme.onSurfaceVariantActions),
            )
        }
    }
}

@Composable
private fun SulogMessageCard(
    modifier: Modifier,
    title: String,
    summary: String?,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight(550),
                color = colorScheme.onSurfaceVariantSummary,
            )
            if (summary != null) {
                Text(
                    text = summary,
                    fontSize = 14.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** An event's title as its row shows it; also what flies into the detail's header. */
@Composable
private fun SulogTitle(entry: SulogEntry, modifier: Modifier = Modifier) {
    Text(
        text = sulogEntryTitle(entry),
        modifier = modifier,
        fontWeight = FontWeight(550),
        color = colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
    )
}

/**
 * The picked event beside the list: its title and outcome on top, the app it came from
 * (its profile one tap away) and every field, selectable. Counts per event type while nothing is
 * picked.
 */
@Composable
private fun SulogDetailPane(
    entry: SulogEntry?,
    state: SulogScreenState,
    motion: PaneMotion,
    onClose: () -> Unit,
    onOpenProfile: (Int) -> Unit,
) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
            WindowInsets.captionBar.asPaddingValues().calculateBottomPadding()
    if (entry == null) {
        SulogOverview(state, bottom)
        return
    }
    run {
        val context = LocalContext.current
        val copied = stringResource(R.string.sulog_copied)
        val detailText = sulogEntryDetailText(entry)
        val uid = entry.fields["uid"]?.toIntOrNull()
        val group = remember(uid) { uid?.let { SuperUserViewModel.getGroupedApp(it) } }
        DetailPaneScaffold(
            title = stringResource(R.string.sulog_detail_title),
            onClose = onClose,
            bottomPadding = bottom,
            actions = {
                GlassIconButton(
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("su log", detailText.text))
                        CamToast.show(context, copied)
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.sulog_copy),
                        tint = colorScheme.onSurface,
                    )
                }
            },
            header = { SulogDetailHeader(entry, motion) },
        ) {
            if (group != null) {
                item(key = "app") {
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        ArrowPreference(
                            title = if (group.apps.size > 1) ownerNameForUid(group.uid) else group.primary.label,
                            summary = stringResource(R.string.sulog_open_profile),
                            startAction = {
                                AppIconImage(
                                    packageInfo = group.primary.packageInfo,
                                    label = group.primary.label,
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .size(40.dp),
                                )
                            },
                            onClick = { onOpenProfile(group.uid) },
                        )
                    }
                }
            }
            item(key = "fields") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    insideMargin = PaddingValues(16.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = detailText,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SulogDetailHeader(entry: SulogEntry, motion: PaneMotion) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(16.dp),
    ) {
        SulogTitle(
            entry = entry,
            modifier = Modifier
                .flightTarget(motion, entry.rawLine, FlightPart.Label)
                .basicMarquee(),
        )
        val line = listOfNotNull(entry.timestampText, sulogEntryStatus(entry)).joinToString(" · ")
        if (line.isNotEmpty()) {
            Text(
                text = line,
                modifier = Modifier.paneReveal().padding(top = 2.dp),
                fontSize = 12.sp,
                fontWeight = FontWeight(550),
                color = colorScheme.onSurfaceVariantSummary,
            )
        }
        sulogEntryDescription(entry)?.let {
            Text(
                text = it,
                modifier = Modifier.paneReveal().padding(top = 2.dp),
                fontSize = 13.sp,
                color = colorScheme.onSurfaceVariantSummary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SulogOverview(state: SulogScreenState, bottomPadding: Dp) {
    DetailPaneScaffold(
        title = stringResource(R.string.list_detail_overview),
        onClose = null,
        bottomPadding = bottomPadding,
    ) {
        item {
            OverviewCard(
                lines = SulogEventFilter.entries.map { filter ->
                    OverviewLine(sulogFilterLabel(filter), state.entries.count { it.eventType == filter.eventType }.toString())
                },
            )
            PaneHint(stringResource(R.string.sulog_overview_hint))
        }
    }
}

@Composable
private fun SulogDetailDialog(
    show: Boolean,
    entry: SulogEntry?,
    onDismiss: () -> Unit,
) {
    var lastEntry by remember { mutableStateOf(entry) }
    if (entry != null) lastEntry = entry
    val displayEntry = lastEntry ?: return
    GlassDialog(
        show = show,
        title = sulogEntryTitle(displayEntry),
        onDismissRequest = onDismiss,
        content = {
            Column {
                SelectionContainer(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = sulogEntryDetailText(displayEntry),
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Spacer(Modifier.height(12.dp))
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(android.R.string.ok),
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        },
    )
}
