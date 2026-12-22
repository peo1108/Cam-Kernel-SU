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
    fun oldStatusIsStandard() {
        val s = parseGkiStatus(gkiStatus())!!
        assertEquals(GkiVariant.Standard, s.variant)
        assertEquals(GkiVariant.Standard, s.installed?.variant)
        assertEquals(GkiVariant.Standard, parseGkiStatus(lkmStatus)!!.variant)
    }

    private val fixedStatus = gkiStatus(sourceId = "bbbb+a1b2c3")
        .replace("\"lkm\": false,", "\"lkm\": false, \"variant\": \"fixed\",")
        .replace("\"source_id\": \"bbbb\"}", "\"source_id\": \"bbbb+a1b2c3\", \"variant\": \"fixed\"}")

    private fun GkiLookup.fixed() = copy(offer = offer?.copy(build = offer.build.copy(variant = GkiVariant.Fixed)))

    @Test
    fun parsesTheVariant() {
        val s = parseGkiStatus(fixedStatus)!!
        assertEquals(GkiVariant.Fixed, s.variant)
        assertEquals(GkiVariant.Fixed, s.installed?.variant)
        assertEquals(RootInstall(true, 33391, variant = GkiVariant.Fixed), s.gkiInstall())
        // written over a plain GKI, not booted yet: the row is about the one that was written
        val pending = s.copy(variant = GkiVariant.Standard, pending = true)
        assertEquals(RootInstall(true, 33391, RootNote.RebootPending, GkiVariant.Fixed), pending.gkiInstall())
    }

    @Test
    fun homeOffersOnlyTheRunningVariant() {
        val s = parseGkiStatus(fixedStatus)!!
        assertFalse(gkiChoices(s, offer("cccc")).canUpdate)
        assertTrue(gkiChoices(s, lookup(33400, "cccc+a1b2c3").fixed().offer).canUpdate)
        assertFalse(gkiChoices(parseGkiStatus(gkiStatus()), lookup(33400, "cccc+a1b2c3").fixed().offer).canUpdate)
    }

    @Test
    fun otherVariantIsASwitch() {
        val fixed = parseGkiStatus(fixedStatus)!!
        val plain = parseGkiStatus(gkiStatus())!!
        for (version in listOf(33380L, 33391L, 33400L)) {
            assertEquals(GkiAction.Switch, gkiInstallChoices(fixed, lookup(version)).directAction)
            assertEquals(GkiAction.Switch, gkiInstallChoices(plain, lookup(version).fixed()).directAction)
        }
        assertEquals(GkiAction.Update, gkiInstallChoices(fixed, lookup(33400).fixed()).directAction)
        assertEquals(GkiAction.Install, gkiInstallChoices(parseGkiStatus(lkmStatus)!!, lookup(33400).fixed()).directAction)
    }

    @Test
    fun reportSaysWhichKernelRuns() {
        assertEquals("GKI fixed", parseGkiStatus(fixedStatus)!!.reportName())
        assertEquals("GKI standard", parseGkiStatus(fixedStatus)!!.copy(variant = GkiVariant.Standard).reportName())
        assertEquals("LKM", parseGkiStatus(lkmStatus)!!.reportName())
        assertEquals("Cam not in the kernel", parseGkiStatus(fixedStatus)!!.copy(version = 0).reportName())
    }

    @Test
    fun variantsShownWhenOfferedOrRunning() {
        val plain = parseGkiStatus(gkiStatus())!!
        val none = mapOf(GkiVariant.Standard to lookup(33391), GkiVariant.Fixed to GkiLookup(null, GkiProblem.NoFixed))
        assertFalse(showsVariants(plain, emptyMap()))
        assertFalse(showsVariants(plain, none))
        assertTrue(showsVariants(plain, none + (GkiVariant.Fixed to lookup(33391).fixed())))
        // the way back to the plain one stays, whatever the feed says
        assertTrue(showsVariants(parseGkiStatus(fixedStatus)!!, none))
        assertTrue(showsVariants(parseGkiStatus(fixedStatus)!!.copy(variant = GkiVariant.Standard, pending = true), none))
        assertTrue(showsVariants(parseGkiStatus(lkmStatus)!!, mapOf(GkiVariant.Fixed to lookup(33391).fixed())))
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

    private fun withLkm(initBootLkm: String, stable: Boolean, status: String = gkiStatus()) =
        status.trimEnd().removeSuffix("}") +
            """, "boots": 2, "stable": $stable, "init_boot_lkm": $initBootLkm, "block_modules": "vr,mkp"}"""

    @Test
    fun lkmCanGoOnceTheGkiIsStable() {
        val c = gkiChoices(parseGkiStatus(withLkm("true", stable = true)), null)
        assertTrue(c.canRemoveLkm)
        assertFalse(c.lkmRemoved)
        assertEquals("vr,mkp", c.blockModules)
        assertFalse(gkiChoices(parseGkiStatus(withLkm("true", stable = false)), null).canRemoveLkm)
        // the LKM itself runs, or another kernel waits for its first boot
        assertFalse(gkiChoices(parseGkiStatus(withLkm("true", stable = true, status = lkmStatus)), null).canRemoveLkm)
        val pending = gkiStatus(pending = """{"target": "y700g5-088"}""")
        assertFalse(gkiChoices(parseGkiStatus(withLkm("true", stable = true, status = pending)), null).canRemoveLkm)
    }

    @Test
    fun lkmStaysOnARomWhoseInitBootIsNotKnown() {
        fun known(value: Boolean) = withLkm("true", stable = true).removeSuffix("}") + """, "init_boot_known": $value}"""
        assertTrue(gkiChoices(parseGkiStatus(known(true)), null).canRemoveLkm)
        assertFalse(gkiChoices(parseGkiStatus(known(false)), null).canRemoveLkm)
    }

    @Test
    fun removedLkmIsKnownFromInitBoot() {
        val c = gkiChoices(parseGkiStatus(withLkm("false", stable = true)), null)
        assertFalse(c.canRemoveLkm)
        assertTrue(c.lkmRemoved)
        assertTrue(c.canUninstall)
        // unreadable, or a camd that does not say: claim nothing
        for (s in listOf(withLkm("null", stable = true), gkiStatus())) {
            val unknown = gkiChoices(parseGkiStatus(s), null)
            assertFalse(unknown.canRemoveLkm || unknown.lkmRemoved)
        }
    }

    private fun status(
        lkm: Boolean,
        initBootLkm: Boolean? = true,
        lkmVersion: Long? = 33400,
        bootIsStock: Boolean? = lkm,
        installed: Long? = if (lkm) null else 33400,
        pending: Boolean = false,
        checkOk: Boolean? = null,
    ) = GkiStatus(
        lkm, 33400, "r", "_b", true, "bbbb", installed?.let { GkiInstalled("y700g5-088", it, "bbbb") }, pending,
        checkOk?.let { GkiCheck("y700g5-088", it, emptyList()) },
        initBootLkm = initBootLkm, initBootLkmVersion = lkmVersion, bootIsStock = bootIsStock,
    )

    @Test
    fun rootTypesSayWhatIsInstalled() {
        val no = RootInstall(false)
        fun check(s: GkiStatus, lkm: RootInstall?, gki: RootInstall) {
            val c = gkiChoices(s, null)
            assertEquals(lkm, c.lkmInstall)
            assertEquals(gki, c.gkiInstall)
        }
        check(status(lkm = true), RootInstall(true, 33400), no)
        check(status(lkm = false), RootInstall(true, 33400, RootNote.Standby), RootInstall(true, 33400))
        // an LKM from before its version was written
        check(status(lkm = false, lkmVersion = null), RootInstall(true, null, RootNote.Standby), RootInstall(true, 33400))
        check(status(lkm = false, initBootLkm = false, lkmVersion = null), no, RootInstall(true, 33400))
        check(status(lkm = false, initBootLkm = null), null, RootInstall(true, 33400))
    }

    @Test
    fun rootTypesSayWhatWaitsForAReboot() {
        val next = RootInstall(true, 33406, RootNote.RebootPending)
        val fromLkm = status(lkm = true, bootIsStock = false, installed = 33406, pending = true)
        assertEquals(next, fromLkm.gkiInstall())
        assertEquals(RootInstall(true, 33400), fromLkm.lkmInstall())
        assertEquals(next, status(lkm = false, installed = 33406, pending = true).gkiInstall())
        // uninstalled, still running
        val removed = status(lkm = false, bootIsStock = true, installed = null)
        assertEquals(RootInstall(true, 33400, RootNote.Removed), removed.gkiInstall())
        assertEquals(RootInstall(true, 33400, RootNote.RebootPending), removed.lkmInstall())
        // written, but the LKM came up; then the stock boot was flashed from a PC
        val failed = status(lkm = true, bootIsStock = false, installed = 33406, checkOk = false)
        assertEquals(RootInstall(true, 33406, RootNote.DidNotBoot), failed.gkiInstall())
        assertEquals(RootInstall(false), failed.copy(bootIsStock = true).gkiInstall())
        // going back to the stock boot is offered while the GKI that did not boot is in it
        assertTrue(gkiChoices(failed, null).canUninstall)
        assertFalse(gkiChoices(failed.copy(bootIsStock = true), null).canUninstall)
        assertFalse(gkiChoices(failed.copy(stockBackup = false), null).canUninstall)
    }

    @Test
    fun parsesWhatIsInInitBootAndBoot() {
        val s = parseGkiStatus(
            gkiStatus().trimEnd().removeSuffix("}") +
                """, "init_boot_lkm": true, "init_boot_lkm_version": 33406, "boot_is_stock": false}""",
        )!!
        assertEquals(33406L, s.initBootLkmVersion)
        assertEquals(false, s.bootIsStock)
        val old = parseGkiStatus(gkiStatus())!!
        assertNull(old.initBootLkmVersion)
        assertNull(old.bootIsStock)
    }

    @Test
    fun noStatusOffersNothing() {
        val c = gkiChoices(null, offer("bbbb"))
        assertFalse(c.canInstall || c.canUpdate || c.canUninstall)
    }
}
