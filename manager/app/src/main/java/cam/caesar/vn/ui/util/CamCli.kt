package cam.caesar.vn.ui.util

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.os.Parcelable
import android.os.SystemClock
import android.provider.OpenableColumns
import android.system.Os
import android.util.Log
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import cam.caesar.vn.BuildConfig
import cam.caesar.vn.Cam
import cam.caesar.vn.R
import cam.caesar.vn.core.tasks.BootKernelVersion
import cam.caesar.vn.core.tasks.ExtractImage
import cam.caesar.vn.core.tasks.ProbeResult
import cam.caesar.vn.core.utils.DataSourceChannel
import cam.caesar.vn.data.model.forModule
import cam.caesar.vn.data.model.visible
import cam.caesar.vn.data.repository.SettingsRepositoryImpl
import cam.caesar.vn.camApp
import cam.caesar.vn.files.shellQuote
import cam.caesar.vn.gki.GkiProblem
import cam.caesar.vn.gki.GkiRepository
import cam.caesar.vn.gki.GkiVariant
import cam.caesar.vn.gki.bootKernelSha256
import cam.caesar.vn.gki.messageRes
import cam.caesar.vn.ui.screen.install.SeedApp
import cam.caesar.vn.ui.screen.install.isValidSeedPackageName
import cam.caesar.vn.ui.util.module.readModuleIdFromZip
import okhttp3.OkHttpClient
import org.json.JSONArray
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * @author weishu
 * @date 2023/1/1.
 */
private const val TAG = "CamCli"

internal fun getCamDaemonPath(): String {
    return camApp.applicationInfo.nativeLibraryDir + File.separator + "libcamd.so"
}

data class FlashResult(val code: Int, val err: String, val showReboot: Boolean) {
    constructor(result: Shell.Result, showReboot: Boolean) : this(result.code, result.err.joinToString("\n"), showReboot)
    constructor(result: Shell.Result) : this(result, result.isSuccess)
}

object CamCli {
    val SHELL: Shell = createRootShell()
    val GLOBAL_MNT_SHELL: Shell = createRootShell(true)
}

fun getRootShell(globalMnt: Boolean = false): Shell {
    return if (globalMnt) CamCli.GLOBAL_MNT_SHELL else {
        CamCli.SHELL
    }
}

inline fun <T> withNewRootShell(
    globalMnt: Boolean = false,
    block: Shell.() -> T
): T {
    return createRootShell(globalMnt).use(block)
}

fun Uri.getFileName(context: Context): String? {
    var fileName: String? = null
    val contentResolver: ContentResolver = context.contentResolver
    val cursor: Cursor? = contentResolver.query(this, null, null, null, null)
    cursor?.use {
        if (it.moveToFirst()) {
            fileName = it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
        }
    }
    return fileName
}

fun createRootShell(globalMnt: Boolean = false): Shell {
    Shell.enableVerboseLogging = BuildConfig.DEBUG
    val builder = Shell.Builder.create()
    return try {
        if (globalMnt) {
            builder.build(getCamDaemonPath(), "debug", "su", "-g")
        } else {
            builder.build(getCamDaemonPath(), "debug", "su")
        }
    } catch (e: Throwable) {
        Log.w(TAG, "camd su failed: ", e)
        try {
            if (globalMnt) {
                builder.build("su", "-mm")
            } else {
                builder.build("su")
            }
        } catch (e: Throwable) {
            Log.e(TAG, "su failed: ", e)
            builder.build("sh")
        }
    }
}

fun execCamd(args: String, newShell: Boolean = false, globalMnt: Boolean = false): Boolean {
    return if (newShell) {
        withNewRootShell(globalMnt = globalMnt) {
            ShellUtils.fastCmdResult(this, "${getCamDaemonPath()} $args")
        }
    } else {
        ShellUtils.fastCmdResult(getRootShell(globalMnt), "${getCamDaemonPath()} $args")
    }
}

suspend fun getFeatureStatus(feature: String): String = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val out = shell.newJob()
        .add("${getCamDaemonPath()} feature check $feature").to(ArrayList<String>(), null).exec().out
    out.firstOrNull()?.trim().orEmpty()
}

suspend fun getFeaturePersistValue(feature: String): Long? = readFeatureValue("--config $feature")

// Current value in kernel
suspend fun getFeatureValue(feature: String): Long? = readFeatureValue(feature)

