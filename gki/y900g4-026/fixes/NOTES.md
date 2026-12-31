# Notes on the fixed series of the Y900

217 patches on top of the ROM's `ab8eb70a71b8` (6.6.102, ZUXOS 2.0.15.026). 0001-0101 and 0193-0197 come from
`android15-6.6-2025-10`, the very branch the ROM was built from, which Google still fixes (220 commits after the ROM
on 2026-12-31). The rest comes from the stable branch (`linux-6.6.y`, 6.6.103 to 6.6.167), except 0188-0190, which are
the Y700's (`y700g5-088/fixes`) for code Android backported from newer kernels and 6.6.y therefore never fixes.

**Never booted on a Y900.** No device was at hand on 2026-12-31 (the plain kernel runs on one). Cam
released it all the same in 1.2.8-beta.10, for devices that take test versions only (`"beta": true` in `targets.json`).
To do with a device, in this order: `fastboot boot`, all ROM modules
loaded, `warn_count` against the plain kernel, `scripts/device_smoke.sh`, Duck Detector, suspend, `/sdcard` and an exFAT
drive, a day of use. Only then drop `beta`.

The rules are those of the Y700 series: what an app can reach without root, what hangs the tablet or loses data. The
Y700's patches against stutter (binder page installation, `MADV_DONTNEED` under the per-VMA lock) do not fit 6.6 and are
not ported.

## Checked without a device

Build 33486 (2026-12-31, all 217 patches; before it 33479 with 208): `/proc/version`, config and `vmlinux.symvers` equal the ROM's, no compiler warning.
`scripts/qemu_gki_stress.sh`: PASS for it and for the plain 33398, no wrong result, no kernel complaint. QEMU has no
Android and no vendor module, and does not reach most of the patched code.

The BTF of both Images was compared, because equal CRCs do not show a field hidden from genksyms. No structure the
ROM's modules can use changed size or moved a field: `mm_struct` and `files_struct` keep their size (see "Goes
together"). These grew, all used only by code inside the Image: `eventpoll`, `task_dma_buf_record_preload`,
`decompress_io_ctx` (f2fs), `uvc_video` (USB gadget), `wacom_hdev_data` (and `hid_data` of `wacom_wac.h`, same size),
`scsi_eh_save` ("Breaks the ROM's modules").

## Edited by hand

`BACKPORT:` in the subject of 0173-0192, 0208 and 0214 (0163 was corrected later and keeps its title). Patches of the Google branch are unchanged, but their symbol list and ABI
files (`android/`) are left out.

- 0163: `ep->lock` is an rwlock here, so `write_lock_irq()` instead of `spin_lock_irq()`.
- 0173, 0174, 0178, 0179: only the code around the change differs. 0179 keeps `RMAP_EXCLUSIVE`.
- 0175: the `brelse()` goes before the length check that 0093 added.
- 0176: without the `mc_assert_locked()` lines, which this kernel does not have.
- 0177: this exfat has a `valid_size` too, set to 0 together with `size`.
- 0182: `skb_gro_receive_list()` is in `net/ipv4/udp_offload.c` here, not in `net/core/gro.c`.
- 0190: the variable is `ret` here.
- 0191: only the UDP part, this kernel has no TCP fraglist segmentation.
- 0192: without the indirect call wrapper around it.
- 0214: without the erofs part.
- 0208: `xhci_disable_slot()` and `xhci_free_virt_device()` instead of `xhci_disable_and_free_slot()`.

## Goes together

The per-process dma-buf accounting is one set: "Don't use current pointer", "ABI: refresh, CRC fixups", "Remove
duplicate", "Fix !CONFIG_DMA_SHARED_BUFFER", "Clear task dmabuf_info on unshare", "Introduce get_dmabuf_info",
"read task_dma_buf_info under task lock" and the four of 2026-05-12. Without the first an app can use freed memory by
`fork`. The new pointers sit in a reserved slot of `mm_struct` and a hole of `files_struct`.

0027 needs 0193-0197 (`local_trylock()`): without them `dma-buf.c` does not compile.

