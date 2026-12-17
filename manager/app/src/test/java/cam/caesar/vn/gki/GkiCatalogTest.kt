package cam.caesar.vn.gki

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
    private val info = GkiKernelInfo("y700g5-088", "TB323FU", "2.0.12.088", release088, 33390, "abc")

    @Test
    fun pairsImageAndJson() {
        val builds = parseGkiBuilds(list(release("cam-v1.2.8", asset("Cam_1.2.8_33390-release.apk"), *gki("y700g5-088", 33390))))
        assertEquals(1, builds.size)
        val b = builds[0]
        assertEquals("y700g5-088", b.target)
        assertEquals(33390L, b.ksuVersion)
        assertEquals("gki-y700g5-088-33390.Image.xz", b.imageName)
        assertEquals("ab12", b.imageSha256)
        assertEquals("https://caesarvn.xyz/dl/x/gki-y700g5-088-33390.json", b.infoUrl)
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
        assertEquals(33390L, pickPerTarget(builds, 33390).single().ksuVersion)
    }

    @Test
    fun fallsBackToNewestNotAboveManager() {
        val builds = parseGkiBuilds(list(
            release("cam-v1.2.6", *gki("y700g5-088", 33370)),
            release("cam-v1.2.7", *gki("y700g5-088", 33380)),
            release("cam-v1.2.9", *gki("y700g5-088", 33400)),
        ))
        assertEquals(33380L, pickPerTarget(builds, 33390).single().ksuVersion)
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
            "release": "$release088", "version": "Linux version ...", "ksu_version": 33390,
            "source_id": "abc", "kernel_sha256": "cd", "stock_boot_sha256": "ef"}"""
        assertEquals(info, parseGkiKernelInfo(json))
        assertNull(parseGkiKernelInfo("""{"target": "y700g5-088"}"""))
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
}
