package cam.caesar.vn.ui.screen.modulerepo

import cam.caesar.vn.ui.bunker.BunkerSignals
import cam.caesar.vn.ui.bunker.ReportPullToBunker
import cam.caesar.vn.ui.component.glass.IosRefreshTexts
import cam.caesar.vn.ui.component.glass.MorphIcon
import cam.caesar.vn.ui.component.glass.morphAnchor
import cam.caesar.vn.ui.component.glass.rememberMorphPopupState
import cam.caesar.vn.ui.component.glass.GlassMenuColumn
import cam.caesar.vn.ui.component.glass.GlassMenuItem
import cam.caesar.vn.ui.component.glass.GlassListPopup
import cam.caesar.vn.ui.component.glass.GlassSegmentedControl
import cam.caesar.vn.ui.component.glass.GlassButtonGroup
import cam.caesar.vn.ui.component.glass.GlassListCard
import cam.caesar.vn.ui.component.glass.GlassCard
import cam.caesar.vn.ui.component.glass.GlassIconButton
import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import cam.caesar.vn.R
import cam.caesar.vn.ui.component.ListPopupDefaults
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import cam.caesar.vn.ui.component.ScrollToTopOnChange
import cam.caesar.vn.ui.component.SearchStatus
import cam.caesar.vn.ui.component.dialog.ConfirmDialogHandle
import cam.caesar.vn.ui.component.dialog.rememberConfirmDialog
import cam.caesar.vn.ui.component.skeleton.SkeletonKind
import cam.caesar.vn.ui.component.skeleton.SkeletonOverlay
import cam.caesar.vn.ui.component.skeleton.rememberSkeletonShown
import cam.caesar.vn.ui.component.markdown.GithubMarkdown
import cam.caesar.vn.ui.component.miuix.SearchBarFake
import cam.caesar.vn.ui.component.miuix.SearchBox
import cam.caesar.vn.ui.component.miuix.SearchPager
import cam.caesar.vn.ui.component.miuix.deferredTopPadding
import cam.caesar.vn.ui.theme.LocalEnableBlur
import cam.caesar.vn.ui.theme.isInDarkTheme
import cam.caesar.vn.ui.util.BlurredBar
import cam.caesar.vn.ui.util.download
import cam.caesar.vn.ui.util.isDownloadAvailable
import cam.caesar.vn.ui.util.rememberBlurBackdrop
import cam.caesar.vn.ui.util.rememberContentReady
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.FileDownloads
import top.yukonga.miuix.kmp.icon.symbol.HorizontalSplit
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.icon.symbol.TopDownloads
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import top.yukonga.miuix.kmp.symbol.toImageVector
import cam.caesar.vn.ui.component.expand.expandClick
import cam.caesar.vn.ui.component.expand.expandSource
import androidx.compose.foundation.layout.BoxWithConstraints
import cam.caesar.vn.data.model.RepoModule

