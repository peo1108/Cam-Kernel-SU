//! GKI kernels with Cam built in, for the devices and ROMs in `gki/targets.json` (Y700 Gen5).
//!
//! `camd gki flash <img>` writes a boot image made by `gki/build.sh` to the running slot's boot
//! partition, after checking that it was built for this device, ROM and stock kernel, and keeps
//! the stock boot partition the first time (`/data/adb/cam/gki/boot<slot>-stock.img`, replaced
//! only by the stock boot of a newer ROM). `camd gki restore` writes that copy back: the LKM in init_boot loads again.
//! At boot-completed, `check_after_boot` compares the running kernel with what was flashed.
//!
//! The Manager installs from a release instead: `camd gki install-kernel <Image.xz> --info <json>`
//! (`gki-<target>-<version>.*`, built by CI) puts the kernel into the stock boot copy, never into
//! the running boot partition, so updating one GKI over another starts from the stock image.
//! ROMs often share a kernel, so it also takes a ROM that is not in `targets.json` when the kernel
//! in its stock boot is, byte for byte, the one the build started from (`stock_kernel_sha256`).
//! `camd gki patch` does the same to a stock boot image file and writes no partition.
//!
//! The LKM in init_boot stays as the way back, until `camd gki remove-lkm` writes the stock
//! init_boot (`stock_init_boot.rs`); only for a GKI that reached boot-completed `STABLE_BOOTS`
//! times. `camd gki restore` then puts the LKM back before it touches boot.
//!
//! A release may carry two kernels for a target (`Variant`): the stock sources with Cam, and the
//! same with Google's later fixes (`gkifix-<target>-<version>.*`). Both report the same version,
//! so the source id tells which one runs.
#![cfg_attr(not(target_os = "android"), allow(dead_code))]

use std::fs;
use std::path::Path;

use anyhow::{Context, Result, bail};
use serde_json::{Value, json};

/// Which of a release's two kernels: see `gki/README.md`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Variant {
    /// the ROM's kernel with Cam, nothing else changed
    Standard,
    /// with the patches in the target's `fixes` directory
    Fixed,
}

impl Variant {
    /// `<commit>` or, with patches, `<commit>+<hash of the series>`.
    pub fn of_source_id(source_id: &str) -> Self {
        if source_id.contains('+') {
            Self::Fixed
        } else {
            Self::Standard
        }
    }

    /// From a `.json` of `gki/build.sh` or a state file; those from before there were two
    /// variants say nothing and mean the standard one.
    pub fn from_json(v: &Value) -> Self {
        match v.get("variant").and_then(Value::as_str) {
            Some("fixed") => Self::Fixed,
            Some(_) => Self::Standard,
            None => Self::of_source_id(v.get("source_id").and_then(Value::as_str).unwrap_or("")),
        }
    }

    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Standard => "standard",
            Self::Fixed => "fixed",
        }
    }
}

/// `<img>.json`, written next to the image by `gki/build.sh`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GkiImageInfo {
    pub target: String,
    pub model: String,
    pub rom: String,
    pub release: String,
    pub version: String,
    pub cam_version: u32,
    pub sha256: String,
    pub stock_boot_sha256: String,
    /// None: from a build.sh that did not say
    pub source_id: Option<String>,
    pub variant: Variant,
}

/// `gki-<target>-<version>.json` (or `gkifix-`), published with each release beside the kernel's `.Image.xz`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GkiKernelInfo {
    pub target: String,
    pub model: String,
    pub rom: String,
    pub release: String,
    pub version: String,
    pub cam_version: u32,
    pub source_id: String,
    pub variant: Variant,
    /// sha256 of the uncompressed Image
    pub kernel_sha256: String,
    pub stock_boot_sha256: String,
    /// sha256 of the kernel in the stock boot; None: from a release that did not say
    pub stock_kernel_sha256: Option<String>,
}

/// What the running device says about itself.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DeviceFacts {
    /// ro.product.model
    pub model: String,
    /// ro.build.display.id, e.g. TB323FU_CN_OPEN_USER_Q00020.0_A16_ZUXOS_2.0.12.088_ST_260610
    pub display_id: String,
    /// uname -r
    pub release: String,
}

/// `gki_pending.json`: what the next boot should run.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Pending {
    pub target: String,
    pub slot: String,
    pub release: String,
    pub version: String,
    pub cam_version: u32,
    pub sha256: String,
    /// None: written by a camd that did not compare it
    pub source_id: Option<String>,
    pub variant: Variant,
}

/// `gki_check.json`: what the first boot after flashing found.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CheckOutcome {
    pub target: String,
    pub ok: bool,
    pub problems: Vec<String>,
}

/// What the running kernel reports after boot.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RunningKernel {
    pub release: String,
    pub version: String,
    pub is_lkm: bool,
    pub cam_version: u32,
    /// empty when the kernel did not say
    pub source_id: String,
}

fn str_field(v: &Value, key: &str) -> Result<String> {
    v.get(key)
        .and_then(Value::as_str)
        .map(str::to_string)
        .with_context(|| format!("missing string field {key}"))
}

fn u32_field(v: &Value, key: &str) -> Result<u32> {
    v.get(key)
        .and_then(Value::as_u64)
        .and_then(|n| u32::try_from(n).ok())
        .with_context(|| format!("missing number field {key}"))
}

impl GkiImageInfo {
    pub fn from_json(v: &Value) -> Result<Self> {
        Ok(Self {
            target: str_field(v, "target")?,
            model: str_field(v, "model")?,
            rom: str_field(v, "rom")?,
            release: str_field(v, "release")?,
            version: str_field(v, "version")?,
            cam_version: u32_field(v, "cam_version")?,
            sha256: str_field(v, "sha256")?,
            stock_boot_sha256: str_field(v, "stock_boot_sha256")?,
            source_id: str_field(v, "source_id").ok(),
            variant: Variant::from_json(v),
        })
    }
}

impl GkiKernelInfo {
    pub fn from_json(v: &Value) -> Result<Self> {
        Ok(Self {
            target: str_field(v, "target")?,
            model: str_field(v, "model")?,
            rom: str_field(v, "rom")?,
            release: str_field(v, "release")?,
            version: str_field(v, "version")?,
            cam_version: u32_field(v, "cam_version")?,
            source_id: str_field(v, "source_id")?,
            variant: Variant::from_json(v),
            kernel_sha256: str_field(v, "kernel_sha256")?,
            stock_boot_sha256: str_field(v, "stock_boot_sha256")?,
            stock_kernel_sha256: str_field(v, "stock_kernel_sha256").ok(),
        })
    }

    /// The stock boot this kernel goes into, on a device that runs `rom`'s ROM or another one.
    pub fn stock_boot(&self, this_rom: bool) -> StockBoot<'_> {
        StockBoot {
            boot_sha256: this_rom.then_some(self.stock_boot_sha256.as_str()),
            kernel_sha256: self.stock_kernel_sha256.as_deref(),
        }
    }
}

/// How a stock boot is recognized: the ROM's whole image, or only the kernel in it when the ROM
/// is not one Cam has the image of.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct StockBoot<'a> {
    pub boot_sha256: Option<&'a str>,
    pub kernel_sha256: Option<&'a str>,
}

