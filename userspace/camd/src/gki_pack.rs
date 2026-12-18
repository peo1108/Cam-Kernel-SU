//! Puts a GKI kernel into a stock boot partition image: boot header v4, kernel only, AVB footer.
//! Same rules as `gki/pack_boot.py` (the build's copy), which the tests below mirror.
//!
//! Everything but `kernel_size` and the kernel stays byte for byte. The GKI signature blob after
//! the kernel and the vbmeta blob move behind the new kernel, and the footer's
//! `original_image_size` / `vbmeta_offset` follow them, as magiskboot does. Their hashes no
//! longer match: the Y700's bootloader lets the boot through, as it does for the LKM's init_boot.
#![cfg_attr(not(target_os = "android"), allow(dead_code))]

use std::ops::Range;

use anyhow::{Result, bail};

const PAGE: usize = 4096;
const FOOTER_SIZE: usize = 64;

const fn pad(n: usize) -> usize {
    n.div_ceil(PAGE) * PAGE
}

fn u32_le(b: &[u8], off: usize) -> u32 {
    u32::from_le_bytes(b[off..off + 4].try_into().unwrap())
}

fn u64_be(b: &[u8], off: usize) -> u64 {
    u64::from_be_bytes(b[off..off + 8].try_into().unwrap())
}

/// Where things are in a stock or Cam boot image.
struct Layout {
    kernel: Range<usize>,
    /// the GKI signature blob, from the end of the padded kernel to the end of the image
    trailer: Range<usize>,
    vbmeta: Range<usize>,
}

fn layout(image: &[u8]) -> Result<Layout> {
    if image.len() < PAGE + FOOTER_SIZE || &image[..8] != b"ANDROID!" {
        bail!("not an Android boot image");
    }
    let kernel_size = u32_le(image, 8) as usize;
    let ramdisk_size = u32_le(image, 12);
    let header_version = u32_le(image, 40);
    if header_version != 4 {
        bail!("boot header v{header_version}, expected v4");
    }
    if ramdisk_size != 0 {
        bail!("boot has a ramdisk; expected a kernel-only GKI boot");
    }

    let footer = &image[image.len() - FOOTER_SIZE..];
    if &footer[..4] != b"AVBf" {
        bail!("no AVB footer at the end of the partition");
    }
    let image_size = usize::try_from(u64_be(footer, 12))?;
    let vbmeta_off = usize::try_from(u64_be(footer, 20))?;
    let vbmeta_size = usize::try_from(u64_be(footer, 28))?;

    let kernel_end = PAGE + pad(kernel_size);
    if image_size < kernel_end || image_size > image.len() || vbmeta_off < image_size {
        bail!("AVB footer does not describe this boot image");
    }
    let vbmeta_end = vbmeta_off.checked_add(vbmeta_size);
    let Some(vbmeta_end) = vbmeta_end.filter(|end| *end <= image.len() - FOOTER_SIZE) else {
        bail!("AVB footer points past the partition");
    };
    Ok(Layout {
        kernel: PAGE..PAGE + kernel_size,
        trailer: kernel_end..image_size,
        vbmeta: vbmeta_off..vbmeta_end,
    })
}

/// The kernel in a boot image, without padding: a stock boot holds the Image Google built.
pub fn kernel(image: &[u8]) -> Result<&[u8]> {
    Ok(&image[layout(image)?.kernel])
}

/// The vbmeta blob of a boot image. It names the ROM (fingerprint), and `pack` keeps it.
pub fn vbmeta(image: &[u8]) -> Result<&[u8]> {
    Ok(&image[layout(image)?.vbmeta])
}

