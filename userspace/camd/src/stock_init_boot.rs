//! The stock `init_boot` of the ROMs Cam builds GKI kernels for, rebuilt from the patched one.
//!
//! A patched image keeps every file of the stock ramdisk (its init as `init.real`) and the rest of
//! the partition. What `Cpio::dump` loses is the order and the inode numbers of the entries: that
//! is in `stock_init_boot/<target>.txt` (made by `gki/ramdisk_recipe.py`). The result only counts
//! when its sha256 is the ROM's, so a wrong rebuild is never written.
#![cfg_attr(not(target_os = "android"), allow(dead_code))]

use std::io::Cursor;

use android_bootimg::cpio::{Cpio, CpioEntry};
use android_bootimg::parser::BootImage;
use android_bootimg::patcher::BootImagePatchOption;
use anyhow::{Context, Result, bail};

use crate::boot_patch::{
    ADB_DEBUG_PROP, FORCE_DEBUGGABLE, LKM_NAME, LKM_VERSION_NAME, boot_config_name,
    extract_ramdisk, legacy_lkm_name,
};

const RECIPES: &[&str] = &[
    include_str!("stock_init_boot/y700g5-088.txt"),
    include_str!("stock_init_boot/y700g5-043.txt"),
    include_str!("stock_init_boot/y900g4-026.txt"),
    include_str!("stock_init_boot/y700wuji-165.txt"),
    include_str!("stock_init_boot/y700g4-063.txt"),
];

const HEADER_LEN: usize = 110;
const TRAILER: &str = "TRAILER!!!";

#[derive(Debug, PartialEq, Eq)]
enum Piece<'a> {
    /// a cpio header as it stands in the stock ramdisk, and the entry's name
    Entry {
        header: &'a str,
        name: &'a str,
    },
    Zeros(usize),
}

/// How one ROM's stock init_boot is put together.
pub struct Recipe<'a> {
    pub model: &'a str,
    pub rom: &'a str,
    pub sha256: &'a str,
    pieces: Vec<Piece<'a>>,
}

fn field<'a>(line: Option<&'a str>, key: &str) -> Result<&'a str> {
    line.and_then(|l| l.strip_prefix(key))
        .and_then(|l| l.strip_prefix(' '))
        .with_context(|| format!("recipe without {key}"))
}

impl<'a> Recipe<'a> {
    fn parse(text: &'a str) -> Result<Self> {
        let mut lines = text.lines();
        let model = field(lines.next(), "model")?;
        let rom = field(lines.next(), "rom")?;
        let sha256 = field(lines.next(), "sha256")?;
        let pieces = lines
            .map(|line| {
                let (head, rest) = line.split_once(' ').context("bad recipe line")?;
                if head == "pad" {
                    return Ok(Piece::Zeros(rest.parse()?));
                }
                if head.len() != HEADER_LEN || !head.is_ascii() {
                    bail!("bad cpio header in recipe");
                }
                Ok(Piece::Entry {
                    header: head,
                    name: rest,
                })
            })
            .collect::<Result<_>>()?;
        Ok(Self {
            model,
            rom,
            sha256,
            pieces,
        })
    }

    /// The stock ramdisk, with the file contents of the patched one. None when a file is missing
    /// or has another size: the image comes from another ROM.
    fn ramdisk(&self, patched: &Cpio) -> Option<Vec<u8>> {
        let mut out = Vec::new();
        for piece in &self.pieces {
            match piece {
                Piece::Zeros(n) => out.resize(out.len() + n, 0),
                Piece::Entry { header, name } => {
                    out.extend_from_slice(header.as_bytes());
                    out.extend_from_slice(name.as_bytes());
                    out.push(0);
                    out.resize(out.len().next_multiple_of(4), 0);
                    let size = usize::from_str_radix(&header[54..62], 16).ok()?;
                    if size == 0 || *name == TRAILER {
                        continue;
                    }
                    let file = if *name == "init" && patched.exists("init.real") {
                        "init.real"
                    } else {
                        name
                    };
                    let data = patched.entry_by_name(file).and_then(CpioEntry::data)?;
                    if data.len() != size {
                        return None;
                    }
                    out.extend_from_slice(data);
                    out.resize(out.len().next_multiple_of(4), 0);
                }
            }
        }
        Some(out)
    }
}

fn recipes() -> impl Iterator<Item = Recipe<'static>> {
    RECIPES.iter().filter_map(|text| Recipe::parse(text).ok())
}

