package cam.caesar.vn.gki

import androidx.annotation.StringRes
import cam.caesar.vn.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/*
 * GKI kernels with Cam built in, published with each cam-v* release for the Y700 Gen4, Gen5 and Wuji and Y900 ROMs in
 * gki/targets.json: gki-<target>-<version>.Image.xz (the kernel) and gki-<target>-<version>.json
 * (what it was built for). The Manager picks the build of its own version (else the newest older
 * one), reads its .json, and offers it when the device, ROM and stock kernel match, or another
 * ROM's when only the ROM differs: camd then checks that the boot partition holds the stock kernel
 * the build started from, byte for byte.
 * camd gki install-kernel does the rest (docs/superpowers/specs/2026-12-17-gki-manager-install-design.md).
 *
 * A release may carry a second kernel for a target, the same one with Google's later fixes:
 * gkifix-<target>-<version>.* (docs/superpowers/specs/2026-12-22-gki-two-variants-design.md).
 */

/**
 * Which of a release's two kernels. [wire]: "variant" in camd's JSON. [prefix]: of the file names;
 * older Managers only look for "gki-", so they never see the fixed one.
 */
enum class GkiVariant(val wire: String, val prefix: String) {
    /** the ROM's kernel with Cam, nothing else changed */
    Standard("standard", "gki"),

    /** with Google's later fixes */
    Fixed("fixed", "gkifix"),
}

/** One target's kernel in one release, from the release feed (UpdateInfo.kt's layout). */
data class GkiBuild(
    val target: String,
    val camVersion: Long,
    val imageName: String,
    val imageUrl: String,
    val imageSize: Long,
    /** lowercase hex from the asset's "sha256:<hex>" digest, or null */
    val imageSha256: String?,
    val infoName: String,
    val infoUrl: String,
    /** from a beta release */
    val prerelease: Boolean = false,
    val variant: GkiVariant = GkiVariant.Standard,
)

/** gki-<target>-<version>.json */
data class GkiKernelInfo(
    val target: String,
    val model: String,
    val rom: String,
    val release: String,
    val camVersion: Long,
    val sourceId: String,
    /** the stock boot partition this kernel goes into */
    val stockBootSha256: String,
    /** the kernel in it, which other ROMs may share; null: from a release that did not say */
    val stockKernelSha256: String? = null,
    /** still on trial, whatever the release is: only for those who take beta updates */
    val beta: Boolean = false,
)

/** ro.product.model of the devices in gki/targets.json: the Install page has a GKI side on these. */
val GKI_MODELS = setOf("TB323FU", "TB522FU", "TB324ZC", "TB322FC")

/** Models whose fixed kernel also has the patches against stutter: the Y900's series for 6.6 does not. */
private val STUTTER_FIX_MODELS = setOf("TB323FU")

/** What the variant is, for the Install page on [model] (Build.MODEL). */
@StringRes
fun GkiVariant.summaryRes(model: String): Int = when {
    this == GkiVariant.Standard -> R.string.gki_variant_standard_summary
    model in STUTTER_FIX_MODELS -> R.string.gki_variant_fixed_summary_stutter
    else -> R.string.gki_variant_fixed_summary
}

/** What the device says: ro.product.model, ro.build.display.id, uname -r. */
data class GkiDevice(val model: String, val displayId: String, val release: String) {
    /** 2.0.12.088 out of TB323FU_CN_OPEN_USER_Q00020.0_A16_ZUXOS_2.0.12.088_ST_260610, else all of it */
    val rom: String get() = displayId.split('_').firstOrNull(ROM_VERSION::matches) ?: displayId
}

private val ROM_VERSION = Regex("""\d+(\.\d+){3}""")
private const val TAG_PREFIX = "cam-v"
private val IMAGE_NAME = Regex("""^(gki|gkifix)-(.+)-(\d+)\.Image\.xz$""")

/** Every target's kernel in published cam-v* releases; pre-releases only with [includePrereleases]. */
fun parseGkiBuilds(json: String, includePrereleases: Boolean = false): List<GkiBuild> = runCatching {
    val releases = JSONArray(json)
    val out = mutableListOf<GkiBuild>()
    for (i in 0 until releases.length()) {
        val release = releases.getJSONObject(i)
        if (!release.optString("tag_name").startsWith(TAG_PREFIX)) continue
        if (release.optBoolean("draft")) continue
        if (release.optBoolean("prerelease") && !includePrereleases) continue
        val assets = release.optJSONArray("assets") ?: continue
        val byName = (0 until assets.length()).map { assets.getJSONObject(it) }.associateBy { it.optString("name") }
        for ((name, asset) in byName) {
            val m = IMAGE_NAME.find(name) ?: continue
            val (prefix, target, version) = m.destructured
            val infoName = "$prefix-$target-$version.json"
            val info = byName[infoName] ?: continue
            out += GkiBuild(
                target = target,
                camVersion = version.toLong(),
                imageName = name,
                imageUrl = asset.getString("browser_download_url"),
                imageSize = asset.optLong("size"),
                imageSha256 = asset.optString("digest").takeIf { it.startsWith("sha256:") }
                    ?.removePrefix("sha256:")?.lowercase(),
                infoName = infoName,
                infoUrl = info.getString("browser_download_url"),
                prerelease = release.optBoolean("prerelease"),
                variant = GkiVariant.entries.first { it.prefix == prefix },
            )
        }
    }
    out.distinctBy { Triple(it.variant, it.target, it.camVersion) }
}.getOrDefault(emptyList())

/**
 * For each target, the build of [managerVersion] (same commit as this Manager and its camd), else
 * the newest older one. Newer kernels than the Manager are never offered.
 */
