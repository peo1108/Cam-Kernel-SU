use anyhow::{Context, Ok, Result};
use clap::Parser;
use std::path::PathBuf;

use android_logger::Config;
use log::{LevelFilter, error, info};

use crate::boot_patch::{BootPatchArgs, BootRestoreArgs};
use crate::lkm_image::BootPatchV2Args;
use crate::module::regenerate_preinit;
use crate::{
    assets, debug, defs, init_event, ksu_uapi, module, module_config, sulog, supercalls, utils,
};

/// Cam userspace cli
#[derive(Parser, Debug)]
#[command(author, version = defs::FULL_VERSION, about, long_about = None)]
struct Args {
    #[command(subcommand)]
    command: Commands,
}

#[derive(clap::Subcommand, Debug)]
enum Commands {
    /// Manage modules
    Module {
        #[command(subcommand)]
        command: Module,
    },

    /// Trigger `post-fs-data` event
    PostFsData,

    /// Trigger `service` event
    Services,

    /// Run sulog reader daemon. Not for user. Use `camd debug sulogd` to launch daemon.
    #[command(hide = true)]
    Sulogd,

    /// Trigger `boot-complete` event
    BootCompleted,

    /// Load camsu.ko and execute late-load stage scripts
    LateLoad {
        /// Use adb root to execute late-load for jailbreaking
        #[arg(long, default_missing_value = "5555", num_args = 0..=1)]
        jailbreak: Option<u16>,

        /// Pass allow_shell=1 when loading camsu.ko
        #[arg(long)]
        allow_shell: bool,

        /// Restore adb properties after jailbreak late-load
        #[arg(long)]
        post_jailbreak: bool,

        /// Specify kernel KMI version instead of auto-detection
        #[arg(long)]
        kmi: Option<String>,

        /// manager package name
        #[arg(long, default_value_t = String::from(defs::DEFAULT_PACKAGE_NAME))]
        package_name: String,
    },

    /// Emulate system reboot
    SoftReboot,

    /// Load a kernel module with kallsyms access
    Insmod {
        /// kernel module path
        module: PathBuf,
        /// module load parameters (e.g. key=val key2=val2)
        #[arg(trailing_var_arg = true, allow_hyphen_values = true, num_args = 0..)]
        params: Vec<String>,
    },

    /// Install the Cam userspace component to system
    Install {
        #[arg(long, default_value = None)]
        libadbroot: Option<PathBuf>,

        #[arg(long, default_value = None)]
        data_path: Option<PathBuf>,
    },

    /// Unload the Cam kernel module (LKM Only)
    Unload,

    /// Uninstall Cam modules and itself (LKM Only)
    Uninstall {
        #[arg(long, default_value_t = String::from(defs::DEFAULT_PACKAGE_NAME))]
        package_name: String,
    },

    /// SELinux policy Patch tool
    Sepolicy {
        #[command(subcommand)]
        command: Sepolicy,
    },

    /// Grant or revoke root for an installed app
    Allow {
        #[command(subcommand)]
        command: Allow,
    },

    /// Manage App Profiles
    Profile {
        #[command(subcommand)]
        command: Profile,
    },

    /// Manage kernel features
    Feature {
        #[command(subcommand)]
        command: Feature,
    },

    /// Patch boot or init_boot images to apply Cam
    BootPatch(BootPatchArgs),

    /// Restore boot or init_boot images patched by Cam
    BootRestore(BootRestoreArgs),

    /// Patch Cam into a boot image
    ///
    /// Always operates on a boot image; never selects init_boot or vendor_boot.
    BootPatchV2(BootPatchV2Args),

    /// GKI kernel with Cam built in (Y700 Gen5): flash, restore the stock boot, status
    Gki {
        #[command(subcommand)]
        command: Gki,
    },

    /// Inspect the boot guard that disables modules after failed boots
    BootGuard {
        #[command(subcommand)]
        command: BootGuard,
    },