/// The recipe of the ROM this device runs.
pub fn recipe_for(fits: impl Fn(&str, &str) -> bool) -> Option<Recipe<'static>> {
    recipes().find(|r| fits(r.model, r.rom))
}

fn load(image: &[u8]) -> Result<(BootImage<'_>, Cpio)> {
    let boot = BootImage::parse(image)?;
    let cpio = match boot.get_blocks().get_ramdisk() {
        Some(ramdisk) => match extract_ramdisk(ramdisk)? {
            (cpio, None) => cpio,
            (_, Some(_)) => bail!("a vendor ramdisk, not init_boot"),
        },
        None => bail!("no ramdisk in the image"),
    };
    Ok((boot, cpio))
}

fn with_ramdisk(boot: &BootImage<'_>, ramdisk: Vec<u8>) -> Result<Vec<u8>> {
    let mut patcher = BootImagePatchOption::new(boot);
    patcher.replace_ramdisk(Box::new(Cursor::new(ramdisk)), false);
    let mut out = Cursor::new(Vec::<u8>::with_capacity(boot.get_size()));
    patcher.patch(&mut out)?;
    Ok(out.into_inner())
}

/// What a Cam patch left in an `init_boot`.
#[derive(Debug, Default, PartialEq, Eq)]
pub struct Contents {
    pub lkm: bool,
    /// None: patched by an older camd, or with an LKM file the user picked
    pub lkm_version: Option<u32>,
    /// the kernel modules the LKM options block at boot, comma-separated
    pub block_modules: String,
}

fn is_patched(cpio: &Cpio) -> bool {
    cpio.exists(LKM_NAME) || cpio.exists(&legacy_lkm_name())
}

pub fn contents(image: &[u8]) -> Result<Contents> {
    let (_, cpio) = load(image)?;
    let text = |name: &str| {
        cpio.entry_by_name(name)
            .and_then(CpioEntry::data)
            .map_or_default(|d| String::from_utf8_lossy(d).into_owned())
    };
    let config = text(&boot_config_name());
    let lkm = is_patched(&cpio);
    Ok(Contents {
        lkm,
        lkm_version: lkm
            .then(|| text(LKM_VERSION_NAME).trim().parse().ok())
            .flatten(),
        block_modules: config
            .split_whitespace()
            .find_map(|v| v.strip_prefix("block_modules="))
            .unwrap_or_default()
            .to_string(),
    })
}

/// The stock image `recipe` describes, from a patched one; None when it comes out different.
pub fn rebuild(recipe: &Recipe<'_>, patched: &[u8]) -> Result<Option<Vec<u8>>> {
    let (boot, cpio) = load(patched)?;
    let Some(ramdisk) = recipe.ramdisk(&cpio) else {
        return Ok(None);
    };
    let image = with_ramdisk(&boot, ramdisk)?;
    Ok((sha256::digest(image.as_slice()) == recipe.sha256).then_some(image))
}

/// The stock image of whichever known ROM the patched image was made from.
pub fn rebuild_any(patched: &[u8]) -> Option<Vec<u8>> {
    recipes().find_map(|r| rebuild(&r, patched).ok().flatten())
}

/// Puts the LKM into an image without one. `kept` is the patched image it was removed from: its
/// options (module params, adb props) come along.
pub fn add_lkm(image: &[u8], kept: Option<&[u8]>, init: Vec<u8>, lkm: Vec<u8>) -> Result<Vec<u8>> {
    // one built before the LKM was renamed boots without root
    if !init
        .windows(LKM_NAME.len())
        .any(|w| w == LKM_NAME.as_bytes())
    {
        bail!("the caminit in camd is too old: it does not load {LKM_NAME}");
    }
    let (boot, mut cpio) = load(image)?;
    if is_patched(&cpio) {
        bail!("the image has the Cam LKM already");
    }
    if cpio.is_magisk_patched() {
        bail!("the image is patched by Magisk");
    }
    if cpio.exists("init") {
        cpio.mv("init", "init.real")?;
    }
    cpio.add("init", CpioEntry::regular(0o755, Box::new(init)))?;
    cpio.add(LKM_NAME, CpioEntry::regular(0o755, Box::new(lkm)))?;
    let version = crate::defs::VERSION_CODE.as_bytes().to_vec();
    cpio.add(
        LKM_VERSION_NAME,
        CpioEntry::regular(0o644, Box::new(version)),
    )?;

    let config = boot_config_name();
    let old = kept.map(load).transpose()?.map(|(_, cpio)| cpio);
    for name in [config.as_str(), FORCE_DEBUGGABLE, ADB_DEBUG_PROP] {
        if let Some(entry) = old.as_ref().and_then(|c| c.entry_by_name(name)) {
            let data = entry.data().unwrap_or_default().to_vec();
            cpio.add(name, CpioEntry::regular(0o644, Box::new(data)))?;
        }
    }
    if !cpio.exists(&config) {
        let data = b"bundled=1".to_vec();
        cpio.add(&config, CpioEntry::regular(0o644, Box::new(data)))?;
    }

    let mut ramdisk = Vec::new();
    cpio.dump(&mut ramdisk)?;
    with_ramdisk(&boot, ramdisk)
}

