# Notes on the fixed series

119 patches from `android16-6.12-2025-09` (Google's branch with the same KMI, 5) on top of the ROM's
`1750f757fabe`: 87 security fixes (0001-0087, picked from the commits after 2025-08-14), 22 against
stutter (0088-0109) and the second batch of security fixes (0110-0119, below). 0001-0109 booted and were
measured on the TB323FU on 2026-12-22 (row 114 of `docs/CAM_CHANGES.md`).

0110-0119 were built (33440, `+4434cc`: version, config and `vmlinux.symvers` match) and booted on the tablet
on 2026-12-22, first from memory, then installed with `camd gki install-kernel` for longer use. Not released; results
under "Second batch on the tablet".

- 0110 `userfaultfd_move` against swap (CVE-2025-38242), 0111 maple tree preallocation (CVE-2025-38364)
- 0112 `page_pool` use after free (CVE-2025-38129)
- 0113 USB HID descriptor (CVE-2025-38103); 0114 USB audio UAC3 (CVE-2025-38249) with 0115, which corrects its
  size check
- 0116 forwarded UDP GSO packets (CVE-2025-38124), 0117 IPv4/IPv6 change by BPF (CVE-2025-38192)
- 0118 TCP listen/connect transitions (CVE-2026-143204) with 0119, its follow-up. Eight days old when taken: look for
  more follow-ups.

## Edited by hand

- `mm/madvise.c` (0098-0100): the branch also calls the vendor hook `trace_android_vh_mm_do_madvise_bypass`,
  which this kernel does not have; the hook is left out.
- 0096 (page leak in the concurrent binder page installation) comes from the 2026-12 branch: the KMI 5
  branch does not have it.
- 0115 comes from the stable branch (6.12 LTS): the KMI 5 branch has 0114 without it.
- `include/net/inet_connection_sock.h` (0118): the `ANDROID_KABI_TYPE_STRING` beside the new helpers belongs to a field
  this kernel does not have; left out. The state is kept in the reserved slot, so the struct and its CRC stay.

## Goes together

0098-0101 (`MADV_DONTNEED` under the per-VMA lock) must never ship without 0102-0109
(`mm/pgsize_migration.c`): without them `linker_ctx()` walks the VMA tree without its lock.
0114 goes with 0115, 0118 with 0119.

## Read and left out

`gki/check_fixes.py` lists every commit of the branch that touches a file of the series, or fixes a CVE in
code built into the Image, and is neither in it nor on a line below.

- `a3a244d684a6` cleancache read in f2fs, not a security fix (2026-06-06 ANDROID: f2fs: fix incorrect condition check for cleancache)
- `8f0cb6d049b5` fixes the binder netlink reports, a feature this kernel does not have (2026-02-10 BACKPORT: FROMGIT: binder: fix UAF in binder_netlink_report())
- `be6292a1543d` security, but conflicts in the IPv4 output path (2025-11-30 UPSTREAM: net: Add locking to protect skb->dev access in ip_output)
- `80c7a29b12ae` security, but conflicts in the IPv4 output path (2025-11-30 UPSTREAM: ipv4: adopt dst_dev, skb_dst_dev and skb_dst_dev_net[_rcu])
- `895db845699b` security, but conflicts in the IPv4 output path (2025-11-30 UPSTREAM: net: dst: add four helpers to annotate data-races around dst->dev)
- `55c18d8af119` feature, tuning or hook, not a fix the series needs (2025-11-30 UPSTREAM: tcp: convert to dev_net_rcu())
- `a6bd159d44ea` feature, tuning or hook, not a fix the series needs (2025-11-30 UPSTREAM: tcp: cache RTAX_QUICKACK metric in a hot cache line)
- `098c98c93c7c` feature, tuning or hook, not a fix the series needs (2025-11-19 BACKPORT: fs/proc/task_mmu: read proc/pid/maps under per-vma lock)
- `e6cf4b4e365a` feature, tuning or hook, not a fix the series needs (2025-08-27 BACKPORT: FROMGIT: binder: add tracepoint for netlink reports)
- `2e05770b4886` feature, tuning or hook, not a fix the series needs (2025-08-27 BACKPORT: FROMGIT: binder: introduce transaction reports via netlink)
- `ffa4f0a23f9e` feature, tuning or hook, not a fix the series needs (2025-08-27 BACKPORT: FROMGIT: binder: pre-allocate binder_transaction)
- `a78c22c33d46` feature, tuning or hook, not a fix the series needs (2025-08-26 ANDROID: vendor_hooks:vendor hooks for binder thread info)
- `e12ac62d4940` feature, tuning or hook, not a fix the series needs (2025-08-22 FROMGIT: net: avoid one loop iteration in __skb_splice_bits)
- `854140e68918` already in the ROM's kernel (2025-08-22 Revert "UPSTREAM: net: avoid one loop iteration in __skb_splice_bits")
- `60ca34a63196` feature, tuning or hook, not a fix the series needs (2025-08-22 UPSTREAM: net: avoid one loop iteration in __skb_splice_bits)
- `bb5bde689105` feature, tuning or hook, not a fix the series needs (2025-08-20 BACKPORT: FROMGIT: f2fs: add lookup_mode mount option)
- `8a9183c5070d` older than the series and no CVE of its own: stays as the ROM has it (2025-07-31 ANDROID: mm: Export several symbols)
- `792718bb234a` older than the series and no CVE of its own: stays as the ROM has it (2025-07-31 ANDROID: vendor_hook: Added hook to tune reclaimed huge page)
- `c98acaeb71d4` older than the series and no CVE of its own: stays as the ROM has it (2025-07-30 FROMGIT: f2fs: drop inode from the donation list when the last file is closed)
- `d12def49bbdb` already in the ROM's kernel (2025-07-29 UPSTREAM: eventpoll: don't decrement ep refcount while still holding the ep mutex)
- `88813c11dc64` already in the ROM's kernel (2025-07-22 UPSTREAM: af_unix: Don't leave consecutive consumed OOB skbs.)
- `da324a107472` older than the series and no CVE of its own: stays as the ROM has it (2025-07-16 ANDROID: fuse-bpf: Fix readdir for getdents)
- `39bb8df5b440` older than the series and no CVE of its own: stays as the ROM has it (2025-07-16 ANDROID: fuse-bpf: Fix the issue of abnormal lseek system calls)
- `7f804a5b81b5` older than the series and no CVE of its own: stays as the ROM has it (2025-07-15 ANDROID: ashmem: use strcpy_into_buf in set_name)
- `bd6df18cfd9f` older than the series and no CVE of its own: stays as the ROM has it (2025-07-15 Revert "ANDROID: ashmem: use strncpy_from_user in set_name")
- `4317f0aeff44` older than the series and no CVE of its own: stays as the ROM has it (2025-07-11 ANDROID: f2fs: fixup ABI break due to reserved_pin_section)
- `d893caf112c8` older than the series and no CVE of its own: stays as the ROM has it (2025-07-09 ANDROID: ashmem_rust: Add support for retrieving an ashmem area's vmfile)
- `0be74214c03b` older than the series and no CVE of its own: stays as the ROM has it (2025-07-09 ANDROID: ashmem_rust: Add support for querying the size of an ashmem region)
- `eb50f663c4a0` older than the series and no CVE of its own: stays as the ROM has it (2025-07-09 ANDROID: ashmem_rust: Add support for providing an ashmem region's name)
- `6bdbae6ea9fc` older than the series and no CVE of its own: stays as the ROM has it (2025-07-09 ANDROID: ashmem_rust: Add is_ashmem_file())
- `12727f8a4b65` older than the series and no CVE of its own: stays as the ROM has it (2025-07-09 FROMGIT: f2fs: introduce reserved_pin_section sysfs entry)
- `b62fe47ba2be` older than the series and no CVE of its own: stays as the ROM has it (2025-07-08 ANDROID: fix ashmem_rust return EINVAL bug in ashmem_rust.rs)
- `4f9e4406e498` older than the series and no CVE of its own: stays as the ROM has it (2025-07-07 ANDROID: Update proxy-exec logic from v14 to v18)
- `287b9cec2eef` older than the series and no CVE of its own: stays as the ROM has it (2025-07-06 usb: typec: tcpm: PSSourceOffTimer timeout in PR_Swap enters ERROR_RECOVERY)
- `1f4b030e0839` older than the series and no CVE of its own: stays as the ROM has it (2025-07-06 mm/vma: reset VMA iterator on commit_merge() OOM failure)
- `70017f56b120` older than the series and no CVE of its own: stays as the ROM has it (2025-07-06 HID: wacom: fix kobject reference count leak)
- `2746d020667e` older than the series and no CVE of its own: stays as the ROM has it (2025-07-06 HID: wacom: fix memory leak on sysfs attribute creation failure)
- `a85999b98765` older than the series and no CVE of its own: stays as the ROM has it (2025-07-06 HID: wacom: fix memory leak on kobject creation failure)
- `949060a62399` older than the series and no CVE of its own: stays as the ROM has it (2025-07-06 af_unix: Don't set -ECONNRESET for consumed OOB skb.)
- `61a9ad7b69ce` already in the ROM's kernel (2025-07-06 af_unix: Don't leave consecutive consumed OOB skbs.)
- `3a0f33c420c5` older than the series and no CVE of its own: stays as the ROM has it (2025-07-06 fuse: fix race between concurrent setattrs from multiple nodes)
- `6de79a4718d6` already in the ROM's kernel (2025-07-03 Revert "espintcp: remove encap socket caching to avoid reference leak")
- `969c904869b3` older than the series and no CVE of its own: stays as the ROM has it (2025-07-02 ANDROID: ashmem: rename VmAreaNew->VmaNew)
- `1142d4db4988` already in the ROM's kernel (2025-06-30 Revert "ipv6: save dontfrag in cork")
- `ac462a75fd38` older than the series and no CVE of its own: stays as the ROM has it (2025-06-27 net: netmem: fix skb_ensure_writable with unreadable skbs)
- `348e541fef1d` older than the series and no CVE of its own: stays as the ROM has it (2025-06-27 ipv6: remove leftover ip6 cookie initializer)
- `251629918451` older than the series and no CVE of its own: stays as the ROM has it (2025-06-27 bpf: Fix L4 csum update on IPv6 in CHECKSUM_COMPLETE)
- `dc5f0aef9ebd` older than the series and no CVE of its own: stays as the ROM has it (2025-06-27 net: Fix checksum update for ILA adj-transport)
- `a58f0a0e9913` already in the ROM's kernel (2025-06-27 f2fs: fix to set atomic write status more clear)
- `b7129ef57d96` older than the series and no CVE of its own: stays as the ROM has it (2025-06-27 sock: Correct error checking condition for (assign|release)_proto_idx())
- `b0e647442c08` older than the series and no CVE of its own: stays as the ROM has it (2025-06-27 f2fs: use vmalloc instead of kvmalloc in .init_{,de}compress_ctx)
- `fed611bd8c7b` already in the ROM's kernel (2025-06-27 f2fs: fix to do sanity check on ino and xnid)
- `c29d5318708e` already in the ROM's kernel (2025-06-19 posix-cpu-timers: fix race between handle_posix_cpu_timers() and posix_cpu_timer_del())
- `90891eadb825` older than the series and no CVE of its own: stays as the ROM has it (2025-06-19 Fix sock_exceed_buf_limit not being triggered in __sk_mem_raise_allocated)
- `de6edd32370f` older than the series and no CVE of its own: stays as the ROM has it (2025-06-19 netfilter: bridge: Move specific fragmented packet to slow_path instead of dropping it)
- `4248ba53e471` already in the ROM's kernel (2025-06-19 f2fs: fix to detect gcing page in f2fs_is_cp_guaranteed())
- `04daca601252` older than the series and no CVE of its own: stays as the ROM has it (2025-06-19 f2fs: clean up w/ fscrypt_is_bounce_page())
- `25a912b3e0c5` older than the series and no CVE of its own: stays as the ROM has it (2025-06-19 page_pool: Move pp_magic check into helper functions)
- `65b3f76592ae` already in the ROM's kernel (2025-06-19 f2fs: fix to do sanity check on sbi->total_valid_block_count)
- `314bf771cb87` older than the series and no CVE of its own: stays as the ROM has it (2025-05-29 memcg: always call cond_resched() after fn())
- `447c8f0c0619` older than the series and no CVE of its own: stays as the ROM has it (2025-05-29 kernel/fork: only call untrack_pfn_clear() on VMAs duplicated for fork())
- `c1502fc84d1c` older than the series and no CVE of its own: stays as the ROM has it (2025-05-29 ipv6: save dontfrag in cork)
- `123bcd8f42b7` older than the series and no CVE of its own: stays as the ROM has it (2025-05-29 pidfs: improve multi-threaded exec and premature thread-group leader exit polling)
- `d40ca27602ea` older than the series and no CVE of its own: stays as the ROM has it (2025-05-29 fuse: Return EPERM rather than ENOSYS from link())

From the CVE list of the second batch (2026-12-22), by reading, not by testing:

- `1d1e1efad1cf` hardware or driver this tablet does not use: CVE-2025-38072 (2025-05-29 libnvdimm/labels: Fix divide error in nd_label_data_init())
- `28756f22de48` feature off in this config: CVE-2025-38057 (2025-05-29 espintcp: fix skb leaks)
- `46ba5757a7a4` needs root (BPF, tracing, probes): CVE-2025-38060 (2025-05-29 bpf: copy_verifier_state() should copy 'loop_entry' field)
- `53f42776e435` Google reverted it on this branch: CVE-2025-38062 (2025-05-29 genirq/msi: Store the IOMMU IOVA directly in msi_desc instead of iommu_cookie)
- `7caad075acb6` little effect here: CVE-2025-38068 (2025-05-29 crypto: lzo - Fix compression buffer overrun)
- `9cbca3010202` feature off in this config: CVE-2025-38097 (2025-05-29 espintcp: remove encap socket caching to avoid reference leak)
- `b55a97d1bd40` little effect here: CVE-2025-38063 (2025-05-29 dm: fix unconditional IO throttle caused by REQ_PREFLUSH)
- `b730cb109633` hardware or driver this tablet does not use: CVE-2025-38048 (2025-05-29 virtio_ring: Fix data race by tagging event_triggered as racy for KCSAN)
- `bf85e49aaf3a` feature off in this config: CVE-2025-38078 (2025-05-29 ALSA: pcm: Fix race of buffer access at PCM OSS layer)
- `e6a46719a236` Google reverted it on this branch: CVE-2025-38040 (2025-05-29 serial: mctrl_gpio: split disable_ms into sync and no_sync APIs)
- `0c60158ff14d` little effect here: CVE-2025-22122 (2025-06-10 block: fix adding folio to bio)
- `1e0de7582cec` needs a BPF sockmap, which Android does not set up: CVE-2025-38112 (2025-06-19 net: Fix TOCTOU issue in sk_is_readable())
- `2bc6dffb4b72` needs root (BPF, tracing, probes): CVE-2025-38280 (2025-06-19 bpf: Avoid __bpf_prog_ret0_warn when jit fails)
- `31bf7b2b9256` hardware or driver this tablet does not use: CVE-2025-38110 (2025-06-19 net/mdiobus: Fix potential out-of-bounds clause 45 read/write access)
- `3d25fa2d7f12` needs a BPF sockmap, which Android does not set up: CVE-2025-38165 (2025-06-19 bpf, sockmap: Fix panic when calling skb_linearize)
- `65115472f741` only with a file system this tablet does not have, or a corrupt one: CVE-2025-38172 (2025-06-19 erofs: avoid using multiple devices with different type)
- `6bfb154f95d5` little effect here: CVE-2025-38282 (2025-06-19 kernfs: Relax constraint in draining guard)
- `7bdd712abefb` hardware or driver this tablet does not use: CVE-2025-38268 (2025-06-19 usb: typec: tcpm: move tcpm_queue_vdm_unlocked to asynchronous work)
- `81d72f9241d8` only when the vendor sets it up wrongly: CVE-2025-38297 (2025-06-19 PM: EM: Fix potential division-by-zero error in em_compute_costs())
- `9c1ddfeb662b` needs root (mounts, ublk): CVE-2025-38498 (2025-06-19 do_change_type(): refuse to operate on unmounted/not ours mounts)
- `af8c13f9ee04` io_uring: Android keeps it from apps: CVE-2025-38106 (2025-06-19 io_uring: fix use-after-free of sq->thread in __io_uring_show_fdinfo())
- `b02d9d273248` hardware or driver this tablet does not use: CVE-2025-38111 (2025-06-19 net/mdiobus: Fix potential out-of-bounds read/write access)
- `b8df8cb8f7ee` needs root (BPF, tracing, probes): CVE-2025-38267 (2025-06-19 ring-buffer: Do not trigger WARN_ON() due to a commit_overrun)
- `c98cdf6795a3` needs root (BPF, tracing, probes): CVE-2025-38285 (2025-06-19 bpf: Fix WARN() in get_bpf_raw_tp_regs)
- `d1bc80da75c7` needs CAP_NET_ADMIN to set up the qdisc: CVE-2025-38115 (2025-06-19 net_sched: sch_sfq: fix a potential crash on gso_skb handling)
- `ddc654e89ace` hardware or driver this tablet does not use: CVE-2025-38149 (2025-06-19 net: phy: clear phydev->devlink when the link is deleted)
- `e09c0600beea` needs root (BPF, tracing, probes): CVE-2025-38101 (2025-06-19 ring-buffer: Fix buffer locking in ring_buffer_subbuf_order_set())
- `e3f6745006dc` needs CAP_NET_ADMIN to set up the qdisc: CVE-2025-38083 (2025-06-19 net_sched: prio: fix a race in prio_tune())
- `f9c1bdf24615` Google reverted it on this branch: CVE-2025-38141 (2025-06-19 dm: fix dm_blk_report_zones)
- `0f8df5d6f25a` needs root (mounts, ublk): CVE-2025-38182 (2025-06-27 ublk: santizize the arguments from userspace when adding a device)
- `22f935bc86bd` needs root (BPF, tracing, probes): CVE-2025-38320 (2025-06-27 arm64/ptrace: Fix stack-out-of-bounds read in regs_get_kernel_stack_nth())
- `2d834477bbc1` needs root (BPF, tracing, probes): CVE-2025-38202 (2025-06-27 bpf: Check rcu_read_lock_trace_held() in bpf_map_lookup_percpu_elem())
- `4b3383110b6d` hardware or driver this tablet does not use: CVE-2025-38342 (2025-06-27 software node: Correct a OOB check in software_node_get_reference_args())
- `5766da2237e5` only with a file system this tablet does not have, or a corrupt one: CVE-2025-38222 (2025-06-27 ext4: inline: fix len overflow in ext4_prepare_inline_data)
- `92776ca0ccfe` only when the vendor sets it up wrongly: CVE-2025-38419 (2025-06-27 remoteproc: core: Cleanup acquired resources when rproc_handle_resources() fails in rproc_attach())
- `9cf5b2a3b72c` feature off in this config: CVE-2025-38084 (2025-06-27 mm/hugetlb: unshare page tables during VMA split, not before)
- `be5f3061a6f9` only with a file system this tablet does not have, or a corrupt one: CVE-2025-38220 (2025-06-27 ext4: only dirty folios when data journaling regular files)
- `f78b38af3540` only with a file system this tablet does not have, or a corrupt one: CVE-2025-38337 (2025-06-27 jbd2: fix data-race and null-ptr-deref in jbd2_journal_dirty_metadata())
- `f9b97d466e60` needs CAP_NET_ADMIN to set up the qdisc: CVE-2025-38193 (2025-06-27 net_sched: sch_sfq: reject invalid perturb period)
- `29d39e0d5f16` hardware or driver this tablet does not use: CVE-2025-38255 (2025-07-06 lib/group_cpus: fix NULL pointer dereference from group_cpus_evenly())
- `50998b0ae7d9` io_uring: Android keeps it from apps: CVE-2025-40216 (2025-07-06 io_uring/rsrc: don't rely on user vaddr alignment)
- `880d6538c524` hardware or driver this tablet does not use: CVE-2025-38448 (2025-07-07 UPSTREAM: usb: gadget: u_serial: Fix race condition in TTY wakeup)
- `a553afd91f55` needs CAP_NET_ADMIN to set up the qdisc: CVE-2025-38350 (2025-07-10 net/sched: Always pass notifications when child class becomes empty)
- `bf49527089ec` only with a file system this tablet does not have, or a corrupt one: CVE-2025-22123 (2025-06-10 f2fs: fix to avoid accessing uninitialized curseg)
- `15c0250dae3b` needs a BPF sockmap, which Android does not set up: CVE-2025-38154 (2025-06-19 bpf, sockmap: Avoid using sk_socket after free when sending)
- `f0023d7a2a86` already in the ROM's kernel: CVE-2025-38333 (2025-06-27 f2fs: fix to bail out in get_new_segment())
- `f4ef928ca504` only when the vendor sets it up wrongly: CVE-2025-38418 (2025-06-27 remoteproc: core: Release rproc->clean_table after rproc_attach() fails)
- `53fd75f25b22` io_uring: Android keeps it from apps: CVE-2025-38256 (2025-07-06 io_uring/rsrc: fix folio unpinning)
- `4265682c29c9` a patch and its own revert: CVE-2025-38279 (2025-07-10 bpf: Do not include stack ptr register in precision backtracking bookkeeping)
- `c782f98eef14` hardware or driver this tablet does not use: CVE-2025-38404 (2025-07-10 usb: typec: displayport: Fix potential deadlock)
- `ead91de35d9c` little effect here: CVE-2025-38383 (2025-07-10 mm/vmalloc: fix data race in show_numa_info())
- `f94c422157f3` little effect here: CVE-2025-38396 (2025-07-10 fs: export anon_inode_make_secure_inode() and fix secretmem LSM bypass)
- `2e1a9faec5c1` a patch and its own revert: CVE-2025-38279 (2025-07-13 Revert "bpf: Do not include stack ptr register in precision backtracking bookkeeping")
- `3464a707d137` already in the ROM's kernel (scsi: core: ufs: Fix a hang in the error handler)
- `55d52af498da` already in the ROM's kernel (arm64/fpsimd: Avoid clobbering kernel FPSIMD state with SMSTOP)
- `6103f9ba51a5` already in the ROM's kernel (arm64/fpsimd: Discard stale CPU state when handling SME traps)
- `ee1b421c4698` already in the ROM's kernel (f2fs: fix to do sanity check on sit_bitmap_size)
- `aaa644e7ffff` already in the ROM's kernel (f2fs: prevent kernel warning due to negative i_nlink from corrupted image)
- `0fccb6773b1f` already in the ROM's kernel (block: don't use submit_bio_noacct_nocheck in blk_zone_wplug_bio_work)
- `44a51592ac65` already in the ROM's kernel (f2fs: zone: fix to avoid inconsistence in between SIT and SSA)
- `b2a2ed8dce8f` already in the ROM's kernel (UPSTREAM: usb: dwc3: gadget: check that event count does not exceed event buffer length)
- `d877b20082cd` the ROM's dm-verity does not use try_verify_in_tasklet (`dmctl table` on the tablet, 2026-12-22): CVE-2025-38496 (2025-07-16 UPSTREAM: dm-bufio: fix sched in atomic context)
- `5035b6dea6fc` the revert of a patch the series does not have (Revert "genirq/msi: Store the IOMMU IOVA directly in msi_desc instead of iommu_cookie")
- `dd2cdf31a02e` the revert of a patch the series does not have (Revert "serial: mctrl_gpio: split disable_ms into sync and no_sync APIs")
- `1d7d3adfa49d` the revert of a patch the series does not have (Revert "dm: fix dm_blk_report_zones")
- `e98290e693bd` needs root (tracing) (tracing/histograms: Verify event_call identity when updating synth_event refcount)
- `d54c7acd20d2` needs root (tracing) (tracing: Reject incomplete event filter expressions)
- `2f30ab5f237b` needs root (tracing) (tracing/histograms: Reject non-stacktrace fields for synthetic stacktrace fields)
- `b552cffa282c` needs root (tracing) (tracing: Set the trace clock before registering the histogram trigger)
- `cc1a81e1d23b` needs root (tracing) (tracing: Keep the predicate limit separate from program capacity)
- `fc87b08c25db` needs root (tracing) (ring-buffer: Fix subbuf resize race with ring buffer readers)
- `8fdffca6e329` KVM guests, not used here (KVM: arm64: Take the SRCU lock for page table walks in fault injection and AT emulation)
- `b58e38a460c6` KVM guests, not used here (KVM: arm64: Check the untrusted offset in FF-A memory share)
- `bc921a18b86e` for Arm's own cores, the list has none of Qualcomm's (arm64: errata: Mitigate TLBI errata on various Arm CPUs)
- `b9e1e77593f9` only with slub_debug (mm: slub: avoid wake up kswapd in set_track_prepare)
- `8912b139a8d4` zoned storage, which this tablet does not have (f2fs: zone: fix to calculate first_zoned_segno correctly)
- `ffbbe11577b7` zoned storage, which this tablet does not have (f2fs: zone: introduce first_zoned_segno in f2fs_sb_info)
- `f945ce7bb150` keeps the CRC of a field this kernel does not have (2025-11-30 ANDROID: GKI: preserve CRC for 'struct inet_connection_sock')
- `cf69fedbb119` older than the series and no CVE of its own: stays as the ROM has it (2025-07-06 usb: gadget: f_hid: wake up readers on disable/unbind)
- `4f51fb0d257f` reverted on this branch by `7a5c39c1569e` (2025-06-19 page_pool: Track DMA-mapped pages and unmap them when destroying the pool)
- `7a5c39c1569e` the revert of a patch the series does not have (2025-07-04 Revert "page_pool: Track DMA-mapped pages and unmap them when destroying the pool")
- `247b420fea79` reverted on this branch by `2b9efc375267` (2025-05-29 net: page_pool: avoid false positive warning if NAPI was never added)
- `2b9efc375267` the revert of a patch the series does not have (2025-07-02 Revert "net: page_pool: avoid false positive warning if NAPI was never added")
- `5eb9c50e0c6d` only for PREEMPT_RT (2025-06-27 net: page_pool: Don't recycle into cache on PREEMPT_RT)
- `73d01bcbf2aa` for servers with several NUMA nodes (2025-05-29 tcp: bring back NUMA dispersion in inet_ehash_locks_alloc())

## Tested deeper on 2026-12-22

Two debug kernels for x86_64 VMs (KASAN, lockdep, kmemleak, DEBUG_VM), the ROM's source without and with the
series, ran the same tests side by side: kselftest (mm, net, epoll, af_unix, binderfs, futex, HID, proc, seccomp,
user_events and others), LTP (mm, syscalls, cve), f2fs with and without compression under fsstress and then
fsck. On the TB323FU: 20 reboots of each variant, 100 s of memory and binder load, FUSE and exFAT copies,
100 suspend cycles. The series stops two attacks that work on the ROM's kernel in LTP:

- `cve-2026-43499` (GhostLock, `ghostlock`): the ROM's kernel panics in `rt_mutex_adjust_prio_chain` (2 of 2 runs);
  with 0019 it survives all 18 attempts of the test.
- `cve-2026-43284` (`xfrm01`): the page cache is overwritten through an ESP splice on the ROM's kernel, not on this one.

Two oddities, neither one a fault of the series:

- LTP `connect02` (`cve-2018-9568`) passes on the ROM's kernel and is skipped on this one: 0085 removes the
  socket option `IPV6_ADDRFORM`, as upstream did. `setsockopt` answers `ENOPROTOOPT`.
- `regulator_bulk_free` (`drivers/regulator/core.c:2395`) warns 4 or 8 times in some boots, from the vendor audio
  driver (`lpass_cdc_add_child_devices`): 3 of 20 boots with the series, 4 of 20 without it. `warn_count` is then
  9 or 13 instead of 5.

The released 1.2.8-beta.3 (33436, installed from the app) passed the same checks again on the tablet. Forcing suspend
(`echo mem > /sys/power/state`) while the screen is being woken adds warnings from `firmware_loader/fallback.c:148`, 3 per
firmware request: the vendor touch driver (`nvt_36xxx`) asks for its firmware while the helper is locked. Both variants do
it, so a `warn_count` that grows by 3 is not from the series either (0007 touches that directory, but only a sysfs show).

syzkaller (348,000 programs on this kernel, 263,000 on the ROM's) found nothing in the patched code. Seen outside it:
`snapshot_ctr` (`drivers/md/dm-snap.c`) reads freed memory when a snapshot table names one device as origin and COW
(reproduced on both kernels; only root can open `/dev/device-mapper`), a `WARN_ON_ONCE` in `ublk_uring_cmd_cancel_fn`
(not reproduced on the ROM's kernel; same source), and warnings for a corrupt f2fs image and x86 KVM. Look for the
`dm-snap.c` fix in the next batch.

Not tested: pen, keyboard, controller and display output, a night unplugged.

### Second batch on the tablet

33440 against 33436 (0001-0109), 2026-12-22:

- `scripts/device_smoke.sh` 15/15, every ROM module loaded, Duck Detector 0 Danger with the two USB debugging warnings.
- TCP (0118): listen-shutdown-connect and connect-unspec-listen are refused (`EINVAL`), both work on 33436; the
  legitimate listen-shutdown-listen and connect-unspec-connect still work.
- 15 s each of TCP connections, UDP GSO, `userfaultfd_move` and VMA changes: no wrong data. `scripts/qemu_gki_stress.sh`
  passes too.
- USB microphone (PD200X, USB Audio 1 and HID): found, records at 44.1 and 48 kHz (16 bit), records while playing, comes
  back after 15 of 15 disconnects. It does not reach the UAC3 code of 0114/0115.
- `warn_count` was 6: `gcc_usb30_prim_gdsc status stuck at 'on'` (`clk/qcom/gdsc.c:199`, vendor driver, 1.4 s after
  boot) on top of the usual 5. 33431, without this batch, gave the same warning. Both were `fastboot boot` starts; a
  `fastboot boot` of 33436 did not give it, and 33440 installed and started normally has the usual 5.

Not tested: a device with USB Audio 3, forwarded UDP and IPv4/IPv6 change (0116 and 0117 on their real path; the tablet
has no SIM and shares no network), long use.

## Undecided

Read for the second batch and left for Cam to decide; all apply cleanly.

- `a4f182ffa30c` CVE-2025-38253, tiny, only for Wacom USB devices (2025-07-06 HID: wacom: fix crash in wacom_aes_battery_handler())
- `5581e694d3a1` CVE-2025-38391, tiny, only with a dock that names a pin assignment that does not exist (2025-07-10 usb: typec: altmodes/displayport: do not index invalid pin_assignments)
- `456019adaa2f` CVE-2025-38424, a crash while profiling an app that exits; moves a call in do_exit() (2025-06-27 perf: Fix sample vs do_exit())
- `8cafd7266fa0` CVE-2025-38058, a narrow race with umount (2025-05-29 __legitimize_mnt(): check for MNT_SYNC_UMOUNT should be under mount_lock)
