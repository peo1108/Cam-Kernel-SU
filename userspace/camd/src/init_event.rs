use crate::boot_guard::{self, Decision};
use crate::module::{ScriptWait, handle_updated_modules, prune_modules};
use crate::utils::is_safe_mode;
use crate::{
    assets, defs, metamodule, restorecon, supercalls,
    utils::{self},
};
use anyhow::{Context, Result};
use log::{error, info, warn};
use std::path::Path;
use std::time::{Instant, SystemTime, UNIX_EPOCH};

fn request_fastbootd_reboot() -> bool {
    // Android init uses bootloader fastboot when dynamic partitions are disabled
    if !matches!(
        utils::getprop("ro.boot.dynamic_partitions").as_deref(),
        Some("1" | "y" | "yes" | "on" | "true")
    ) {
        info!("fastbootd rescue skipped: dynamic partitions are not enabled");
        return false;
    }

    // SAFETY: Both C strings are NUL-terminated and valid for this call
    let ret = unsafe {
        libc::__system_property_set(c"sys.powerctl".as_ptr(), c"reboot,fastboot".as_ptr())
    };
    if ret != 0 {
        warn!("failed to request fastbootd reboot ({ret}), continue normal boot");
        return false;
    }

    info!("fastbootd rescue requested, rebooting through Android init");
    true
}

pub fn on_post_fs_data() -> Result<()> {
    // before the kernel is told post-fs-data and reads the allowlist
    crate::legacy::migrate();

    // Reaching post-fs-data is all the module rc queue waits for (boot_guard::guarded_module_rc),
    // so write it afresh before anything below can return early; a boot that ran without the
    // rc keeps it held back (and its flag) until the boot guard has acted on it.
    let rc_held_back = crate::module::module_rc_held_back();
    if !rc_held_back && let Err(e) = crate::module::regenerate_preinit() {
        warn!("regenerate preinit failed: {e:#}");
    }

    if let Err(e) = supercalls::ensure_uapi_version_matched() {
        error!("{e:#}, skip on_post_fs_data");
        return Ok(());
    }

    supercalls::report_post_fs_data();

    if supercalls::check_kernel_fastbootd() && request_fastbootd_reboot() {
        return Ok(());
    }

    // like the kernel flag: a (soft) reboot runs the service stage again
    if let Err(e) = std::fs::remove_file(defs::SERVICES_STARTED_PATH)
        && e.kind() != std::io::ErrorKind::NotFound
    {
        warn!("clear services marker failed: {e}");
    }

    utils::umask(0);

    // Clear all temporary module configs early
    if let Err(e) = crate::module_config::clear_all_temp_configs() {
        warn!("clear temp configs failed: {e}");
    }

    let _ = catch_bootlog("logcat", &["logcat", "-b", "all"]);
    let _ = catch_bootlog("dmesg", &["dmesg", "-w", "-r"]);

    if utils::has_magisk() {
        warn!("Magisk detected, skip post-fs-data!");
        return Ok(());
    }

    crate::module::init_module_dirs();

    let safe_mode = crate::utils::is_safe_mode();
    let wait = ScriptWait::Until(Instant::now() + defs::BOOT_STAGE_TIMEOUT);

    if safe_mode {
        // we should still ensure module directory exists in safe mode
        // because we may need to operate the module dir in safe mode
        warn!("safe mode, skip common post-fs-data.d scripts");
    } else {
        // Then exec common post-fs-data scripts
        if let Err(e) = crate::module::exec_common_scripts("post-fs-data.d", wait) {
            warn!("exec common post-fs-data scripts failed: {e}");
        }
    }

    let module_dir = defs::MODULE_DIR;

    assets::ensure_binaries(true).with_context(|| "Failed to extract bin assets")?;

    crate::hot_install::clean_trash();

    // if we are in safe mode, we should disable all modules
    if safe_mode {
        warn!("safe mode, skip post-fs-data scripts and disable all modules!");
        if let Err(e) = crate::module::disable_all_modules() {
            warn!("disable all modules failed: {e}");
        }
        return Ok(());
    }

    let updated = handle_updated_modules().unwrap_or_else(|e| {
        warn!("handle updated modules failed: {e}");
        Vec::new()
    });

    // before prune and the preinit rc refresh, so a disabled module stays out of both
    run_boot_guard(&updated, rc_held_back);

    if let Err(e) = prune_modules() {
        warn!("prune modules failed: {e}");
    }

    // Refresh /metadata/watchdog/cam/modules.rc so the next boot's kernel hook sees the
    // current module set. Acts as a safety net when state was changed outside
    // of camd's normal mutation commands.
    if let Err(e) = crate::module::regenerate_preinit() {
        warn!("regenerate preinit failed: {e:#}");
    }

    if let Err(e) = restorecon::restorecon() {
        warn!("restorecon failed: {e}");
    }

    // load sepolicy.rule
    if crate::module::load_sepolicy_rule().is_err() {
        warn!("load sepolicy.rule failed");
    }

    if let Err(e) = crate::profile::apply_sepolies() {
        warn!("apply root profile sepolicy failed: {e}");
    }

    crate::feature::init_forced_features();

    // load feature config
    if is_safe_mode() {
        warn!("safe mode, skip load feature config");
    } else if let Err(e) = crate::feature::init_features() {
        warn!("init features failed: {e}");
    }

    // execute metamodule post-fs-data script first (priority)
    if let Err(e) = metamodule::exec_stage_script("post-fs-data", wait) {
        warn!("exec metamodule post-fs-data script failed: {e}");
    }

    // exec modules post-fs-data scripts
    if let Err(e) = crate::module::exec_stage_script("post-fs-data", wait) {
        warn!("exec post-fs-data scripts failed: {e}");
    }

    // load system.prop
    if let Err(e) = crate::module::load_system_prop() {
        warn!("load system.prop failed: {e}");
    }

    // after system.prop, so a module cannot put a revealing value back
    crate::hide_bootloader::apply_if_enabled();

    // execute metamodule mount script
    if let Err(e) = metamodule::exec_mount_script(module_dir) {
        warn!("execute metamodule mount failed: {e}");
    }

    run_stage("post-mount", wait);

    std::env::set_current_dir("/").with_context(|| "failed to chdir to /")?;

    Ok(())
}

