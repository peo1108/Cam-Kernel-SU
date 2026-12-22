package cam.caesar.vn.gki

import org.json.JSONObject

/*
 * What `camd gki status` prints (userspace/camd/src/gki.rs, device::status) and what the Manager
 * offers from it: install over LKM, update the installed GKI, or put the stock boot back.
 */

/** gki_installed.json: the Cam GKI kernel last written to boot. */
data class GkiInstalled(
    val target: String,
    val camVersion: Long,
    val sourceId: String,
    val variant: GkiVariant = GkiVariant.Standard,
)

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
    /** the running GKI is Cam's, checked, and booted often enough to do without the LKM */
    val stable: Boolean = false,
    /** the LKM is in init_boot; null: not known */
    val initBootLkm: Boolean? = null,
    /** its version; null: patched before camd wrote it there */
    val initBootLkmVersion: Long? = null,
    /** boot holds the stock kernel again; null: no stock copy to compare with */
    val bootIsStock: Boolean? = null,
    /** kernel modules the LKM's options block at boot, comma-separated */
    val blockModules: String = "",
    /** camd can rebuild this ROM's stock init_boot, which removing the LKM takes */
    val initBootKnown: Boolean = true,
    /** of the running kernel */
    val variant: GkiVariant = GkiVariant.Standard,
)

/** A camd from before there were two says nothing: the standard one. */
private fun JSONObject.gkiVariant(): GkiVariant =
    GkiVariant.entries.firstOrNull { it.wire == optString("variant") } ?: GkiVariant.Standard

fun parseGkiStatus(json: String): GkiStatus? = runCatching {
    val o = JSONObject(json)
    val installed = o.optJSONObject("installed")?.let {
        GkiInstalled(it.getString("target"), it.getLong("cam_version"), it.getString("source_id"), it.gkiVariant())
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
        stable = o.optBoolean("stable"),
        initBootLkm = if (o.isNull("init_boot_lkm")) null else o.getBoolean("init_boot_lkm"),
        initBootLkmVersion = if (o.isNull("init_boot_lkm_version")) null else o.getLong("init_boot_lkm_version"),
        bootIsStock = if (o.isNull("boot_is_stock")) null else o.getBoolean("boot_is_stock"),
        blockModules = o.optString("block_modules"),
        // a camd that does not say only installs on ROMs it knows
        initBootKnown = o.optBoolean("init_boot_known", true),
        variant = o.gkiVariant(),
    )
}.getOrNull()

/**
 * For a problem report: which kernel runs. Both GKI variants have the same version number, uname
 * and /proc/version, so nothing else in a report tells them apart.
 */
fun GkiStatus.reportName(): String = when {
    lkm -> "LKM"
    // camd says lkm: false as well when no Cam kernel answers
    version == 0L -> "Cam not in the kernel"
    else -> "GKI ${variant.wire}"
}

/** What the Root type card says beside the version of an installed root type. */
enum class RootNote {
    /** the LKM waits in init_boot while the GKI runs */
    Standby,

    /** written, runs after a reboot */
    RebootPending,

    /** written, but the boot after it ran something else */
    DidNotBoot,

    /** still running, gone after a reboot */
    Removed,
}

/** One root type on the device. [version] null: installed, version not known. */
data class RootInstall(
    val installed: Boolean,
    val version: Long? = null,
    val note: RootNote? = null,
    val variant: GkiVariant = GkiVariant.Standard,
)

/** GKI uninstalled in this boot: it still runs, boot is stock already. */
private val GkiStatus.gkiRemoved get() = !lkm && !pending && bootIsStock == true

/** The LKM runs although a GKI was written, and that GKI is still in boot. */
private val GkiStatus.gkiDidNotBoot get() = lkm && !pending && check?.ok == false && bootIsStock != true

/** The LKM; null when init_boot could not be read. */
fun GkiStatus.lkmInstall(): RootInstall? = when {
    lkm -> RootInstall(true, version)
    initBootLkm == null -> null
    !initBootLkm -> RootInstall(false)
    gkiRemoved -> RootInstall(true, initBootLkmVersion, RootNote.RebootPending)
    else -> RootInstall(true, initBootLkmVersion, RootNote.Standby)
}

fun GkiStatus.gkiInstall(): RootInstall = when {
    pending -> written(RootNote.RebootPending)
    gkiRemoved -> RootInstall(true, version, RootNote.Removed, variant)
    !lkm -> RootInstall(true, version, variant = variant)
    gkiDidNotBoot -> written(RootNote.DidNotBoot)
    else -> RootInstall(false)
}

private fun GkiStatus.written(note: RootNote) =
    RootInstall(true, installed?.camVersion, note, installed?.variant ?: GkiVariant.Standard)

