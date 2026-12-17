//! GKI kernels with Cam built in, for the devices and ROMs in `gki/targets.json` (Y700 Gen5).
//!
//! `camd gki flash <img>` writes a boot image made by `gki/build.sh` to the running slot's boot
//! partition, after checking that it was built for this device, ROM and stock kernel, and keeps
//! the stock boot partition the first time (`/data/adb/cam/gki/boot<slot>-stock.img`, never
//! overwritten). `camd gki restore` writes that copy back: the LKM in init_boot loads again.
//! At boot-completed, `check_after_boot` compares the running kernel with what was flashed.
#![cfg_attr(not(target_os = "android"), allow(dead_code))]

use anyhow::{Context, Result, bail};
use serde_json::{Value, json};

/// `<img>.json`, written next to the image by `gki/build.sh`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GkiImageInfo {
    pub target: String,
    pub model: String,
    pub rom: String,
    pub release: String,
    pub version: String,
    pub ksu_version: u32,
    pub sha256: String,
    pub stock_boot_sha256: String,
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
    pub ksu_version: u32,
    pub sha256: String,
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
    pub ksu_version: u32,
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
            ksu_version: u32_field(v, "ksu_version")?,
            sha256: str_field(v, "sha256")?,
            stock_boot_sha256: str_field(v, "stock_boot_sha256")?,
        })
    }
}

impl Pending {
    pub fn from_json(v: &Value) -> Result<Self> {
        Ok(Self {
            target: str_field(v, "target")?,
            slot: str_field(v, "slot")?,
            release: str_field(v, "release")?,
            version: str_field(v, "version")?,
            ksu_version: u32_field(v, "ksu_version")?,
            sha256: str_field(v, "sha256")?,
        })
    }

    pub fn to_json(&self) -> Value {
        json!({
            "target": self.target,
            "slot": self.slot,
            "release": self.release,
            "version": self.version,
            "ksu_version": self.ksu_version,
            "sha256": self.sha256,
        })
    }
}

impl CheckOutcome {
    pub fn to_json(&self) -> Value {
        json!({ "target": self.target, "ok": self.ok, "problems": self.problems })
    }
}