impl StockBoot<'_> {
    fn is_image(&self, boot: &[u8]) -> bool {
        self.boot_sha256
            .is_some_and(|want| sha256::digest(boot).eq_ignore_ascii_case(want))
    }

    fn has_kernel(&self, boot: &[u8]) -> bool {
        self.kernel_sha256.is_some_and(|want| {
            crate::gki_pack::kernel(boot)
                .is_ok_and(|kernel| sha256::digest(kernel).eq_ignore_ascii_case(want))
        })
    }

    pub fn matches(&self, boot: &[u8]) -> bool {
        self.is_image(boot) || self.has_kernel(boot)
    }

    /// Whether `copy` is the stock boot of what is in the partition now. Known by its kernel only,
    /// it could be an older ROM's: then the vbmeta, which Cam's boot keeps, has to be the same.
    fn matches_copy(&self, copy: &[u8], current: &[u8]) -> bool {
        self.is_image(copy)
            || (self.has_kernel(copy)
                && crate::gki_pack::vbmeta(copy).ok() == crate::gki_pack::vbmeta(current).ok())
    }
}

/// `gki_installed.json`: the Cam GKI kernel last written, for the Manager.
pub fn installed_json(target: &str, cam_version: u32, source_id: &str, variant: Variant) -> Value {
    json!({
        "target": target,
        "cam_version": cam_version,
        "source_id": source_id,
        "variant": variant.as_str(),
    })
}

/// Unpacks a release's `.Image.xz` (xz-utils, CRC64 check).
pub fn unpack_xz(reader: impl std::io::Read) -> Result<Vec<u8>> {
    use std::io::Read;
    let mut out = Vec::new();
    lzma_rust2::XzReader::new(std::io::BufReader::new(reader), false).read_to_end(&mut out)?;
    Ok(out)
}

/// Refuses a kernel whose bytes are not the ones its `.json` describes.
pub fn check_kernel(info: &GkiKernelInfo, kernel_sha256: &str) -> Result<()> {
    if !kernel_sha256.eq_ignore_ascii_case(&info.kernel_sha256) {
        bail!(
            "kernel sha256 {kernel_sha256} differs from {} in its .json: download it again",
            info.kernel_sha256
        );
    }
    Ok(())
}

/// Puts the kernel into a stock boot image, after checking that both are the ones its `.json`
/// describes.
pub fn patch_boot(info: &GkiKernelInfo, stock: &[u8], kernel: &[u8]) -> Result<Vec<u8>> {
    if !info.stock_boot(true).matches(stock) {
        bail!(
            "not the stock boot of ROM {} (sha256 {}, expected {}), nor one with its kernel",
            info.rom,
            sha256::digest(stock),
            info.stock_boot_sha256
        );
    }
    check_kernel(info, &sha256::digest(kernel))?;
    crate::gki_pack::pack(stock, kernel)
}

/// `boot-cam-gki-<version>.img` (`gkifix` for the fixed kernel), or the first free `-2`, `-3`...
/// when that name is taken.
pub fn patched_name(variant: Variant, cam_version: u32, exists: impl Fn(&str) -> bool) -> String {
    let kind = match variant {
        Variant::Standard => "gki",
        Variant::Fixed => "gkifix",
    };
    let base = format!("boot-cam-{kind}-{cam_version}");
    let mut name = format!("{base}.img");
    let mut n = 2;
    while exists(&name) {
        name = format!("{base}-{n}.img");
        n += 1;
    }
    name
}

fn read_json(path: &Path) -> Result<Value> {
    let text = fs::read_to_string(path).with_context(|| format!("read {}", path.display()))?;
    serde_json::from_str(&text).with_context(|| format!("parse {}", path.display()))
}

/// Patches a stock boot image file. It may be another supported ROM's, so the running device is
/// not checked, and nothing but the new file in `out_dir` is written.
pub fn patch(boot: &Path, kernel_xz: &Path, info_path: &Path, out_dir: &Path) -> Result<()> {
    let info = GkiKernelInfo::from_json(&read_json(info_path)?)?;
    println!(
        "- {} (stock kernel of ROM {}), Cam {}, {} kernel",
        info.target,
        info.rom,
        info.cam_version,
        info.variant.as_str()
    );
    let stock = fs::read(boot).with_context(|| format!("read {}", boot.display()))?;
    let file =
        fs::File::open(kernel_xz).with_context(|| format!("open {}", kernel_xz.display()))?;
    let kernel = unpack_xz(file).with_context(|| format!("unpack {}", kernel_xz.display()))?;
    let image = patch_boot(&info, &stock, &kernel)?;
    println!("- stock boot and kernel match, kernel replaced");
    let name = patched_name(info.variant, info.cam_version, |n| out_dir.join(n).exists());
    let out = out_dir.join(name);
    if let Err(e) = fs::write(&out, &image) {
        // a half-written boot image must not look flashable
        let _ = fs::remove_file(&out);
        return Err(e).with_context(|| format!("write {}", out.display()));
    }
    println!("- Output file is written to");
    println!("- {}", out.display());
    Ok(())
}

impl Pending {
    pub fn from_json(v: &Value) -> Result<Self> {
        Ok(Self {
            target: str_field(v, "target")?,
            slot: str_field(v, "slot")?,
            release: str_field(v, "release")?,
            version: str_field(v, "version")?,
            cam_version: u32_field(v, "cam_version")?,
            sha256: str_field(v, "sha256")?,
            source_id: str_field(v, "source_id").ok(),
            variant: Variant::from_json(v),
        })
    }

    pub fn to_json(&self) -> Value {
        json!({
            "target": self.target,
            "slot": self.slot,
            "release": self.release,
            "version": self.version,
            "cam_version": self.cam_version,
            "sha256": self.sha256,
            "source_id": self.source_id,
            "variant": self.variant.as_str(),
        })
    }
}

impl CheckOutcome {
    /// A failed check keeps what was flashed: a later boot that does run it clears the failure.
    pub fn to_json(&self, flashed: &Pending) -> Value {
        let mut v = json!({ "target": self.target, "ok": self.ok, "problems": self.problems });
        if !self.ok {
            v["flashed"] = flashed.to_json();
        }
        v
    }
}

/// What the running kernel has to be compared with: a kernel written and not booted yet, or one
/// whose check failed in an earlier boot.
pub fn flash_to_check(pending: Option<Value>, check: Option<&Value>) -> Option<Value> {
    pending.or_else(|| check?.get("flashed").cloned())
}

fn runs_rom(rom: &str, dev: &DeviceFacts) -> bool {
    dev.display_id.split('_').any(|part| part == rom)
}

/// Refuses a kernel built for another device, ROM or stock kernel.
pub fn check_device(model: &str, rom: &str, release: &str, dev: &DeviceFacts) -> Result<()> {
    check_model_and_release(model, release, dev)?;
    if !runs_rom(rom, dev) {
        bail!(
            "this kernel is for ROM {rom}, this device runs {}",
            dev.display_id
        );
    }
    Ok(())
}

/// Like `check_device` for a release's kernel, which may go into another ROM with the same stock
/// kernel: the `StockBoot` returned decides that from the boot partition itself.
pub fn check_kernel_device<'a>(
    info: &'a GkiKernelInfo,
    dev: &DeviceFacts,
) -> Result<StockBoot<'a>> {
    if info.stock_kernel_sha256.is_none() {
        check_device(&info.model, &info.rom, &info.release, dev)?;
    }
    check_model_and_release(&info.model, &info.release, dev)?;
    Ok(info.stock_boot(runs_rom(&info.rom, dev)))
}

fn check_model_and_release(model: &str, release: &str, dev: &DeviceFacts) -> Result<()> {
    if dev.model != model {
        bail!("this kernel is for {model}, this device is {}", dev.model);
    }
    if dev.release != release {
        bail!(
            "this kernel keeps kernel {release}, this device runs {}",
            dev.release
        );
    }
    Ok(())
}