private suspend fun readFeatureValue(args: String): Long? = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val out = shell.newJob()
        .add("${getCamDaemonPath()} feature get $args").to(ArrayList<String>(), null).exec().out
    val valueLine = out.firstOrNull { it.trim().startsWith("Value:") } ?: return@withContext null
    valueLine.substringAfter("Value:").trim().toLongOrNull()
}

fun install() {
    val start = SystemClock.elapsedRealtime()
    val libadbroot = File(camApp.applicationInfo.nativeLibraryDir, "libadbroot.so").absolutePath
    val result = execCamd("install --libadbroot $libadbroot --data-path ${camApp.applicationInfo.deviceProtectedDataDir}", true)
    Log.w(TAG, "install result: $result, cost: ${SystemClock.elapsedRealtime() - start}ms")
}

fun listModules(): String {
    val shell = getRootShell()

    val out = shell.newJob()
        .add("${getCamDaemonPath()} module list").to(ArrayList(), null).exec().out
    return out.joinToString("\n").ifBlank { "[]" }
}

/** camd's stdout for [args], run in the shared root shell. */
internal fun camdStdout(args: String): String {
    val out = getRootShell().newJob()
        .add("${getCamDaemonPath()} $args").to(ArrayList(), null).exec().out
    return out.joinToString("\n")
}

fun getModuleCount(): Int {
    val result = listModules()
    runCatching {
        val array = JSONArray(result)
        return array.length()
    }.getOrElse { return 0 }
}

fun getSuperuserCount(): Int {
    return Cam.getSuperuserCount()
}

fun toggleModule(id: String, enable: Boolean): Boolean {
    val cmd = if (enable) {
        "module enable $id"
    } else {
        "module disable $id"
    }
    val result = execCamd(cmd, true)
    Log.i(TAG, "$cmd result: $result")
    return result
}

fun undoUninstallModule(id: String): Boolean {
    val cmd = "module undo-uninstall $id"
    val result = execCamd(cmd, true)
    Log.i(TAG, "undo uninstall module $id result: $result")
    return result
}

fun uninstallModule(id: String): Boolean {
    val cmd = "module uninstall $id"
    val result = execCamd(cmd, true)
    Log.i(TAG, "uninstall module $id result: $result")
    return result
}

private fun flashWithIO(
    cmd: String,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit
): Shell.Result {

    val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStdout(s ?: "")
        }
    }

    val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStderr(s ?: "")
        }
    }

    return withNewRootShell {
        newJob().add(cmd).to(stdoutCallback, stderrCallback).exec()
    }
}

fun flashModule(
    uri: Uri,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit
): FlashResult {
    val resolver = camApp.contentResolver
    with(resolver.openInputStream(uri)) {
        val file = File(camApp.cacheDir, "module.zip")
        file.outputStream().use { output ->
            this?.copyTo(output)
        }
        moduleRiskGate(file, onStdout)?.let { blocked ->
            file.delete()
            return blocked
        }
        val cmd = "module install ${file.absolutePath}"
        val result = flashWithIO("${getCamDaemonPath()} $cmd", onStdout, onStderr)
        Log.i("Cam", "install module $uri result: $result")

        // camd checks the pending update in place of the installed copy
        val moduleId = readModuleIdFromZip(file)
        val settings = SettingsRepositoryImpl()
        if (result.isSuccess && moduleId != null && settings.conflictDetection && settings.conflictWarnOnFlash) {
            val others = listModuleConflicts()
                .visible(detection = true, includeProps = settings.conflictIncludeProps)
                .forModule(moduleId)
                .flatMap { it.modules }
                .filter { it != moduleId }
                .distinct()
            if (others.isNotEmpty()) {
                onStdout(camApp.getString(R.string.flash_conflict_warning, others.joinToString(", ")))
            }
        }

        file.delete()

        return FlashResult(result, result.isSuccess && moduleNeedsReboot(moduleId))
    }
}

private val MODULE_ID_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9._-]+$")

// A hot installed module goes live without leaving the "update" flag behind
private fun moduleNeedsReboot(id: String?): Boolean {
    if (id == null || !MODULE_ID_REGEX.matches(id)) return true
    val dir = "/data/adb/modules/$id"
    // Any failure to check counts as needing a reboot
    return !ShellUtils.fastCmdResult(getRootShell(), "[ -d $dir ] && [ ! -e $dir/update ]")
}