fn run_boot_guard(updated: &[String], rc_held_back: bool) {
    let path = Path::new(defs::BOOT_GUARD_PATH);
    let mut state = boot_guard::load(path);
    let now = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_secs());
    let enabled = crate::module::enabled_module_ids();
    let decision = if rc_held_back {
        warn!("boot guard: the last boots died before post-fs-data, init rc held back");
        boot_guard::on_rc_held_back(
            &mut state,
            updated,
            &crate::module::init_rc_module_ids(),
            &crate::module::active_initrc_files(),
            &enabled,
            now,
        )
    } else {
        boot_guard::on_boot_start(&mut state, updated, &enabled, now)
    };
    if let Decision::Disable { modules, .. } = &decision {
        // before the modules are disabled: what they put in place is read from their trees
        let owners = crate::module::module_owners();
        let evidence = crate::boot_evidence::from_last_boot(&owners, !rc_held_back);
        boot_guard::add_evidence(&mut state, &evidence, modules);
    }
    // persist the count before touching modules, so a crash below still counts
    if let Err(e) = boot_guard::save(path, &state) {
        warn!("boot guard: save state failed: {e}");
    }
    if let Decision::Disable { modules, initrc } = decision {
        let culprits: Vec<&String> = state.culprits.iter().map(|c| &c.id).collect();
        warn!(
            "boot guard: boot did not complete {} times, disabling {modules:?} and initrc.d {initrc:?}, likely cause {culprits:?}",
            state.threshold
        );
        for id in &modules {
            if let Err(e) = crate::module::disable_module(id) {
                warn!("boot guard: disable {id} failed: {e}");
            }
        }
        for name in &initrc {
            if let Err(e) = crate::module::set_initrc_active(name, false) {
                warn!("boot guard: turn off initrc.d/{name} failed: {e}");
            }
        }
    }
}

/// Posts a system notification as the shell user: notifications from uid 0 are dropped.
fn notify_boot_guard(notice: &boot_guard::Notice) {
    use std::os::unix::process::CommandExt;

    let vietnamese = ["persist.sys.locale", "ro.product.locale"]
        .iter()
        .find_map(|prop| utils::getprop(prop).filter(|v| !v.is_empty()))
        .is_some_and(|locale| locale.starts_with("vi"));
    let (title, body) = boot_guard::notice_text(notice, vietnamese);
    // the notification service can still be starting right after boot-completed
    for attempt in 0..3 {
        let posted = std::process::Command::new("cmd")
            .args(["notification", "post", "-S", "bigtext", "-t", &title])
            .args(["cam_boot_guard", &body])
            .uid(2000)
            .gid(2000)
            .stdout(std::process::Stdio::null())
            .status()
            .is_ok_and(|status| status.success());
        if posted {
            info!("boot guard: notified about {notice:?}");
            return;
        }
        if attempt < 2 {
            std::thread::sleep(std::time::Duration::from_secs(5));
        }
    }
    warn!("boot guard: could not post the notification");
}

pub fn run_stage(stage: &str, wait: ScriptWait) {
    utils::umask(0);

    if utils::has_magisk() {
        warn!("Magisk detected, skip {stage}");
        return;
    }

    if crate::utils::is_safe_mode() {
        warn!("safe mode, skip {stage} scripts");
        return;
    }

    if let Err(e) = crate::module::exec_common_scripts(&format!("{stage}.d"), wait) {
        warn!("Failed to exec common {stage} scripts: {e}");
    }

    // execute metamodule stage script first (priority)
    if let Err(e) = metamodule::exec_stage_script(stage, wait) {
        warn!("Failed to exec metamodule {stage} script: {e}");
    }

    // execute regular modules stage scripts
    if let Err(e) = crate::module::exec_stage_script(stage, wait) {
        warn!("Failed to exec {stage} scripts: {e}");
    }
}

