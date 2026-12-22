package cam.caesar.vn.gki

import androidx.annotation.StringRes
import cam.caesar.vn.R

/** [GkiProblem.NotForRom] takes the ROM and the kernel release of the device as arguments. */
@StringRes
fun GkiProblem.messageRes(): Int = when (this) {
    GkiProblem.NotLinked -> R.string.gki_problem_not_linked
    GkiProblem.Offline -> R.string.gki_problem_offline
    GkiProblem.FeedFailed -> R.string.gki_problem_feed
    GkiProblem.NoneOpen -> R.string.gki_problem_none_open
    GkiProblem.BetaOnly -> R.string.gki_problem_beta_only
    GkiProblem.UpdateApp -> R.string.gki_problem_update_app
    GkiProblem.NoFixed -> R.string.gki_problem_no_fixed
    GkiProblem.NotForRom -> R.string.gki_problem_rom
    GkiProblem.NoStockBoot -> R.string.gki_problem_no_stock
}