    /// Hide an unlocked bootloader from system properties
    HideBootloader {
        #[command(subcommand)]
        command: HideBootloader,
    },

    /// keystore2 attestation simulation (tier 2)
    Attest {
        #[command(subcommand)]
        command: Attest,
    },

    /// Check what non-root apps can still see, as JSON
    HidingAudit {
        /// Turn on every suggested fix (kernel umount, SELinux hide, hide bootloader)
        #[arg(long, default_value = "false")]
        apply: bool,
        /// Hiding rules JSON from the Manager (su paths, map markers, mount sources)
        #[arg(long)]
        rules: Option<PathBuf>,
        /// Look through this app uid's running processes instead of the whole device
        #[arg(long, conflicts_with = "apply")]
        uid: Option<u32>,
    },

    /// Show boot information
    BootInfo {
        #[command(subcommand)]
        command: BootInfo,
    },
    /// For developers
    Debug {
        #[command(subcommand)]
        command: Debug,
    },
    /// Kernel interface
    Kernel {
        #[command(subcommand)]
        command: Kernel,
    },

    /// Resetprop - Magisk-compatible system property tool
    #[command(disable_help_flag = true)]
    Resetprop {
        /// Arguments passed to resetprop
        #[arg(trailing_var_arg = true, allow_hyphen_values = true, num_args = 0..)]
        args: Vec<String>,
    },

    /// Manage initrc injection
    Initrc {
        #[command(subcommand)]
        command: Initrc,
    },
}

#[derive(clap::Subcommand, Debug)]
enum BootInfo {
    /// show current kmi version
    CurrentKmi,

    /// show supported kmi versions
    SupportedKmis,

    /// check if device is A/B capable
    IsAbDevice,

    /// show auto-selected boot partition name
    DefaultPartition,

    /// list available partitions for current or OTA toggled slot
    AvailablePartitions,

    /// show slot suffix for current or OTA toggled slot
    SlotSuffix {
        /// toggle to another slot
        #[arg(short = 'u', long, default_value = "false")]
        ota: bool,
    },
}

#[derive(clap::Subcommand, Debug)]
enum Debug {
    /// Root Shell
    Su {
        /// switch to global mount namespace
        #[arg(short, long, default_value = "false")]
        global_mnt: bool,
    },

    /// Get kernel version
    Version,

    /// Print the id of the committed sources this camd was built from
    SourceId,

    /// For testing
    Test,

    /// Extract an embedded binary to a specified path
    ExtractBinary {
        /// binary name (e.g. busybox, resetprop, bootctl)
        name: String,
        /// destination file path
        path: PathBuf,
    },

    /// Process mark management
    Mark {
        #[command(subcommand)]
        command: MarkCommand,
    },

    /// Launch sulogd daemon manually
    Sulogd,

    /// Get kernel info
    Info,

    /// Print default package name
    Package,

    /// Count AVC lookups of rejected attr/current writes (Duck Detector's probe)
    AvcLookup {
        /// Run the probe in this process (it gives up root; camd starts it itself)
        #[arg(long, hide = true)]
        child: bool,
    },

    /// Time Duck Detector's App Zygote attr/current payloads through the SELinux hide hook and
    /// past it, and say whether the hook shifts A-B
    ZygoteTiming {
        /// Run the timing in this process (it becomes app_zygote; camd starts it itself)
        #[arg(long, hide = true)]
        child: bool,
    },
}

#[derive(clap::Subcommand, Debug)]
enum MarkCommand {
    /// Get mark status for a process (or all)
    Get {
        /// target pid (0 for total count)
        #[arg(default_value = "0")]
        pid: i32,
    },

    /// Mark a process
    Mark {
        /// target pid (0 for all processes)
        #[arg(default_value = "0")]
        pid: i32,
    },

    /// Unmark a process
    Unmark {
        /// target pid (0 for all processes)
        #[arg(default_value = "0")]
        pid: i32,
    },

    /// Refresh mark for all running processes
    Refresh,
}

