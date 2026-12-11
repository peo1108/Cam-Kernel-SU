package cam.caesar.vn.ui.screen.hidingcheck

import cam.caesar.vn.ui.component.glass.GlassSwitchPreference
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
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cam.caesar.vn.R
import cam.caesar.vn.ui.component.glass.GlassCard
import cam.caesar.vn.ui.component.glass.GlassExpandableCard
import cam.caesar.vn.ui.component.glass.GlassIconButton
import cam.caesar.vn.ui.component.statustag.StatusTag
import cam.caesar.vn.ui.theme.LocalEnableBlur
import cam.caesar.vn.ui.util.BlurredBar
import cam.caesar.vn.ui.util.rememberBlurBackdrop
import java.text.DateFormat
import java.util.Date
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding

/** Items shown per finding; the rest are only counted. */
private const val ITEMS_SHOWN = 6

/** Modules a finding offers to turn off; more are only named. */
private const val MODULE_BUTTONS = 3

internal val cardModifier = Modifier
    .fillMaxWidth()
    .padding(horizontal = 12.dp)
    .padding(bottom = 12.dp)

@Composable
fun HidingCheckScreenMiuix(
    state: HidingCheckUiState,
    actions: HidingCheckActions,
) {
    val enableBlur = LocalEnableBlur.current
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop(enableBlur)
    val barColor = if (backdrop != null) Color.Transparent else colorScheme.surface
    val dates = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop, scrollBehavior = scrollBehavior) {
                TopAppBar(
                    color = barColor,
                    title = stringResource(R.string.audit_title),
                    navigationIcon = {
                        GlassIconButton(onClick = actions.onBack) {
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
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        popupHost = { },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        BoxWithConstraints(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            // A tablet held sideways: the cards (and their full width buttons) keep a readable
            // width in the middle; the list still scrolls from anywhere across the screen.
            val side = ((maxWidth - HIDING_MAX_WIDTH) / 2).coerceAtLeast(0.dp)
            val layoutDirection = LocalLayoutDirection.current
            LazyColumn(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(top = 16.dp)
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection) + side,
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection) + side,
                    bottom = innerPadding.calculateBottomPadding(),
                ),
                overscrollEffect = null
            ) {
                item { OverviewCard(state, actions) { dates.format(Date(it)) } }

                if (state.findings.isNotEmpty()) {
                    item { SmallTitle(text = stringResource(R.string.hiding_section_findings)) }
                    items(state.findings, key = { it.finding.id }) { checked ->
                        val fixOn = checked.finding.fix?.let { state.fix(it).enabled } == true
                        FindingCard(checked, fixOn, state, actions)
                    }
                }

                item {
                    SmallTitle(text = stringResource(R.string.hiding_section_fixes))
                    FixesCard(state, actions)
                }

                if (state.passed.isNotEmpty()) {
                    item {
                        SmallTitle(text = stringResource(R.string.hiding_section_passed))
                        GlassCard(modifier = cardModifier) {
                            state.passed.forEach { check ->
                                BasicComponent(
                                    title = stringResource(passedTitle(check.id)),
                                    summary = check.rootCount?.takeIf { it > 0 }?.let { stringResource(passedRootCount(check.id), it) }
                                        ?: check.shiftNs?.let { stringResource(R.string.hiding_ok_zygote_timing_shift, it) },
                                    startAction = { RowIcon(Icons.Rounded.CheckCircle, colorScheme.primary) },
                                )
                            }
                        }
                    }
                }

                if (state.app == null) {
                    item {
                        SmallTitle(text = stringResource(R.string.hiding_section_attestation))
                        AttestationCard(state, actions)
                    }
                    item {
                        SmallTitle(text = stringResource(R.string.hiding_section_widevine))
                        WidevineCard(state, actions)
                    }
                }

                if (state.gone.isNotEmpty()) {
                    item {
                        SmallTitle(text = stringResource(R.string.hiding_section_gone))
                        GlassCard(modifier = cardModifier) {
                            state.gone.forEach { finding ->
                                BasicComponent(
                                    title = findingTitle(finding),
                                    summary = stringResource(R.string.hiding_gone_summary),
                                    startAction = { RowIcon(Icons.Rounded.CheckCircle, colorScheme.primary) },
                                )
                            }
                        }
                    }
                }

                if (state.ignored.isNotEmpty()) {
                    item {
                        SmallTitle(text = stringResource(R.string.hiding_section_ignored))
                        GlassCard(modifier = cardModifier) {
                            state.ignored.forEach { finding ->
                                BasicComponent(
                                    title = findingTitle(finding),
                                    summary = stringResource(R.string.hiding_restore_summary),
                                    startAction = { RowIcon(Icons.Rounded.Restore, colorScheme.onSurfaceVariantActions) },
                                    onClick = { actions.onRestore(finding.id) },
                                )
                            }
                        }
                    }
                }

                state.rules?.let { rules ->
                    item {
                        SmallTitle(text = stringResource(R.string.hiding_section_detector))
                        DetectorCard(rules, state.checkingRules, actions) { dates.format(Date(it)) }
                    }
                }

                if (state.app == null) {
                    item {
                        SmallTitle(text = stringResource(R.string.hiding_section_auto))
                        GlassCard(modifier = cardModifier) {
                            GlassSwitchPreference(
                                title = stringResource(R.string.module_scan_switch),
                                summary = stringResource(R.string.module_scan_switch_summary),
                                startAction = { RowIcon(Icons.Rounded.Extension, colorScheme.onBackground) },
                                checked = state.moduleScan,
                                onCheckedChange = actions.onSetModuleScan,
                            )
                        }
                    }
                }

                if (state.scanTime != null) {
                    item {
                        SmallTitle(text = stringResource(R.string.hiding_section_history))
                        GlassCard(modifier = cardModifier) {
                            BasicComponent(
                                title = stringResource(R.string.hiding_clear_history),
                                summary = stringResource(R.string.hiding_clear_history_summary),
                                startAction = { RowIcon(Icons.Rounded.DeleteSweep, colorScheme.onBackground) },
                                onClick = actions.onClearHistory,
                            )
                        }
                    }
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

@Composable
private fun OverviewCard(state: HidingCheckUiState, actions: HidingCheckActions, format: (Long) -> String) {
    val alarming = state.leaks > 0
    GlassCard(
        modifier = cardModifier,
        insideMargin = PaddingValues(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (alarming) Icons.Rounded.Warning else Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = if (alarming) colorScheme.error else colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                )
            }
            Column(
                modifier = Modifier
                    .padding(start = 12.dp, end = 8.dp)
                    .weight(1f),
            ) {
                state.app?.let { app ->
                    Text(
                        text = app.label,
                        fontSize = 12.sp,
                        color = colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Text(
                    text = when {
                        state.scanning -> stringResource(R.string.audit_running)
                        state.scanTime == null -> stringResource(R.string.hiding_never_scanned)
                        alarming -> stringResource(R.string.hiding_status_leaks, state.leaks)
                        state.findings.isNotEmpty() -> stringResource(R.string.hiding_status_review, state.findings.size)
                        else -> stringResource(R.string.hiding_status_clean)
                    },
                    color = colorScheme.onSurface,
                    fontWeight = FontWeight(550),
                )
                val lines = buildList {
                    state.scanTime?.let { add(stringResource(R.string.hiding_scanned_at, format(it))) }
                    when {
                        state.previousTime != null -> add(stringResource(R.string.hiding_compared_with, format(state.previousTime)))
                        state.scanTime != null -> add(stringResource(R.string.hiding_first_scan))
                    }
                }
                lines.forEach {
                    Text(
                        text = it,
                        fontSize = 12.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (state.rootViewFailed) {
                    Text(text = stringResource(R.string.hiding_root_view_failed), fontSize = 12.sp, color = colorScheme.error)
                }
                if (state.appViewFailed) {
                    Text(text = stringResource(R.string.hiding_app_view_failed), fontSize = 12.sp, color = colorScheme.error)
                }
                if (state.app?.running == false) {
                    Text(text = stringResource(R.string.hiding_app_not_running), fontSize = 12.sp, color = colorScheme.error)
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.newCount > 0) {
                    StatusTag(
                        label = stringResource(R.string.hiding_tag_new, state.newCount),
                        backgroundColor = colorScheme.error,
                        contentColor = Color.White,
                    )
                } else if (alarming) {
                    StatusTag(
                        label = stringResource(R.string.hiding_tag_leaks, state.leaks),
                        backgroundColor = colorScheme.error.copy(alpha = 0.8f),
                        contentColor = Color.White,
                    )
                }
                if (state.gone.isNotEmpty()) {
                    StatusTag(
                        label = stringResource(R.string.hiding_tag_gone, state.gone.size),
                        backgroundColor = colorScheme.primary.copy(alpha = 0.8f),
                        contentColor = colorScheme.onPrimary,
                    )
                }
            }
        }
        if (state.rebootNeeded) {
            Text(
                text = stringResource(R.string.audit_reboot),
                fontSize = 12.sp,
                color = colorScheme.primary,
                modifier = Modifier.padding(top = 10.dp, start = 4.dp),
            )
        }
        Row(modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)) {
            TextButton(
                text = stringResource(if (state.scanTime == null) R.string.audit_scan else R.string.audit_rescan),
                enabled = !state.scanning,
                onClick = actions.onScan,
                colors = if (state.pendingFixes.isEmpty()) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                modifier = Modifier.weight(1f),
            )
            if (state.app?.running == false) {
                Spacer(Modifier.width(12.dp))
                TextButton(
                    text = stringResource(R.string.hiding_launch_app),
                    onClick = actions.onLaunchApp,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
            if (state.pendingFixes.isNotEmpty()) {
                Spacer(Modifier.width(12.dp))
                TextButton(
                    text = stringResource(R.string.audit_apply, state.pendingFixes.size),
                    enabled = !state.scanning,
                    onClick = actions.onApplyFixes,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            text = stringResource(
                if (state.app == null && state.moduleScan) R.string.hiding_on_demand_module_scan else R.string.hiding_on_demand
            ),
            fontSize = 11.sp,
            color = colorScheme.onSurfaceVariantSummary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 4.dp),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun FindingCard(checked: CheckedFinding, fixOn: Boolean, state: HidingCheckUiState, actions: HidingCheckActions) {
    var expanded by rememberSaveable(checked.finding.id) { mutableStateOf(false) }
    val finding = checked.finding
    val modules = finding.modules.map(state::moduleName)
    val summary = buildList {
        if (modules.isNotEmpty()) add(stringResource(R.string.hiding_from_modules, modules.joinToString()))
        if (finding.items.isNotEmpty()) add(stringResource(R.string.hiding_items, finding.items.size))
        if (checked.newItems.isNotEmpty()) add(stringResource(R.string.hiding_new_items, checked.newItems.size))
        // advice is long: the card says there is some, and shows it opened
        add(stringResource(if (adviceRes(finding) != null && finding.fix == null) R.string.hiding_see_advice else fixLabel(finding, fixOn)))
    }.joinToString(" · ")

    GlassExpandableCard(
        icon = if (finding.leak) Icons.Rounded.Warning else Icons.Rounded.Info,
        title = findingTitle(finding),
        summary = summary,
        expanded = expanded,
        onToggle = { expanded = !expanded },
        header = if (checked.change == null && !finding.appView) null else {
            {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (checked.change) {
                        FindingChange.NEW -> StatusTag(
                            label = stringResource(R.string.hiding_change_new),
                            backgroundColor = colorScheme.error,
                            contentColor = Color.White,
                        )
                        FindingChange.SAME -> StatusTag(
                            label = stringResource(R.string.hiding_change_same),
                            backgroundColor = colorScheme.secondaryContainer,
                            contentColor = colorScheme.onSecondaryContainer,
                        )
                        null -> {}
                    }
                    if (finding.appView) {
                        StatusTag(
                            label = stringResource(R.string.hiding_view_app),
                            backgroundColor = colorScheme.primary.copy(alpha = 0.8f),
                            contentColor = colorScheme.onPrimary,
                        )
                    }
                }
            }
        },
    ) {
        val shown = finding.items.take(ITEMS_SHOWN)
        val more = finding.items.size - shown.size
        shown.forEach { item ->
            val fresh = item in checked.newItems
            Text(
                text = if (fresh) "+ $item" else item,
                fontSize = 12.sp,
                color = if (fresh) colorScheme.error else colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 54.dp, end = 16.dp, top = 1.dp, bottom = 1.dp),
            )
        }
        if (more > 0) {
            Text(
                text = stringResource(R.string.audit_more, more),
                fontSize = 12.sp,
                color = colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 54.dp, end = 16.dp, top = 1.dp, bottom = 1.dp),
            )
        }
        if (finding.modules.isNotEmpty()) {
            Text(
                text = stringResource(R.string.hiding_from_modules, modules.joinToString()),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.error,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
            finding.modules.take(MODULE_BUTTONS).forEach { id ->
                val off = id in state.disabledModules
                TextButton(
                    text = stringResource(
                        if (off) R.string.hiding_module_disabled else R.string.hiding_disable_module,
                        state.moduleName(id),
                    ),
                    enabled = !off,
                    onClick = { actions.onDisableModule(id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
        }
        val action = state.actionFor(finding)
        if (action != null) {
            TextButton(
                text = actionLabel(action, finding, state),
                enabled = !state.scanning,
                onClick = { actions.onFix(action) },
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        if (finding.id == "adb" || finding.id == "adbStopped") {
            TextButton(
                text = stringResource(R.string.hiding_open_developer_options),
                onClick = actions.onOpenDeveloperOptions,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "→ ${stringResource(fixLabel(finding, fixOn))}",
                fontSize = 12.sp,
                color = if (finding.fix != null && !fixOn) colorScheme.primary else colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = stringResource(R.string.hiding_ignore),
                onClick = { actions.onIgnore(finding.id) },
            )
        }
    }
}

@Composable
private fun FixesCard(state: HidingCheckUiState, actions: HidingCheckActions) {
    GlassCard(modifier = cardModifier) {
        FixSwitch(
            name = "kernelUmount",
            title = stringResource(R.string.settings_kernel_umount),
            summary = stringResource(R.string.settings_kernel_umount_summary),
            icon = Icons.Rounded.LayersClear,
            state = state,
            actions = actions,
        )
        FixSwitch(
            name = "selinuxHide",
            title = stringResource(R.string.settings_selinux_hide),
            summary = stringResource(R.string.settings_selinux_hide_summary),
            icon = Icons.Rounded.Security,
            state = state,
            actions = actions,
        )
        FixSwitch(
            name = "hideBootloader",
            title = stringResource(R.string.features_bootloader),
            summary = stringResource(R.string.features_bootloader_enable_summary),
            icon = Icons.Rounded.VisibilityOff,
            state = state,
            actions = actions,
        )
    }
}

@Composable
private fun FixSwitch(
    name: String,
    title: String,
    summary: String,
    icon: ImageVector,
    state: HidingCheckUiState,
    actions: HidingCheckActions,
) {
    val fix = state.fix(name)
    val fixes = state.fixes(name)
    GlassSwitchPreference(
        title = title,
        summary = if (fixes > 0 && !fix.enabled) stringResource(R.string.hiding_fix_count, fixes) else summary,
        startAction = { RowIcon(icon, if (fixes > 0 && !fix.enabled) colorScheme.error else colorScheme.onBackground) },
        enabled = fix.available,
        checked = fix.enabled,
        onCheckedChange = { actions.onSetFix(name, it) },
        // this page opens from the Home card by a tap: only the switch itself changes a fix
        rowToggles = false,
    )
}

@Composable
internal fun RowIcon(icon: ImageVector, tint: Color) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(end = 6.dp))
}

/** How wide the check gets on a tablet held sideways. */
private val HIDING_MAX_WIDTH = 760.dp
