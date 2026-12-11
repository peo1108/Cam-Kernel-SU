package cam.caesar.vn.ui.screen.template

import cam.caesar.vn.ui.bunker.BunkerSignals
import cam.caesar.vn.ui.bunker.ReportPullToBunker
import cam.caesar.vn.ui.component.glass.IosRefreshTexts
import cam.caesar.vn.ui.component.glass.GlassFab
import cam.caesar.vn.ui.component.glass.MorphIcon
import cam.caesar.vn.ui.component.glass.morphAnchor
import cam.caesar.vn.ui.component.glass.rememberMorphPopupState
import cam.caesar.vn.ui.component.glass.GlassMenuColumn
import cam.caesar.vn.ui.component.glass.GlassMenuItem
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import cam.caesar.vn.ui.component.glass.GlassListPopup
import cam.caesar.vn.ui.component.glass.GlassButtonGroup
import cam.caesar.vn.ui.component.glass.GlassListCard
import cam.caesar.vn.ui.component.glass.GlassIconButton
import android.annotation.SuppressLint
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import cam.caesar.vn.ui.component.motion.cardEntrance
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cam.caesar.vn.R
import cam.caesar.vn.data.model.TemplateInfo
import cam.caesar.vn.ui.component.ListPopupDefaults
import cam.caesar.vn.ui.theme.LocalEnableBlur
import cam.caesar.vn.ui.util.BlurredBar
import cam.caesar.vn.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import top.yukonga.miuix.kmp.symbol.toImageVector
import cam.caesar.vn.ui.component.expand.expandClick
import cam.caesar.vn.ui.component.expand.expandSource
import cam.caesar.vn.ui.component.glass.GlassDefaults

// the button a new template's editor grows out of (expandSource key)
private const val SOURCE_NEW_TEMPLATE = "template/new"

/**
 * @author weishu
 * @date 2023/10/20.
 */
@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun AppProfileTemplateScreenMiuix(
    state: TemplateUiState,
    actions: TemplateActions,
    snackBarHost: SnackbarHostState,
) {
    val scrollBehavior = MiuixScrollBehavior()

    val listState = rememberLazyListState()
    var fabVisible by remember { mutableStateOf(true) }
    var scrollDistance by remember { mutableFloatStateOf(0f) }
    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val isScrolledToEnd =
                    (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index == listState.layoutInfo.totalItemsCount - 1
                            && (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.size
                        ?: 0) < listState.layoutInfo.viewportEndOffset)
                val delta = available.y
                if (!isScrolledToEnd) {
                    scrollDistance += delta
                    if (scrollDistance < -50f) {
                        if (fabVisible) fabVisible = false
                        scrollDistance = 0f
                    } else if (scrollDistance > 50f) {
                        if (!fabVisible) fabVisible = true
                        scrollDistance = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }
    val offsetHeight by animateDpAsState(
        targetValue = if (fabVisible) 0.dp else 100.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding(),
        animationSpec = tween(durationMillis = 350)
    )
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else colorScheme.surface

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopBar(
                onBack = actions.onBack,
                onImport = actions.onImport,
                onExport = actions.onExport,
                scrollBehavior = scrollBehavior,
                backdrop = backdrop,
                barColor = barColor,
            )
        },
        floatingActionButton = {
            GlassFab(
                containerColor = colorScheme.primary,
                shadowElevation = 0.dp,
                onClick = expandClick(SOURCE_NEW_TEMPLATE, actions.onCreateTemplate),
                modifier = Modifier
                    .offset {
                        IntOffset(x = 0, y = offsetHeight.roundToPx())
                    }
                    .padding(
                        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
                                WindowInsets.captionBar.asPaddingValues().calculateBottomPadding() + 20.dp,
                        end = 20.dp
                    )
                    .expandSource(SOURCE_NEW_TEMPLATE, corner = GlassDefaults.fabSize / 2)
                    .border(0.05.dp, colorScheme.outline.copy(alpha = 0.5f), CircleShape),
                content = {
                    Icon(
                        Icons.Rounded.Add,
                        null,
                        Modifier.size(40.dp),
                        tint = colorScheme.onPrimary
                    )
                },
            )
        },
        popupHost = { },
        snackbarHost = {
            SnackbarHost(
                state = snackBarHost,
                modifier = Modifier.padding(bottom = 20.dp),
            )
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        if (state.templateList.isEmpty() && !state.isRefreshing) {
            val layoutDirection = LocalLayoutDirection.current
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = innerPadding.calculateStartPadding(layoutDirection),
                        end = innerPadding.calculateEndPadding(layoutDirection),
                        bottom = innerPadding.calculateBottomPadding(),
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (state.offline) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = stringResource(R.string.network_offline), color = colorScheme.onSurfaceVariantSummary, fontSize = 16.sp)
                        Spacer(Modifier.height(12.dp))
                        TextButton(
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .fillMaxWidth(),
                            text = stringResource(R.string.network_retry),
                            onClick = { actions.onRefresh(false) },
                        )
                    }
                } else {
                    InfiniteProgressIndicator()
                }
            }
        }
        val pullToRefreshState = rememberPullToRefreshState()
        ReportPullToBunker(pullToRefreshState)
        val layoutDirection = LocalLayoutDirection.current
        PullToRefresh(
            isRefreshing = state.isRefreshing,
            pullToRefreshState = pullToRefreshState,
            onRefresh = {
                BunkerSignals.discharge()
                actions.onRefresh(true)
            },
            refreshTexts = IosRefreshTexts,
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 12.dp,
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection)
            ),
        ) {
            Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxHeight()
                        .scrollEndHaptic()
                        .overScrollVertical()
                        .nestedScroll(nestedScrollConnection)
                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                        .padding(horizontal = 12.dp),
                    contentPadding = innerPadding,
                    overscrollEffect = null
                ) {
                    item {
                        Spacer(Modifier.height(12.dp))
                    }
                    itemsIndexed(state.templateList, key = { _, it -> it.id }) { index, app ->
                        TemplateItem(
                            modifier = Modifier.cardEntrance(listState, index),
                            template = app,
                            onClick = { actions.onOpenTemplate(app) },
                        )
                    }
                    item {
                        Spacer(
                            Modifier.height(
                                WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
                                        WindowInsets.captionBar.asPaddingValues().calculateBottomPadding()
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateItem(
    modifier: Modifier = Modifier,
    template: TemplateInfo,
    onClick: () -> Unit,
) {
    val source = "template/${template.id}"
    GlassListCard(
        modifier = modifier.padding(bottom = 12.dp).expandSource(source),
        onClick = expandClick(source, onClick),
        showIndication = true,
        pressFeedbackType = PressFeedbackType.Sink
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = template.name,
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (template.local) {
                    Text(
                        text = stringResource(R.string.template_local),
                        color = colorScheme.onTertiaryContainer,
                        fontWeight = FontWeight(750),
                        style = MiuixTheme.textStyles.footnote1
                    )
                } else {
                    Text(
                        text = stringResource(R.string.template_remote),
                        color = colorScheme.onSurfaceSecondary,
                        fontWeight = FontWeight(750),
                        style = MiuixTheme.textStyles.footnote1
                    )
                }
            }

            Text(
                text = if (template.author.isEmpty()) template.id else stringResource(R.string.template_id_by, template.id, template.author),
                modifier = Modifier.padding(top = 1.dp),
                fontSize = 12.sp,
                fontWeight = FontWeight(550),
                color = colorScheme.onSurfaceVariantSummary,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = template.description,
                fontSize = 14.sp,
                color = colorScheme.onSurfaceVariantSummary,
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                thickness = 0.5.dp,
                color = colorScheme.outline.copy(alpha = 0.5f)
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InfoChip(
                    icon = Icons.Outlined.Fingerprint,
                    text = "UID: ${template.uid}"
                )
                InfoChip(
                    icon = Icons.Outlined.Group,
                    text = "GID: ${template.gid}"
                )
                InfoChip(
                    icon = Icons.Outlined.Shield,
                    text = template.context
                )
            }
        }
    }
}

@Composable
private fun InfoChip(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = colorScheme.onSurfaceSecondary.copy(alpha = 0.8f)
        )
        Text(
            modifier = Modifier.padding(start = 4.dp),
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight(550),
            color = colorScheme.onSurfaceSecondary
        )
    }
}