#[cfg(test)]
mod tests {
    use super::*;

    const CAMINIT: &[u8] = b"caminit /camsu.ko";

    fn header(ino: u32, mode: u32, size: usize, name: &str) -> String {
        format!(
            "070701{ino:08x}{mode:08x}{:08x}{:08x}{:08x}{:08x}{size:08x}{:08x}{:08x}{:08x}{:08x}{:08x}{:08x}",
            0,
            0,
            1,
            0,
            0,
            0,
            0,
            0,
            name.len() + 1,
            0
        )
    }

    /// A stock ramdisk as mkbootfs writes it: not sorted, `dev` twice, zeros at the end.
    fn stock_ramdisk() -> (Vec<u8>, String) {
        let files: [(&str, u32, &[u8]); 6] = [
            ("dev", 0o040_755, b""),
            ("sys", 0o040_755, b""),
            ("dev", 0o040_755, b""),
            ("init", 0o100_750, b"the real init"),
            ("bin/x", 0o120_755, b"/y"),
            (TRAILER, 0o755, b""),
        ];
        let (mut cpio, mut lines) = (Vec::new(), String::new());
        for (i, (name, mode, data)) in files.iter().enumerate() {
            let h = header(300_000 + i as u32, *mode, data.len(), name);
            cpio.extend_from_slice(h.as_bytes());
            cpio.extend_from_slice(name.as_bytes());
            cpio.push(0);
            cpio.resize(cpio.len().next_multiple_of(4), 0);
            cpio.extend_from_slice(data);
            cpio.resize(cpio.len().next_multiple_of(4), 0);
            lines += &format!("{h} {name}\n");
        }
        cpio.resize(cpio.len() + 88, 0);
        lines += "pad 88\n";
        (cpio, lines)
    }

    /// A v4 init_boot without kernel: header page, then the ramdisk.
    fn image(ramdisk: &[u8]) -> Vec<u8> {
        let mut out = vec![0u8; 4096];
        out[..8].copy_from_slice(b"ANDROID!");
        out[12..16].copy_from_slice(&(ramdisk.len() as u32).to_le_bytes());
        out[20..24].copy_from_slice(&1584u32.to_le_bytes());
        out[40..44].copy_from_slice(&4u32.to_le_bytes());
        out.extend_from_slice(ramdisk);
        out.resize(64 * 1024, 0);
        out
    }

    fn recipe_text(stock: &[u8], lines: &str) -> String {
        format!(
            "model TB323FU\nrom 2.0.12.088\nsha256 {}\n{lines}",
            sha256::digest(stock)
        )
    }

    #[test]
    fn lkm_goes_in_and_out_byte_for_byte() {
        let (ramdisk, lines) = stock_ramdisk();
        let stock = image(&ramdisk);
        let text = recipe_text(&stock, &lines);
        let recipe = Recipe::parse(&text).unwrap();
        assert_eq!(contents(&stock).unwrap(), Contents::default());

        let patched = add_lkm(&stock, None, CAMINIT.to_vec(), b"lkm".to_vec()).unwrap();
        let found = contents(&patched).unwrap();
        assert!(found.lkm);
        assert_eq!(found.lkm_version, crate::defs::VERSION_CODE.parse().ok());
        let (_, cpio) = load(&patched).unwrap();
        let file = |n: &str| cpio.entry_by_name(n).and_then(CpioEntry::data);
        assert_eq!(file("init"), Some(CAMINIT));
        assert_eq!(file("init.real"), Some(&b"the real init"[..]));
        assert_eq!(file(&boot_config_name()), Some(&b"bundled=1"[..]));

        assert_eq!(rebuild(&recipe, &patched).unwrap().unwrap(), stock);
        // patched twice is refused
        assert!(add_lkm(&patched, None, CAMINIT.to_vec(), vec![]).is_err());
        // so is a caminit that would leave the device without root
        let err = add_lkm(&stock, None, b"caminit /kernelsu.ko".to_vec(), vec![1]).unwrap_err();
        assert!(err.to_string().contains("too old"), "{err}");
    }