fun pickPerTarget(builds: List<GkiBuild>, managerVersion: Long): List<GkiBuild> =
    builds.filter { it.camVersion <= managerVersion }
        .groupBy { it.target }
        .map { (_, list) -> list.maxBy { it.camVersion } }

fun parseGkiKernelInfo(json: String): GkiKernelInfo? = runCatching {
    val o = JSONObject(json)
    GkiKernelInfo(
        target = o.getString("target"),
        model = o.getString("model"),
        rom = o.getString("rom"),
        release = o.getString("release"),
        camVersion = o.getLong("cam_version"),
        sourceId = o.getString("source_id"),
        stockBootSha256 = o.getString("stock_boot_sha256"),
        stockKernelSha256 = o.optString("stock_kernel_sha256").takeIf { it.isNotEmpty() },
        beta = o.optBoolean("beta"),
    )
}.getOrNull()

/** Same rule as camd's check_device: model, a ROM part of the display id, the stock kernel. */
fun GkiKernelInfo.matches(device: GkiDevice): Boolean =
    model == device.model &&
        device.displayId.split('_').any { it == rom } &&
        release == device.release

/**
 * Another ROM of the same model with the same stock kernel, going by its name (uname -r carries
 * Google's build number). camd compares the kernel itself before it writes (check_kernel_device).
 */
fun GkiKernelInfo.sharesKernelWith(device: GkiDevice): Boolean =
    stockKernelSha256 != null && model == device.model && release == device.release

/** sha256 of the kernel in a boot image with a v4 header, as camd's gki_pack::kernel; null: not one. */
fun bootKernelSha256(boot: File): String? = runCatching {
    RandomAccessFile(boot, "r").use { file ->
        val header = ByteArray(BOOT_PAGE).also(file::readFully)
        fun u32(at: Int) = (3 downTo 0).fold(0L) { n, i -> (n shl 8) or (header[at + i].toLong() and 0xff) }
        if (String(header, 0, 8, Charsets.US_ASCII) != "ANDROID!" || u32(40) != 4L) return null
        var left = u32(8)
        if (left == 0L || left > file.length() - BOOT_PAGE) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (left > 0) {
            val n = file.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
            if (n < 0) return null
            digest.update(buf, 0, n)
            left -= n
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }
}.getOrNull()

private const val BOOT_PAGE = 4096

/** Why there is no kernel to write. */
enum class GkiProblem {
    NotLinked,
    Offline,
    FeedFailed,

    /** no release this account may install has a GKI kernel (a new one opens to members later) */
    NoneOpen,

    /** only beta releases have one, or it is on trial itself, and beta updates are off */
    BetaOnly,

    /** only kernels newer than this Manager */
    UpdateApp,

    /** the releases only have the standard kernel */
    NoFixed,

    /** none for this device, ROM and stock kernel */
    NotForRom,

    /** another kernel is in boot and no stock copy was kept (written with fastboot, say) */
    NoStockBoot,
}

/** The kernel to offer, or why there is none. */
data class GkiLookup(
    val offer: GkiOffer?,
    val problem: GkiProblem? = null,
    /** the feed has this newer one, for a newer Manager */
    val newerVersion: Long? = null,
)

/**
 * Finds the kernel for which [fits] is true, else one for which [sharesKernel] is (made for
 * another ROM): the one of [managerVersion], else the newest older one. Only kernels of [variant]
 * are looked at. [builds] includes pre-releases; they count only with [includePrereleases], and
 * kernels marked beta only with [allowBetaKernel]; one held back by either is reported as
 * [GkiProblem.BetaOnly]. [infoOf] reads a build's .json.
 */
fun lookupGki(
    builds: List<GkiBuild>,
    managerVersion: Long,
    includePrereleases: Boolean,
    variant: GkiVariant = GkiVariant.Standard,
    allowBetaKernel: Boolean = includePrereleases,
    infoOf: (GkiBuild) -> GkiKernelInfo?,
    sharesKernel: (GkiKernelInfo) -> Boolean = { false },
    fits: (GkiKernelInfo) -> Boolean,
): GkiLookup {
    if (builds.isEmpty()) return GkiLookup(null, GkiProblem.NoneOpen)
    val ofVariant = builds.filter { it.variant == variant }
    if (ofVariant.isEmpty()) {
        return GkiLookup(null, if (variant == GkiVariant.Fixed) GkiProblem.NoFixed else GkiProblem.NoneOpen)
    }
    val infos = mutableMapOf<GkiBuild, GkiKernelInfo?>()
    fun find(list: List<GkiBuild>, upTo: Long, beta: Boolean = allowBetaKernel): GkiOffer? {
        val offers = pickPerTarget(list, upTo).mapNotNull { build ->
            infos.getOrPut(build) { infoOf(build) }?.let { GkiOffer(build, it) }
        }.filter { beta || !it.info.beta }
        return offers.firstOrNull { fits(it.info) } ?: offers.firstOrNull { sharesKernel(it.info) }
    }

    val allowed = ofVariant.filter { includePrereleases || !it.prerelease }
    val offer = find(allowed, managerVersion)
    if (offer != null) {
        val newest = allowed.filter { it.target == offer.build.target }.maxOf { it.camVersion }
        return GkiLookup(offer, newerVersion = newest.takeIf { it > offer.build.camVersion })
    }
    find(allowed, Long.MAX_VALUE)?.let {
        return GkiLookup(null, GkiProblem.UpdateApp, it.build.camVersion)
    }
    if (find(ofVariant, Long.MAX_VALUE, beta = true) != null) {
        return GkiLookup(null, GkiProblem.BetaOnly)
    }
    // what could not be read may be the one that fits
    if (infos.values.any { it == null }) return GkiLookup(null, GkiProblem.FeedFailed)
    return GkiLookup(null, GkiProblem.NotForRom)
}