pub fn pack(stock: &[u8], kernel: &[u8]) -> Result<Vec<u8>> {
    let at = layout(stock)?;
    let footer = &stock[stock.len() - FOOTER_SIZE..];
    let trailer = &stock[at.trailer.clone()];
    let vbmeta = &stock[at.vbmeta.clone()];
    let vbmeta_size = vbmeta.len();

    let body_len = PAGE + pad(kernel.len()) + trailer.len();
    let new_vbmeta_off = body_len + (at.vbmeta.start - at.trailer.end);
    if new_vbmeta_off + vbmeta_size > stock.len() - FOOTER_SIZE {
        bail!(
            "kernel of {} bytes does not fit in a {} byte partition",
            kernel.len(),
            stock.len()
        );
    }

    let mut out = vec![0u8; stock.len()];
    out[..PAGE].copy_from_slice(&stock[..PAGE]);
    out[8..12].copy_from_slice(&u32::try_from(kernel.len())?.to_le_bytes());
    out[PAGE..PAGE + kernel.len()].copy_from_slice(kernel);
    let trailer_at = PAGE + pad(kernel.len());
    out[trailer_at..trailer_at + trailer.len()].copy_from_slice(trailer);
    out[new_vbmeta_off..new_vbmeta_off + vbmeta_size].copy_from_slice(vbmeta);

    let footer_at = out.len() - FOOTER_SIZE;
    out[footer_at..].copy_from_slice(footer);
    out[footer_at + 12..footer_at + 20].copy_from_slice(&(body_len as u64).to_be_bytes());
    out[footer_at + 20..footer_at + 28].copy_from_slice(&(new_vbmeta_off as u64).to_be_bytes());
    out[footer_at + 28..footer_at + 36].copy_from_slice(&(vbmeta_size as u64).to_be_bytes());
    Ok(out)
}

#[cfg(test)]
pub mod tests {
    use super::*;

    const TRAILER_LEN: usize = 16384;

    fn trailer() -> Vec<u8> {
        let mut t = b"AVB0".to_vec();
        t.resize(TRAILER_LEN, 0x11);
        t
    }

    fn vbmeta() -> Vec<u8> {
        let mut v = b"VBMETA".to_vec();
        v.resize(256, 0x22);
        v
    }

    /// Laid out like the Y700's boot_b: header, kernel, GKI signature, vbmeta, zeros, footer.
    fn make_boot(kernel: &[u8], part_size: usize, version: u32) -> Vec<u8> {
        let mut out = vec![0u8; part_size];
        out[..8].copy_from_slice(b"ANDROID!");
        out[8..12].copy_from_slice(&(kernel.len() as u32).to_le_bytes());
        out[20..24].copy_from_slice(&1584u32.to_le_bytes());
        out[40..44].copy_from_slice(&version.to_le_bytes());
        out[PAGE..PAGE + kernel.len()].copy_from_slice(kernel);
        let t = PAGE + pad(kernel.len());
        out[t..t + TRAILER_LEN].copy_from_slice(&trailer());
        let image_size = t + TRAILER_LEN;
        let vb = vbmeta();
        out[image_size..image_size + vb.len()].copy_from_slice(&vb);
        let f = part_size - FOOTER_SIZE;
        out[f..f + 4].copy_from_slice(b"AVBf");
        out[f + 4..f + 8].copy_from_slice(&1u32.to_be_bytes());
        out[f + 12..f + 20].copy_from_slice(&(image_size as u64).to_be_bytes());
        out[f + 20..f + 28].copy_from_slice(&(image_size as u64).to_be_bytes());
        out[f + 28..f + 36].copy_from_slice(&(vb.len() as u64).to_be_bytes());
        out
    }

    pub fn boot(kernel: &[u8]) -> Vec<u8> {
        make_boot(kernel, 1 << 20, 4)
    }

    /// The same kernel in another ROM's boot: only the vbmeta differs.
    pub fn boot_of_other_rom(kernel: &[u8]) -> Vec<u8> {
        let mut image = boot(kernel);
        let at = layout(&image).unwrap().vbmeta;
        image[at.end - 1] ^= 0xff;
        image
    }

    #[test]
    fn same_kernel_gives_same_image() {
        let k = vec![b'K'; 10000];
        let stock = boot(&k);
        assert_eq!(pack(&stock, &k).unwrap(), stock);
    }

    #[test]
    fn reads_kernel_and_vbmeta() {
        let stock = boot(&[b'K'; 10000]);
        assert_eq!(super::kernel(&stock).unwrap(), [b'K'; 10000]);
        assert_eq!(super::vbmeta(&stock).unwrap(), vbmeta());
        let new = pack(&stock, &[b'N'; 20000]).unwrap();
        assert_eq!(super::kernel(&new).unwrap(), [b'N'; 20000]);
        assert_eq!(super::vbmeta(&new).unwrap(), vbmeta());
        assert!(super::kernel(b"not a boot image").is_err());
    }