pub fn on_services() {
    if let Err(e) = supercalls::ensure_uapi_version_matched() {
        error!("{e:#}, skip on_services");
        return;
    }

    let kernel_first = match supercalls::report_services() {
        Ok(first) => Some(first),
        Err(e) => {
            warn!("Failed to report services: {e:#}");
            None
        }
    };

    // A camsu.ko older than this camd does not know EVENT_SERVICES and answers
    // "already started" every time, so the marker decides and the kernel is the fallback.
    match claim_services_stage() {
        Ok(true) => {
            if kernel_first == Some(false) {
                warn!(
                    "kernel says services already started, but not on this boot; camsu.ko is likely older than camd"
                );
            }
        }
        Ok(false) => {
            info!("services already started, skipping");
            return;
        }
        Err(e) => {
            warn!("services marker failed: {e}");
            if kernel_first != Some(true) {
                info!("services already started, skipping");
                return;
            }
        }
    }

    info!("on_services triggered!");
    run_stage("service", ScriptWait::NoWait);

    // keystore2 is up by now; start the attestation inject/push loop if the feature is on.
    match crate::attest::start() {
        crate::attest::Started::Running => info!("attest: inject/push loop started"),
        crate::attest::Started::NoConfig => info!("attest: enabled, waiting for push.json"),
        crate::attest::Started::Disabled => {}
    }
}

/// Ok(true) for the first call of this boot; post-fs-data removes the marker.
fn claim_services_stage() -> std::io::Result<bool> {
    use std::io::{ErrorKind, Write};

    let boot_id = std::fs::read_to_string("/proc/sys/kernel/random/boot_id")?;
    let boot_id = boot_id.trim();
    let path = defs::SERVICES_STARTED_PATH;
    match std::fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(path)
    {
        Ok(mut file) => {
            file.write_all(boot_id.as_bytes())?;
            Ok(true)
        }
        Err(e) if e.kind() == ErrorKind::AlreadyExists => {
            if std::fs::read_to_string(path)?.trim() == boot_id {
                return Ok(false);
            }
            // left over from a boot whose post-fs-data did not clear it
            std::fs::write(path, boot_id)?;
            Ok(true)
        }
        Err(e) => Err(e),
    }
}

pub fn on_boot_completed() {
    if let Err(e) = supercalls::ensure_uapi_version_matched() {
        error!("{e:#}, skip on_boot_completed");
        return;
    }

    supercalls::report_boot_complete();
    info!("on_boot_completed triggered!");

    crate::preinit::on_boot_completed();

    // after `camd gki flash`: did the flashed kernel boot?
    crate::gki::check_after_boot();

    // the framework sets some of them (sys.oem_unlock_allowed) once it is up
    crate::hide_bootloader::apply_if_enabled();

    // persist.* is loaded by now, so init stores what setprop writes
    crate::rom_props::apply();

    let path = Path::new(defs::BOOT_GUARD_PATH);
    let mut state = boot_guard::load(path);
    boot_guard::on_boot_completed(&mut state);
    let notice = boot_guard::take_notice(&mut state);
    if let Err(e) = boot_guard::save(path, &state) {
        warn!("boot guard: save state failed: {e}");
    }
    if let Some(notice) = notice {
        notify_boot_guard(&notice);
    }

    run_stage("boot-completed", ScriptWait::NoWait);
}

fn catch_bootlog(logname: &str, command: &[&str]) -> Result<()> {
    use std::os::unix::process::CommandExt;
    use std::process::Stdio;

    let logdir = Path::new(defs::LOG_DIR);
    utils::ensure_dir_exists(logdir)?;
    let bootlog = logdir.join(format!("{logname}.log"));
    let oldbootlog = logdir.join(format!("{logname}.old.log"));

    if bootlog.exists() {
        std::fs::rename(&bootlog, oldbootlog)?;
    }

    let bootlog = std::fs::File::create(bootlog)?;

    let mut args = vec!["-s", "9", defs::BOOTLOG_TIMEOUT];
    args.extend_from_slice(command);
    // timeout -s 9 30s logcat > boot.log
    let result = unsafe {
        std::process::Command::new("timeout")
            .process_group(0)
            .pre_exec(|| {
                utils::switch_cgroups();
                Ok(())
            })
            .args(args)
            .stdout(Stdio::from(bootlog))
            .spawn()
    };

    if let Err(e) = result {
        warn!("Failed to start logcat: {e:#}");
    }

    Ok(())
}