// the card a module's detail page grows out of (expandSource key)
private fun repoSourceKey(moduleId: String) = "repo/$moduleId"

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun ModuleRepoScreenMiuix(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
) {
    val searchStatus = state.searchStatus
    val density = LocalDensity.current
    val metaBg = colorScheme.tertiaryContainer.copy(alpha = 0.6f)
    val metaTint = colorScheme.onTertiaryContainer.copy(alpha = 0.8f)

    LaunchedEffect(searchStatus.searchText) {
        actions.onSearchTextChange(searchStatus.searchText)
    }

    val scrollBehavior = MiuixScrollBehavior()
    val dynamicTopPadding by remember {
        derivedStateOf { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }

    val enableBlur = LocalEnableBlur.current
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
                        title = stringResource(R.string.module_repos),
                        actions = {
                            GlassButtonGroup {
                                val showSortPopup = remember { mutableStateOf(false) }
                                val sortMorph = rememberMorphPopupState()
                                GlassListPopup(
                                    show = showSortPopup.value,
                                    popupPositionProvider = ListPopupDefaults.MenuPositionProvider,
                                    alignment = PopupPositionProvider.Align.TopEnd,
                                    morph = sortMorph,
                                    onDismissRequest = { showSortPopup.value = false },
                                    content = {
                                        GlassMenuColumn {
                                            val sortOptions = listOf(
                                                RepoSort.UPDATED to R.string.module_repos_sort_updated,
                                                RepoSort.CREATED to R.string.module_repos_sort_created,
                                                RepoSort.NAME to R.string.module_repos_sort_name,
                                                RepoSort.STARS to R.string.module_repos_sort_stars,
                                            )
                                            sortOptions.forEachIndexed { index, (order, resId) ->
                                                GlassMenuItem(
                                                    text = stringResource(resId),
                                                    checked = state.sortOrder == order,
                                                    onClick = {
                                                        actions.onSetSortOrder(order)
                                                        showSortPopup.value = false
                                                    },
                                                )
                                            }
                                        }
                                    })
                                GlassIconButton(
                                    onClick = { showSortPopup.value = true },
                                    modifier = Modifier.morphAnchor(sortMorph),
                                ) {
                                    MorphIcon(sortMorph) { Icon(
                                        imageVector = MiuixIcons.Symbol.Sort1.toImageVector(),
                                        tint = colorScheme.onSurface,
                                        contentDescription = stringResource(R.string.menu_sort),
                                    ) }
                                }
                            }
                        },
                        navigationIcon = {
                            GlassIconButton(
                                onClick = actions.onBack
                            ) {
                                val layoutDirection = LocalLayoutDirection.current
                                Icon(
                                    modifier = Modifier.graphicsLayer {
                                        if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                                    },
                                    imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                                    contentDescription = null,
                                    tint = colorScheme.onSurface
                                )
                            }
                        },
                        scrollBehavior = scrollBehavior, bottomContent = {
                            Box(
                                modifier = Modifier
                                    .alpha(if (searchStatus.isCollapsed()) 1f else 0f)
                                    .onGloballyPositioned { coordinates ->
                                        with(density) {
                                            val newOffsetY = coordinates.positionInWindow().y.toDp()
                                            if (searchStatus.offsetY != newOffsetY) {
                                                actions.onSearchStatusChange(searchStatus.copy(offsetY = newOffsetY))
                                            }
                                        }
                                    }
                                    .then(
                                        if (searchStatus.isCollapsed()) {
                                            Modifier.pointerInput(Unit) {
                                                detectTapGestures {
                                                    actions.onSearchStatusChange(searchStatus.copy(current = SearchStatus.Status.EXPANDING))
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
                onSearchStatusChange = actions.onSearchStatusChange,
                defaultResult = {},
                searchBarTopPadding = dynamicTopPadding,
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .overScrollVertical(),
                ) {
                    item {
                        Spacer(Modifier.height(6.dp))
                    }
                    items(state.searchResults, key = { it.moduleId }, contentType = { "module" }) { module ->
                        GlassListCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp)
                                .expandSource(repoSourceKey(module.moduleId)),
                            insideMargin = PaddingValues(16.dp),
                            showIndication = true,
                            pressFeedbackType = PressFeedbackType.Sink,
                            onClick = expandClick(repoSourceKey(module.moduleId)) {
                                actions.onOpenRepoDetail(module)
                            }
                        ) {
                            Column {
                                if (module.moduleName.isNotEmpty()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = module.moduleName,
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight(550),
                                            color = colorScheme.onSurface
                                        )
                                        if (module.metamodule) {
                                            Text(
                                                text = "META",
                                                fontSize = 12.sp,
                                                color = metaTint,
                                                modifier = Modifier
                                                    .padding(start = 6.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(metaBg)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                                fontWeight = FontWeight(750),
                                                maxLines = 1
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        if (module.stargazerCount > 0) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = MiuixIcons.Symbol.TopDownloads.toImageVector(),
                                                    contentDescription = stringResource(R.string.module_repo_stars),
                                                    tint = colorScheme.onSurfaceVariantSummary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = module.stargazerCount.toString(),
                                                    fontSize = 12.sp,
                                                    color = colorScheme.onSurfaceVariantSummary,
                                                    modifier = Modifier.padding(start = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (module.moduleId.isNotEmpty()) {
                                    Text(
                                        text = "ID: ${module.moduleId}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight(550),
                                        color = colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                                Text(
                                    text = "${stringResource(id = R.string.module_author)}: ${module.authors}",
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(bottom = 1.dp),
                                    fontWeight = FontWeight(550),
                                    color = colorScheme.onSurfaceVariantSummary,
                                )
                                if (module.summary.isNotEmpty()) {
                                    Text(
                                        text = module.summary,
                                        fontSize = 14.sp,
                                        color = colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.padding(top = 2.dp),
                                        overflow = TextOverflow.Ellipsis,
                                        maxLines = 4,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        // Loading only until a fetch has finished: a failed or empty fetch used to leave the
        // skeleton up for good (Retry showed only when the system said offline).
        val isLoading = state.modules.isEmpty() && (state.isRefreshing || !state.loaded)
        val hadDataOnEntry = remember { state.modules.isNotEmpty() }
        val contentReady = hadDataOnEntry || rememberContentReady()
        val emptyMessage = when {
            state.error == null -> stringResource(R.string.module_repos_empty)
            state.offline -> stringResource(R.string.network_offline)
            else -> stringResource(
                R.string.module_repos_fetch_failed,
                state.error.message ?: state.error.javaClass.simpleName,
            )
        }

        searchStatus.SearchBox {
            val pullToRefreshState = rememberPullToRefreshState()
            ReportPullToBunker(pullToRefreshState)
            val lazyListState = rememberLazyListState()
            val refreshTick = remember { mutableIntStateOf(0) }
            val latestModules = rememberUpdatedState(state.modules)
            val latestRefreshing = rememberUpdatedState(state.isRefreshing)
            ScrollToTopOnChange(
                lazyListState,
                state.sortOrder,
                refreshTick.intValue,
                isBusy = { latestRefreshing.value },
            ) { latestModules.value }
            PullToRefresh(
                isRefreshing = state.isRefreshing,
                pullToRefreshState = pullToRefreshState,
                onRefresh = {
                    BunkerSignals.discharge()
                    actions.onRefresh()
                    refreshTick.intValue++
                },
                refreshTexts = IosRefreshTexts,
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 6.dp,
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection)
                ),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (!contentReady || isLoading) {
                        Box(Modifier.fillMaxSize())
                    } else if (state.modules.isEmpty()) {
                        // a list, so pulling down refreshes here too
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxHeight()
                                .overScrollVertical()
                                .nestedScroll(scrollBehavior.nestedScrollConnection),
                            contentPadding = PaddingValues(
                                top = innerPadding.calculateTopPadding(),
                                start = innerPadding.calculateStartPadding(layoutDirection),
                                end = innerPadding.calculateEndPadding(layoutDirection),
                            ),
                            overscrollEffect = null,
                        ) {
                            item {
                                RepoMessage(
                                    text = emptyMessage,
                                    onRetry = actions.onRefresh,
                                    modifier = Modifier.fillParentMaxSize(),
                                )
                            }
                        }
                    } else {
                        BoxWithConstraints(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
                            val columns = if (maxWidth >= REPO_TWO_COLUMNS) 2 else 1
                            LazyColumn(
                                state = lazyListState,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .scrollEndHaptic()
                                    .overScrollVertical()
                                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                                contentPadding = PaddingValues(
                                    top = innerPadding.calculateTopPadding() + 6.dp,
                                    start = innerPadding.calculateStartPadding(layoutDirection),
                                    end = innerPadding.calculateEndPadding(layoutDirection)
                                ),
                                overscrollEffect = null,
                            ) {
                                if (columns == 1) {
                                    items(items = state.modules, key = { it.moduleId }, contentType = { "module" }) { module ->
                                        RepoModuleCard(module, metaTint, metaBg, actions.onOpenRepoDetail, Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                                    }
                                } else {
                                    // a tablet held sideways: two cards a row instead of one stretched one
                                    items(items = state.modules.chunked(2), key = { it.first().moduleId }, contentType = { "modules" }) { pair ->
                                        Row(Modifier.padding(horizontal = 6.dp)) {
                                            pair.forEach { module ->
                                                RepoModuleCard(module, metaTint, metaBg, actions.onOpenRepoDetail, Modifier.weight(1f).padding(horizontal = 6.dp))
                                            }
                                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                                item {
                                    Spacer(Modifier.height(WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()))
                                }
                            }
                        }
                    }
                    SkeletonOverlay(
                        visible = rememberSkeletonShown(loading = isLoading) && contentReady,
                        kind = SkeletonKind.RepoModule,
                        contentPadding = PaddingValues(
                            top = innerPadding.calculateTopPadding() + 6.dp,
                            start = innerPadding.calculateStartPadding(layoutDirection),
                            end = innerPadding.calculateEndPadding(layoutDirection)
                        ),
                    )
                }
            }
        }
    }
}

/** A centered line of text, with a Retry button under it when [onRetry] is given. */
@Composable
private fun RepoMessage(text: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = text,
                color = colorScheme.onSurfaceVariantSummary,
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            if (onRetry != null) {
                Spacer(Modifier.height(12.dp))
                TextButton(
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .fillMaxWidth(),
                    text = stringResource(R.string.network_retry),
                    onClick = onRetry,
                )
            }
        }
    }
}

@Composable
private fun ReadmePage(
    readmeHtml: String?,
    readmeLoaded: Boolean,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    innerPadding: PaddingValues, scrollBehavior: ScrollBehavior,
) {
    val layoutDirection = LocalLayoutDirection.current
    val isReady = rememberContentReady()
    Box {
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = innerPadding.calculateBottomPadding(),
            ),
            overscrollEffect = null,
        ) {
            item {
                if (loadFailed) {
                    RepoMessage(
                        text = stringResource(R.string.module_repos_detail_failed),
                        onRetry = onRetry,
                        modifier = Modifier.fillParentMaxSize(),
                    )
                } else if (readmeLoaded && readmeHtml.isNullOrBlank()) {
                    // say so rather than render an empty page behind a spinner
                    RepoMessage(
                        text = stringResource(R.string.module_repos_no_readme),
                        onRetry = null,
                        modifier = Modifier.fillParentMaxSize(),
                    )
                } else if (readmeLoaded && readmeHtml != null) {
                    var loaded by remember(readmeHtml) { mutableStateOf(false) }
                    val alpha by animateFloatAsState(
                        targetValue = if (loaded) 1f else 0f,
                        animationSpec = tween(durationMillis = 300),
                        label = "MiuixReadmeAlpha",
                    )
                    val placeholderAlpha by animateFloatAsState(
                        targetValue = if (loaded) 0f else 1f,
                        animationSpec = tween(durationMillis = 150),
                        label = "MiuixReadmePlaceholderAlpha",
                    )
                    Box {
                        if (isReady) {
                            Box(modifier = Modifier.graphicsLayer { this.alpha = alpha }) {
                                Column {
                                    GithubMarkdown(
                                        content = readmeHtml,
                                        onLoadingChange = { loaded = !it },
                                    )
                                }
                            }
                        }
                        if (placeholderAlpha > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxSize()
                                    .graphicsLayer { this.alpha = placeholderAlpha },
                                contentAlignment = Alignment.Center,
                            ) {
                                InfiniteProgressIndicator()
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier.fillParentMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        InfiniteProgressIndicator()
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@SuppressLint("DefaultLocale")
@Composable
fun ReleasesPage(
    detailReleases: List<ReleaseArg>,
    loaded: Boolean,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    innerPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    actionIconTint: Color,
    secondaryContainer: Color,
    confirmTitle: String,
    confirmDialog: ConfirmDialogHandle,
    scope: CoroutineScope,
    onInstallModule: (Uri) -> Unit,
    context: Context,
    setPendingDownload: ((() -> Unit)) -> Unit,
) {
    val layoutDirection = LocalLayoutDirection.current
    Box {
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = innerPadding.calculateBottomPadding(),
            ),
            overscrollEffect = null,
        ) {
            if (detailReleases.isEmpty()) {
                item {
                    when {
                        loadFailed -> RepoMessage(
                            text = stringResource(R.string.module_repos_detail_failed),
                            onRetry = onRetry,
                            modifier = Modifier.fillParentMaxSize(),
                        )

                        loaded -> RepoMessage(
                            text = stringResource(R.string.module_repos_no_releases),
                            onRetry = null,
                            modifier = Modifier.fillParentMaxSize(),
                        )

                        else -> Box(modifier = Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            InfiniteProgressIndicator()
                        }
                    }
                }
            } else {
                item {
                    Spacer(Modifier.height(6.dp))
                }
                items(items = detailReleases, key = { it.tagName }, contentType = { "release" }) { rel ->
                    val title = remember(rel.name, rel.tagName) { rel.name.ifBlank { rel.tagName } }
                    GlassListCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp)
                    ) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                                        .weight(1f)
                                ) {
                                    Text(
                                        text = title, fontSize = 17.sp, fontWeight = FontWeight(550), color = colorScheme.onSurface
                                    )
                                    Text(
                                        text = rel.tagName,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight(550),
                                        color = colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                                Text(
                                    text = repoDate(rel.publishedAt),
                                    fontSize = 12.sp,
                                    color = colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier
                                        .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                                        .align(Alignment.Top)
                                )
                            }
                            AnimatedVisibility(
                                visible = rel.assets.isNotEmpty(),
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                Column {
                                    AnimatedVisibility(
                                        visible = rel.descriptionHTML.isNotEmpty(),
                                        enter = fadeIn() + expandVertically(),
                                        exit = fadeOut() + shrinkVertically()
                                    ) {
                                        Column {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                                                thickness = 0.5.dp,
                                                color = colorScheme.outline.copy(alpha = 0.5f)
                                            )
                                            val descReady = rememberContentReady()
                                            var descLoaded by remember(rel.descriptionHTML) { mutableStateOf(false) }
                                            val descAlpha by animateFloatAsState(
                                                targetValue = if (descLoaded) 1f else 0f,
                                                animationSpec = tween(durationMillis = 300),
                                                label = "MiuixReleaseDescAlpha",
                                            )
                                            val descPlaceholderAlpha by animateFloatAsState(
                                                targetValue = if (descLoaded) 0f else 1f,
                                                animationSpec = tween(durationMillis = 150),
                                                label = "MiuixDescPlaceholderAlpha",
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .animateContentSize(animationSpec = tween(durationMillis = 300)),
                                            ) {
                                                if (descReady) {
                                                    Box(modifier = Modifier.graphicsLayer { this.alpha = descAlpha }) {
                                                        GithubMarkdown(
                                                            content = rel.descriptionHTML,
                                                            onLoadingChange = { descLoaded = !it },
                                                        )
                                                    }
                                                }
                                                if (descPlaceholderAlpha > 0f) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(72.dp)
                                                            .graphicsLayer { this.alpha = descPlaceholderAlpha },
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        InfiniteProgressIndicator()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                                        thickness = 0.5.dp,
                                        color = colorScheme.outline.copy(alpha = 0.5f)
                                    )
                                    rel.assets.forEachIndexed { index, asset ->
                                        val fileName = asset.name
                                        stringResource(R.string.module_downloading)
                                        val sizeText = remember(asset.size) {
                                            val s = asset.size
                                            when {
                                                s >= 1024L * 1024L * 1024L -> String.format("%.1f GB", s / (1024f * 1024f * 1024f))
                                                s >= 1024L * 1024L -> String.format("%.1f MB", s / (1024f * 1024f))
                                                s >= 1024L -> String.format("%.0f KB", s / 1024f)
                                                else -> "$s B"
                                            }
                                        }
                                        val sizeAndDownloads =
                                            remember(sizeText, asset.downloadCount) { "$sizeText · ${asset.downloadCount} downloads" }
                                        var isDownloading by remember(fileName, asset.downloadUrl) { mutableStateOf(false) }
                                        var progress by remember(fileName, asset.downloadUrl) { mutableIntStateOf(0) }
                                        var downloadedUri by remember(fileName, asset.downloadUrl) { mutableStateOf<Uri?>(null) }
                                        val isDownloaded = downloadedUri != null
                                        val onClickDownload = remember(fileName, asset.downloadUrl) {
                                            {
                                                val startText = context.getString(R.string.module_start_downloading, fileName)
                                                setPendingDownload {
                                                    isDownloading = true
                                                    scope.launch(Dispatchers.IO) {
                                                        download(
                                                            asset.downloadUrl,
                                                            fileName,
                                                            onDownloaded = { uri ->
                                                                isDownloading = false
                                                                downloadedUri = uri
                                                            },
                                                            onDownloading = { isDownloading = true },
                                                            onProgress = { p -> scope.launch(Dispatchers.Main) { progress = p } })
                                                        isDownloading = false
                                                    }
                                                }
                                                confirmDialog.showConfirm(title = confirmTitle, content = startText)
                                            }
                                        }
                                        val bottomPadding = if (index == rel.assets.lastIndex) 16.dp else 8.dp
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .padding(start = 16.dp, end = 16.dp, bottom = bottomPadding)
                                                    .weight(1f)
                                            ) {
                                                Text(
                                                    text = fileName, fontSize = 14.sp, color = colorScheme.onSurface
                                                )
                                                Text(
                                                    text = sizeAndDownloads,
                                                    fontSize = 12.sp,
                                                    color = colorScheme.onSurfaceVariantSummary,
                                                    modifier = Modifier.padding(top = 2.dp)
                                                )
                                            }
                                            if (isDownloaded) {
                                                GlassIconButton(
                                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = bottomPadding),
                                                    backgroundColor = secondaryContainer,
                                                    minHeight = 35.dp,
                                                    minWidth = 35.dp,
                                                    onClick = {
                                                        val uri = downloadedUri ?: return@GlassIconButton
                                                        scope.launch {
                                                            if (isDownloadAvailable(uri)) {
                                                                onInstallModule(uri)
                                                            } else {
                                                                downloadedUri = null
                                                            }
                                                        }
                                                    },
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Icon(
                                                            modifier = Modifier.size(20.dp),
                                                            imageVector = MiuixIcons.Symbol.FileDownloads.toImageVector(),
                                                            tint = actionIconTint,
                                                            contentDescription = stringResource(R.string.install)
                                                        )
                                                        Text(
                                                            modifier = Modifier.padding(start = 4.dp, end = 2.dp),
                                                            text = stringResource(R.string.install),
                                                            color = actionIconTint,
                                                            fontWeight = FontWeight.Medium,
                                                            fontSize = 15.sp
                                                        )
                                                    }
                                                }
                                            } else {
                                                GlassIconButton(
                                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = bottomPadding),
                                                    backgroundColor = secondaryContainer,
                                                    minHeight = 35.dp,
                                                    minWidth = 35.dp,
                                                    enabled = !isDownloading,
                                                    onClick = onClickDownload,
                                                ) {
                                                    if (isDownloading) {
                                                        CircularProgressIndicator(
                                                            progress = progress / 100f, size = 20.dp, strokeWidth = 2.dp
                                                        )
                                                    } else {
                                                        Row(
                                                            modifier = Modifier.padding(horizontal = 10.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Icon(
                                                                modifier = Modifier.size(20.dp),
                                                                imageVector = MiuixIcons.Symbol.FileDownloads.toImageVector(),
                                                                tint = actionIconTint,
                                                                contentDescription = stringResource(R.string.download)
                                                            )
                                                            Text(
                                                                modifier = Modifier.padding(start = 4.dp, end = 2.dp),
                                                                text = stringResource(R.string.download),
                                                                color = actionIconTint,
                                                                fontWeight = FontWeight.Medium,
                                                                fontSize = 15.sp
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (index != rel.assets.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                                                thickness = 0.5.dp,
                                                color = colorScheme.outline.copy(alpha = 0.5f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InfoPage(
    module: RepoModuleArg,
    innerPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    actionIconTint: Color,
    secondaryContainer: Color,
    uriHandler: UriHandler,
    sourceUrl: String,
) {
    val layoutDirection = LocalLayoutDirection.current
    Box {
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = innerPadding.calculateBottomPadding(),
            ),
            overscrollEffect = null,
        ) {
            if (module.authorsList.isNotEmpty()) {
                item {
                    SmallTitle(
                        text = stringResource(R.string.module_author), modifier = Modifier.padding(top = 6.dp)
                    )
                    GlassCard(
                        modifier = Modifier.padding(horizontal = 12.dp), insideMargin = PaddingValues(16.dp)
                    ) {
                        Column {
                            module.authorsList.forEachIndexed { index, author ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = author.name, fontSize = 14.sp, color = colorScheme.onSurface, modifier = Modifier.weight(1f)
                                    )
                                    val clickable = author.link.isNotEmpty()
                                    val tint = if (clickable) actionIconTint else actionIconTint.copy(alpha = 0.35f)
                                    GlassIconButton(
                                        backgroundColor = secondaryContainer,
                                        minHeight = 35.dp,
                                        minWidth = 35.dp,
                                        enabled = clickable,
                                        onClick = {
                                            if (clickable) {
                                                uriHandler.openUri(author.link)
                                            }
                                        },
                                    ) {
                                        Icon(
                                            modifier = Modifier.size(20.dp),
                                            imageVector = MiuixIcons.Symbol.Link.toImageVector(),
                                            tint = tint,
                                            contentDescription = null
                                        )
                                    }
                                }
                                if (index != module.authorsList.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = 8.dp),
                                        thickness = 0.5.dp,
                                        color = colorScheme.outline.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (sourceUrl.isNotEmpty()) {
                item {
                    SmallTitle(
                        text = stringResource(R.string.module_repos_source_code), modifier = Modifier.padding(top = 6.dp)
                    )
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = sourceUrl,
                                fontSize = 16.sp,
                                color = colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            GlassIconButton(
                                backgroundColor = secondaryContainer,
                                minHeight = 35.dp,
                                minWidth = 35.dp,
                                onClick = {
                                    uriHandler.openUri(sourceUrl)
                                },
                            ) {
                                Icon(
                                    modifier = Modifier.size(20.dp),
                                    imageVector = MiuixIcons.Symbol.Link.toImageVector(),
                                    tint = actionIconTint,
                                    contentDescription = null
                                )
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@SuppressLint("StringFormatInvalid", "DefaultLocale")
@Composable
fun ModuleRepoDetailScreenMiuix(
    state: ModuleRepoDetailUiState,
    actions: ModuleRepoDetailActions,
) {
    val context = LocalContext.current
    val enableBlur = LocalEnableBlur.current
    val actionIconTint = colorScheme.onSurface.copy(alpha = if (isInDarkTheme()) 0.7f else 0.9f)
    val secondaryContainer = colorScheme.secondaryContainer.copy(alpha = 0.8f)
    val module = state.module
    val scope = rememberCoroutineScope()
    val confirmTitle = stringResource(R.string.module_install)
    var pendingDownload by remember { mutableStateOf<(() -> Unit)?>(null) }
    val confirmDialog = rememberConfirmDialog(onConfirm = { pendingDownload?.invoke() })

    val scrollBehavior = MiuixScrollBehavior()

    val backdrop = rememberBlurBackdrop(enableBlur)
    val blurActive = backdrop != null
    val detailBarColor = if (blurActive) Color.Transparent else colorScheme.surface

    val tabs = listOf(
        stringResource(R.string.tab_readme), stringResource(R.string.tab_releases), stringResource(R.string.tab_info)
    )
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val tabRowHeight = 40.dp
    val dynamicTopPadding = remember(scrollBehavior) {
        { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }
    val coroutineScope = rememberCoroutineScope()

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop, scrollBehavior = scrollBehavior) {
                TopAppBar(color = detailBarColor, title = module.moduleName, scrollBehavior = scrollBehavior, navigationIcon = {
                    GlassIconButton(
                        onClick = actions.onBack
                    ) {
                        val layoutDirection = LocalLayoutDirection.current
                        Icon(
                            modifier = Modifier.graphicsLayer {
                                if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                            }, imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(), contentDescription = null, tint = colorScheme.onSurface
                        )
                    }
                }, actions = {
                    GlassButtonGroup {
                        if (state.webUrl.isNotEmpty()) {
                            GlassIconButton(
                                onClick = actions.onOpenWebUrl
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.Symbol.HorizontalSplit.toImageVector(), contentDescription = null, tint = colorScheme.onBackground
                                )
                            }
                        }
                    }
                }, bottomContent = {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 6.dp)
                            .deferredTopPadding(dynamicTopPadding)
                    ) {
                        GlassSegmentedControl(
                            tabs = tabs,
                            selectedIndex = pagerState.currentPage,
                            onSelect = { index ->
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(
                                        page = index,
                                        animationSpec = PagerNavigationSpringSpec,
                                    )
                                }
                            },
                            height = tabRowHeight,
                        )
                    }
                })
            }
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        // One layer around the whole pager, as CamActivity does: with every page recording into
        // the same backdrop, the screen showed whichever page drew last (Releases showed Info or
        // README's spinner)
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            overscrollEffect = null,
        ) { page ->
            val innerPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = innerPadding.calculateBottomPadding() + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
            )

            when (page) {
                0 -> ReadmePage(
                    readmeHtml = state.readmeHtml,
                    readmeLoaded = state.readmeLoaded,
                    loadFailed = state.loadFailed,
                    onRetry = actions.onRetry,
                    innerPadding = innerPadding,
                    scrollBehavior = scrollBehavior,
                )

                1 -> ReleasesPage(
                    detailReleases = state.detailReleases,
                    loaded = state.readmeLoaded,
                    loadFailed = state.loadFailed,
                    onRetry = actions.onRetry,
                    innerPadding = innerPadding,
                    scrollBehavior = scrollBehavior,
                    actionIconTint = actionIconTint,
                    secondaryContainer = secondaryContainer,
                    confirmTitle = confirmTitle,
                    confirmDialog = confirmDialog,
                    scope = scope,
                    onInstallModule = actions.onInstallModule,
                    context = context,
                    setPendingDownload = { pendingDownload = it })

                2 -> {
                    val uriHandler = remember(actions) {
                        object : UriHandler {
                            override fun openUri(uri: String) = actions.onOpenUrl(uri)
                        }
                    }
                    InfoPage(
                        module = module,
                        innerPadding = innerPadding,
                        scrollBehavior = scrollBehavior,
                        actionIconTint = actionIconTint,
                        secondaryContainer = secondaryContainer,
                        uriHandler = uriHandler,
                        sourceUrl = state.sourceUrl,
                    )
                }
            }
        }
        }
    }
}

/** Wide enough for two library cards a row. */
private val REPO_TWO_COLUMNS = 840.dp

@Composable
private fun RepoModuleCard(
    module: RepoModule,
    metaTint: Color,
    metaBg: Color,
    onOpen: (RepoModule) -> Unit,
    modifier: Modifier,
) {
    val moduleAuthor = stringResource(id = R.string.module_author)

    GlassListCard(
        modifier = modifier
            .padding(bottom = 12.dp)
            .expandSource(repoSourceKey(module.moduleId)),
        insideMargin = PaddingValues(16.dp),
        showIndication = true,
        onClick = expandClick(repoSourceKey(module.moduleId)) { onOpen(module) }) {
        Column {
            if (module.moduleName.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = module.moduleName,
                        fontSize = 17.sp,
                        fontWeight = FontWeight(550),
                        color = colorScheme.onSurface
                    )
                    if (module.metamodule) {
                        Text(
                            text = "META",
                            fontSize = 12.sp,
                            color = metaTint,
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(metaBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            fontWeight = FontWeight(750),
                            maxLines = 1
                        )
                    }
                }
            }
            if (module.moduleId.isNotEmpty()) {
                Text(
                    text = "ID: ${module.moduleId}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurfaceVariantSummary,
                )
            }
            Text(
                text = "$moduleAuthor: ${module.authors}",
                fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 1.dp),
                fontWeight = FontWeight(550),
                color = colorScheme.onSurfaceVariantSummary,
            )
            if (module.summary.isNotEmpty()) {
                Text(
                    text = module.summary,
                    fontSize = 14.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 4,
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                thickness = 0.5.dp,
                color = colorScheme.outline.copy(alpha = 0.5f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row {
                    if (module.stargazerCount > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.TopDownloads.toImageVector(),
                                contentDescription = stringResource(R.string.module_repo_stars),
                                tint = colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = module.stargazerCount.toString(),
                                fontSize = 12.sp,
                                color = colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (module.latestReleaseTime.isNotEmpty()) {
                        Text(
                            text = repoDate(module.latestReleaseTime),
                            fontSize = 12.sp,
                            color = colorScheme.onSurfaceVariantSummary,
                            textAlign = TextAlign.End
                        )
                    }
                }
            }
        }
    }
}