0108 with 0184 (its backport returned with the mutex held), 0116 with 0189, 0128 with 0134,
0133 with 0152, 0147 with 0148, 0129 with 0162, 0115 with 0121 and 0173. 0185 and 0186 correct patches the ROM already has.

0209-0217 (1.2.8-beta.12) do too: found while making the Y700 Gen4's series, by looking for stable commits whose
`Fixes:` names a commit that is already in the ROM. `check_fixes.py` only does that for patches of the series. They correct
the USB audio channel map (0209, 0212: an endless loop), a lock inversion in vsock (0210), UFS link recovery (0211), hub
resume (0213), f2fs reads (0215, needs 0214), netlink (0216) and UDP segmentation (0217).

## Hubs and external displays

0198-0208 (added after 1.2.8-beta.10, asked for by Cam; nobody has reported a fault): hub removal, USB data through
bounce buffers, EDID parsing, and two hubs that need link power management off (Lenovo ThinkPad USB-C Dock Gen2,
VIA Labs 2109:2817); then six checks on what a controller, hub or device sends wrongly. 0207 builds on 0199. Display output through a hub was never tried on a Y900.

Left out, all from the stable branch:

- `0195c30c77e3` (swaps the DisplayPort role UCSI reports) and `af040c5b300c` (sends the whole DisplayPort configuration): they change
  how the display is negotiated, and it is not known whether the ROM uses the kernel's UCSI DisplayPort code at all. Try
  them when a Y900 and a hub are at hand.
- `9a86cdb67594` corrects 0203, but also changes how a UCSI 1.0 controller enters the mode; 0203 alone stops the bad array index.
- `07f8aaffee70` rewrites how a UCSI port is unregistered, which happens only when the driver goes away.

## Breaks the ROM's modules

Applies cleanly and must stay out: modules of the ROM were compiled with the old structures.

- CVE-2026-99169 (futex): a new field in the middle of `mm_struct`
- CVE-2026-43198 (TCP), with its follow-up CVE-2026-146113: other arguments in `inet_connection_sock_af_ops`
- CVE-2026-142805 (USB disconnect): a new field in `device_type`
- the fixes in `sound/core` (CVE-2026-139361, 139351, 139478, 98266, 90198, 53242, 43437, 98116, 142800, 53192): some
  change structures the vendor audio modules use, and apps cannot open `/dev/snd`

