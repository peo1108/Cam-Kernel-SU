package cam.caesar.vn.ui.screen.home

import cam.caesar.vn.KernelVersion
import cam.caesar.vn.gki.GkiBuild
import cam.caesar.vn.gki.GkiCheck
import cam.caesar.vn.gki.GkiChoices
import cam.caesar.vn.gki.GkiKernelInfo
import cam.caesar.vn.gki.GkiOffer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GkiHomeStateTest {

    private fun state(lkmMode: Boolean, gki: GkiChoices?) = HomeUiState(
        kernelVersion = KernelVersion(6, 12, 30),
        camVersion = 33391,
        managerUAPIVersion = 6,
        kernelUAPIVersion = 6,
        lkmMode = lkmMode,
        isLkmBundled = lkmMode,
        isManager = true,
        isManagerPrBuild = false,
        isKernelPrBuild = false,
        requiresNewKernel = false,
        requiresNewManager = false,
        isRootAvailable = true,
        isSafeMode = false,
        isLateLoadMode = false,
        checkUpdateEnabled = true,
        currentManagerVersionCode = 33391,
        systemInfo = SystemInfo("", "", "", "", "Enforcing", 2),
        gki = gki,
    )

    private val offer = GkiOffer(
        GkiBuild("y700g5-088", 33391, "gki-y700g5-088-33391.Image.xz", "u", 1, null, "gki-y700g5-088-33391.json", "i"),
        GkiKernelInfo("y700g5-088", "TB323FU", "2.0.12.088", "r", 33391, "new", "s"),
    )

    private fun choices(
        runningGki: Boolean = true,
        canUpdate: Boolean = false,
        canUninstall: Boolean = true,
        check: GkiCheck? = null,
    ) = GkiChoices(runningGki, offer, !runningGki, canUpdate, canUninstall, false, check)

    @Test
    fun camGkiHidesTheForeignKernelWarning() {
        assertFalse(state(lkmMode = false, gki = choices()).showGkiWarning)
    }

    @Test
    fun otherBuiltInKernelsKeepTheWarning() {
        assertTrue(state(lkmMode = false, gki = null).showGkiWarning)
        assertTrue(state(lkmMode = false, gki = choices(canUninstall = false)).showGkiWarning)
    }

    @Test
    fun gkiUpdateCard() {
        assertTrue(state(lkmMode = false, gki = choices(canUpdate = true)).showGkiUpdate)
        assertFalse(state(lkmMode = false, gki = choices()).showGkiUpdate)
        assertFalse(state(lkmMode = true, gki = null).showGkiUpdate)
    }

    @Test
    fun failedCheckCard() {
        val failed = GkiCheck("y700g5-088", false, listOf("Cam runs as an LKM"))
        assertTrue(state(lkmMode = true, gki = choices(runningGki = false, check = failed)).showGkiCheckFailed)
        assertFalse(state(lkmMode = false, gki = choices()).showGkiCheckFailed)
    }
}