    #[test]
    fn replaces_kernel_and_size() {
        let stock = boot(&[b'K'; 10000]);
        let new = pack(&stock, &[b'N'; 20000]).unwrap();
        assert_eq!(new.len(), stock.len());
        assert_eq!(u32_le(&new, 8), 20000);
        assert!(new[PAGE..PAGE + 20000].iter().all(|&b| b == b'N'));
        assert_eq!(new[..8], stock[..8]);
        assert_eq!(new[12..PAGE], stock[12..PAGE]);
    }

    #[test]
    fn signature_moves_after_new_kernel() {
        let stock = boot(&[b'K'; 10000]);
        let new = pack(&stock, &[b'N'; 20000]).unwrap();
        let start = PAGE + pad(20000);
        assert_eq!(new[start..start + TRAILER_LEN], trailer()[..]);
    }

    #[test]
    fn footer_and_vbmeta_follow_the_image() {
        let stock = boot(&[b'K'; 10000]);
        let new = pack(&stock, &[b'N'; 20000]).unwrap();
        let f = new.len() - FOOTER_SIZE;
        let image_size = u64_be(&new, f + 12) as usize;
        let vbmeta_off = u64_be(&new, f + 20) as usize;
        let vbmeta_size = u64_be(&new, f + 28) as usize;
        assert_eq!(image_size, PAGE + pad(20000) + TRAILER_LEN);
        assert_eq!(vbmeta_off, image_size);
        assert_eq!(vbmeta_size, vbmeta().len());
        assert_eq!(new[vbmeta_off..vbmeta_off + vbmeta_size], vbmeta()[..]);
        assert_eq!(new[f..f + 8], stock[f..f + 8]);
    }

    #[test]
    fn refuses_kernel_overlapping_footer() {
        let stock = make_boot(&[b'K'; 10000], 64 * 1024, 4);
        assert!(pack(&stock, &[b'N'; 60 * 1024]).is_err());
    }

    #[test]
    fn refuses_non_v4_header() {
        let stock = make_boot(&[b'K'; 10000], 1 << 20, 3);
        assert!(pack(&stock, &[b'N'; 100]).is_err());
    }

    #[test]
    fn refuses_ramdisk_in_boot() {
        let mut stock = boot(&[b'K'; 10000]);
        stock[12..16].copy_from_slice(&4096u32.to_le_bytes());
        assert!(pack(&stock, &[b'N'; 100]).is_err());
    }

    #[test]
    fn refuses_missing_footer() {
        let mut stock = boot(&[b'K'; 10000]);
        let n = stock.len();
        stock[n - FOOTER_SIZE..].fill(0);
        assert!(pack(&stock, &[b'N'; 100]).is_err());
    }

    /// Two ROMs' real boot partitions (gki/out, not in git) hold the same stock kernel: the
    /// stock_kernel_sha256 of targets.json.
    #[test]
    fn real_roms_share_the_stock_kernel() {
        let root = concat!(env!("CARGO_MANIFEST_DIR"), "/../../gki/out");
        for rom in ["y700g5-088-stock", "y700g5-043-stock"] {
            let Ok(stock) = std::fs::read(format!("{root}/{rom}/boot_b.img")) else {
                continue;
            };
            assert_eq!(
                sha256::digest(super::kernel(&stock).unwrap()),
                "c77d542d1620dc3d2fb94e1eaecc7384fb1884615e6d03f5a7b6a9c525fe335d",
                "{rom}"
            );
        }
    }

    /// The real 088 boot partition and Google's Image (gki/out, not in git): packing the stock
    /// kernel back gives the partition byte for byte.
    #[test]
    fn real_stock_boot_round_trips() {
        let root = concat!(env!("CARGO_MANIFEST_DIR"), "/../../gki/out");
        let (Ok(stock), Ok(kernel)) = (
            std::fs::read(format!("{root}/y700g5-088-stock/boot_b.img")),
            std::fs::read(format!("{root}/google-13938768/Image")),
        ) else {
            return;
        };
        let out = pack(&stock, &kernel).unwrap();
        assert_eq!(
            sha256::digest(out.as_slice()),
            "5173be64d8f33749f477d59196367bdeee9536080109fb152a659a51b9ac0073"
        );
    }
}