/// Refuses an image whose bytes are not the ones `gki/build.sh` described.
pub fn check_image(info: &GkiImageInfo, image_sha256: &str) -> Result<()> {
    if !image_sha256.eq_ignore_ascii_case(&info.sha256) {
        bail!(
            "image sha256 {image_sha256} differs from {} in its .json",
            info.sha256
        );
    }
    Ok(())
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BackupAction {
    /// the copy of the stock boot partition is the right one: keep it as it is
    Keep,
    /// the partition is stock and there is no copy of it, or only an older ROM's: copy it
    Create,
}

/// The copy is only ever taken from a stock boot partition, so `restore` can always write it.
pub fn plan_backup(
    backup: Option<&[u8]>,
    current: &[u8],
    stock: &StockBoot<'_>,
) -> Result<BackupAction> {
    if stock.matches(current) {
        // a ROM update leaves the copy of the ROM before it
        return Ok(if backup == Some(current) {
            BackupAction::Keep
        } else {
            BackupAction::Create
        });
    }
    match backup {
        Some(copy) if stock.matches_copy(copy, current) => Ok(BackupAction::Keep),
        Some(_) => bail!(
            "boot partition is not stock, and the copy kept is not the stock boot this kernel \
             was built for: flash the stock boot first"
        ),
        None => bail!(
            "boot partition is not stock (sha256 {}) and no stock copy exists: \
             flash the stock boot first",
            sha256::digest(current)
        ),
    }
}

pub fn backup_file_name(slot: &str) -> String {
    format!("boot{slot}-stock.img")
}

/// Compares the running kernel with what was flashed.
pub fn evaluate_boot(pending: &Pending, running: &RunningKernel) -> CheckOutcome {
    let mut problems = Vec::new();
    if running.release != pending.release {
        problems.push(format!(
            "uname -r is {}, expected {}",
            running.release, pending.release
        ));
    }
    if running.version.trim_end() != pending.version {
        problems.push(format!(
            "/proc/version is {}, expected {}",
            running.version.trim_end(),
            pending.version
        ));
    }
    if running.is_lkm {
        problems.push("Cam runs as an LKM: the flashed kernel did not boot".to_string());
    }
    if running.cam_version != pending.cam_version {
        problems.push(format!(
            "Cam {} is running, {} was flashed",
            running.cam_version, pending.cam_version
        ));
    } else if let Some(want) = &pending.source_id
        && !running.is_lkm
        && !running.source_id.is_empty()
        && running.source_id != *want
    {
        // both variants of a release have the same version: the other one is still in boot
        problems.push(format!(
            "source {} is running, {want} ({}) was flashed",
            running.source_id,
            pending.variant.as_str()
        ));
    }
    CheckOutcome {
        target: pending.target.clone(),
        ok: problems.is_empty(),
        problems,
    }
}

/// Boots that reached boot-completed before the LKM may leave init_boot.
pub const STABLE_BOOTS: u32 = 2;

/// `gki_boots.json`: how often this GKI reached boot-completed.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Boots {
    pub cam_version: u32,
    pub count: u32,
    /// the last boot counted: boot-completed runs again after a soft reboot
    pub boot_id: String,
}

impl Boots {
    pub fn from_json(v: &Value) -> Result<Self> {
        Ok(Self {
            cam_version: u32_field(v, "cam_version")?,
            count: u32_field(v, "boots")?,
            boot_id: str_field(v, "boot_id")?,
        })
    }

    pub fn to_json(&self) -> Value {
        json!({
            "cam_version": self.cam_version,
            "boots": self.count,
            "boot_id": self.boot_id,
        })
    }
}

/// The count after this boot. `first` is the boot that checked the flash. Without a count a later
/// boot is the second one at least: the GKI was installed by a camd that did not count.
pub fn count_boot(prev: Option<&Boots>, cam_version: u32, boot_id: &str, first: bool) -> Boots {
    let count = match prev.filter(|p| p.cam_version == cam_version && !first) {
        Some(p) if p.boot_id == boot_id => p.count,
        Some(p) => p.count.saturating_add(1),
        None if first => 1,
        None => 2,
    };
    Boots {
        cam_version,
        count,
        boot_id: boot_id.to_string(),
    }
}

/// What decides whether the running GKI has proved itself.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GkiHealth {
    pub is_lkm: bool,
    pub cam_version: u32,
    /// a kernel was written and not booted yet
    pub pending: bool,
    /// `gki_installed.json`'s version
    pub installed: Option<u32>,
    /// of the running kernel
    pub variant: Variant,
    /// `gki_installed.json`'s
    pub installed_variant: Variant,
    /// how the first boot after the flash went
    pub check_ok: Option<bool>,
    pub boots: u32,
}

/// Why the running GKI does not count as stable yet.
pub fn check_stable(h: &GkiHealth) -> Result<()> {
    if h.is_lkm {
        bail!("Cam runs as an LKM, not from the GKI kernel");
    }
    if h.pending {
        bail!("a GKI kernel was written and has not booted yet: reboot first");
    }
    if h.installed != Some(h.cam_version) || h.installed_variant != h.variant {
        bail!("the running kernel is not the GKI Cam installed");
    }
    if h.check_ok != Some(true) {
        bail!("the first boot of this GKI was not checked as good");
    }
    if h.boots < STABLE_BOOTS {
        bail!(
            "this GKI booted {} time(s), {STABLE_BOOTS} are needed: reboot and try again",
            h.boots
        );
    }
    Ok(())
}

pub fn kept_lkm_file_name(slot: &str) -> String {
    format!("init_boot{slot}-lkm.img")
}

#[cfg(target_os = "android")]
pub use device::{
    check_after_boot, flash, install_kernel, remove_lkm, restore, restore_for_uninstall, status,
};

#[cfg(target_os = "android")]
mod device {
    use std::fs::{self, OpenOptions};
    use std::io::{Read, Write};
    use std::path::{Path, PathBuf};

    use anyhow::{Context, Result, bail};
    use log::{info, warn};
    use serde_json::{Value, json};

    use super::{
        BackupAction, Boots, DeviceFacts, GkiHealth, GkiImageInfo, GkiKernelInfo, Pending,
        RunningKernel, StockBoot, Variant, backup_file_name, check_device, check_image,
        check_kernel, check_kernel_device, check_stable, count_boot, evaluate_boot, flash_to_check,
        installed_json, kept_lkm_file_name, plan_backup, read_json, unpack_xz,
    };
    use crate::{assets, boot_patch, defs, stock_init_boot, supercalls, utils};

    fn slot() -> String {
        utils::getprop("ro.boot.slot_suffix").unwrap_or_default()
    }

    fn boot_partition(slot: &str) -> PathBuf {
        PathBuf::from(format!("/dev/block/by-name/boot{slot}"))
    }

    fn backup_path(slot: &str) -> PathBuf {
        Path::new(defs::GKI_DIR).join(backup_file_name(slot))
    }

    fn kernel_release() -> Result<String> {
        Ok(fs::read_to_string("/proc/sys/kernel/osrelease")?
            .trim()
            .to_string())
    }

    fn device_facts() -> Result<DeviceFacts> {
        Ok(DeviceFacts {
            model: utils::getprop("ro.product.model").unwrap_or_default(),
            display_id: utils::getprop("ro.build.display.id").unwrap_or_default(),
            release: kernel_release()?,
        })
    }

    fn write_json(path: &str, value: &Value) -> Result<()> {
        fs::create_dir_all(defs::GKI_DIR)?;
        let tmp = format!("{path}.tmp");
        fs::write(&tmp, serde_json::to_string_pretty(value)?)?;
        fs::rename(&tmp, path)?;
        Ok(())
    }