#[derive(clap::Subcommand, Debug)]
enum Sepolicy {
    /// Patch sepolicy
    Patch {
        /// sepolicy statements
        sepolicy: String,
    },

    /// Apply sepolicy from file
    Apply {
        /// sepolicy file path
        file: String,
    },

    /// Check if sepolicy statement is supported/valid
    Check {
        /// sepolicy statements
        sepolicy: String,
    },
}

#[derive(clap::Subcommand, Debug)]
enum HideBootloader {
    /// Print the watched properties and boot arguments as JSON
    Status,

    /// Turn it on and rewrite the revealing properties now
    Enable,

    /// Turn it off; the original values come back on the next boot
    Disable,
}

#[derive(clap::Subcommand, Debug)]
enum Attest {
    /// Print the feature's state as JSON
    Status,

    /// Turn the attestation simulation on (takes effect on the next boot/inject)
    Enable,

    /// Turn it off
    Disable,

    /// Connect to the interceptor and push the resolved config (default: the cached push.json)
    Push {
        /// Epoch to stamp the push with (monotonic; higher wins)
        #[arg(long, default_value_t = 0)]
        epoch: u64,
        /// Push this file instead of the cached one
        #[arg(long)]
        file: Option<std::path::PathBuf>,
    },

    /// Ping the interceptor's control socket and print the echoed epoch
    Ping {
        #[arg(long, default_value_t = 0)]
        epoch: u64,
    },

    /// Inject the interceptor into the live keystore2 once
    Inject,

    /// Run the resident inject/push daemon (internal; spawned by the service stage)
    #[command(hide = true)]
    Daemon,
}

#[derive(clap::Subcommand, Debug)]
enum Gki {
    /// Write a boot image made by gki/build.sh (with its .json beside it) to this slot's boot
    Flash {
        /// the boot image
        image: PathBuf,
    },

    /// Put a release's kernel (gki-<target>-<version>.Image.xz, or gkifix- for the one with
    /// Google's later fixes) into the stock boot copy and write it to this slot's boot
    InstallKernel {
        /// the kernel, xz-compressed
        image: PathBuf,

        /// its gki-<target>-<version>.json
        #[arg(long)]
        info: PathBuf,
    },

    /// Put a release's kernel into a stock boot image file; writes a new file, no partition
    Patch {
        /// the stock boot image
        boot: PathBuf,

        /// gki-<target>-<version>.Image.xz
        #[arg(long)]
        kernel: PathBuf,

        /// its gki-<target>-<version>.json
        #[arg(long)]
        info: PathBuf,

        /// directory for the patched image
        #[arg(short, long)]
        out: PathBuf,
    },

    /// Write the stock boot partition kept by the first flash back (Cam loads as an LKM again);
    /// puts the LKM back into init_boot first when it was removed
    Restore,

    /// Write the stock init_boot back, once the GKI kernel has proved to boot
    RemoveLkm,

    /// Print the kernel mode, the stock copy and the last boot check as JSON
    Status,
}

#[derive(clap::Subcommand, Debug)]
enum BootGuard {
    /// Print the boot guard state and the modules it disabled as JSON
    Status,

    /// Forget the modules the boot guard disabled
    Clear,

    /// Change the boot guard settings
    Set {
        /// turn the boot guard on or off
        #[arg(long)]
        enabled: Option<bool>,

        /// boot attempt that triggers the guard (2-5)
        #[arg(long)]
        threshold: Option<u32>,
    },

    /// Turn a /data/adb/initrc.d file the boot guard switched off back on
    InitrcEnable {
        /// file name in /data/adb/initrc.d
        name: String,
    },
}

#[derive(clap::Subcommand, Debug)]
enum Module {
    /// Install module <ZIP>
    Install {
        /// module zip file path
        zip: String,
    },

    /// Undo module uninstall mark <id>
    UndoUninstall {
        /// module id
        id: String,
    },

    /// Uninstall module <id>
    Uninstall {
        /// module id
        id: String,
    },