/// Refuses an image built for another device, ROM or stock kernel.
pub fn check_device(info: &GkiImageInfo, dev: &DeviceFacts) -> Result<()> {
    if dev.model != info.model {
        bail!(
            "this image is for {}, this device is {}",
            info.model,
            dev.model
        );
    }
    if !dev
        .display_id
        .split('_')
        .any(|part| part == info.rom.as_str())
    {
        bail!(
            "this image is for ROM {}, this device runs {}",
            info.rom,
            dev.display_id
        );
    }
    if dev.release != info.release {
        bail!(
            "this image keeps kernel {}, this device runs {}",
            info.release,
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
    /// a copy of the stock boot partition exists: keep it as it is
    Keep,
    /// the partition is stock and no copy exists: copy it
    Create,
}

/// The stock boot partition is copied once, never overwritten, and only when it is stock.
pub fn plan_backup(
    backup_exists: bool,
    current_boot_sha256: &str,
    stock_boot_sha256: &str,
) -> Result<BackupAction> {
    if backup_exists {
        return Ok(BackupAction::Keep);
    }
    if current_boot_sha256.eq_ignore_ascii_case(stock_boot_sha256) {
        return Ok(BackupAction::Create);
    }
    bail!(
        "boot partition is not stock (sha256 {current_boot_sha256}) and no stock copy exists: \
         flash the stock boot first"
    )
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
    if running.ksu_version != pending.ksu_version {
        problems.push(format!(
            "Cam {} is running, {} was flashed",
            running.ksu_version, pending.ksu_version
        ));
    }
    CheckOutcome {
        target: pending.target.clone(),
        ok: problems.is_empty(),
        problems,
    }
}

#[cfg(target_os = "android")]
pub use device::{check_after_boot, flash, restore, status};

#[cfg(target_os = "android")]
mod device {
    use std::fs::{self, OpenOptions};
    use std::io::Write;
    use std::path::{Path, PathBuf};

    use anyhow::{Context, Result, bail};
    use log::{info, warn};
    use serde_json::{Value, json};

    use super::{
        BackupAction, DeviceFacts, GkiImageInfo, Pending, RunningKernel, backup_file_name,
        check_device, check_image, evaluate_boot, plan_backup,
    };
    use crate::{defs, supercalls, utils};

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

    fn read_json(path: &Path) -> Result<Value> {
        let text = fs::read_to_string(path).with_context(|| format!("read {}", path.display()))?;
        serde_json::from_str(&text).with_context(|| format!("parse {}", path.display()))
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

    pub fn flash(image: &Path) -> Result<()> {
        let info_path = PathBuf::from(format!("{}.json", image.display()));
        let info = GkiImageInfo::from_json(&read_json(&info_path)?)?;
        check_device(&info, &device_facts()?)?;
        let data = fs::read(image).with_context(|| format!("read {}", image.display()))?;
        check_image(&info, &sha256::digest(data.as_slice()))?;

        let slot = slot();
        let dev = boot_partition(&slot);
        let current = fs::read(&dev).with_context(|| format!("read {}", dev.display()))?;
        if current.len() != data.len() {
            bail!(
                "{} is {} bytes, the image {} bytes",
                dev.display(),
                current.len(),
                data.len()
            );
        }
        let backup = backup_path(&slot);
        match plan_backup(
            backup.exists(),
            &sha256::digest(current.as_slice()),
            &info.stock_boot_sha256,
        )? {
            BackupAction::Keep => info!("gki: stock boot copy kept at {}", backup.display()),
            BackupAction::Create => {
                fs::create_dir_all(defs::GKI_DIR)?;
                let tmp = backup.with_extension("tmp");
                fs::write(&tmp, &current)?;
                fs::rename(&tmp, &backup)?;
                println!("stock boot{slot} kept at {}", backup.display());
            }
        }

        write_partition(&dev, &data)?;
        let pending = Pending {
            target: info.target.clone(),
            slot: slot.clone(),
            release: info.release.clone(),
            version: info.version.clone(),
            ksu_version: info.ksu_version,
            sha256: info.sha256.clone(),
        };
        write_json(defs::GKI_PENDING_PATH, &pending.to_json())?;
        let _ = fs::remove_file(defs::GKI_CHECK_PATH);
        println!(
            "{} (Cam {}) written to boot{slot}; reboot to run it",
            info.target, info.ksu_version
        );
        Ok(())
    }

    pub fn restore() -> Result<()> {
        let slot = slot();
        let backup = backup_path(&slot);
        if !backup.exists() {
            bail!("no stock boot copy at {}", backup.display());
        }
        let data = fs::read(&backup)?;
        write_partition(&boot_partition(&slot), &data)?;
        let _ = fs::remove_file(defs::GKI_PENDING_PATH);
        let _ = fs::remove_file(defs::GKI_CHECK_PATH);
        println!("stock boot{slot} written back; reboot to load Cam as an LKM");
        Ok(())
    }

    pub fn status() -> Result<()> {
        let slot = slot();
        let read = |p: &str| read_json(Path::new(p)).ok();
        let out = json!({
            "lkm": supercalls::is_lkm(),
            "version": supercalls::get_info().version,
            "release": kernel_release().unwrap_or_default(),
            "slot": slot,
            "stock_backup": backup_path(&slot).exists(),
            "pending": read(defs::GKI_PENDING_PATH),
            "check": read(defs::GKI_CHECK_PATH),
        });
        println!("{}", serde_json::to_string_pretty(&out)?);
        Ok(())
    }

    /// At boot-completed: compares the running kernel with the last flash, once.
    pub fn check_after_boot() {
        let Ok(value) = read_json(Path::new(defs::GKI_PENDING_PATH)) else {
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
            ksu_version: supercalls::get_info().version,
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
        if let Err(e) = write_json(defs::GKI_CHECK_PATH, &outcome.to_json()) {
            warn!("gki: save check failed: {e:#}");
        }
        let _ = fs::remove_file(defs::GKI_PENDING_PATH);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const RELEASE: &str = "6.12.30-android16-5-g1750f757fabe-ab13938768-4k";
    const VERSION: &str = "Linux version 6.12.30-android16-5-g1750f757fabe-ab13938768-4k (kleaf@build-host) #1 SMP PREEMPT Thu Aug 14 19:19:26 UTC 2025";
    const STOCK: &str = "5173be64d8f33749f477d59196367bdeee9536080109fb152a659a51b9ac0073";

    fn info() -> GkiImageInfo {
        GkiImageInfo {
            target: "y700g5-088".into(),
            model: "TB323FU".into(),
            rom: "2.0.12.088".into(),
            release: RELEASE.into(),
            version: VERSION.into(),
            ksu_version: 33383,
            sha256: "ab".repeat(32),
            stock_boot_sha256: STOCK.into(),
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
            ksu_version: 33383,
            sha256: "ab".repeat(32),
        }
    }

    fn running() -> RunningKernel {
        RunningKernel {
            release: RELEASE.into(),
            version: format!("{VERSION}\n"),
            is_lkm: false,
            ksu_version: 33383,
        }
    }

    #[test]
    fn reads_build_sh_json() {
        // the .img.json gki/build.sh writes
        let v: Value = serde_json::from_str(&format!(
            r#"{{"model": "TB323FU", "rom": "2.0.12.088", "release": "{RELEASE}",
               "version": "{VERSION}", "stock_boot_sha256": "{STOCK}",
               "target": "y700g5-088", "ksu_version": 33383, "sha256": "{}"}}"#,
            "ab".repeat(32)
        ))
        .unwrap();
        assert_eq!(GkiImageInfo::from_json(&v).unwrap(), info());
        assert!(GkiImageInfo::from_json(&json!({"model": "TB323FU"})).is_err());
    }

    #[test]
    fn pending_round_trips() {
        assert_eq!(Pending::from_json(&pending().to_json()).unwrap(), pending());
    }

    #[test]
    fn accepts_matching_device() {
        check_device(&info(), &device()).unwrap();
    }

    #[test]
    fn refuses_other_model() {
        let dev = DeviceFacts {
            model: "TB322FC".into(),
            ..device()
        };
        assert!(check_device(&info(), &dev).is_err());
    }

    #[test]
    fn refuses_other_rom() {
        let dev = DeviceFacts {
            display_id: "TB323FU_CN_OPEN_USER_Q00020.0_A16_ZUXOS_2.0.12.043_ST_260610".into(),
            ..device()
        };
        assert!(check_device(&info(), &dev).is_err());
        // a ROM id that only contains the wanted one is another ROM
        let dev = DeviceFacts {
            display_id: "TB323FU_ZUXOS_12.0.12.0880_ST".into(),
            ..device()
        };
        assert!(check_device(&info(), &dev).is_err());
    }

    #[test]
    fn refuses_other_kernel_release() {
        let dev = DeviceFacts {
            release: "6.12.38-android16-5-gdeadbeef-ab14000000-4k".into(),
            ..device()
        };
        assert!(check_device(&info(), &dev).is_err());
    }

    #[test]
    fn refuses_sha256_mismatch() {
        assert!(check_image(&info(), &"cd".repeat(32)).is_err());
        check_image(&info(), &"AB".repeat(32)).unwrap();
    }

    #[test]
    fn backup_never_overwritten() {
        // an existing copy is kept even when the partition is stock again or not stock at all
        assert_eq!(plan_backup(true, STOCK, STOCK).unwrap(), BackupAction::Keep);
        assert_eq!(
            plan_backup(true, &"ff".repeat(32), STOCK).unwrap(),
            BackupAction::Keep
        );
    }

    #[test]
    fn backup_requires_stock_sha() {
        assert_eq!(
            plan_backup(false, STOCK, STOCK).unwrap(),
            BackupAction::Create
        );
        assert!(plan_backup(false, &"ff".repeat(32), STOCK).is_err());
    }

    #[test]
    fn backup_name_has_slot() {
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
            ksu_version: 33171,
            ..running()
        };
        assert!(!evaluate_boot(&pending(), &r).ok);
    }
}