    /// Writes `data` to the partition and reads it back.
    fn write_partition(dev: &Path, data: &[u8]) -> Result<()> {
        let mut f = OpenOptions::new()
            .write(true)
            .open(dev)
            .with_context(|| format!("open {}", dev.display()))?;
        f.write_all(data)?;
        f.sync_all()?;
        drop(f);
        let back = fs::read(dev)?;
        if back.len() < data.len() || back[..data.len()] != *data {
            bail!("{} does not read back what was written", dev.display());
        }
        Ok(())
    }

    /// The stock boot partition: the partition itself when it is stock (then copied), or the
    /// copy kept by an earlier flash.
    fn stock_boot(slot: &str, current: &[u8], stock: &StockBoot<'_>) -> Result<Vec<u8>> {
        let backup = backup_path(slot);
        let kept = if backup.exists() {
            Some(fs::read(&backup).with_context(|| format!("read {}", backup.display()))?)
        } else {
            None
        };
        match plan_backup(kept.as_deref(), current, stock)? {
            BackupAction::Keep => {
                println!("- stock boot{slot}: kept copy {}", backup.display());
                kept.context("no stock copy")
            }
            BackupAction::Create => {
                fs::create_dir_all(defs::GKI_DIR)?;
                let tmp = backup.with_extension("tmp");
                fs::write(&tmp, current)?;
                fs::rename(&tmp, &backup)?;
                println!("- stock boot{slot} kept at {}", backup.display());
                Ok(current.to_vec())
            }
        }
    }

    fn write_boot(slot: &str, image: &[u8], pending: &Pending, installed: &Value) -> Result<()> {
        println!("- writing boot{slot}");
        write_partition(&boot_partition(slot), image)?;
        write_json(defs::GKI_PENDING_PATH, &pending.to_json())?;
        write_json(defs::GKI_INSTALLED_PATH, installed)?;
        let _ = fs::remove_file(defs::GKI_CHECK_PATH);
        let _ = fs::remove_file(defs::GKI_BOOTS_PATH);
        println!(
            "- {} (Cam {}, {} kernel) written to boot{slot}; reboot to run it",
            pending.target,
            pending.cam_version,
            pending.variant.as_str()
        );
        Ok(())
    }

    pub fn flash(image: &Path) -> Result<()> {
        let info_path = PathBuf::from(format!("{}.json", image.display()));
        let info = GkiImageInfo::from_json(&read_json(&info_path)?)?;
        check_device(&info.model, &info.rom, &info.release, &device_facts()?)?;
        let data = fs::read(image).with_context(|| format!("read {}", image.display()))?;
        check_image(&info, &sha256::digest(data.as_slice()))?;

        let slot = slot();
        let current = fs::read(boot_partition(&slot))?;
        if current.len() != data.len() {
            bail!(
                "boot{slot} is {} bytes, the image {} bytes",
                current.len(),
                data.len()
            );
        }
        let stock = StockBoot {
            boot_sha256: Some(&info.stock_boot_sha256),
            kernel_sha256: None,
        };
        stock_boot(&slot, &current, &stock)?;
        let pending = Pending {
            target: info.target.clone(),
            slot: slot.clone(),
            release: info.release.clone(),
            version: info.version.clone(),
            cam_version: info.cam_version,
            sha256: info.sha256.clone(),
            source_id: info.source_id.clone(),
            variant: info.variant,
        };
        // an image from an older build.sh does not say its source: the running kernel's, as before
        let source_id = info
            .source_id
            .clone()
            .unwrap_or_else(|| supercalls::get_source_id().unwrap_or_default());
        write_boot(
            &slot,
            &data,
            &pending,
            &installed_json(&info.target, info.cam_version, &source_id, info.variant),
        )
    }

    /// `gki-<target>-<version>.Image.xz` + `.json` from a release (the Manager downloads them).
    pub fn install_kernel(image_xz: &Path, info_path: &Path) -> Result<()> {
        let info = GkiKernelInfo::from_json(&read_json(info_path)?)?;
        println!(
            "- {} for Cam {}, {} kernel",
            info.target,
            info.cam_version,
            info.variant.as_str()
        );
        let wanted = check_kernel_device(&info, &device_facts()?)?;
        let file =
            fs::File::open(image_xz).with_context(|| format!("open {}", image_xz.display()))?;
        let kernel = unpack_xz(file).with_context(|| format!("unpack {}", image_xz.display()))?;
        check_kernel(&info, &sha256::digest(kernel.as_slice()))?;
        println!("- kernel unpacked, sha256 matches");

        let slot = slot();
        let current = fs::read(boot_partition(&slot))?;
        let stock = stock_boot(&slot, &current, &wanted)?;
        println!("- the stock kernel is the one this kernel was built from");
        let image = crate::gki_pack::pack(&stock, &kernel)?;
        let pending = Pending {
            target: info.target.clone(),
            slot: slot.clone(),
            release: info.release.clone(),
            version: info.version.clone(),
            cam_version: info.cam_version,
            sha256: sha256::digest(image.as_slice()),
            source_id: Some(info.source_id.clone()),
            variant: info.variant,
        };
        write_boot(
            &slot,
            &image,
            &pending,
            &installed_json(
                &info.target,
                info.cam_version,
                &info.source_id,
                info.variant,
            ),
        )
    }

    fn init_boot_partition(slot: &str) -> PathBuf {
        PathBuf::from(format!("/dev/block/by-name/init_boot{slot}"))
    }

    fn kept_lkm_path(slot: &str) -> PathBuf {
        Path::new(defs::GKI_DIR).join(kept_lkm_file_name(slot))
    }

    /// Writes init_boot and reads it back; puts `before` back when that fails.
    fn write_init_boot(slot: &str, image: &[u8], before: &[u8]) -> Result<()> {
        let dev = init_boot_partition(slot);
        if image.len() != before.len() {
            bail!(
                "init_boot{slot} is {} bytes, the image {} bytes",
                before.len(),
                image.len()
            );
        }
        let path = dev.display().to_string();
        println!("- writing init_boot{slot}");
        let written = boot_patch::flash_partition(&path, image).and_then(|()| {
            if fs::read(&dev)? == image {
                Ok(())
            } else {
                bail!("{path} does not read back what was written")
            }
        });
        if let Err(e) = written {
            println!("- {e:#}; putting the old init_boot back");
            write_partition(&dev, before).context("the old init_boot could not be put back")?;
            return Err(e);
        }
        Ok(())
    }

    /// Whether boot holds the stock image again, from the header and the first MB of the kernel
    /// (Cam's kernel differs in both). None without a stock copy to compare with.
    fn boot_is_stock(slot: &str) -> Option<bool> {
        let head = |path: &Path| -> Option<Vec<u8>> {
            let mut buf = vec![0u8; 4096 + (1 << 20)];
            fs::File::open(path).ok()?.read_exact(&mut buf).ok()?;
            Some(buf)
        };
        Some(head(&backup_path(slot))? == head(&boot_partition(slot))?)
    }

    fn running_variant() -> Variant {
        Variant::of_source_id(&supercalls::get_source_id().unwrap_or_default())
    }