    /// enable module <id>
    Enable {
        /// module id
        id: String,
    },

    /// disable module <id>
    Disable {
        // module id
        id: String,
    },

    /// run action for module <id>
    Action {
        // module id
        id: String,
    },

    /// list all modules
    List,

    /// list files and props that several modules override
    Conflicts,

    /// bring back the version an update replaced (applies after reboot)
    Restore {
        /// module id
        id: String,
    },

    /// write installed modules into one tar backup (all when no --id)
    Export {
        /// output file
        out: String,
        /// module ids to include
        #[arg(long = "id")]
        ids: Vec<String>,
    },

    /// stage modules from a backup made by export (applies after reboot)
    Import {
        /// backup file
        input: String,
        /// only print the backup's modules as JSON
        #[arg(long)]
        list: bool,
        /// module ids to import (all when empty)
        #[arg(long, value_delimiter = ',')]
        only: Vec<String>,
    },

    /// preinit actions run before SELinux policy is loaded
    Preinit {
        #[command(subcommand)]
        command: PreinitCmd,
    },

    /// manage module configuration
    Config {
        /// target internal module name (resolved as internal.<name>)
        #[arg(long)]
        internal: Option<String>,
        #[command(subcommand)]
        command: ModuleConfigCmd,
    },
}

#[derive(clap::Subcommand, Debug)]
enum PreinitCmd {
    /// show per-module preinit state for the next boot
    Status,
    /// re-enable preinit after it was disabled by repeated failed boots
    Reset,
}

#[derive(clap::Subcommand, Debug)]
enum ModuleConfigCmd {
    /// Get a config value
    Get {
        /// config key
        key: String,
    },

    /// Set a config value
    Set {
        /// config key
        key: String,
        /// config value (omit to read from stdin)
        value: Option<String>,
        /// read value from stdin (default if value not provided)
        #[arg(long)]
        stdin: bool,
        /// use temporary config (cleared on reboot)
        #[arg(short, long)]
        temp: bool,
    },

    /// List all config entries
    List,

    /// Delete a config entry
    Delete {
        /// config key
        key: String,
        /// delete from temporary config
        #[arg(short, long)]
        temp: bool,
    },

    /// Clear all config entries
    Clear {
        /// clear temporary config
        #[arg(short, long)]
        temp: bool,
    },
}

#[derive(clap::Subcommand, Debug)]
enum Allow {
    /// Grant root to <package>
    Add {
        /// package name
        package: String,
    },

    /// Revoke root from <package>
    Remove {
        /// package name
        package: String,
    },

    /// List installed apps that have root
    List,
}

#[derive(clap::Subcommand, Debug)]
enum Profile {
    /// get root profile's selinux policy of <package-name>
    GetSepolicy {
        /// package name
        package: String,
    },

    /// set root profile's selinux policy of <package-name> to <profile>
    SetSepolicy {
        /// package name
        package: String,
        /// policy statements
        policy: String,
    },

    /// get template of <id>
    GetTemplate {
        /// template id
        id: String,
    },

    /// set template of <id> to <template string>
    SetTemplate {
        /// template id
        id: String,
        /// template string
        template: String,
    },

    /// delete template of <id>
    DeleteTemplate {
        /// template id
        id: String,
    },

    /// list all templates
    ListTemplates,
}

#[derive(clap::Subcommand, Debug)]
enum Feature {
    /// Get feature value and support status
    Get {
        /// Feature ID or name (su_compat, kernel_umount, sulog, adb_root, selinux_hide, shell_su_adb_only)
        id: String,
        /// Read from config file
        #[arg(long, default_value_t = false)]
        config: bool,
    },

    /// Set feature value
    Set {
        /// Feature ID or name
        id: String,
        /// Feature value (0=disable, 1=enable)
        value: u64,
    },

    /// List all available features
    List,

