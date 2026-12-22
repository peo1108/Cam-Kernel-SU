package cam.caesar.vn.ui.screen.install

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cam.caesar.vn.R
import cam.caesar.vn.gki.GkiAction
import cam.caesar.vn.gki.GkiChoices
import cam.caesar.vn.gki.GkiProblem
import cam.caesar.vn.gki.GkiRepository
import cam.caesar.vn.gki.GkiVariant
import cam.caesar.vn.gki.RootInstall
import cam.caesar.vn.gki.RootNote
import cam.caesar.vn.gki.messageRes
import cam.caesar.vn.ui.component.dialog.rememberConfirmDialog
import cam.caesar.vn.ui.component.glass.GlassCard
import cam.caesar.vn.ui.component.glass.GlassSegmentedControl
import cam.caesar.vn.ui.component.miuix.WarningCard
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/*
 * Root type on the Y700 Gen5 and Y900: the LKM | GKI switch, and the GKI side of the Install page
 * (docs/superpowers/specs/2026-12-18-gki-install-options-design.md).
 */

/** What runs now, and which side of the page is open. */
@Composable
internal fun RootTypeCard(gki: GkiChoices, gkiSide: Boolean, onSelectSide: (Boolean) -> Unit) {
    gki.checkFailed?.let { check ->
        WarningCard(
            message = stringResource(R.string.gki_check_failed, check.problems.joinToString("; ")),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
        )
    }
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.gki_root_type),
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            RootInstallRow("LKM", gki.lkmInstall)
            RootInstallRow("GKI", gki.gkiInstall)
            RootRow(
                label = stringResource(R.string.root_active),
                value = listOfNotNull(
                    "${if (gki.runningGki) "GKI" else "LKM"} ${gki.runningVersion}",
                    fixedLabel(gki.runningVariant).takeIf { gki.runningGki },
                ).joinToString(" · "),
                color = MiuixTheme.colorScheme.onSurface,
                weight = FontWeight.Medium,
            )
        }
        GlassSegmentedControl(
            tabs = listOf("LKM", "GKI"),
            selectedIndex = if (gkiSide) 1 else 0,
            onSelect = { onSelectSide(it == 1) },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
}

/** The standard kernel or the one with Google's later fixes: every method below takes this one. */
@Composable
internal fun GkiVariantCard(selected: GkiVariant, onSelect: (GkiVariant) -> Unit) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.gki_variant),
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(
                    when (selected) {
                        GkiVariant.Standard -> R.string.gki_variant_standard_summary
                        GkiVariant.Fixed -> R.string.gki_variant_fixed_summary
                    }
                ),
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        GlassSegmentedControl(
            tabs = GkiVariant.entries.map { stringResource(it.nameRes()) },
            selectedIndex = selected.ordinal,
            onSelect = { onSelect(GkiVariant.entries[it]) },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
}

@StringRes
private fun GkiVariant.nameRes(): Int = when (this) {
    GkiVariant.Standard -> R.string.gki_variant_standard
    GkiVariant.Fixed -> R.string.gki_variant_fixed
}

/** Only the fixed kernel is named beside a version; the standard one is what a GKI always was. */
@Composable
private fun fixedLabel(variant: GkiVariant): String? =
    if (variant == GkiVariant.Fixed) stringResource(variant.nameRes()) else null

/** "GKI   33400 · runs after a reboot", or that it is not installed. */
@Composable
private fun RootInstallRow(label: String, install: RootInstall?) {
    val value = when {
        install == null -> stringResource(R.string.root_unknown)
        !install.installed -> stringResource(R.string.root_not_installed)
        else -> listOfNotNull(
            install.version?.toString() ?: stringResource(R.string.root_installed),
            fixedLabel(install.variant),
            install.note?.let { stringResource(it.textRes()) },
        ).joinToString(" · ")
    }
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    RootRow(label, value, if (install?.installed == true) summary else summary.copy(alpha = summary.alpha * 0.8f))
}

@StringRes
private fun RootNote.textRes(): Int = when (this) {
    RootNote.Standby -> R.string.root_note_standby
    RootNote.RebootPending -> R.string.root_note_reboot
    RootNote.DidNotBoot -> R.string.root_note_did_not_boot
    RootNote.Removed -> R.string.root_note_removed
}

@Composable
private fun RootRow(label: String, value: String, color: Color, weight: FontWeight = FontWeight.Normal) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(text = label, fontSize = MiuixTheme.textStyles.body2.fontSize, fontWeight = weight, color = color)
        Text(
            modifier = Modifier.weight(1f),
            text = value,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            fontWeight = weight,
            textAlign = TextAlign.End,
            color = color,
        )
    }
}

