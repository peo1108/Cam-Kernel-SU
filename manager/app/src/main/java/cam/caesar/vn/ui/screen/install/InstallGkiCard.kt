package cam.caesar.vn.ui.screen.install

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cam.caesar.vn.R
import cam.caesar.vn.gki.GkiAction
import cam.caesar.vn.gki.GkiChoices
import cam.caesar.vn.gki.messageRes
import cam.caesar.vn.ui.component.dialog.rememberConfirmDialog
import cam.caesar.vn.ui.component.glass.GlassCard
import cam.caesar.vn.ui.component.glass.GlassSegmentedControl
import cam.caesar.vn.ui.component.miuix.WarningCard
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton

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
        BasicComponent(
            title = stringResource(R.string.gki_root_type),
            summary = when {
                gki.rebootPending -> stringResource(R.string.gki_reboot_pending)
                gki.runningGki -> stringResource(R.string.gki_running_gki, gki.runningVersion)
                else -> stringResource(R.string.gki_running_lkm, gki.runningVersion)
            },
        )
        GlassSegmentedControl(
            tabs = listOf("LKM", "GKI"),
            selectedIndex = if (gkiSide) 1 else 0,
            onSelect = { onSelectSide(it == 1) },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
}

@Composable
internal fun GkiOptions(gki: GkiChoices, method: GkiMethod?, actions: InstallScreenActions) {
    val installDialog = rememberConfirmDialog(onConfirm = actions.onInstallGki)
    val uninstallDialog = rememberConfirmDialog(onConfirm = actions.onUninstallGki)
    val installTitle = stringResource(R.string.gki_install_confirm)
    val installMessage = stringResource(R.string.gki_install_confirm_message)
    val uninstallTitle = stringResource(R.string.gki_uninstall_confirm)
    val uninstallMessage = stringResource(R.string.gki_uninstall_summary)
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
        if (gki.canUninstall) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            ) {
                BasicComponent(
                    title = stringResource(R.string.gki_uninstall),
                    summary = uninstallMessage,
                    onClick = { uninstallDialog.showConfirm(uninstallTitle, uninstallMessage) },
                )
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
        GkiAction.Install -> stringResource(R.string.gki_direct_install, version, gki.offer?.info?.rom.orEmpty())
        GkiAction.Update -> stringResource(R.string.gki_direct_update, gki.runningVersion, version)
        GkiAction.Reinstall -> stringResource(R.string.gki_direct_reinstall, version)
        GkiAction.Downgrade -> stringResource(R.string.gki_direct_downgrade, gki.runningVersion, version)
        null -> return when {
            gki.rebootPending -> stringResource(R.string.gki_reboot_pending)
            gki.checking -> stringResource(R.string.gki_checking)
            else -> gki.problem?.let { stringResource(it.messageRes()) }.orEmpty()
        }
    }
    val newer = gki.newerVersion ?: return action
    return action + "\n" + stringResource(R.string.gki_newer_needs_app, newer)
}