    #[test]
    fn lkm_comes_back_with_its_options() {
        let stock = image(&stock_ramdisk().0);
        let (boot, mut cpio) = load(&stock).unwrap();
        for (name, data) in [
            (LKM_NAME, "old lkm"),
            (
                &boot_config_name(),
                "bundled=1 allow_shell=1 block_modules=vr,mkp",
            ),
            (FORCE_DEBUGGABLE, ""),
            (ADB_DEBUG_PROP, "ro.debuggable=1\n"),
        ] {
            let data = data.as_bytes().to_vec();
            cpio.add(name, CpioEntry::regular(0o644, Box::new(data)))
                .unwrap();
        }
        let mut ramdisk = Vec::new();
        cpio.dump(&mut ramdisk).unwrap();
        let kept = with_ramdisk(&boot, ramdisk).unwrap();
        assert_eq!(contents(&kept).unwrap().block_modules, "vr,mkp");
        // patched before the version was written beside the LKM
        assert_eq!(contents(&kept).unwrap().lkm_version, None);

        let back = add_lkm(&stock, Some(&kept), CAMINIT.to_vec(), b"new lkm".to_vec()).unwrap();
        let (_, cpio) = load(&back).unwrap();
        let file = |n: &str| cpio.entry_by_name(n).and_then(CpioEntry::data);
        assert_eq!(file(LKM_NAME), Some(&b"new lkm"[..]));
        assert_eq!(
            file(&boot_config_name()),
            Some(&b"bundled=1 allow_shell=1 block_modules=vr,mkp"[..])
        );
        assert!(cpio.exists(FORCE_DEBUGGABLE));
        assert_eq!(file(ADB_DEBUG_PROP), Some(&b"ro.debuggable=1\n"[..]));
    }

    #[test]
    fn another_roms_image_is_refused() {
        let (ramdisk, lines) = stock_ramdisk();
        let stock = image(&ramdisk);
        let patched = add_lkm(&stock, None, CAMINIT.to_vec(), vec![2]).unwrap();
        // same files, but not the sha256 of this ROM
        let text = recipe_text(b"another image", &lines);
        assert!(
            rebuild(&Recipe::parse(&text).unwrap(), &patched)
                .unwrap()
                .is_none()
        );
        // a file of another size
        for recipe in recipes() {
            assert!(rebuild(&recipe, &patched).unwrap().is_none());
        }
        assert!(rebuild_any(&patched).is_none());
        assert!(contents(b"garbage").is_err());
    }

    #[test]
    fn every_recipe_parses() {
        assert_eq!(recipes().count(), RECIPES.len());
        for r in recipes() {
            assert_eq!(r.sha256.len(), 64);
            assert!(r.pieces.len() > 20, "{}", r.rom);
        }
        assert!(recipe_for(|model, rom| model == "TB323FU" && rom == "2.0.12.088").is_some());
        assert!(recipe_for(|model, _| model == "Pixel 9").is_none());
    }

    /// With the real images: `CAM_STOCK_DIR=<gki/out> cargo test ... -- --ignored`
    #[test]
    #[ignore = "needs the stock images, which are not in git"]
    fn real_roms_round_trip() {
        let dir = std::env::var("CAM_STOCK_DIR").unwrap();
        for target in [
            "y700g5-088",
            "y700g5-043",
            "y900g4-026",
            "y700wuji-165",
            "y700g4-063",
        ] {
            let stock = std::fs::read(format!("{dir}/{target}-stock/init_boot.img")).unwrap();
            let (mut init, lkm) = (vec![0x11; 700_000], vec![0x22; 450_000]);
            init.extend_from_slice(CAMINIT);
            let patched = add_lkm(&stock, None, init, lkm).unwrap();
            assert_ne!(patched, stock);
            assert_eq!(rebuild_any(&patched).unwrap(), stock, "{target}");
        }
        if let Ok(patched) = std::env::var("CAM_PATCHED") {
            assert!(rebuild_any(&std::fs::read(patched).unwrap()).is_some());
        }
    }
}