fun runModuleAction(
    moduleId: String, onStdout: (String) -> Unit, onStderr: (String) -> Unit
): Boolean {
    if (!MODULE_ID_REGEX.matches(moduleId)) {
        Log.e(TAG, "runModuleAction: rejecting invalid module id: $moduleId")
        return false
    }
    val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStdout(s ?: "")
        }
    }

    val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStderr(s ?: "")
        }
    }

    val result = withNewRootShell(true) {
        newJob().add("${getCamDaemonPath()} module action ${shellQuote(moduleId)}")
            .to(stdoutCallback, stderrCallback).exec()
    }

    Log.i("Cam", "Module runAction result: $result")

    return result.isSuccess
}

fun restoreBoot(
    onStdout: (String) -> Unit, onStderr: (String) -> Unit
): FlashResult {
    val result = flashWithIO("${getCamDaemonPath()} boot-restore -f", onStdout, onStderr)
    return FlashResult(result)
}

/**
 * Downloads a GKI kernel and its .json from the release feed and lets camd write it over the
 * stock boot copy (`camd gki install-kernel`). init_boot is left as it is: an LKM in it steps
 * aside once the kernel has Cam built in.
 */
fun installGki(
    imageUrl: String,
    imageSha256: String?,
    infoUrl: String,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
): FlashResult = withGkiKernel(imageUrl, imageSha256, infoUrl, onStdout) { image, info ->
    val cmd = "gki install-kernel ${image.absolutePath} --info ${info.absolutePath}"
    FlashResult(flashWithIO("${getCamDaemonPath()} $cmd", onStdout, onStderr))
}

/** Runs [block] with the kernel and its .json downloaded, and deletes them afterwards. */
private fun withGkiKernel(
    imageUrl: String,
    imageSha256: String?,
    infoUrl: String,
    onStdout: (String) -> Unit,
    block: (image: File, info: File) -> FlashResult,
): FlashResult {
    val image = File(camApp.cacheDir, "gki-kernel.Image.xz")
    val info = File(camApp.cacheDir, "gki-kernel.json")
    try {
        onStdout("- Downloading ${imageUrl.substringAfterLast('/')}")
        GkiRepository.download(infoUrl, info, null) {}
        GkiRepository.download(imageUrl, image, imageSha256, onStdout)
        return block(image, info)
    } catch (e: Exception) {
        return FlashResult(-1, e.message ?: "Download failed", false)
    } finally {
        image.delete()
        info.delete()
    }
}

/**
 * Puts the GKI kernel into a stock boot image and saves the result to Download (`camd gki patch`);
 * no partition is written. The image is the [boot] file, or the boot partition of the ROM at
 * [url]. Its sha256 picks the kernel of that [variant], so it may be another supported ROM's.
 */
fun patchGki(
    boot: Uri?,
    url: String?,
    variant: GkiVariant,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
): FlashResult {
    val bootFile = File(camApp.cacheDir, "gki-boot.img")
    try {
        if (boot != null) {
            val input = camApp.contentResolver.openInputStream(boot)
                ?: return FlashResult(-1, "Cannot open $boot", false)
            input.use { from -> bootFile.outputStream().use { from.copyTo(it) } }
        } else {
            onStdout("- Downloading and extracting boot image")
            DataSourceChannel(newDownloadClient(), url!!).use { channel ->
                val magic = readMagic(channel)
                val image = ExtractImage(bootFile, onStdout)
                if (magic == "CrAU") image.consumePayload(channel, "boot") else image.consume(channel, "boot")
            }
        }
        val sha256 = sha256Of(bootFile)
        onStdout("- boot sha256: $sha256")
        val lookup = GkiRepository.findForBoot(sha256, bootKernelSha256(bootFile), variant)
        val offer = lookup.offer ?: return FlashResult(
            -1,
            camApp.getString(
                // no kernel goes into this image: patched already, or a ROM Cam has no kernel for
                when {
                    lookup.problem != GkiProblem.NotForRom -> lookup.problem!!.messageRes()
                    variant == GkiVariant.Fixed -> R.string.gki_patch_no_fixed
                    else -> R.string.gki_patch_not_stock
                }
            ),
            false,
        )
        onStdout("- ${offer.info.model}, stock kernel of ROM ${offer.info.rom}, Cam ${offer.info.camVersion}")
        return withGkiKernel(offer.build.imageUrl, offer.build.imageSha256, offer.build.infoUrl, onStdout) { image, info ->
            val out = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val cmd = "gki patch ${bootFile.absolutePath} --kernel ${image.absolutePath} --info ${info.absolutePath} -o $out"
            FlashResult(flashWithIO("${getCamDaemonPath()} $cmd", onStdout, onStderr), false)
        }
    } catch (e: Exception) {
        Log.w(TAG, "patch GKI boot failed", e)
        return FlashResult(-1, e.message ?: "Patch failed", false)
    } finally {
        bootFile.delete()
    }
}

private fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** Writes the stock init_boot back (`camd gki remove-lkm`): only boot still differs from the ROM. */
fun removeGkiLkm(onStdout: (String) -> Unit, onStderr: (String) -> Unit): FlashResult =
    FlashResult(flashWithIO("${getCamDaemonPath()} gki remove-lkm", onStdout, onStderr))

/**
 * Writes the stock boot copy back (`camd gki restore`): the LKM loads again after a reboot. camd
 * puts the LKM into init_boot first when it was removed.
 */
fun uninstallGki(onStdout: (String) -> Unit, onStderr: (String) -> Unit): FlashResult =
    FlashResult(flashWithIO("${getCamDaemonPath()} gki restore", onStdout, onStderr))

fun uninstallPermanently(
    onStdout: (String) -> Unit, onStderr: (String) -> Unit
): FlashResult {
    val result = flashWithIO("${getCamDaemonPath()} uninstall --package-name ${BuildConfig.APPLICATION_ID}", onStdout, onStderr)
    return FlashResult(result)
}

@Parcelize
sealed class LkmSelection : Parcelable {
    @Parcelize
    data class LkmUri(val uri: Uri) : LkmSelection()

    @Parcelize
    data class KmiString(val value: String) : LkmSelection()

    @Parcelize
    data object KmiNone : LkmSelection()
}

private fun writeLkmFile(lkm: LkmSelection): File? {
    if (lkm !is LkmSelection.LkmUri) return null
    val file = File(camApp.cacheDir, "cam-tmp-lkm.ko")
    camApp.contentResolver.openInputStream(lkm.uri)?.use { input ->
        file.outputStream().use { output -> input.copyTo(output) }
    }
    return file
}

// A single module name as accepted by camd's --block-module parser.
private fun isValidBlockModuleName(name: String): Boolean =
    name.isNotEmpty() && name.length <= 64 &&
        name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }

/** Parse the comma-separated block-modules field into the non-empty names. */
fun parseBlockModules(input: String): List<String> =
    input.split(',').map { it.trim() }.filter { it.isNotEmpty() }

// The kernel copies the block_modules= value into a 256-byte buffer, leaving
// 255 bytes; a longer list would be silently truncated, leaving some modules
// unblocked. Reject it here too.
private const val MAX_BLOCK_MODULES_LEN = 255

/** Whether every name in the block-modules field is valid (empty is valid). */
fun isBlockModulesValid(input: String): Boolean {
    val names = parseBlockModules(input)
    return names.all(::isValidBlockModuleName) &&
        names.joinToString(",").length <= MAX_BLOCK_MODULES_LEN
}

private fun bootPatchFlags(
    allowShell: Boolean,
    enableAdb: Boolean,
    forceBackup: Boolean,
    seeds: List<SeedApp>,
    blockModules: String,
): String = buildString {
    if (allowShell) append(" --allow-shell")
    if (enableAdb) append(" --enable-adbd")
    if (forceBackup) append(" --backup")
    // only [A-Za-z0-9._] package names reach the shell, so the args need no quoting
    seeds.filter { isValidSeedPackageName(it.packageName) }
        .forEach { append(" --seed ").append(it.toSeedArg()) }
    // Names are validated in the UI before install; pass them through without
    // mutating. Drop the flag entirely (never inject) if anything slips through.
    val names = parseBlockModules(blockModules)
    if (names.isNotEmpty() && names.all(::isValidBlockModuleName)) {
        append(" --block-module ${names.joinToString(",")}")
    }
}

