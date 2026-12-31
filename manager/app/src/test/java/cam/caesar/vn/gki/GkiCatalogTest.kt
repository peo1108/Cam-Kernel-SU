package cam.caesar.vn.gki

import cam.caesar.vn.R
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GkiCatalogTest {

    private fun asset(name: String, digest: String? = null) = JSONObject().apply {
        put("name", name)
        put("size", 1000)
        put("browser_download_url", "https://caesarvn.xyz/dl/x/$name")
        if (digest != null) put("digest", digest)
    }

    private fun gki(target: String, version: Long) = arrayOf(
        asset("gki-$target-$version.Image.xz", digest = "sha256:AB12"),
        asset("gki-$target-$version.json"),
    )

    private fun fixed(target: String, version: Long) = arrayOf(
        asset("gkifix-$target-$version.Image.xz", digest = "sha256:CD34"),
        asset("gkifix-$target-$version.json"),
    )

    private fun release(tag: String, vararg assets: JSONObject, prerelease: Boolean = false, draft: Boolean = false) =
        JSONObject().apply {
            put("tag_name", tag)
            put("draft", draft)
            put("prerelease", prerelease)
            put("assets", JSONArray(assets.toList()))
        }

    private fun list(vararg releases: JSONObject) = JSONArray(releases.toList()).toString()

    private val release088 = "6.12.30-android16-5-g1750f757fabe-ab13938768-4k"
    private val device = GkiDevice(
        model = "TB323FU",
        displayId = "TB323FU_CN_OPEN_USER_Q00020.0_A16_ZUXOS_2.0.12.088_ST_260610",
        release = release088,
    )
    private val info = GkiKernelInfo("y700g5-088", "TB323FU", "2.0.12.088", release088, 33390, "abc", "ef")

    @Test
    fun pairsImageAndJson() {
        val builds = parseGkiBuilds(list(release("cam-v1.2.8", asset("Cam_1.2.8_33390-release.apk"), *gki("y700g5-088", 33390))))
        assertEquals(1, builds.size)
        val b = builds[0]
        assertEquals("y700g5-088", b.target)
        assertEquals(33390L, b.camVersion)
        assertEquals("gki-y700g5-088-33390.Image.xz", b.imageName)
        assertEquals("ab12", b.imageSha256)
        assertEquals("https://caesarvn.xyz/dl/x/gki-y700g5-088-33390.json", b.infoUrl)
    }

    @Test
    fun bothVariantsOfARelease() {
        val builds = parseGkiBuilds(list(release("cam-v1.2.8", *gki("y700g5-088", 33430), *fixed("y700g5-088", 33430))))
        assertEquals(2, builds.size)
        val b = builds.single { it.variant == GkiVariant.Fixed }
        assertEquals("y700g5-088", b.target)
        assertEquals("gkifix-y700g5-088-33430.json", b.infoName)
        assertEquals("cd34", b.imageSha256)
        assertEquals("gki-y700g5-088-33430.Image.xz", builds.single { it.variant == GkiVariant.Standard }.imageName)
    }

    @Test
    fun oldNamePatternDoesNotSeeFixedFiles() {
        // Managers up to 1.2.7 look for this; a fixed kernel must not reach them as a plain one
        val old = Regex("""^gki-(.+)-(\d+)\.Image\.xz$""")
        assertNull(old.find("gkifix-y700g5-088-33430.Image.xz"))
        for (v in GkiVariant.entries) assertEquals(v == GkiVariant.Standard, "${v.prefix}-".startsWith("gki-"))
    }

    @Test
    fun skipsReleaseWithoutJson() {
        val builds = parseGkiBuilds(list(release("cam-v1.2.8", asset("gki-y700g5-088-33390.Image.xz"))))
        assertTrue(builds.isEmpty())
    }

    @Test
    fun ignoresPrereleasesUnlessAsked() {
        val json = list(release("cam-v1.2.8-beta.1", *gki("y700g5-088", 33390), prerelease = true))
        assertTrue(parseGkiBuilds(json).isEmpty())
        assertEquals(1, parseGkiBuilds(json, includePrereleases = true).size)
    }

    @Test
    fun ignoresOtherTagsAndDrafts() {
        val json = list(
            release("v3.0.0", *gki("y700g5-088", 33390)),
            release("cam-v1.2.9", *gki("y700g5-088", 33400), draft = true),
        )
        assertTrue(parseGkiBuilds(json).isEmpty())
    }

    @Test
    fun prefersManagerVersion() {
        val builds = parseGkiBuilds(list(
            release("cam-v1.2.7", *gki("y700g5-088", 33380)),
            release("cam-v1.2.8", *gki("y700g5-088", 33390)),
        ))
        assertEquals(33390L, pickPerTarget(builds, 33390).single().camVersion)
    }

    @Test
    fun fallsBackToNewestNotAboveManager() {
        val builds = parseGkiBuilds(list(
            release("cam-v1.2.6", *gki("y700g5-088", 33370)),
            release("cam-v1.2.7", *gki("y700g5-088", 33380)),
            release("cam-v1.2.9", *gki("y700g5-088", 33400)),
        ))
        assertEquals(33380L, pickPerTarget(builds, 33390).single().camVersion)
        assertTrue(pickPerTarget(builds, 33360).isEmpty())
    }

    @Test
    fun onePerTarget() {
        val builds = parseGkiBuilds(list(release("cam-v1.2.8", *gki("y700g5-088", 33390), *gki("y700g5-043", 33390))))
        assertEquals(setOf("y700g5-088", "y700g5-043"), pickPerTarget(builds, 33390).map { it.target }.toSet())
    }

    @Test
    fun readsInfoJson() {
        val json = """{"target": "y700g5-088", "model": "TB323FU", "rom": "2.0.12.088",
            "release": "$release088", "version": "Linux version ...", "cam_version": 33390,
            "source_id": "abc", "kernel_sha256": "cd", "stock_boot_sha256": "ef"}"""
        assertEquals(info, parseGkiKernelInfo(json))
        val shared = json.replace("\"cam_version\"", "\"stock_kernel_sha256\": \"c77d\", \"cam_version\"")
        assertEquals("c77d", parseGkiKernelInfo(shared)?.stockKernelSha256)
        assertNull(parseGkiKernelInfo("""{"target": "y700g5-088"}"""))
        assertTrue(parseGkiKernelInfo(json.replace("\"cam_version\"", "\"beta\": true, \"cam_version\""))!!.beta)
    }

    @Test
    fun matchesDevice() {
        assertTrue(info.matches(device))
    }

    @Test
    fun noMatchOnOtherRom() {
        assertFalse(info.matches(device.copy(displayId = "TB323FU_CN_OPEN_USER_Q00020.0_A16_ZUXOS_2.0.11.043_ST_260205")))
        assertFalse(info.matches(device.copy(displayId = "TB323FU_ZUXOS_2.0.12.0880_ST")))
    }

    @Test
    fun noMatchOnOtherRelease() {
        assertFalse(info.matches(device.copy(release = "6.12.38-android16-5-gdeadbeef-ab14000000-4k")))
        assertFalse(info.matches(device.copy(model = "TB322FC")))
    }

    private fun build(version: Long, beta: Boolean = false, target: String = "y700g5-088") = GkiBuild(
        target, version, "gki-$target-$version.Image.xz", "u", 1, null, "gki-$target-$version.json", "i", beta,
    )

    private fun lookup(vararg builds: GkiBuild, manager: Long = 33400, beta: Boolean = false) = lookupGki(
        builds.toList(), manager, beta,
        infoOf = { info.copy(target = it.target, camVersion = it.camVersion, rom = if (it.target == "y700g5-088") "2.0.12.088" else "2.0.11.043") },
        fits = { it.matches(device) },
    )

    @Test
    fun lookupOffersThisRomsKernel() {
        val r = lookup(build(33400, target = "y700g5-043"), build(33397), build(33400))
        assertEquals(33400L, r.offer?.info?.camVersion)
        assertEquals("y700g5-088", r.offer?.info?.target)
        assertNull(r.problem)
        assertNull(r.newerVersion)
    }

    @Test
    fun lookupSaysWhenOnlyBetaHasOne() {
        val r = lookup(build(33397, beta = true), build(33400, beta = true))
        assertNull(r.offer)
        assertEquals(GkiProblem.BetaOnly, r.problem)
        assertEquals(33400L, lookup(build(33400, beta = true), beta = true).offer?.info?.camVersion)
    }

    @Test
    fun lookupPointsAtANewerManager() {
        val older = lookup(build(33397), build(33400), manager = 33398)
        assertEquals(33397L, older.offer?.info?.camVersion)
        assertEquals(33400L, older.newerVersion)
        val none = lookup(build(33400), manager = 33398)
        assertNull(none.offer)
        assertEquals(GkiProblem.UpdateApp, none.problem)
        assertEquals(33400L, none.newerVersion)
    }

    @Test
    fun lookupForAnotherRomOrAnEmptyFeed() {
        assertEquals(GkiProblem.NotForRom, lookup(build(33400, target = "y700g5-043")).problem)
        // an account that cannot see the release with the kernels yet is not told its ROM is the reason
        assertEquals(GkiProblem.NoneOpen, lookup().problem)
    }

    @Test
    fun unreadableInfoIsNotBlamedOnTheRom() {
        val r = lookupGki(listOf(build(33400)), 33400, false, infoOf = { null }, fits = { true })
        assertEquals(GkiProblem.FeedFailed, r.problem)
    }

    private fun variantLookup(
        vararg builds: GkiBuild,
        variant: GkiVariant = GkiVariant.Fixed,
        betaUpdates: Boolean = false,
        allowBeta: Boolean = betaUpdates,
        betaKernel: Boolean = true,
    ) = lookupGki(
        builds.toList(), 33430, betaUpdates, variant, allowBeta,
        infoOf = { info.copy(camVersion = it.camVersion, beta = betaKernel && it.variant == GkiVariant.Fixed) },
        fits = { it.matches(device) },
    )

    private fun fixedBuild(version: Long, beta: Boolean = false) = build(version, beta).copy(variant = GkiVariant.Fixed)

    @Test
    fun lookupStaysInItsVariant() {
        val none = variantLookup(build(33430))
        assertNull(none.offer)
        assertEquals(GkiProblem.NoFixed, none.problem)
        val both = arrayOf(fixedBuild(33430), build(33427))
        assertEquals(33427L, variantLookup(*both, variant = GkiVariant.Standard).offer?.info?.camVersion)
        assertEquals(GkiVariant.Fixed, variantLookup(*both, allowBeta = true).offer?.build?.variant)
        // a newer kernel of the other variant is no reason to update the app
        assertNull(variantLookup(fixedBuild(33433), build(33430), variant = GkiVariant.Standard).newerVersion)
        assertEquals(GkiProblem.NoneOpen, variantLookup().problem)
    }

    @Test
    fun betaFixedNeedsBetaUpdates() {
        val hidden = variantLookup(fixedBuild(33430))
        assertNull(hidden.offer)
        assertEquals(GkiProblem.BetaOnly, hidden.problem)
        // beta updates on, or it runs already
        assertEquals(33430L, variantLookup(fixedBuild(33430), betaUpdates = true).offer?.info?.camVersion)
        assertEquals(33430L, variantLookup(fixedBuild(33430), allowBeta = true).offer?.info?.camVersion)
        // open to everybody
        assertEquals(33430L, variantLookup(fixedBuild(33430), betaKernel = false).offer?.info?.camVersion)
        // a beta release stays one, whatever runs
        assertEquals(GkiProblem.BetaOnly, variantLookup(fixedBuild(33430, beta = true), allowBeta = true).problem)
    }

    /** ZUXOS 2.0.12.043: not in targets.json, with the stock kernel of 088 (report RN7P6QU). */
    private val otherRom = device.copy(displayId = "TB323FU_CN_OPEN_USER_Q00020.0_A16_ZUXOS_2.0.12.043_ST_260515")

    @Test
    fun anotherRomWithTheSameKernelTakesIt() {
        val shared = info.copy(stockKernelSha256 = "c77d")
        assertFalse(shared.matches(otherRom))
        assertTrue(shared.sharesKernelWith(otherRom))
        // releases up to 1.2.7 do not name the stock kernel, so camd could not check it
        assertFalse(info.sharesKernelWith(otherRom))
        assertFalse(shared.sharesKernelWith(otherRom.copy(model = "TB322FC")))
        assertFalse(shared.sharesKernelWith(otherRom.copy(release = "6.12.38-android16-5-gdeadbeef-ab14000000-4k")))
    }

    @Test
    fun thisRomsKernelComesBeforeASharedOne() {
        val builds = listOf(build(33400, target = "y700g5-043"), build(33400))
        fun find(device: GkiDevice) = lookupGki(
            builds, 33400, false,
            infoOf = {
                info.copy(target = it.target, rom = if (it.target == "y700g5-088") "2.0.12.088" else "2.0.11.043", stockKernelSha256 = "c77d")
            },
            sharesKernel = { it.sharesKernelWith(device) },
            fits = { it.matches(device) },
        )
        assertEquals("y700g5-088", find(device).offer?.info?.target)
        assertEquals("y700g5-043", find(otherRom).offer?.info?.target)
        assertEquals(GkiProblem.NotForRom, find(otherRom.copy(model = "TB322FC")).problem)
    }

    @Test
    fun romComesFromTheDisplayId() {
        assertEquals("2.0.12.088", device.rom)
        assertEquals("2.0.12.043", otherRom.rom)
        assertEquals("BQ2A.250831.001", device.copy(displayId = "BQ2A.250831.001").rom)
    }

    @Test
    fun readsTheKernelOfABootImage() {
        val kernel = ByteArray(5000) { it.toByte() }
        val image = ByteArray(16384)
        "ANDROID!".toByteArray().copyInto(image)
        image[8] = (kernel.size and 0xff).toByte()
        image[9] = (kernel.size shr 8).toByte()
        image[40] = 4
        kernel.copyInto(image, 4096)
        val file = java.io.File.createTempFile("boot", ".img")
        try {
            file.writeBytes(image)
            val want = java.security.MessageDigest.getInstance("SHA-256").digest(kernel).joinToString("") { "%02x".format(it) }
            assertEquals(want, bootKernelSha256(file))
            file.writeBytes(image.copyOf(6000))
            assertNull(bootKernelSha256(file))
            file.writeBytes(ByteArray(10))
            assertNull(bootKernelSha256(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun betaFlagComesFromTheRelease() {
        val json = list(
            release("cam-v1.2.8-beta.1", *gki("y700g5-088", 33400), prerelease = true),
            release("cam-v1.2.7", *gki("y700g5-088", 33390)),
        )
        assertEquals(
            mapOf(33400L to true, 33390L to false),
            parseGkiBuilds(json, includePrereleases = true).associate { it.camVersion to it.prerelease },
        )
    }

    @Test
    fun onlyTheY700Gen5IsToldOfStutterFixes() {
        assertEquals(R.string.gki_variant_fixed_summary_stutter, GkiVariant.Fixed.summaryRes("TB323FU"))
        for (model in GKI_MODELS - "TB323FU") {
            assertEquals(R.string.gki_variant_fixed_summary, GkiVariant.Fixed.summaryRes(model))
        }
        assertEquals(R.string.gki_variant_standard_summary, GkiVariant.Standard.summaryRes("TB323FU"))
    }

    @Test
    fun modelsAreTheOnesWithTargets() {
        val targets = JSONObject(java.io.File("../../gki/targets.json").readText()).getJSONArray("targets")
        assertEquals((0 until targets.length()).map { targets.getJSONObject(it).getString("model") }.toSet(), GKI_MODELS)
    }
}