`scsi_eh_save` grows in "scsi: core: Fix error handler encryption support"; no module can call its functions
(`scsi_eh_prep_cmnd` is not in Google's `vmlinux.symvers`).

## Read and left out

`gki/check_fixes.py y900g4-026` lists every commit of the branch that touches a file of the series, or fixes a CVE in
code built into the Image, and is neither in it nor on a line below.

- `4de1fb2c875b` belongs to the UFFDIO_MOVE speed-up below (2025-11-05 BACKPORT: FROMGIT: mm: always call rmap_walk() on locked folios)
- `9c123fd5bde0` a speed-up of UFFDIO_MOVE, no bug behind it (2025-11-05 BACKPORT: FROMGIT: mm/userfaultfd: don't lock anon_vma when performing UFFDIO_MOVE)
- `2660db9178dd` tells userspace about the UFFDIO_MOVE speed-up (2025-11-05 ANDROID: userfaultfd: adjust MOVE ioctl mode to confirm anon_vma removal)
- `b10d63bc1566` only when a KVM guest runs (2025-11-10 FROMLIST: KVM: arm64: Fix softirq masking in FPSIMD register saving sequence)
- `876040c8749d` only a symbol list (2025-11-14 ANDROID: GKI: Add symbol to symbol list for imx)
- `b3613c9c4050` not built into the Image (a module or another device) (2025-11-17 ANDROID: driver/arm-smmu-v3-kvm: Check domain attrs on detach)
- `1b0ad27f89db` not built into the Image (a module or another device) (2025-11-19 FROMLIST: tee/optee: prevent use-after-free when the client exits before the supplicant)
- `0359ee850797` feature, tuning or hook, not a fix the series needs (2025-11-20 ANDROID: power: add a vendor hook to log unfrozen tasks)
- `a7c2ec64f227` only a symbol list (2025-11-20 ANDROID: ABI: Update pixel symbol list)
- `7542b388ad27` not built into the Image (a module or another device) (2025-11-20 Revert "FROMLIST: tee/optee: prevent use-after-free when the client exits")
- `fc6ca2efaeea` not built into the Image (a module or another device) (2025-11-20 Revert "tee: optee: Fix supplicant wait loop")
- `d6765b132c88` only for mounts with checkpoint=disable, feature and logging (2025-11-21 UPSTREAM: f2fs: add timeout in f2fs_enable_checkpoint())
- `4fb0d58730a9` only for mounts with checkpoint=disable, feature and logging (2025-11-21 UPSTREAM: f2fs: dump more information for f2fs_{enable,disable}_checkpoint())
- `352e9fae70c5` only for mounts with checkpoint=disable, feature and logging (2025-11-21 FROMGIT: f2fs: fix to propagate error from f2fs_enable_checkpoint())
- `3f09c16da48b` reverted on this branch by `6eb5b2a8c46b` (2025-11-21 FROMGIT: f2fs: block cache/dio write during f2fs_enable_checkpoint())
- `51594fb03796` KVM guests, not used here (2025-11-24 FROMGIT: KVM: arm64: Check the untrusted offset in FF-A memory share)
- `58a42fe53a27` tuning for machines with hundreds of CPUs (2025-11-24 BACKPORT: cgroup/rstat: avoid disabling irqs for O(num_cpu))
- `d9a41bf79f11` changes the boot code (head.S) and only protects KVM guests (2025-12-02 ANDROID: arm64: Disable MTE at EL1 and EL0 when not supported or disabled)
- `819f1476b18e` KVM guests, not used here (2025-12-02 ANDROID: KVM: arm64: Disable Memory Tagging for all guests if not supported)
- `8fd935b2901c` feature, tuning or hook, not a fix the series needs (2025-12-09 ANDROID: add gup_longterm_locked vendor hook)
- `3e3c7bca8549` only a symbol list (2025-12-09 ANDROID: ABI: Update pixel symbol list)
- `26550eab2f6a` feature, tuning or hook, not a fix the series needs (2025-12-25 UPSTREAM: lib: zstd: export API needed for dictionary support)
- `1af523774cc1` feature, tuning or hook, not a fix the series needs (2025-12-29 UPSTREAM: lib: zstd: fix null-deref in ZSTD_createCDict_advanced2())
- `772676aa1975` feature, tuning or hook, not a fix the series needs (2025-12-29 UPSTREAM: lib: lz4hc: export LZ4_resetStreamHC symbol)
- `a3d2b5aeeaee` feature, tuning or hook, not a fix the series needs (2025-12-29 ANDROID: export symbols for zram module)
- `51d97931ad46` feature, tuning or hook, not a fix the series needs (2025-12-29 ANDROID: mm: Export get_swap_device for zram module)
- `8a9927bd237f` feature, tuning or hook, not a fix the series needs (2025-12-29 ANDROID: fs: Add read_comp_algo_dictionary() to read compression dictionaries)
- `abef740ad062` only a symbol list (2025-12-29 ANDROID: ABI: Update pixel symbol list)
- `8218bc12a289` feature, tuning or hook, not a fix the series needs (2026-01-15 ANDROID: Export active_load_balance_cpu_stop and plist_add/del)
- `c6d074967b3a` only a symbol list (2026-01-15 ANDROID: ABI: Update pixel symbol list)
- `6eb5b2a8c46b` the revert of a patch the series does not have (2026-01-18 FROMGIT: Revert "f2fs: block cache/dio write during f2fs_enable_checkpoint()")
- `14a700ac2d39` replaces how suspend waits for the file system sync; the ROM keeps its own way (2026-01-28 Revert "ANDROID: PM: Fix suspend spinlock in IRQ context")
- `e638beeb2f03` replaces how suspend waits for the file system sync; the ROM keeps its own way (2026-01-28 Revert "ANDROID: PM: Support to abort suspend during filesystem sync")
- `e92bdec7a949` replaces how suspend waits for the file system sync; the ROM keeps its own way (2026-01-28 BACKPORT: PM: sleep: Add support for wakeup during filesystem sync)
- `1481f357a31c` replaces how suspend waits for the file system sync; the ROM keeps its own way (2026-01-28 BACKPORT: PM: sleep: Call pm_sleep_fs_sync() instead of ksys_sync_helper())
- `faa4f4d5cd20` only a symbol list (2026-01-29 ANDROID: GKI: Add symbol for devfreq_update_target)
- `9224ff2f520a` feature, tuning or hook, not a fix the series needs (2026-03-12 ANDROID: mm/readahead: add for bypass high order allocation)
- `e8e4cd4fb10a` only a symbol list (2026-03-17 ANDROID: GKI: update symbol list for xiaomi)
- `77846cfcd006` feature, tuning or hook, not a fix the series needs (2026-03-19 ANDROID: mm: add vendor hook to trace swap bio charge)
- `f15366bd604e` only a symbol list (2026-03-19 ANDROID: GKI: update symbol list for xiaomi)
- `44f06e38ab0d` KVM guests, not used here (2026-04-28 ANDROID: KVM: arm64: Fix rb_cpu_fits_desc() invocation from pKVM tracing)
- `7d2156150182` not built into the Image (a module or another device) (2026-05-05 UPSTREAM: nfc: llcp: add missing return after LLCP_CLOSED checks)
- `b69202b7fea1` not built into the Image (a module or another device) (2026-05-05 UPSTREAM: tipc: fix double-free in tipc_buf_append())
- `679be9831d2e` skips an optimisation in ELF padding, no bug behind it (2026-05-07 ANDROID: 16K: skip fault-around in ELF segment padding holes)
- `9ded078603af` not built into the Image (a module or another device) (2026-05-21 UPSTREAM: nfc: llcp: Fix use-after-free in llcp_sock_release())
- `46d66e0c1def` not built into the Image (a module or another device) (2026-05-21 UPSTREAM: nfc: llcp: Fix use-after-free race in nfc_llcp_recv_cc())
- `9d15740abd26` not built into the Image (a module or another device) (2026-06-15 BACKPORT: l2tp: improve tunnel/session refcount helpers)
- `67b491efe351` not built into the Image (a module or another device) (2026-06-15 ANDROID: Add back l2tp_{session,tunnel}_{inc,dec}_refcount() for the ABI)
- `b50dbb95c077` not built into the Image (a module or another device) (2026-06-15 UPSTREAM: l2tp: pppol2tp: hold reference to session in pppol2tp_ioctl())
- `3b86b9d893a9` KVM guests, not used here (2026-06-16 ANDROID: KVM: arm64: iommu: Harden map/unmap checks)
- `823b0c97a638` KVM guests, not used here (2026-06-23 ANDROID: KVM: arm64: Remove MP state tracking from EL2)
- `04f4dd096691` KVM guests, not used here (2026-06-23 ANDROID: KVM: arm64: Treat non-protected vCPUs as always on at EL2)
- `d340c3d9640b` KVM guests, not used here (2026-06-23 ANDROID: KVM: arm64: Make CPU_ON failure rollback atomic)
- `ba0b05ae0956` KVM guests, not used here (2026-06-23 ANDROID: KVM: arm64: Return SUCCESS to guest if CPU_ON target ran)
- `e9568a8489de` KVM guests, not used here (2026-06-23 ANDROID: KVM: arm64: Commit vCPU power_state at the top of pkvm_reset_vcpu)
- `3f368d1ffd32` KVM guests, not used here (2026-06-23 ANDROID: KVM: arm64: Make the pvmfw primary slot permanent)
- `8d9e81b0a093` KVM guests, not used here (2026-06-25 ANDROID: KVM: arm64: Remove rb_cpu_teardown from rb_cpu_init err path)
- `645bc78cf326` not built into the Image (a module or another device) (2026-07-07 UPSTREAM: Bluetooth: RFCOMM: hold listener socket in rfcomm_connect_ind())
- `bb7218bc09c9` KVM guests, not used here (2026-07-15 BACKPORT: KVM: arm64: Remove VPIPT I-cache handling)
- `62c2d05f97ff` KVM guests, not used here (2026-07-16 ANDROID: KVM: arm64: Handle missing userspace mapping in pKVM mem abort)
- `aa44387a8c47` for Arm's and other vendors' own cores, the list has none of Qualcomm's (2026-07-18 UPSTREAM: arm64: cputype: Add Neoverse-V3AE definitions)
- `7dcdf672a8b4` for Arm's and other vendors' own cores, the list has none of Qualcomm's (2026-07-18 UPSTREAM: arm64: cputype: Add C1-Ultra definitions)
- `ab6969847a29` for Arm's and other vendors' own cores, the list has none of Qualcomm's (2026-07-18 UPSTREAM: arm64: cputype: Add C1-Premium definitions)
- `c13aa839d6ca` for Arm's and other vendors' own cores, the list has none of Qualcomm's (2026-07-18 BACKPORT: arm64: tlb: Allow XZR argument to TLBI ops)
- `ca2c093b9cd5` for Arm's and other vendors' own cores, the list has none of Qualcomm's (2026-07-18 BACKPORT: arm64: tlb: Optimize ARM64_WORKAROUND_REPEAT_TLBI)
- `bdfb5ec360bd` for Arm's and other vendors' own cores, the list has none of Qualcomm's (2026-07-18 UPSTREAM: arm64: errata: Mitigate TLBI errata on various Arm CPUs)
- `a3bca6927999` for Arm's and other vendors' own cores, the list has none of Qualcomm's (2026-07-20 UPSTREAM: arm64: cputype: Add NVIDIA Olympus definitions)
- `50003eab41f5` for Arm's and other vendors' own cores, the list has none of Qualcomm's (2026-07-20 UPSTREAM: arm64: errata: Mitigate TLBI errata on NVIDIA Olympus CPU)
- `decdc23a7098` for Arm's and other vendors' own cores, the list has none of Qualcomm's (2026-07-20 UPSTREAM: arm64: errata: Mitigate TLBI errata on Microsoft Azure Cobalt 100 CPU)
- `7c2c3be354c8` not built into the Image (a module or another device) (2026-08-04 UPSTREAM: Bluetooth: SCO: fix sleeping under spinlock in sco_conn_ready)
- `e6a1e5cb500c` not built into the Image (a module or another device) (2026-08-04 UPSTREAM: Bluetooth: SCO: hold sk properly in sco_conn_ready)
- `59b4fc06915c` not built into the Image (a module or another device) (2026-08-11 Revert "ANDROID: firmware: arm_ffa: Remove unused variable")
- `00195f29f8f1` not built into the Image (a module or another device) (2026-08-11 BACKPORT: FROMLIST: firmware: arm_ffa: Fix out-of-bound writes in ffa_setup_and_transmit())
- `caddac57d0c2` only for the arm_ffa module, outside the Image (2026-08-11 BACKPORT: FROMLIST: firmware: arm_ffa: Fix Endpoint Memory Access Descriptor offset calculation)
- `97f30dcde99b` KVM guests, not used here (2026-08-11 FROMLIST: KVM: arm64: Fix bounds checking in do_ffa_mem_reclaim())
- `da178a086e18` KVM guests, not used here (2026-08-11 BACKPORT: FROMLIST: KVM: arm64: Validate the offset to the mem access descriptor)
- `d5ad14e2825f` KVM guests, not used here (2026-08-11 FROMLIST: KVM: arm64: Ensure FFA ranges are page aligned)
- `e3e5f6046bff` KVM guests, not used here (2026-08-11 FROMLIST: KVM: arm64: Zero out the stack initialized data in the FFA handler)
- `ba6863788b2a` not built into the Image (a module or another device) (2026-08-25 UPSTREAM: net/tls: fix use-after-free in -EBUSY error path of tls_do_encryption)
- `99c32443dcce` KVM guests, not used here (2026-08-25 ANDROID: KVM: arm64: Check page alignment in __pkvm_guest_relinquish_to_host)
- `456ccde06b0e` not built into the Image (a module or another device) (2026-08-25 UPSTREAM: Bluetooth: hci_event: Fix OOB read and infinite loop in hci_le_create_big_complete_evt)
- `af0e98a1ee8e` not built into the Image (a module or another device) (2026-09-07 UPSTREAM: nfc: llcp: bound the connect_sn TLV walk to the skb)
- `8f3638a21fc6` KVM guests, not used here (2026-09-08 ANDROID: KVM: arm64: Fix mp_state read in pkvm_vcpu_init_psci())
- `4cbf33a3c502` KVM guests, not used here (2026-09-08 ANDROID: KVM: arm64: Drop android14-only primary slot rollback from vCPU init)
- `ebbf78db85e2` KVM guests, not used here (2026-09-08 ANDROID: KVM: arm64: Propagate pkvm_vcpu_init_psci() failures)
- `419e419bc59f` KVM guests, not used here (2026-09-08 ANDROID: KVM: arm64: Fix double free on hyp tracing error path)
- `8292c0549aa1` KVM guests, not used here (2026-09-08 ANDROID: KVM: arm64: WARN on empty chunk in hyp_free())
- `85298033c60a` not built into the Image (a module or another device) (2026-09-25 UPSTREAM: Bluetooth: ISO: fix UAF in iso_recv_frame)
- `fbee5f8d7f22` not built into the Image (a module or another device) (2026-09-28 UPSTREAM: Bluetooth: hci_conn: fix potential UAF in create_big_sync)
- `bfd31edb5509` not built into the Image (a module or another device) (2026-09-28 UPSTREAM: Bluetooth: L2CAP: Fix accepting multiple L2CAP_ECRED_CONN_REQ)
- `2669f95e70dc` not built into the Image (a module or another device) (2026-09-28 UPSTREAM: Bluetooth: hci_sync: reject oversized Broadcast Announcement prepend)
- `2c51a8b086b5` KVM guests, not used here (2026-09-28 FROMLIST: KVM: arm64: Transfer the hyp stack pages out of the host stage-2)
- `27a8dce9dc3b` KVM guests, not used here (2026-09-28 ANDROID: KVM: arm64: Fix mmap_read_lock for protected-VM THP adjustment)
- `a6dce165da32` not built into the Image (a module or another device) (2026-09-28 UPSTREAM: Bluetooth: L2CAP: Fix UAF in channel timeout by holding conn ref)
- `c02e9fda3526` KVM guests, not used here (2026-10-02 BACKPORT: ANDROID: KVM: arm64: Verify pinned pages match THP PFNs in __pkvm_pgtable_stage2_split())
- `312aa1daa24b` not built into the Image (a module or another device) (2026-10-13 UPSTREAM: Bluetooth: RFCOMM: take rfcomm_mutex for the deferred setup accept)
- `2bbe2068cb93` not built into the Image (a module or another device) (2026-10-13 UPSTREAM: Bluetooth: RFCOMM: serialize security confirmation handling)
- `bddaabca3659` not built into the Image (a module or another device) (2026-10-19 UPSTREAM: x86/mm: Fix check/use ordering in switch_mm_irqs_off())
- `4e2c0ae33d9d` not built into the Image (a module or another device) (2026-10-19 UPSTREAM: can: bcm: defer rx_op deallocation to workqueue to fix thrtimer UAF)
- `c188dac82b97` not built into the Image (a module or another device) (2026-10-20 UPSTREAM: nfc: llcp: Fix race condition in accept_queue lifecycle)
- `474d72d4effd` not built into the Image (a module or another device) (2026-10-26 UPSTREAM: Bluetooth: mgmt: Dequeue pending mesh_send_sync entries on cancel)
- `468c6c1a1abc` KVM guests, not used here (2026-11-02 ANDROID: KVM: arm64: Don't invalidate pvmfw_load_addr on guest relinquish)
- `68af0f99ed3f` needs root (tracing) (2026-11-09 UPSTREAM: tracing: Keep the predicate limit separate from program capacity)
- `e668b078ffef` not built into the Image (a module or another device) (2026-11-16 UPSTREAM: Bluetooth: 6lowpan: Fix using chan->conn as indication to no remote netdev)
- `ccd9ecb45ded` not built into the Image (a module or another device) (2026-11-16 UPSTREAM: Bluetooth: L2CAP: access chan->conn safely in get/setsockopt)
- `f78fba682d12` not built into the Image (a module or another device) (2026-11-16 BACKPORT: Bluetooth: L2CAP: refuse __l2cap_chan_add if chan already has conn)
- `48097a074d2a` not built into the Image (a module or another device) (2026-11-16 UPSTREAM: Bluetooth: RFCOMM: fix NULL dereference of dlc->session in RFCOMM_CONNINFO)
- `9f4e155fee5a` not built into the Image (a module or another device) (2026-11-16 UPSTREAM: Bluetooth: RFCOMM: connect the session socket without rfcomm_mutex)
- `0057beff65b8` needs root (tracing) (2026-11-16 UPSTREAM: tracing/histograms: Reject non-stacktrace fields for synthetic stacktrace fields)
- `5457c5d4e94d` needs root (tracing) (2026-11-16 BACKPORT: tracing: Set the trace clock before registering the histogram trigger)
- `bfc1d677c72a` needs root (tracing) (2026-12-07 UPSTREAM: tracing: Reject incomplete event filter expressions)
- `3ae4cbc2e793` needs root (tracing) (2026-12-08 UPSTREAM: tracing/histograms: Verify event_call identity when updating synth_event refcount)
- `4a7038b19cfe` not built into the Image (a module or another device) (2026-12-21 UPSTREAM: Bluetooth: SCO: Fix use-after-free in sco_recv_frame() due to missing sock_hold)
- `1e9ed8606914` NOT taken yet: decides by mount options whether MediaProvider may use FUSE-BPF, one week old when read, and a wrong guess breaks /sdcard. Try it once a Y900 is at hand (2026-12-23 ANDROID: fuse-bpf: gate backing file lookup on connection attributes)

### The stable branch

CVE list read up to `a254029fd79196056dafe7e6ca3d61f3cc2d6284` (2026-12-30).

Stable branch read up to `dc1e444b4f6a788a92def580e7e41aa4046745a7` (6.6.167).

- `ad7520628c74` the revert of a commit that came back later: the series has the second one, 0127
- `4d5c460ef875` openvswitch is not built in
- `226af744948e` needs the private futex hash, which 6.6 does not have

222 CVEs fixed after 6.6.102 were in built-in code of the areas `check_fixes.py` watches and not on Google's branch.
Not taken, by reading, not by testing (CVE numbers):

- needs root, BPF, network administration or a file system set up for it: 2025-39877, 40220, 68178, 2026-23235, 23304,
  23300, 23398, 43339, 23302, 63969, 63968, 53175, 63802, 72172, 64538, 64542, 74656, 74705, 68132, 80792, 80855, 90139,
  89796, 89835, 90326, 97938, 99138, 99139, 99320, 99924, 138867, 99270, 142949, 2024-27010, 56646
- not set up or not possible here: 2025-39691, 39754, 2026-23025, 43099, 64131, 74481, 74672, 90003, 97925, 99661,
  99662, 99729, 99732, 99910, 143223, 143556, 146052, 146177, 146178, 146390
- little effect: 2025-39795, 2026-23124, 53006, 31648, 64294, 68821, 97483, 99071, 99070, 99332, 99825, 99834, 138864,
  143146, 143706, 146219, 2024-57974, 2025-21696
- devices few people own: 2025-39806, 39997, 40085, 40275, 2026-23078, 23089, 43279, 43140, 43111, 64362, 64364, 74499,
  74682, 80605, 80766, 80781, 80782, 80829, 89625, 90033, 93117, 93189, 93826, 98499, 142900
- tunnels and decapsulation: 2026-143522, 98401, 98271, 146036, 72405
- the code around it differs, too much to change without a device: 2026-68166 (userfaultfd), 99669 (huge pages), 99730
  (page fault lock, Android has hooks there), 74658 (robust futex), 2024-43888 (`list_lru`), 2026-74632
- already correct here: 2025-40077 (`folio->index` is 64 bit)
- one day old, look again: 2026-146366

In the Y700 series and not needed: `UFFDIO_MOVE` against swap and migration entries, the maple tree flag, the dst after
a protocol change, the integer check of the firmware path (the ROM has them), `complete_signal()` (the bug came with
6.7), ashmem (C here, the fixes are for the Rust one), `PAGEMAP_SCAN` and timer migration (not in 6.6).
