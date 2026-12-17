package cam.caesar.vn.gki

import org.json.JSONObject

/*
 * What `camd gki status` prints (userspace/camd/src/gki.rs, device::status) and what the Manager
 * offers from it: install over LKM, update the installed GKI, or put the stock boot back.
 */

/** gki_installed.json: the Cam GKI kernel last written to boot. */
data class GkiInstalled(val target: String, val camVersion: Long, val sourceId: String)

/** gki_check.json: how the first boot after the flash went. */
data class GkiCheck(val target: String, val ok: Boolean, val problems: List<String>)

data class GkiStatus(
    /** Cam runs as the camsu.ko LKM (false: built into the running kernel) */
    val lkm: Boolean,
    val version: Long,
    val release: String,
    val slot: String,
    /** a stock boot copy is kept for this slot, so `camd gki restore` can put it back */
    val stockBackup: Boolean,
    val sourceId: String,
    val installed: GkiInstalled?,
    /** written but not booted yet */
    val pending: Boolean,
    val check: GkiCheck?,
)

fun parseGkiStatus(json: String): GkiStatus? = runCatching {
    val o = JSONObject(json)
    val installed = o.optJSONObject("installed")?.let {
        GkiInstalled(it.getString("target"), it.getLong("cam_version"), it.getString("source_id"))
    }
    val check = o.optJSONObject("check")?.let { c ->
        val problems = c.optJSONArray("problems")
        GkiCheck(
            target = c.optString("target"),
            ok = c.getBoolean("ok"),
            problems = (0 until (problems?.length() ?: 0)).map { problems!!.getString(it) },
        )
    }
    GkiStatus(
        lkm = o.getBoolean("lkm"),
        version = o.optLong("version"),
        release = o.optString("release"),
        slot = o.optString("slot"),
        stockBackup = o.optBoolean("stock_backup"),
        sourceId = o.optString("source_id"),
        installed = installed,
        pending = o.optJSONObject("pending") != null,
        check = check,
    )
}.getOrNull()

/** A kernel from the feed that fits this device, with what its .json says. */
data class GkiOffer(val build: GkiBuild, val info: GkiKernelInfo)

/** What the Install page and Home can offer. */
data class GkiChoices(
    /** running Cam as built in (GKI) rather than the LKM */
    val runningGki: Boolean,
    val offer: GkiOffer?,
    /** LKM now: write the offered kernel over the stock boot */
    val canInstall: Boolean,
    /** Cam's GKI now, and the offered kernel is another build */
    val canUpdate: Boolean,
    /** the stock boot copy is there to go back to the LKM */
    val canUninstall: Boolean,
    /** a kernel was written: reboot to run it */
    val rebootPending: Boolean,
    /** the first boot after the flash did not run the kernel that was written */
    val checkFailed: GkiCheck?,
)

/** Anything to show: a kernel for this device, or Cam's GKI is (being) installed. */
fun GkiChoices.shown(): Boolean = offer != null || canUninstall || rebootPending || checkFailed != null

fun gkiChoices(status: GkiStatus?, offer: GkiOffer?): GkiChoices {
    if (status == null) return GkiChoices(false, offer, false, false, false, false, null)
    val runningGki = !status.lkm
    val ownGki = runningGki && status.installed != null
    return GkiChoices(
        runningGki = runningGki,
        offer = offer,
        canInstall = status.lkm && !status.pending && offer != null,
        canUpdate = ownGki && !status.pending && offer != null && offer.info.sourceId != status.sourceId,
        // the copy is only ever taken from a stock boot, so it is always safe to write back
        canUninstall = status.stockBackup && (runningGki || status.pending),
        rebootPending = status.pending,
        checkFailed = status.check?.takeIf { !it.ok },
    )
}