fun installBoot(
    bootUri: Uri?,
    lkm: LkmSelection,
    ota: Boolean,
    partition: String?,
    allowShell: Boolean,
    enableAdb: Boolean,
    forceBackup: Boolean,
    seeds: List<SeedApp>,
    blockModules: String,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
): FlashResult {
    val resolver = camApp.contentResolver

    if (bootUri == null) {
        // direct install writes a boot partition that nobody re-signs
        if (isCustomAvbKey()) {
            return FlashResult(-1, camApp.getString(R.string.direct_install_avb_blocked), false)
        }
        if (!disableAllModules(onStdout)) {
            return FlashResult(-1, "Failed to disable modules, nothing was flashed", false)
        }
    }

    val bootFile = bootUri?.let { uri ->
        with(resolver.openInputStream(uri)) {
            val bootFile = File(camApp.cacheDir, "boot.img")
            bootFile.outputStream().use { output ->
                this?.copyTo(output)
            }

            bootFile
        }
    }

    var cmd = "boot-patch"

    cmd += if (bootFile == null) {
        // no boot.img, use -f to flash
        " -f"
    } else {
        " -b ${bootFile.absolutePath}"
    }
    cmd += bootPatchFlags(allowShell, enableAdb, forceBackup, seeds, blockModules)

    if (ota) {
        cmd += " -u"
    }

    val lkmFile = writeLkmFile(lkm)
    if (lkmFile != null) {
        cmd += " -m ${lkmFile.absolutePath}"
    } else if (lkm is LkmSelection.KmiString) {
        cmd += " --kmi ${lkm.value}"
    }

    if (bootFile != null) {
        val downloadsDir =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        cmd += " -o $downloadsDir"
    }

    partition?.let { part ->
        cmd += " --partition $part"
    }

    val result = flashWithIO("${getCamDaemonPath()} $cmd", onStdout, onStderr)
    Log.i("Cam", "install boot result: ${result.isSuccess}")

    bootFile?.delete()
    lkmFile?.delete()

    // if boot uri is empty, it is direct install, when success, we should show reboot button
    val showReboot = bootUri == null && result.isSuccess // we create a temporary val here, to avoid calc showReboot double
    if (showReboot) { // because we decide do not update camd when startActivity
        install() // install camd here
    }
    return FlashResult(result, showReboot)
}

fun downloadBoot(
    url: String,
    partition: String,
    lkm: LkmSelection,
    allowShell: Boolean,
    enableAdb: Boolean,
    forceBackup: Boolean,
    seeds: List<SeedApp>,
    blockModules: String,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
): FlashResult {
    val bootFile = File(camApp.cacheDir, "download-boot.img")
    var probedKmi: String? = null
    try {
        onStdout("- Downloading and extracting boot image")
        val channel = DataSourceChannel(newDownloadClient(), url)
        val magic = readMagic(channel)
        val image = ExtractImage(bootFile, onStdout)
        // Extract the KMI here while the payload is open. ZipFile closes the
        // channel it is built on, so probe on a separate channel.
        val probeChannel = DataSourceChannel(newDownloadClient(), url)
        probedKmi = try {
            if (magic == "CrAU") {
                ExtractImage.probePayload(
                    probeChannel,
                    withKmi = lkm is LkmSelection.KmiNone,
                    onProgress = onStdout,
                ).kmi
            } else {
                ExtractImage.probe(
                    probeChannel,
                    withKmi = lkm is LkmSelection.KmiNone,
                    onProgress = onStdout,
                ).kmi
            }
        } finally {
            probeChannel.close()
        }
        if (magic == "CrAU") {
            image.consumePayload(channel, partition)
        } else {
            image.consume(channel, partition)
        }
    } catch (e: Exception) {
        bootFile.delete()
        return FlashResult(-1, e.message ?: "Download failed", false)
    }

    // init_boot/vendor_boot carry no kernel, so their KMI comes from the
    // payload's boot probe and must be passed explicitly. A remote download
    // is unrelated to this device, so camd must not use the local kernel.
    val autoKmi = if (lkm is LkmSelection.KmiNone) {
        (probedKmi ?: BootKernelVersion.parseKmiFromBoot(bootFile))?.also {
            onStdout("- Auto detected KMI: $it")
        }
    } else {
        null
    }
    if (autoKmi == null && lkm is LkmSelection.KmiNone) {
        bootFile.delete()
        return FlashResult(-1, "Failed to determine KMI from the package", false)
    }

    var cmd = "${getCamDaemonPath()} boot-patch -b ${bootFile.absolutePath}"
    cmd += bootPatchFlags(allowShell, enableAdb, forceBackup, seeds, blockModules)

    val lkmFile = writeLkmFile(lkm)
    if (lkmFile != null) {
        cmd += " -m ${lkmFile.absolutePath}"
    } else if (lkm is LkmSelection.KmiString) {
        cmd += " --kmi ${lkm.value}"
    }
    if (autoKmi != null) cmd += " --kmi $autoKmi"
    cmd += " --partition $partition"
    // camd defaults to cwd, which is read-only in the su session; use Downloads.
    val downloadsDir =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    cmd += " -o $downloadsDir"

    val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStdout(s ?: "")
        }
    }
    val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStderr(s ?: "")
        }
    }

    val result = withNewRootShell {
        newJob().add(cmd).to(stdoutCallback, stderrCallback).exec()
    }
    lkmFile?.delete()
    bootFile.delete()
    return FlashResult(result, false)
}