    /// Check feature status (supported/unsupported/managed/forced)
    Check {
        /// Feature ID or name (su_compat, kernel_umount, sulog, adb_root, selinux_hide, shell_su_adb_only)
        id: String,
    },

    /// Load configuration from file and apply to kernel
    Load,

    /// Save current kernel feature states to file
    Save,
}

#[derive(clap::Subcommand, Debug)]
enum Kernel {
    /// Nuke ext4 sysfs
    NukeExt4Sysfs {
        /// mount point
        mnt: String,
    },
    /// Manage umount list
    Umount {
        #[command(subcommand)]
        command: UmountOp,
    },
    /// Notify that module is mounted
    NotifyModuleMounted,
}

#[derive(clap::Subcommand, Debug)]
enum UmountOp {
    /// Add mount point to umount list
    Add {
        /// mount point path
        mnt: String,
        /// umount flags (default: 0, MNT_DETACH: 2)
        #[arg(short, long, default_value = "0")]
        flags: u32,
    },
    /// Delete mount point from umount list
    Del {
        /// mount point path
        mnt: String,
    },
    /// Wipe all entries from umount list
    Wipe,
}

#[derive(clap::Subcommand, Debug)]
enum Initrc {
    /// Regenerate preinit rc file and preinit dirs
    Refresh,
}