    fn health() -> GkiHealth {
        let read = |p: &str| read_json(Path::new(p)).ok();
        let cam_version = supercalls::get_info().version;
        let installed = read(defs::GKI_INSTALLED_PATH);
        GkiHealth {
            is_lkm: supercalls::is_lkm(),
            cam_version,
            pending: Path::new(defs::GKI_PENDING_PATH).exists(),
            variant: running_variant(),
            installed_variant: installed
                .as_ref()
                .map_or(Variant::Standard, Variant::from_json),
            installed: installed.and_then(|v| super::u32_field(&v, "cam_version").ok()),
            check_ok: read(defs::GKI_CHECK_PATH).and_then(|v| v["ok"].as_bool()),
            boots: read(defs::GKI_BOOTS_PATH)
                .and_then(|v| Boots::from_json(&v).ok())
                .filter(|b| b.cam_version == cam_version)
                .map_or(0, |b| b.count),
        }
    }

    /// How to rebuild this ROM's stock init_boot; None for a ROM that is not in targets.json.
    fn recipe_of(dev: &DeviceFacts) -> Option<stock_init_boot::Recipe<'static>> {
        stock_init_boot::recipe_for(|model, rom| {
            check_device(model, rom, &dev.release, dev).is_ok()
        })
    }

    /// Writes the stock init_boot back: only boot still differs from the ROM.
    pub fn remove_lkm() -> Result<()> {
        check_stable(&health())?;
        let slot = slot();
        let patched = fs::read(init_boot_partition(&slot))?;
        if !stock_init_boot::contents(&patched)?.lkm {
            bail!("init_boot{slot} has no Cam LKM");
        }
        let dev = device_facts()?;
        let recipe = recipe_of(&dev)
            .with_context(|| format!("the stock init_boot of {} is not known", dev.display_id))?;
        println!("- rebuilding the stock init_boot of ROM {}", recipe.rom);
        let stock = stock_init_boot::rebuild(&recipe, &patched)?.with_context(|| {
            format!(
                "init_boot{slot} does not come from the stock image of ROM {}; nothing written",
                recipe.rom
            )
        })?;
        println!("- sha256 matches the ROM: {}", recipe.sha256);

        // its options come along when `restore` puts the LKM back
        let kept = kept_lkm_path(&slot);
        fs::create_dir_all(defs::GKI_DIR)?;
        let tmp = kept.with_extension("tmp");
        let mut file = fs::File::create(&tmp)?;
        file.write_all(&patched)?;
        file.sync_all()?;
        fs::rename(&tmp, &kept)?;
        println!("- patched init_boot{slot} kept at {}", kept.display());

        write_init_boot(&slot, &stock, &patched)?;
        println!("- stock init_boot{slot} written; reboot to run without the LKM's init");
        Ok(())
    }

    /// Puts the LKM back when init_boot has none, so that a stock boot still has root.
    fn ensure_lkm(slot: &str) -> Result<()> {
        let current = fs::read(init_boot_partition(slot))?;
        if stock_init_boot::contents(&current)?.lkm {
            return Ok(());
        }
        println!("- init_boot{slot} has no LKM: installing it first");
        let kmi = boot_patch::get_current_kmi()?;
        let name = format!("{kmi}_camsu.ko");
        let asset = |name: &str| -> Result<Vec<u8>> {
            let data = assets::get_asset(name).with_context(|| format!("no {name} in camd"))?;
            Ok((*data).as_ref().to_vec())
        };
        let kept_path = kept_lkm_path(slot);
        let kept = fs::read(&kept_path).ok();
        if kept.is_some() {
            println!("- with the options it had before");
        }
        let image =
            stock_init_boot::add_lkm(&current, kept.as_deref(), asset("caminit")?, asset(&name)?)?;
        write_init_boot(slot, &image, &current)?;
        let _ = fs::remove_file(&kept_path);
        println!("- LKM for {kmi} (Cam {}) installed", defs::VERSION_CODE);
        Ok(())
    }

    fn write_stock_boot(slot: &str, stock: &[u8]) -> Result<()> {
        println!("- writing the stock boot{slot}");
        write_partition(&boot_partition(slot), stock)?;
        for state in [
            defs::GKI_PENDING_PATH,
            defs::GKI_CHECK_PATH,
            defs::GKI_INSTALLED_PATH,
            defs::GKI_BOOTS_PATH,
        ] {
            let _ = fs::remove_file(state);
        }
        Ok(())
    }

    pub fn restore() -> Result<()> {
        let slot = slot();
        let backup = backup_path(&slot);
        if !backup.exists() {
            bail!("no stock boot copy at {}", backup.display());
        }
        let data = fs::read(&backup)?;
        // a failure here leaves boot alone: the GKI still runs
        ensure_lkm(&slot).context("the LKM could not be put back, boot was not changed")?;
        write_stock_boot(&slot, &data)?;
        println!("- stock boot{slot} written back; reboot to load Cam as an LKM");
        Ok(())
    }

    /// Permanent uninstall: the stock boot back when Cam's GKI is in it. True when init_boot
    /// still has the LKM to remove.
    pub fn restore_for_uninstall() -> Result<bool> {
        let built_in = !supercalls::is_lkm() && supercalls::get_info().version != 0;
        let written = Path::new(defs::GKI_INSTALLED_PATH).exists()
            || Path::new(defs::GKI_PENDING_PATH).exists();
        if !built_in && !written {
            return Ok(true);
        }
        let slot = slot();
        let backup = backup_path(&slot);
        if backup.exists() {
            write_stock_boot(&slot, &fs::read(&backup)?)?;
        } else if built_in {
            bail!(
                "Cam is built into the running kernel and there is no stock boot copy at {}: \
                 flash the stock boot first. Nothing was removed",
                backup.display()
            );
        }
        if !built_in {
            return Ok(true);
        }
        let init_boot = fs::read(init_boot_partition(&slot))?;
        Ok(stock_init_boot::contents(&init_boot)?.lkm)
    }

    pub fn status() -> Result<()> {
        let slot = slot();
        let read = |p: &str| read_json(Path::new(p)).ok();
        let health = health();
        let init_boot = fs::read(init_boot_partition(&slot))
            .ok()
            .and_then(|image| stock_init_boot::contents(&image).ok());
        let out = json!({
            "lkm": health.is_lkm,
            "version": health.cam_version,
            "variant": health.variant.as_str(),
            "release": kernel_release().unwrap_or_default(),
            "slot": slot,
            "stock_backup": backup_path(&slot).exists(),
            "source_id": supercalls::get_source_id().unwrap_or_default(),
            "installed": read(defs::GKI_INSTALLED_PATH),
            "pending": read(defs::GKI_PENDING_PATH),
            "check": read(defs::GKI_CHECK_PATH),
            "boots": health.boots,
            "stable": check_stable(&health).is_ok(),
            // null: no init_boot, or it could not be read
            "init_boot_lkm": init_boot.as_ref().map(|c| c.lkm),
            "init_boot_lkm_version": init_boot.as_ref().and_then(|c| c.lkm_version),
            "boot_is_stock": boot_is_stock(&slot),
            // false: `remove-lkm` cannot rebuild this ROM's init_boot
            "init_boot_known": device_facts().is_ok_and(|dev| recipe_of(&dev).is_some()),
            "block_modules": init_boot.map_or_default(|c| c.block_modules),
        });
        println!("{}", serde_json::to_string_pretty(&out)?);
        Ok(())
    }

    /// One more boot of the installed GKI that got this far.
    fn count_this_boot(first: bool) {
        let h = health();
        if h.is_lkm || h.installed != Some(h.cam_version) || h.check_ok != Some(true) {
            return;
        }
        let Ok(boot_id) = fs::read_to_string("/proc/sys/kernel/random/boot_id") else {
            return;
        };
        let prev = read_json(Path::new(defs::GKI_BOOTS_PATH))
            .and_then(|v| Boots::from_json(&v))
            .ok();
        let boots = count_boot(prev.as_ref(), h.cam_version, boot_id.trim(), first);
        if let Err(e) = write_json(defs::GKI_BOOTS_PATH, &boots.to_json()) {
            warn!("gki: save boot count failed: {e:#}");
        }
    }

    /// At boot-completed: compares the running kernel with the last flash until it runs once, and
    /// counts the boots of a good one.
    pub fn check_after_boot() {
        let read = |p: &str| read_json(Path::new(p)).ok();
        let Some(value) = flash_to_check(
            read(defs::GKI_PENDING_PATH),
            read(defs::GKI_CHECK_PATH).as_ref(),
        ) else {
            count_this_boot(false);
            return;
        };
        let pending = match Pending::from_json(&value) {
            Ok(p) => p,
            Err(e) => {
                warn!("gki: bad pending state: {e:#}");
                let _ = fs::remove_file(defs::GKI_PENDING_PATH);
                return;
            }
        };
        let running = RunningKernel {
            release: kernel_release().unwrap_or_default(),
            version: fs::read_to_string("/proc/version").unwrap_or_default(),
            is_lkm: supercalls::is_lkm(),
            cam_version: supercalls::get_info().version,
            source_id: supercalls::get_source_id().unwrap_or_default(),
        };
        let outcome = evaluate_boot(&pending, &running);
        if outcome.ok {
            info!("gki: {} booted as flashed", pending.target);
        } else {
            warn!(
                "gki: {} check failed: {:?}",
                pending.target, outcome.problems
            );
        }
        if let Err(e) = write_json(defs::GKI_CHECK_PATH, &outcome.to_json(&pending)) {
            warn!("gki: save check failed: {e:#}");
        }
        let _ = fs::remove_file(defs::GKI_PENDING_PATH);
        count_this_boot(true);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::gki_pack::{
        pack,
        tests::{boot, boot_of_other_rom},
    };

    const RELEASE: &str = "6.12.30-android16-5-g1750f757fabe-ab13938768-4k";
    const VERSION: &str = "Linux version 6.12.30-android16-5-g1750f757fabe-ab13938768-4k (kleaf@build-host) #1 SMP PREEMPT Thu Aug 14 19:19:26 UTC 2025";
    const STOCK: &str = "5173be64d8f33749f477d59196367bdeee9536080109fb152a659a51b9ac0073";

    const SOURCE_ID: &str = "4251b00d404c6d5ebfdb3c9dfe0e973668a9124c";
    const FIXED_ID: &str = "4251b00d404c6d5ebfdb3c9dfe0e973668a9124c+a1b2c3";

    fn info() -> GkiImageInfo {
        GkiImageInfo {
            target: "y700g5-088".into(),
            model: "TB323FU".into(),
            rom: "2.0.12.088".into(),
            release: RELEASE.into(),
            version: VERSION.into(),
            cam_version: 33383,
            sha256: "ab".repeat(32),
            stock_boot_sha256: STOCK.into(),
            source_id: None,
            variant: Variant::Standard,
        }
    }

    fn device() -> DeviceFacts {
        DeviceFacts {
            model: "TB323FU".into(),
            display_id: "TB323FU_CN_OPEN_USER_Q00020.0_A16_ZUXOS_2.0.12.088_ST_260610".into(),
            release: RELEASE.into(),
        }
    }

    fn pending() -> Pending {
        Pending {
            target: "y700g5-088".into(),
            slot: "_b".into(),
            release: RELEASE.into(),
            version: VERSION.into(),
            cam_version: 33383,
            sha256: "ab".repeat(32),
            source_id: Some(SOURCE_ID.into()),
            variant: Variant::Standard,
        }
    }

    fn running() -> RunningKernel {
        RunningKernel {
            release: RELEASE.into(),
            version: format!("{VERSION}\n"),
            is_lkm: false,
            cam_version: 33383,
            source_id: SOURCE_ID.into(),
        }
    }

    fn check_device_info(i: &GkiImageInfo, dev: &DeviceFacts) -> Result<()> {
        check_device(&i.model, &i.rom, &i.release, dev)
    }

    fn kernel_info() -> GkiKernelInfo {
        GkiKernelInfo {
            target: "y700g5-088".into(),
            model: "TB323FU".into(),
            rom: "2.0.12.088".into(),
            release: RELEASE.into(),
            version: VERSION.into(),
            cam_version: 33390,
            source_id: SOURCE_ID.into(),
            variant: Variant::Standard,
            kernel_sha256: "cd".repeat(32),
            stock_boot_sha256: STOCK.into(),
            stock_kernel_sha256: None,
        }
    }

    /// ZUXOS 2.0.12.043: not in targets.json, with the stock kernel of 088 (report RN7P6QU).
    fn other_rom() -> DeviceFacts {
        DeviceFacts {
            display_id: "TB323FU_CN_OPEN_USER_Q00020.0_A16_ZUXOS_2.0.12.043_ST_260515".into(),
            ..device()
        }
    }

    const STOCK_KERNEL: &[u8] = b"stock kernel";

    /// The kernel of a release built from `STOCK_KERNEL` for the ROM of `gki_pack::tests::boot`.
    fn shared_info() -> GkiKernelInfo {
        GkiKernelInfo {
            stock_boot_sha256: sha256::digest(boot(STOCK_KERNEL)),
            stock_kernel_sha256: Some(sha256::digest(STOCK_KERNEL)),
            ..kernel_info()
        }
    }

    #[test]
    fn kernel_info_reads_ci_json() {
        // gki-<target>-<version>.json as gki/build.sh --image-only writes it
        let v: Value = serde_json::from_str(&format!(
            r#"{{"target": "y700g5-088", "model": "TB323FU", "rom": "2.0.12.088",
               "release": "{RELEASE}", "version": "{VERSION}", "cam_version": 33390,
               "source_id": "4251b00d404c6d5ebfdb3c9dfe0e973668a9124c",
               "kernel_sha256": "{}", "stock_boot_sha256": "{STOCK}"}}"#,
            "cd".repeat(32)
        ))
        .unwrap();
        assert_eq!(GkiKernelInfo::from_json(&v).unwrap(), kernel_info());
        assert!(GkiKernelInfo::from_json(&json!({"target": "y700g5-088"})).is_err());
        let mut v = v;
        v["stock_kernel_sha256"] = json!("ef");
        let info = GkiKernelInfo::from_json(&v).unwrap();
        assert_eq!(info.stock_kernel_sha256.as_deref(), Some("ef"));
    }

    #[test]
    fn another_rom_needs_the_stock_kernel_sha() {
        // releases up to 1.2.7 do not say which stock kernel theirs was built from
        assert!(check_kernel_device(&kernel_info(), &other_rom()).is_err());
        let info = shared_info();
        let stock = check_kernel_device(&info, &other_rom()).unwrap();
        // its boot image is another one, so only the kernel can tell
        assert_eq!(stock.boot_sha256, None);
        assert!(stock.matches(&boot_of_other_rom(STOCK_KERNEL)));
        assert!(!stock.matches(&boot_of_other_rom(b"another kernel")));
        assert!(!stock.matches(b"not a boot image"));

        let listed = check_kernel_device(&info, &device()).unwrap();
        assert_eq!(listed.boot_sha256, Some(info.stock_boot_sha256.as_str()));
        let other_model = DeviceFacts {
            model: "TB322FC".into(),
            ..other_rom()
        };
        assert!(check_kernel_device(&info, &other_model).is_err());
        let other_kernel = DeviceFacts {
            release: "6.12.38-android16-5-gdeadbeef-ab14000000-4k".into(),
            ..other_rom()
        };
        assert!(check_kernel_device(&info, &other_kernel).is_err());
    }

    #[test]
    fn refuses_kernel_sha_mismatch() {
        assert!(check_kernel(&kernel_info(), &"ab".repeat(32)).is_err());
        check_kernel(&kernel_info(), &"CD".repeat(32)).unwrap();
    }

    #[test]
    fn install_uses_stock_copy() {
        // an update over a GKI boot: the partition is not stock, the copy is used
        let info = shared_info();
        for (stock, wanted) in [
            (boot(STOCK_KERNEL), info.stock_boot(true)),
            (boot_of_other_rom(STOCK_KERNEL), info.stock_boot(false)),
        ] {
            let gki = pack(&stock, b"cam kernel").unwrap();
            assert_eq!(
                plan_backup(Some(&stock), &gki, &wanted).unwrap(),
                BackupAction::Keep
            );
            assert!(plan_backup(None, &gki, &wanted).is_err());
            assert!(plan_backup(Some(&gki), &gki, &wanted).is_err());
        }
    }

    #[test]
    fn copy_of_an_older_rom_is_not_used() {
        let info = shared_info();
        let (old, new) = (boot(STOCK_KERNEL), boot_of_other_rom(STOCK_KERNEL));
        // the partition is the new ROM's stock boot: copy that one
        assert_eq!(
            plan_backup(Some(&old), &new, &info.stock_boot(false)).unwrap(),
            BackupAction::Create
        );
        // the new ROM's boot already holds a Cam kernel (fastboot): the old copy is no way back
        let gki = pack(&new, b"cam kernel").unwrap();
        assert!(plan_backup(Some(&old), &gki, &info.stock_boot(false)).is_err());
    }

    #[test]
    fn unpacks_xz_utils_output() {
        // printf "cam gki kernel" | xz -9
        const XZ: &[u8] = &[
            0xfd, 0x37, 0x7a, 0x58, 0x5a, 0x00, 0x00, 0x04, 0xe6, 0xd6, 0xb4, 0x46, 0x04, 0xc0,
            0x12, 0x0e, 0x21, 0x01, 0x1c, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x54, 0x51, 0x44, 0xbe, 0x01, 0x00, 0x0d, 0x63, 0x61, 0x6d, 0x20, 0x67, 0x6b, 0x69,
            0x20, 0x6b, 0x65, 0x72, 0x6e, 0x65, 0x6c, 0x00, 0x00, 0x00, 0x62, 0xc3, 0x61, 0x51,
            0xf9, 0x86, 0x74, 0xde, 0x00, 0x01, 0x2e, 0x0e, 0x00, 0x91, 0x39, 0xcc, 0x1f, 0xb6,
            0xf3, 0x7d, 0x01, 0x00, 0x00, 0x00, 0x00, 0x04, 0x59, 0x5a,
        ];
        assert_eq!(unpack_xz(XZ).unwrap(), b"cam gki kernel");
        let mut broken = XZ.to_vec();
        broken[40] ^= 0xff;
        assert!(unpack_xz(broken.as_slice()).is_err());
    }

    #[test]
    fn patch_boot_checks_stock_and_kernel() {
        let kernel = b"cam gki kernel".repeat(400);
        let stock = boot(STOCK_KERNEL);
        let mut info = kernel_info();
        info.stock_boot_sha256 = sha256::digest(stock.as_slice());
        info.kernel_sha256 = sha256::digest(kernel.as_slice());
        assert_eq!(
            patch_boot(&info, &stock, &kernel).unwrap(),
            pack(&stock, &kernel).unwrap()
        );
        // a ROM without its own target, around the same stock kernel
        let other = boot_of_other_rom(STOCK_KERNEL);
        assert!(patch_boot(&info, &other, &kernel).is_err());
        info.stock_kernel_sha256 = Some(sha256::digest(STOCK_KERNEL));
        assert_eq!(
            patch_boot(&info, &other, &kernel).unwrap(),
            pack(&other, &kernel).unwrap()
        );

        // an already patched boot, or another ROM's
        let patched = patch_boot(&info, &stock, &kernel).unwrap();
        let err = patch_boot(&info, &patched, &kernel).unwrap_err();
        assert!(err.to_string().contains("2.0.12.088"), "{err}");
        assert!(patch_boot(&info, &[], &kernel).is_err());
        assert!(patch_boot(&info, &stock, b"other kernel").is_err());
    }

    #[test]
    fn variant_comes_from_the_json_or_the_source_id() {
        assert_eq!(Variant::of_source_id(SOURCE_ID), Variant::Standard);
        assert_eq!(Variant::of_source_id(FIXED_ID), Variant::Fixed);
        assert_eq!(Variant::of_source_id(""), Variant::Standard);
        let of = |v: Value| Variant::from_json(&v);
        assert_eq!(of(json!({ "variant": "fixed" })), Variant::Fixed);
        assert_eq!(of(json!({ "variant": "standard" })), Variant::Standard);
        // releases and state files from before there were two
        assert_eq!(of(json!({ "source_id": SOURCE_ID })), Variant::Standard);
        assert_eq!(of(json!({ "source_id": FIXED_ID })), Variant::Fixed);
        assert_eq!(of(json!({})), Variant::Standard);
        for v in [Variant::Standard, Variant::Fixed] {
            assert_eq!(of(json!({ "variant": v.as_str() })), v);
        }
    }

    #[test]
    fn evaluate_boot_other_variant_is_failure() {
        // both variants of a release have the same version number
        let fixed = Pending {
            source_id: Some(FIXED_ID.into()),
            variant: Variant::Fixed,
            ..pending()
        };
        let out = evaluate_boot(&fixed, &running());
        assert!(!out.ok);
        assert_eq!(out.problems.len(), 1, "{:?}", out.problems);
        let run = RunningKernel {
            source_id: FIXED_ID.into(),
            ..running()
        };
        assert!(evaluate_boot(&fixed, &run).ok);
        assert!(!evaluate_boot(&pending(), &run).ok);
        // a pending state written by an older camd does not say which source it is
        let old = Pending {
            source_id: None,
            ..pending()
        };
        assert!(evaluate_boot(&old, &run).ok);
    }

    #[test]
    fn pending_of_an_older_camd_still_reads() {
        let mut v = pending().to_json();
        let map = v.as_object_mut().unwrap();
        map.remove("source_id");
        map.remove("variant");
        let p = Pending::from_json(&v).unwrap();
        assert_eq!(p.source_id, None);
        assert_eq!(p.variant, Variant::Standard);
        assert_eq!(Pending::from_json(&p.to_json()).unwrap(), p);
    }

    #[test]
    fn patched_name_never_overwrites() {
        let patched_name = |version, exists: &dyn Fn(&str) -> bool| {
            patched_name(Variant::Standard, version, exists)
        };
        assert_eq!(patched_name(33400, &|_| false), "boot-cam-gki-33400.img");
        assert_eq!(
            super::patched_name(Variant::Fixed, 33430, |_| false),
            "boot-cam-gkifix-33430.img"
        );
        let taken = ["boot-cam-gki-33400.img", "boot-cam-gki-33400-2.img"];
        assert_eq!(
            patched_name(33400, &|n| taken.contains(&n)),
            "boot-cam-gki-33400-3.img"
        );
    }

    #[test]
    fn installed_json_fields() {
        let v = installed_json("y700g5-088", 33390, "abc", Variant::Fixed);
        assert_eq!(v["variant"], "fixed");
        assert_eq!(v["target"], "y700g5-088");
        assert_eq!(v["cam_version"], 33390);
        assert_eq!(v["source_id"], "abc");
    }

    #[test]
    fn reads_build_sh_json() {
        // the .img.json gki/build.sh writes
        let v: Value = serde_json::from_str(&format!(
            r#"{{"model": "TB323FU", "rom": "2.0.12.088", "release": "{RELEASE}",
               "version": "{VERSION}", "stock_boot_sha256": "{STOCK}",
               "target": "y700g5-088", "cam_version": 33383, "sha256": "{}"}}"#,
            "ab".repeat(32)
        ))
        .unwrap();
        assert_eq!(GkiImageInfo::from_json(&v).unwrap(), info());
        assert!(GkiImageInfo::from_json(&json!({"model": "TB323FU"})).is_err());
        let mut v = v;
        v["source_id"] = json!(FIXED_ID);
        v["variant"] = json!("fixed");
        let fixed = GkiImageInfo::from_json(&v).unwrap();
        assert_eq!(fixed.source_id.as_deref(), Some(FIXED_ID));
        assert_eq!(fixed.variant, Variant::Fixed);
    }

    #[test]
    fn pending_round_trips() {
        assert_eq!(Pending::from_json(&pending().to_json()).unwrap(), pending());
    }

    #[test]
    fn accepts_matching_device() {
        check_device_info(&info(), &device()).unwrap();
    }

    #[test]
    fn refuses_other_model() {
        let dev = DeviceFacts {
            model: "TB322FC".into(),
            ..device()
        };
        assert!(check_device_info(&info(), &dev).is_err());
    }

    #[test]
    fn refuses_other_rom() {
        let dev = DeviceFacts {
            display_id: "TB323FU_CN_OPEN_USER_Q00020.0_A16_ZUXOS_2.0.12.043_ST_260610".into(),
            ..device()
        };
        assert!(check_device_info(&info(), &dev).is_err());
        // a ROM id that only contains the wanted one is another ROM
        let dev = DeviceFacts {
            display_id: "TB323FU_ZUXOS_12.0.12.0880_ST".into(),
            ..device()
        };
        assert!(check_device_info(&info(), &dev).is_err());
    }

    #[test]
    fn refuses_other_kernel_release() {
        let dev = DeviceFacts {
            release: "6.12.38-android16-5-gdeadbeef-ab14000000-4k".into(),
            ..device()
        };
        assert!(check_device_info(&info(), &dev).is_err());
    }

    #[test]
    fn refuses_sha256_mismatch() {
        assert!(check_image(&info(), &"cd".repeat(32)).is_err());
        check_image(&info(), &"AB".repeat(32)).unwrap();
    }

    #[test]
    fn backup_is_the_rom_image_when_only_that_is_known() {
        // releases up to 1.2.7, and `camd gki flash`
        let mut info = shared_info();
        info.stock_kernel_sha256 = None;
        let wanted = info.stock_boot(true);
        let stock = boot(STOCK_KERNEL);
        assert_eq!(
            plan_backup(None, &stock, &wanted).unwrap(),
            BackupAction::Create
        );
        assert_eq!(
            plan_backup(Some(&stock), &stock, &wanted).unwrap(),
            BackupAction::Keep
        );
        // the copy is kept whatever is in the partition
        assert_eq!(
            plan_backup(Some(&stock), b"anything", &wanted).unwrap(),
            BackupAction::Keep
        );
        assert!(plan_backup(None, &boot_of_other_rom(STOCK_KERNEL), &wanted).is_err());
    }

    #[test]
    fn boots_are_counted_once_each() {
        let one = count_boot(None, 33400, "a", true);
        assert_eq!(one.count, 1);
        // boot-completed again after a soft reboot
        assert_eq!(count_boot(Some(&one), 33400, "a", false).count, 1);
        let two = count_boot(Some(&one), 33400, "b", false);
        assert_eq!(two.count, 2);
        assert_eq!(Boots::from_json(&two.to_json()).unwrap(), two);
        // another GKI starts over
        assert_eq!(count_boot(Some(&two), 33403, "c", true).count, 1);
        // the same version written again
        assert_eq!(count_boot(Some(&two), 33400, "c", true).count, 1);
        // installed and checked by a camd that did not count: this is a later boot
        assert_eq!(count_boot(None, 33400, "c", false).count, 2);
    }

    #[test]
    fn lkm_leaves_only_a_stable_gki() {
        let good = GkiHealth {
            is_lkm: false,
            cam_version: 33400,
            pending: false,
            installed: Some(33400),
            variant: Variant::Fixed,
            installed_variant: Variant::Fixed,
            check_ok: Some(true),
            boots: 2,
        };
        check_stable(&good).unwrap();
        let bad = [
            GkiHealth {
                is_lkm: true,
                ..good.clone()
            },
            GkiHealth {
                pending: true,
                ..good.clone()
            },
            GkiHealth {
                installed: None,
                ..good.clone()
            },
            GkiHealth {
                installed: Some(33397),
                ..good.clone()
            },
            GkiHealth {
                installed_variant: Variant::Standard,
                ..good.clone()
            },
            GkiHealth {
                check_ok: None,
                ..good.clone()
            },
            GkiHealth {
                check_ok: Some(false),
                ..good.clone()
            },
            GkiHealth { boots: 1, ..good },
        ];
        for h in bad {
            assert!(check_stable(&h).is_err(), "{h:?}");
        }
    }

    #[test]
    fn backup_name_has_slot() {
        assert_eq!(kept_lkm_file_name("_b"), "init_boot_b-lkm.img");
        assert_eq!(backup_file_name("_b"), "boot_b-stock.img");
    }

    #[test]
    fn evaluate_boot_ok() {
        let out = evaluate_boot(&pending(), &running());
        assert!(out.ok, "{:?}", out.problems);
    }

    #[test]
    fn evaluate_boot_lkm_is_failure() {
        let r = RunningKernel {
            is_lkm: true,
            ..running()
        };
        assert!(!evaluate_boot(&pending(), &r).ok);
    }

    #[test]
    fn failed_check_is_repeated_until_the_flash_runs() {
        let lkm = RunningKernel {
            is_lkm: true,
            ..running()
        };
        let failed = evaluate_boot(&pending(), &lkm).to_json(&pending());
        assert_eq!(failed["ok"], false);
        // the next boot has no pending state left, only the failed check
        let again = flash_to_check(None, Some(&failed)).expect("checked again");
        let flashed = Pending::from_json(&again).unwrap();
        assert_eq!(flashed, pending());
        let good = evaluate_boot(&flashed, &running());
        assert!(good.ok);
        // done: nothing left to compare
        assert_eq!(flash_to_check(None, Some(&good.to_json(&flashed))), None);
        assert_eq!(flash_to_check(None, None), None);
        // a newer flash wins over an old failure
        let newer = json!({ "target": "newer" });
        assert_eq!(
            flash_to_check(Some(newer.clone()), Some(&failed)),
            Some(newer)
        );
    }

    #[test]
    fn evaluate_boot_version_mismatch_is_failure() {
        let r = RunningKernel {
            version: VERSION.replace("19:19:26", "19:19:27"),
            ..running()
        };
        let out = evaluate_boot(&pending(), &r);
        assert!(!out.ok);
        assert_eq!(out.problems.len(), 1);
    }

    #[test]
    fn evaluate_boot_other_cam_version_is_failure() {
        let r = RunningKernel {
            cam_version: 33171,
            ..running()
        };
        assert!(!evaluate_boot(&pending(), &r).ok);
    }
}