suspend fun probeRemoteBootPartitions(url: String): ProbeResult = withContext(Dispatchers.IO) {
    Log.d(TAG, "probe start: $url")
    val channel = DataSourceChannel(newDownloadClient(), url)
    Log.d(TAG, "probe connected, size=${channel.size()}")
    val magic = readMagic(channel)
    Log.d(TAG, "probe magic: $magic")
    // Only list the partitions here; the KMI is extracted later when the
    // payload is downloaded for patching.
    val result = if (magic == "CrAU") {
        ExtractImage.probePayload(channel, withKmi = false)
    } else {
        ExtractImage.probe(channel, withKmi = false)
    }
    Log.d(TAG, "probe partitions: ${result.partitions}")
    result
}

private fun newDownloadClient(): OkHttpClient {
    return OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
}

private fun readMagic(channel: DataSourceChannel): String {
    val buffer = ByteBuffer.allocate(4)
    channel.read(buffer)
    channel.position(0)
    return String(buffer.array(), StandardCharsets.ISO_8859_1)
}

fun reboot(reason: String = "") {
    if (reason == "soft_reboot") {
        execCamd("soft-reboot", true, true)
        return
    }
    val shell = getRootShell()
    if (reason == "recovery") {
        // KEYCODE_POWER = 26, hide incorrect "Factory data reset" message
        ShellUtils.fastCmd(shell, "/system/bin/input keyevent 26")
    }
    ShellUtils.fastCmd(shell, "/system/bin/svc power reboot $reason || /system/bin/reboot $reason")
}

fun rootAvailable(): Boolean {
    val shell = getRootShell()
    return shell.isRoot
}

suspend fun getCurrentKmi(): String = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = "boot-info current-kmi"
    ShellUtils.fastCmd(shell, "${getCamDaemonPath()} $cmd")
}

suspend fun getSupportedKmis(): List<String> = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = "boot-info supported-kmis"
    val out = shell.newJob().add("${getCamDaemonPath()} $cmd").to(ArrayList(), null).exec().out
    out.filter { it.isNotBlank() }.map { it.trim() }
}

suspend fun isAbDevice(): Boolean = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = "boot-info is-ab-device"
    ShellUtils.fastCmd(shell, "${getCamDaemonPath()} $cmd").trim().toBoolean()
}

suspend fun getDefaultPartition(): String = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    if (shell.isRoot) {
        val cmd = "boot-info default-partition"
        ShellUtils.fastCmd(shell, "${getCamDaemonPath()} $cmd").trim()
    } else {
        if (!Os.uname().release.contains("android12-")) "init_boot" else "boot"
    }
}

suspend fun getSlotSuffix(ota: Boolean): String = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = if (ota) {
        "boot-info slot-suffix --ota"
    } else {
        "boot-info slot-suffix"
    }
    ShellUtils.fastCmd(shell, "${getCamDaemonPath()} $cmd").trim()
}

suspend fun getAvailablePartitions(): List<String> = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = "boot-info available-partitions"
    val out = shell.newJob().add("${getCamDaemonPath()} $cmd").to(ArrayList(), null).exec().out
    out.filter { it.isNotBlank() }.map { it.trim() }
}

// Known vendor anti-root kernel modules that `--block-module` is meant for.
private val KNOWN_BLOCKABLE_MODULES = listOf(
    "vr", "vklp", "oplus_secure_guard", "oplus_secure_guard_new", "mkp"
)