pub fn run() -> Result<()> {
    android_logger::init_once(
        Config::default()
            .with_max_level(crate::debug_select!(LevelFilter::Trace, LevelFilter::Info))
            .with_tag("Cam"),
    );

    supercalls::setup_sigsys_handler();

    // the kernel executes su with argv[0] = "su" and replace it with us
    let arg0 = std::env::args().next().unwrap_or_default();
    if arg0 == "su" || arg0.ends_with("/su") {
        return crate::su::root_shell();
    }

    if arg0.ends_with("resetprop") {
        let all_args: Vec<String> = std::env::args().collect();
        crate::resetprop::resetprop_main(&all_args)
    }

    let cli = Args::parse();

    log::info!("command: {:?}", cli.command);

    let result = match cli.command {
        Commands::PostFsData => init_event::on_post_fs_data(),
        Commands::BootCompleted => {
            init_event::on_boot_completed();
            Ok(())
        }

        Commands::SoftReboot => crate::soft_reboot::soft_reboot(),

        Commands::HidingAudit { apply, rules, uid } => crate::hiding_audit::run(apply, rules, uid),

        Commands::HideBootloader { command } => match command {
            HideBootloader::Status => crate::hide_bootloader::status(),
            HideBootloader::Enable => crate::hide_bootloader::set_enabled(true),
            HideBootloader::Disable => crate::hide_bootloader::set_enabled(false),
        },
        Commands::Attest { command } => match command {
            Attest::Status => {
                crate::attest::status();
                Ok(())
            }
            Attest::Enable => crate::attest::set_enabled(true),
            Attest::Disable => crate::attest::set_enabled(false),
            Attest::Push { epoch, file } => crate::attest::push_once(epoch, file.as_deref()),
            Attest::Ping { epoch } => crate::attest::ping_once(epoch),
            Attest::Inject => crate::attest::inject_once(),
            Attest::Daemon => crate::attest::daemon_main(),
        },
        Commands::Gki { command } => match command {
            Gki::Flash { image } => crate::gki::flash(&image),
            Gki::InstallKernel { image, info } => crate::gki::install_kernel(&image, &info),
            Gki::Patch {
                boot,
                kernel,
                info,
                out,
            } => crate::gki::patch(&boot, &kernel, &info, &out),
            Gki::Restore => crate::gki::restore(),
            Gki::RemoveLkm => crate::gki::remove_lkm(),
            Gki::Status => crate::gki::status(),
        },

        Commands::BootGuard { command } => match command {
            BootGuard::Status => module::boot_guard_status(),
            BootGuard::Clear => module::boot_guard_clear(),
            BootGuard::Set { enabled, threshold } => module::boot_guard_set(enabled, threshold),
            BootGuard::InitrcEnable { name } => module::boot_guard_initrc_enable(&name),
        },

        Commands::Insmod { module, params } => debug::insmod(&module, &params),

        Commands::Module { command } => {
            utils::switch_mnt_ns(1)?;
            match command {
                Module::Install { zip } => module::install_module(&zip),
                Module::UndoUninstall { id } => module::undo_uninstall_module(&id),
                Module::Uninstall { id } => module::uninstall_module(&id),
                Module::Enable { id } => module::enable_module(&id),
                Module::Disable { id } => module::disable_module(&id),
                Module::Action { id } => module::run_action(&id),
                Module::List => module::list_modules(),
                Module::Conflicts => module::list_module_conflicts(),
                Module::Restore { id } => module::restore_module(&id),
                Module::Export { out, ids } => crate::module_archive::export(&out, &ids),
                Module::Import { input, list, only } => {
                    if list {
                        crate::module_archive::list(&input)
                    } else {
                        crate::module_archive::import(&input, &only)
                    }
                }
                Module::Preinit { command } => match command {
                    PreinitCmd::Status => {
                        crate::preinit::print_status();
                        Ok(())
                    }
                    PreinitCmd::Reset => crate::preinit::reset_bootcount(),
                },
                Module::Config { internal, command } => {
                    let module_id = match internal {
                        Some(internal_name) => format!("internal.{internal_name}"),
                        None => std::env::var("CAM_MODULE")
                            .or_else(|_| std::env::var(crate::module::legacy_env_name("CAM_MODULE")))
                            .map_err(|_| {
                            anyhow::anyhow!(
                                "This command must be run in the context of a module or passed --internal <name>"
                            )
                        })?,
                    };
                    crate::module::validate_module_id(&module_id)?;

                    match command {
                        ModuleConfigCmd::Get { key } => {
                            // Use merge_configs to respect priority (temp overrides persist)
                            let config = module_config::merge_configs(&module_id)?;
                            match config.get(&key) {
                                Some(value) => {
                                    println!("{value}");
                                    Ok(())
                                }
                                None => anyhow::bail!("Key '{key}' not found"),
                            }
                        }
                        ModuleConfigCmd::Set {
                            key,
                            value,
                            stdin,
                            temp,
                        } => {
                            // Validate key at CLI layer for better user experience
                            module_config::validate_config_key(&key)?;

                            // Read value from stdin or argument
                            let value_str = match value {
                                Some(v) if !stdin => v,
                                _ => {
                                    // Read from stdin
                                    use std::io::Read;
                                    let mut buffer = String::new();
                                    std::io::stdin()
                                        .read_to_string(&mut buffer)
                                        .context("Failed to read from stdin")?;
                                    buffer
                                }
                            };

                            // Validate value
                            module_config::validate_config_value(&value_str)?;

                            let config_type = if temp {
                                module_config::ConfigType::Temp
                            } else {
                                module_config::ConfigType::Persist
                            };
                            module_config::set_config_value(
                                &module_id,
                                &key,
                                &value_str,
                                config_type,
                            )
                        }
                        ModuleConfigCmd::List => {
                            let config = module_config::merge_configs(&module_id)?;
                            if config.is_empty() {
                                println!("No config entries found");
                            } else {
                                for (key, value) in config {
                                    println!("{key}={value}");
                                }
                            }
                            Ok(())
                        }
                        ModuleConfigCmd::Delete { key, temp } => {
                            let config_type = if temp {
                                module_config::ConfigType::Temp
                            } else {
                                module_config::ConfigType::Persist
                            };
                            module_config::delete_config_value(&module_id, &key, config_type)
                        }
                        ModuleConfigCmd::Clear { temp } => {
                            let config_type = if temp {
                                module_config::ConfigType::Temp
                            } else {
                                module_config::ConfigType::Persist
                            };
                            module_config::clear_config(&module_id, config_type)
                        }
                    }
                }
            }
        }
        Commands::Install {
            libadbroot,
            data_path,
        } => utils::install(libadbroot, data_path),
        Commands::Unload => crate::unload::unload(),
        Commands::Uninstall { package_name } => utils::uninstall(&package_name),
        Commands::Sepolicy { command } => match command {
            Sepolicy::Patch { sepolicy } => crate::sepolicy::live_patch(&sepolicy),
            Sepolicy::Apply { file } => crate::sepolicy::apply_file(file),
            Sepolicy::Check { sepolicy } => crate::sepolicy::check_rule(&sepolicy),
        },
        Commands::LateLoad {
            jailbreak,
            allow_shell,
            post_jailbreak,
            kmi,
            package_name,
        } => {
            if let Some(port) = jailbreak {
                return crate::jailbreak::run(port, &package_name, allow_shell).map_err(|e| {
                    error!("Error running jailbreak: {e}");
                    e
                });
            }
            let result = crate::late_load::run(&package_name, kmi, allow_shell);
            if post_jailbreak {
                info!("Restoring adb properties (post-jailbreak cleanup)...");
                if let Err(e) = crate::jailbreak::disable_adb_root() {
                    error!("disable adb root failed: {e}");
                }
            }
            result
        }
        Commands::Services => {
            if supercalls::get_version() <= 0 {
                info!("kernel driver not available, exiting services");
                std::process::exit(0);
            }
            init_event::on_services();
            Ok(())
        }
        Commands::Sulogd => sulog::run_sulogd(),
        Commands::Allow { command } => match command {
            Allow::Add { package } => crate::allow::add(&package),
            Allow::Remove { package } => crate::allow::remove(&package),
            Allow::List => crate::allow::list(),
        },

        Commands::Profile { command } => match command {
            Profile::GetSepolicy { package } => crate::profile::get_sepolicy(&package),
            Profile::SetSepolicy { package, policy } => {
                crate::profile::set_sepolicy(&package, policy)
            }
            Profile::GetTemplate { id } => crate::profile::get_template(&id),
            Profile::SetTemplate { id, template } => crate::profile::set_template(&id, template),
            Profile::DeleteTemplate { id } => crate::profile::delete_template(&id),
            Profile::ListTemplates => crate::profile::list_templates(),
        },

        Commands::Feature { command } => match command {
            Feature::Get { id, config } => {
                if config {
                    crate::feature::get_feature_config(&id)
                } else {
                    crate::feature::get_feature(&id)
                }
            }
            Feature::Set { id, value } => crate::feature::set_feature(&id, value),
            Feature::List => {
                crate::feature::list_features();
                Ok(())
            }
            Feature::Check { id } => crate::feature::check_feature(&id),
            Feature::Load => crate::feature::load_config_and_apply(),
            Feature::Save => crate::feature::save_config(),
        },

        Commands::Debug { command } => match command {
            Debug::Version => {
                println!("Kernel Version: {}", supercalls::get_version());
                Ok(())
            }
            Debug::SourceId => {
                println!("{}", defs::source_id());
                Ok(())
            }
            Debug::Su { global_mnt } => crate::su::grant_root(global_mnt),
            Debug::Test => assets::ensure_binaries(false),
            Debug::ExtractBinary { name, path } => {
                let data = assets::get_asset_data(&name)?;
                utils::ensure_binary(&path, &data, false)
            }
            Debug::Mark { command } => match command {
                MarkCommand::Get { pid } => debug::mark_get(pid),
                MarkCommand::Mark { pid } => debug::mark_set(pid),
                MarkCommand::Unmark { pid } => debug::mark_unset(pid),
                MarkCommand::Refresh => debug::mark_refresh(),
            },
            Debug::Sulogd => sulog::ensure_sulogd_running(),
            Debug::AvcLookup { child } => {
                if child {
                    crate::avc_lookup::device::child();
                } else {
                    crate::avc_lookup::device::run();
                }
                Ok(())
            }
            Debug::ZygoteTiming { child } => {
                if child {
                    crate::zygote_timing::device::child();
                } else {
                    crate::zygote_timing::device::run();
                }
                Ok(())
            }
            Debug::Info => {
                let info = supercalls::get_info();
                let text = format!(
                    "version: {}\nflags: 0x{:x}\nuapi_version: {}\nfeatures: 0x{:x}\nlkm: {}\n\
                     bundled: {}\nlate_load: {}\nruntime_mode: {}\npr_build: {}\nsource_id: {}\n",
                    info.version,
                    info.flags,
                    info.uapi_version,
                    info.features,
                    supercalls::is_lkm(),
                    (info.flags & ksu_uapi::KSU_GET_INFO_FLAG_BUNDLED) != 0,
                    supercalls::is_late_load(),
                    supercalls::runtime_mode(),
                    (info.flags & ksu_uapi::KSU_GET_INFO_FLAG_PR_BUILD) != 0,
                    supercalls::get_source_id().unwrap_or_default(),
                );
                // `camd debug info | head -n 1` closes the pipe; println! would abort on that
                let _ = std::io::Write::write_all(&mut std::io::stdout(), text.as_bytes());
                Ok(())
            }
            Debug::Package => {
                println!("{}", defs::DEFAULT_PACKAGE_NAME);
                Ok(())
            }
        },

        Commands::BootPatch(boot_patch) => crate::boot_patch::patch(boot_patch),

        Commands::BootInfo { command } => match command {
            BootInfo::CurrentKmi => {
                let kmi = crate::boot_patch::get_current_kmi()?;
                println!("{kmi}");
                // return here to avoid printing the error message
                return Ok(());
            }
            BootInfo::SupportedKmis => {
                let kmi = crate::assets::list_supported_kmi();
                for kmi in &kmi {
                    println!("{kmi}");
                }
                return Ok(());
            }
            BootInfo::IsAbDevice => {
                let val = crate::utils::getprop("ro.build.ab_update")
                    .unwrap_or_else(|| String::from("false"));
                let is_ab = val.trim().to_lowercase() == "true";
                println!("{}", if is_ab { "true" } else { "false" });
                return Ok(());
            }
            BootInfo::DefaultPartition => {
                let kmi = crate::boot_patch::get_current_kmi().unwrap_or_else(|_| String::new());
                let name = crate::boot_patch::choose_boot_partition(&kmi, false, &None);
                println!("{name}");
                return Ok(());
            }
            BootInfo::SlotSuffix { ota } => {
                let suffix = crate::boot_patch::get_slot_suffix(ota);
                println!("{suffix}");
                return Ok(());
            }
            BootInfo::AvailablePartitions => {
                let parts = crate::boot_patch::list_available_partitions();
                for p in &parts {
                    println!("{p}");
                }
                return Ok(());
            }
        },
        Commands::BootRestore(boot_restore) => crate::boot_patch::restore(boot_restore),
        Commands::BootPatchV2(patch) => crate::lkm_image::patch_boot(&patch),
        Commands::Resetprop { args } => {
            let mut full_args = vec!["resetprop".to_string()];
            full_args.extend(args);
            crate::resetprop::resetprop_main(&full_args)
        }

        Commands::Kernel { command } => match command {
            Kernel::NukeExt4Sysfs { mnt } => supercalls::nuke_ext4_sysfs(&mnt),
            Kernel::Umount { command } => match command {
                UmountOp::Add { mnt, flags } => supercalls::umount_list_add(&mnt, flags),
                UmountOp::Del { mnt } => supercalls::umount_list_del(&mnt),
                UmountOp::Wipe => supercalls::umount_list_wipe(),
            },
            Kernel::NotifyModuleMounted => {
                supercalls::report_module_mounted();
                Ok(())
            }
        },
        Commands::Initrc { command } => match command {
            Initrc::Refresh => regenerate_preinit(),
        },
    };

    if let Err(e) = &result {
        log::error!("Error: {e:?}");
    }
    result
}