@Composable
internal fun GkiOptions(gki: GkiChoices, method: GkiMethod?, actions: InstallScreenActions) {
    val installDialog = rememberConfirmDialog(onConfirm = actions.onInstallGki)
    val uninstallDialog = rememberConfirmDialog(onConfirm = actions.onUninstallGki)
    val installTitle = stringResource(R.string.gki_install_confirm)
    val installMessage = stringResource(
        if (gki.lkmRemoved) R.string.gki_install_confirm_message_no_lkm else R.string.gki_install_confirm_message
    )
    val uninstallTitle = stringResource(R.string.gki_uninstall_confirm)
    val uninstallMessage = stringResource(
        if (gki.lkmRemoved) R.string.gki_uninstall_summary_no_lkm else R.string.gki_uninstall_summary
    )
    val removeLkmDialog = rememberConfirmDialog(onConfirm = actions.onRemoveGkiLkm)
    val removeLkmTitle = stringResource(R.string.gki_remove_lkm_confirm)
    var removeLkmMessage = stringResource(R.string.gki_remove_lkm_confirm_message)
    if (gki.blockModules.isNotEmpty()) {
        removeLkmMessage += "\n\n" + stringResource(R.string.gki_remove_lkm_block_modules, gki.blockModules)
    }
    val directSummary = directSummary(gki)

    Column {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            InstallMethodRow(
                title = stringResource(R.string.select_file),
                summary = (method as? GkiMethod.PatchFile)?.let { it.name ?: it.uri.lastPathSegment }
                    ?: stringResource(R.string.gki_patch_file_summary),
                checked = method is GkiMethod.PatchFile,
                onClick = actions.onSelectGkiBootImage,
            )
            InstallMethodRow(
                title = stringResource(R.string.download_file),
                summary = (method as? GkiMethod.PatchDownload)?.url
                    ?: stringResource(R.string.gki_patch_download_summary),
                checked = method is GkiMethod.PatchDownload,
                onClick = actions.onDownloadFile,
            )
            InstallMethodRow(
                title = stringResource(R.string.direct_install),
                summary = directSummary,
                checked = method is GkiMethod.Direct && gki.directAction != null,
                // not greyed out: the summary says why nothing can be written
                onClick = { if (gki.directAction != null) actions.onSelectGkiDirect() else actions.onMessage(directSummary) },
            )
        }
        if (gki.canUninstall || gki.canRemoveLkm) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            ) {
                if (gki.canRemoveLkm) {
                    BasicComponent(
                        title = stringResource(R.string.gki_remove_lkm),
                        summary = stringResource(R.string.gki_remove_lkm_summary),
                        onClick = { removeLkmDialog.showConfirm(removeLkmTitle, removeLkmMessage) },
                    )
                }
                if (gki.canUninstall) {
                    BasicComponent(
                        title = stringResource(R.string.gki_uninstall),
                        summary = uninstallMessage,
                        onClick = { uninstallDialog.showConfirm(uninstallTitle, uninstallMessage) },
                    )
                }
            }
        }
        TextButton(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            text = stringResource(R.string.install_next),
            enabled = if (method is GkiMethod.Direct) gki.directAction != null else method != null,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            onClick = {
                if (method is GkiMethod.Direct) {
                    installDialog.showConfirm(installTitle, installMessage)
                } else {
                    actions.onPatchGki()
                }
            },
        )
    }
}

/** What a direct install would do, or why there is nothing to write. */
@Composable
private fun directSummary(gki: GkiChoices): String {
    val version = gki.offer?.info?.camVersion ?: 0
    val action = when (gki.directAction) {
        GkiAction.Install -> stringResource(R.string.gki_direct_install, version, GkiRepository.device().rom)
        GkiAction.Update -> stringResource(R.string.gki_direct_update, gki.runningVersion, version)
        GkiAction.Reinstall -> stringResource(R.string.gki_direct_reinstall, version)
        GkiAction.Downgrade -> stringResource(R.string.gki_direct_downgrade, gki.runningVersion, version)
        GkiAction.Switch -> stringResource(
            R.string.gki_direct_switch,
            stringResource((gki.offer?.build?.variant ?: GkiVariant.Standard).nameRes()),
            version,
        )
        null -> return when {
            gki.rebootPending -> stringResource(R.string.gki_reboot_pending)
            gki.checking -> stringResource(R.string.gki_checking)
            gki.problem == GkiProblem.NotForRom -> {
                val device = GkiRepository.device()
                stringResource(R.string.gki_problem_rom, device.rom, device.release)
            }
            else -> gki.problem?.let { stringResource(it.messageRes()) }.orEmpty()
        }
    }
    val newer = gki.newerVersion ?: return action
    return action + "\n" + stringResource(R.string.gki_newer_needs_app, newer)
}