/** The choice of a variant: this device has a fixed kernel to install, or one is installed. */
fun showsVariants(status: GkiStatus, lookups: Map<GkiVariant, GkiLookup>): Boolean =
    lookups[GkiVariant.Fixed]?.offer != null || status.gkiInstall().variant == GkiVariant.Fixed

/** A kernel from the feed that fits this device, with what its .json says. */
data class GkiOffer(val build: GkiBuild, val info: GkiKernelInfo)

/**
 * What writing the offered kernel to the running slot means; going by the version number, but
 * [Switch] when it is the other variant, whatever its version.
 */
enum class GkiAction { Install, Update, Reinstall, Downgrade, Switch }

/** What the Install page and Home can offer. */
data class GkiChoices(
    /** running Cam as built in (GKI) rather than the LKM */
    val runningGki: Boolean,
    val offer: GkiOffer?,
    /** LKM now: write the offered kernel over the stock boot */
    val canInstall: Boolean,
    /** Cam's GKI now, and the offered kernel is the same variant with other sources: worth a card on Home */
    val canUpdate: Boolean,
    /** the stock boot copy is there to go back to the LKM */
    val canUninstall: Boolean,
    /** a kernel was written: reboot to run it */
    val rebootPending: Boolean,
    /** the first boot after the flash did not run the kernel that was written */
    val checkFailed: GkiCheck?,
    /** version of the running Cam kernel side */
    val runningVersion: Long = 0,
    val runningVariant: GkiVariant = GkiVariant.Standard,
    /** what the offered kernel would do; null: nothing to write, see [problem] */
    val directAction: GkiAction? = null,
    val problem: GkiProblem? = null,
    /** a newer kernel waits for a newer Manager */
    val newerVersion: Long? = null,
    /** the feed has not answered yet */
    val checking: Boolean = false,
    /** GKI proved stable and the LKM is still in init_boot: it can go (`camd gki remove-lkm`) */
    val canRemoveLkm: Boolean = false,
    /** GKI runs without the LKM as the way back; going back installs it first */
    val lkmRemoved: Boolean = false,
    /** modules that stop being blocked when the LKM goes; empty: none */
    val blockModules: String = "",
    /** for the Root type card; [lkmInstall] null: not known */
    val lkmInstall: RootInstall? = null,
    val gkiInstall: RootInstall? = null,
)

/** The Install page has a GKI side: a device Cam builds kernels for, or Cam's GKI is (being) installed. */
fun GkiChoices.shown(model: String): Boolean =
    model in GKI_MODELS || offer != null || canUninstall || rebootPending || checkFailed != null

/** Open the Install page on the GKI side: it runs, waits for a reboot, or failed (go back there). */
fun GkiChoices.opensOnGki(): Boolean = runningGki || rebootPending || checkFailed != null

/** For the Install page: what can be written now, or why not. [lookup] null: the feed has not answered yet. */
fun gkiInstallChoices(status: GkiStatus, lookup: GkiLookup?): GkiChoices {
    // camd packs into the stock copy; without one only an LKM device still has the stock boot
    val hasStock = status.lkm || status.stockBackup
    val offer = lookup?.offer
    return gkiChoices(status, offer).copy(
        directAction = when {
            status.pending || offer == null || !hasStock -> null
            status.lkm -> GkiAction.Install
            offer.build.variant != status.variant -> GkiAction.Switch
            offer.info.camVersion > status.version -> GkiAction.Update
            offer.info.camVersion == status.version -> GkiAction.Reinstall
            else -> GkiAction.Downgrade
        },
        problem = if (offer != null && !hasStock) GkiProblem.NoStockBoot else lookup?.problem,
        newerVersion = lookup?.newerVersion,
        checking = lookup == null,
    )
}

fun gkiChoices(status: GkiStatus?, offer: GkiOffer?): GkiChoices {
    if (status == null) return GkiChoices(false, offer, false, false, false, false, null)
    val runningGki = !status.lkm
    val ownGki = runningGki && status.installed != null
    return GkiChoices(
        runningGki = runningGki,
        offer = offer,
        canInstall = status.lkm && !status.pending && offer != null,
        canUpdate = ownGki && !status.pending && offer != null &&
            offer.build.variant == status.variant && offer.info.sourceId != status.sourceId,
        // the copy is only ever taken from a stock boot, so it is always safe to write back
        canUninstall = status.stockBackup && (runningGki || status.pending || status.gkiDidNotBoot),
        rebootPending = status.pending,
        checkFailed = status.check?.takeIf { !it.ok },
        runningVersion = status.version,
        runningVariant = status.variant,
        canRemoveLkm = ownGki && status.stable && !status.pending && status.initBootLkm == true && status.initBootKnown,
        lkmRemoved = runningGki && status.initBootLkm == false,
        blockModules = status.blockModules,
        lkmInstall = status.lkmInstall(),
        gkiInstall = status.gkiInstall(),
    )
}
