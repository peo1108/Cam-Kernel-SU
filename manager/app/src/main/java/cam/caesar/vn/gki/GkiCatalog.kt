package cam.caesar.vn.gki

import org.json.JSONArray
import org.json.JSONObject

/*
 * GKI kernels with Cam built in, published with each cam-v* release for the Y700 Gen5 and Y900 ROMs in
 * gki/targets.json: gki-<target>-<version>.Image.xz (the kernel) and gki-<target>-<version>.json
 * (what it was built for). The Manager picks the build of its own version (else the newest older
 * one), reads its .json, and offers it only when the device, ROM and stock kernel match.
 * camd gki install-kernel does the rest (docs/superpowers/specs/2026-12-17-gki-manager-install-design.md).
 */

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
)

/** gki-<target>-<version>.json */
data class GkiKernelInfo(
    val target: String,
    val model: String,
    val rom: String,
    val release: String,
    val camVersion: Long,
    val sourceId: String,
)

/** What the device says: ro.product.model, ro.build.display.id, uname -r. */
data class GkiDevice(val model: String, val displayId: String, val release: String)

private const val TAG_PREFIX = "cam-v"
private val IMAGE_NAME = Regex("""^gki-(.+)-(\d+)\.Image\.xz$""")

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
            val (target, version) = m.destructured
            val infoName = "gki-$target-$version.json"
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
            )
        }
    }
    out.distinctBy { it.target to it.camVersion }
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
    )
}.getOrNull()

/** Same rule as camd's check_device: model, a ROM part of the display id, the stock kernel. */
fun GkiKernelInfo.matches(device: GkiDevice): Boolean =
    model == device.model &&
        device.displayId.split('_').any { it == rom } &&
        release == device.release