// Return the known anti-root modules currently loaded on this device (per
// /proc/modules), so the install screen can pre-fill only the relevant ones.
suspend fun getLoadedBlockableModules(): List<String> = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val out = shell.newJob().add("cat /proc/modules").to(ArrayList(), null).exec().out
    val loaded = out.mapNotNull { it.trim().substringBefore(' ').takeIf(String::isNotBlank) }.toHashSet()
    KNOWN_BLOCKABLE_MODULES.filter { it in loaded }
}

fun hasMagisk(): Boolean {
    val shell = getRootShell(true)
    val result = shell.newJob().add("which magisk").exec()
    Log.i(TAG, "has magisk: ${result.isSuccess}")
    return result.isSuccess
}

// Rules and template ids come from what the user typed, the clipboard and templates fetched
// online: quoted, so the root shell never reads them as commands, and after `--`, so camd never
// reads one that starts with '-' as an option (`--help` passed as rules and "saved" nothing).

fun isSepolicyValid(rules: String?): Boolean {
    if (rules == null) {
        return true
    }
    val shell = getRootShell()
    val result =
        shell.newJob().add("${getCamDaemonPath()} sepolicy check -- ${shellQuote(rules)}").to(ArrayList(), null)
            .exec()
    return result.isSuccess
}

/** The custom SELinux rules saved for [pkg]: "" when there are none, null when camd could not tell. */
fun getSepolicy(pkg: String): String? {
    val shell = getRootShell()
    val err = ArrayList<String>()
    val result =
        shell.newJob().add("${getCamDaemonPath()} profile get-sepolicy -- ${shellQuote(pkg)}").to(ArrayList(), err)
            .exec()
    Log.i(TAG, "code: ${result.code}, out: ${result.out}, err: $err")
    return when {
        result.isSuccess -> result.out.joinToString("\n")
        // no rules file for the package
        err.any { "os error 2" in it } -> ""
        else -> null
    }
}

fun setSepolicy(pkg: String, rules: String): Boolean {
    val shell = getRootShell()
    val result = shell.newJob().add("${getCamDaemonPath()} profile set-sepolicy -- ${shellQuote(pkg)} ${shellQuote(rules)}")
        .to(ArrayList(), null).exec()
    Log.i(TAG, "set sepolicy result: ${result.code}")
    return result.isSuccess
}

fun listAppProfileTemplates(): List<String> {
    val shell = getRootShell()
    return shell.newJob().add("${getCamDaemonPath()} profile list-templates").to(ArrayList(), null)
        .exec().out
}

fun getAppProfileTemplate(id: String): String {
    val shell = getRootShell()
    return shell.newJob().add("${getCamDaemonPath()} profile get-template -- ${shellQuote(id)}")
        .to(ArrayList(), null).exec().out.joinToString("\n")
}

fun setAppProfileTemplate(id: String, template: String): Boolean {
    val shell = getRootShell()
    val cmd = "${getCamDaemonPath()} profile set-template -- ${shellQuote(id)} ${shellQuote(template)}"
    return shell.newJob().add(cmd)
        .to(ArrayList(), null).exec().isSuccess
}

fun deleteAppProfileTemplate(id: String): Boolean {
    val shell = getRootShell()
    return shell.newJob().add("${getCamDaemonPath()} profile delete-template -- ${shellQuote(id)}")
        .to(ArrayList(), null).exec().isSuccess
}

fun forceStopApp(packageName: String, userId: Int? = null) {
    val shell = getRootShell()
    val userArg = userId?.let { " --user $it" } ?: ""
    val result = shell.newJob().add("am force-stop$userArg $packageName").exec()
    Log.i(TAG, "force stop $packageName result: $result")
}

fun launchApp(packageName: String, userId: Int? = null) {
    val shell = getRootShell()
    val userArg = userId?.let { " --user $it" } ?: ""
    val result =
        shell.newJob()
            .add("cmd package resolve-activity --brief$userArg $packageName | tail -n 1 | xargs cmd activity start-activity$userArg -n")
            .exec()
    Log.i(TAG, "launch $packageName result: $result")
}

fun restartApp(packageName: String, userId: Int? = null) {
    forceStopApp(packageName, userId)
    launchApp(packageName, userId)
}
