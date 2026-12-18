package cam.caesar.vn.gki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GkiStatusTest {

    private val lkmStatus = """
        {
          "lkm": true,
          "version": 33391,
          "release": "6.12.30-android16-5-g1750f757fabe-ab13938768-4k",
          "slot": "_b",
          "stock_backup": false,
          "source_id": "aaaa",
          "installed": null,
          "pending": null,
          "check": null
        }
    """.trimIndent()

    private fun gkiStatus(sourceId: String = "bbbb", check: String = "null", pending: String = "null") = """
        {
          "lkm": false,
          "version": 33391,
          "release": "6.12.30-android16-5-g1750f757fabe-ab13938768-4k",
          "slot": "_b",
          "stock_backup": true,
          "source_id": "$sourceId",
          "installed": {"target": "y700g5-088", "cam_version": 33391, "source_id": "bbbb"},
          "pending": $pending,
          "check": $check
        }
    """.trimIndent()

    private fun offer(sourceId: String) = GkiOffer(
        GkiBuild("y700g5-088", 33391, "gki-y700g5-088-33391.Image.xz", "u", 1, null, "gki-y700g5-088-33391.json", "i"),
        GkiKernelInfo("y700g5-088", "TB323FU", "2.0.12.088", "r", 33391, sourceId, "s"),
    )

    private fun lookup(version: Long, sourceId: String = "bbbb") =
        GkiLookup(offer(sourceId).let { it.copy(info = it.info.copy(camVersion = version)) })

    @Test
    fun parsesCamdStatus() {
        val s = parseGkiStatus(gkiStatus())!!
        assertFalse(s.lkm)
        assertEquals(33391, s.version)
        assertEquals("_b", s.slot)
        assertTrue(s.stockBackup)
        assertEquals(GkiInstalled("y700g5-088", 33391, "bbbb"), s.installed)
        assertFalse(s.pending)
        assertNull(s.check)
    }

    @Test
    fun parsesCheck() {
        val s = parseGkiStatus(
            gkiStatus(check = """{"target": "y700g5-088", "ok": false, "problems": ["Cam runs as an LKM"]}"""),
        )!!
        assertEquals(GkiCheck("y700g5-088", false, listOf("Cam runs as an LKM")), s.check)
    }

    @Test
    fun badStatusIsNull() {
        assertNull(parseGkiStatus("camd: unknown command"))
        assertNull(parseGkiStatus("{}"))
    }

    @Test
    fun lkmWithOfferCanInstall() {
        val c = gkiChoices(parseGkiStatus(lkmStatus), offer("bbbb"))
        assertFalse(c.runningGki)
        assertTrue(c.canInstall)
        assertFalse(c.canUpdate)
        assertFalse(c.canUninstall)
    }

    @Test
    fun lkmWithoutOfferOffersNothing() {
        val c = gkiChoices(parseGkiStatus(lkmStatus), null)
        assertFalse(c.canInstall || c.canUpdate || c.canUninstall)
    }

    @Test
    fun gkiOffersUpdateOnlyForAnotherBuild() {
        val s = parseGkiStatus(gkiStatus(sourceId = "bbbb"))
        assertFalse(gkiChoices(s, offer("bbbb")).canUpdate)
        assertTrue(gkiChoices(s, offer("cccc")).canUpdate)
        assertFalse(gkiChoices(s, offer("cccc")).canInstall)
        assertTrue(gkiChoices(s, null).canUninstall)
    }

    @Test
    fun pendingWaitsForReboot() {
        val pending = """{"target": "y700g5-088"}"""
        val lkmPending = lkmStatus.replace("\"pending\": null", "\"pending\": $pending")
            .replace("\"stock_backup\": false", "\"stock_backup\": true")
        val c = gkiChoices(parseGkiStatus(lkmPending), offer("bbbb"))
        assertTrue(c.rebootPending)
        assertFalse(c.canInstall)
        // written but not booted: going back is still offered
        assertTrue(c.canUninstall)
    }

    @Test
    fun failedCheckIsShown() {
        val s = parseGkiStatus(gkiStatus(check = """{"target": "y700g5-088", "ok": false, "problems": ["x"]}"""))
        assertEquals(listOf("x"), gkiChoices(s, null).checkFailed?.problems)
        val ok = parseGkiStatus(gkiStatus(check = """{"target": "y700g5-088", "ok": true, "problems": []}"""))
        assertNull(gkiChoices(ok, null).checkFailed)
    }

    @Test
    fun sameSourcesStillUpdateByVersion() {
        // 33397 -> 33400 had the same kernel sources: Home stays quiet, Install offers it
        val c = gkiInstallChoices(parseGkiStatus(gkiStatus())!!, lookup(33400))
        assertEquals(GkiAction.Update, c.directAction)
        assertFalse(c.canUpdate)
        assertEquals(33391, c.runningVersion)
    }

    @Test
    fun directActionFollowsTheVersion() {
        val gki = parseGkiStatus(gkiStatus())!!
        assertEquals(GkiAction.Reinstall, gkiInstallChoices(gki, lookup(33391)).directAction)
        assertEquals(GkiAction.Downgrade, gkiInstallChoices(gki, lookup(33380)).directAction)
        assertEquals(GkiAction.Install, gkiInstallChoices(parseGkiStatus(lkmStatus)!!, lookup(33380)).directAction)
    }

    @Test
    fun nothingToWriteSaysWhy() {
        val gki = parseGkiStatus(gkiStatus())!!
        val beta = gkiInstallChoices(gki, GkiLookup(null, GkiProblem.BetaOnly))
        assertNull(beta.directAction)
        assertEquals(GkiProblem.BetaOnly, beta.problem)
        assertFalse(beta.checking)
        assertTrue(gkiInstallChoices(gki, null).checking)
    }

    @Test
    fun gkiWithoutStockCopyCannotBeWrittenOver() {
        // a boot image from the PC written with fastboot: camd would refuse
        val s = parseGkiStatus(gkiStatus().replace("\"stock_backup\": true", "\"stock_backup\": false"))!!
        val c = gkiInstallChoices(s, lookup(33400))
        assertNull(c.directAction)
        assertEquals(GkiProblem.NoStockBoot, c.problem)
    }

    @Test
    fun pendingHasNoDirectAction() {
        val s = parseGkiStatus(gkiStatus(pending = """{"target": "y700g5-088"}"""))!!
        assertNull(gkiInstallChoices(s, lookup(33400)).directAction)
    }

    @Test
    fun gkiSideShownOnKnownModelsOrWhenInstalled() {
        val lkm = gkiInstallChoices(parseGkiStatus(lkmStatus)!!, GkiLookup(null, GkiProblem.NotForRom))
        assertTrue(lkm.shown("TB323FU"))
        assertFalse(lkm.shown("Pixel 9"))
        assertFalse(lkm.opensOnGki())
        val gki = gkiInstallChoices(parseGkiStatus(gkiStatus())!!, GkiLookup(null, GkiProblem.NotLinked))
        assertTrue(gki.shown("Pixel 9"))
        assertTrue(gki.opensOnGki())
    }

    @Test
    fun noStatusOffersNothing() {
        val c = gkiChoices(null, offer("bbbb"))
        assertFalse(c.canInstall || c.canUpdate || c.canUninstall)
    }
}