@Composable
private fun TopBar(
    onBack: () -> Unit,
    onImport: () -> Unit = {},
    onExport: () -> Unit = {},
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    barColor: Color,
) {
    BlurredBar(backdrop, scrollBehavior = scrollBehavior) {
        TopAppBar(
            color = barColor,
            title = stringResource(R.string.settings_profile_template),
            navigationIcon = {
                GlassIconButton(
                    onClick = onBack
                ) {
                    val layoutDirection = LocalLayoutDirection.current
                    Icon(
                        modifier = Modifier.graphicsLayer {
                            if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                        },
                        imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                        contentDescription = null,
                        tint = colorScheme.onBackground
                    )
                }
            },
            actions = {
                GlassButtonGroup {
                    val showTopPopup = remember { mutableStateOf(false) }
                    val copyMorph = rememberMorphPopupState()
                    GlassListPopup(
                        show = showTopPopup.value,
                        popupPositionProvider = ListPopupDefaults.MenuPositionProvider,
                        alignment = PopupPositionProvider.Align.TopEnd,
                        morph = copyMorph,
                        onDismissRequest = {
                            showTopPopup.value = false
                        },
                        content = {
                            GlassMenuColumn {
                                GlassMenuItem(
                                    text = stringResource(id = R.string.app_profile_import_from_clipboard),
                                    icon = Icons.Rounded.ContentPaste,
                                    onClick = {
                                        onImport()
                                        showTopPopup.value = false
                                    },
                                )
                                GlassMenuItem(
                                    text = stringResource(id = R.string.app_profile_export_to_clipboard),
                                    icon = Icons.Rounded.ContentCopy,
                                    onClick = {
                                        onExport()
                                        showTopPopup.value = false
                                    },
                                )
                            }
                        }
                    )
                    GlassIconButton(
                        onClick = { showTopPopup.value = true },
                        modifier = Modifier.morphAnchor(copyMorph),
                    ) {
                        MorphIcon(copyMorph) { Icon(
                            imageVector = MiuixIcons.Symbol.Copy.toImageVector(),
                            contentDescription = stringResource(id = R.string.app_profile_import_export),
                            tint = colorScheme.onBackground
                        ) }
                    }
                }
            },
            scrollBehavior = scrollBehavior
        )
    }
}
