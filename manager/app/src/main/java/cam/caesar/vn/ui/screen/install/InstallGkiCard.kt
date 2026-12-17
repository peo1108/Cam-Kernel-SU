package cam.caesar.vn.ui.screen.install

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cam.caesar.vn.R
import cam.caesar.vn.gki.GkiChoices
import cam.caesar.vn.ui.component.dialog.rememberConfirmDialog
import cam.caesar.vn.ui.component.glass.GlassCard
import cam.caesar.vn.ui.component.miuix.WarningCard
import top.yukonga.miuix.kmp.basic.BasicComponent

/**
 * Root type on the Y700 Gen5 and Y900: install Cam's GKI kernel over the LKM, update it, or go back to the
 * LKM (gki/, docs/superpowers/specs/2026-12-17-gki-manager-install-design.md).
 */
@Composable
internal fun GkiCard(
    gki: GkiChoices,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
) {
    val installDialog = rememberConfirmDialog(onConfirm = onInstall)
    val uninstallDialog = rememberConfirmDialog(onConfirm = onUninstall)
    val installTitle = stringResource(R.string.gki_install_confirm)
    val installMessage = stringResource(R.string.gki_install_confirm_message)
    val uninstallTitle = stringResource(R.string.gki_uninstall_confirm)
    val uninstallMessage = stringResource(R.string.gki_uninstall_summary)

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
                gki.runningGki -> stringResource(R.string.gki_runtime_gki)
                else -> stringResource(R.string.gki_runtime_lkm)
            },
        )
        val offer = gki.offer
        if (gki.canInstall && offer != null) {
            BasicComponent(
                title = stringResource(R.string.gki_install),
                summary = stringResource(R.string.gki_install_summary, offer.info.camVersion, offer.info.rom),
                onClick = { installDialog.showConfirm(installTitle, installMessage) },
            )
        }
        if (gki.canUpdate && offer != null) {
            BasicComponent(
                title = stringResource(R.string.gki_update),
                summary = stringResource(R.string.gki_update_summary, offer.info.camVersion, offer.info.rom),
                onClick = { installDialog.showConfirm(installTitle, installMessage) },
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
