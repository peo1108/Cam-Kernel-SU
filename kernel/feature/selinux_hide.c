#include "selinux_hide.h"
#include "infra/symbol_resolver.h"
#include "linux/jump_label.h"
#include "linux/rcupdate.h"
#include "selinux/sepolicy.h"
#include "selinux/selinux.h"
#include "ss/policydb.h"
#include <linux/audit.h>
#include <linux/capability.h>
#include <linux/cred.h>
#include <linux/cpu.h>
#include <linux/memory.h>
#include <linux/uaccess.h>
#include <linux/init.h>
#include <linux/printk.h>
#include <linux/string.h>
#include <linux/fs.h>
#include <asm-generic/errno-base.h>
#include <net/genetlink.h>
#include <linux/moduleparam.h>
#include <linux/mutex.h>
#include <linux/rwsem.h>
#include <linux/security.h>
#include <linux/xattr.h>
// security/selinux/include/security.h
#include <security.h>
#include <ss/context.h>
#include <ss/sidtab.h>
#include <ss/services.h>
#include <ss/mls.h>
#include <ss/conditional.h>
#include "avc.h"
#include "klog.h" // IWYU pragma: keep
#include "linux/kallsyms.h"
#include "objsec.h"
#include "hook/patch_memory.h"
#include "ksu.h"
#include "policy/feature.h"
#include "hook/lsm_hook.h"
#include "util.h"
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 8, 0)
// struct lsm_ctx, LSM_ATTR_CURRENT for the lsm_set_self_attr(2) hook
#include <uapi/linux/lsm.h>
#endif

static DEFINE_MUTEX(selinux_hide_mutex);
static bool ksu_selinux_hide_enabled __read_mostly = false;
static bool ksu_selinux_hide_running __read_mostly = false;
// Set once enable starts patching: from then hooks may run (a failed enable
// included, or a disable whose restore failed), so boot_completed keeps the
// backup for them. Upstream #3996; it also lets a switch-on after a switch-off
// in the same boot work without a reboot.
static bool ksu_selinux_hide_keep_backup __read_mostly = false;
// Hooks read backup_sepolicy under this; dropping it takes it for write, so a
// hook that entered before the feature was turned off never sees it freed.
static DECLARE_RWSEM(backup_sepolicy_sem);

static struct selinux_policy *backup_get(void)
{
    down_read(&backup_sepolicy_sem);
    if (likely(backup_sepolicy))
        return backup_sepolicy;
    up_read(&backup_sepolicy_sem);
    return NULL;
}

static void backup_put(void)
{
    up_read(&backup_sepolicy_sem);
}

enum sel_inos {
    SEL_ROOT_INO = 2,
    SEL_LOAD, /* load policy */
    SEL_ENFORCE, /* get or set enforcing status */
    SEL_CONTEXT, /* validate context */
    SEL_ACCESS, /* compute access decision */
    SEL_CREATE, /* compute create labeling decision */
    SEL_RELABEL, /* compute relabeling decision */
    SEL_USER, /* compute reachable user contexts */
    SEL_POLICYVERS, /* return policy version for this kernel */
    SEL_COMMIT_BOOLS, /* commit new boolean values */
    SEL_MLS, /* return if MLS policy is enabled */
    SEL_DISABLE, /* disable SELinux until next reboot */
    SEL_MEMBER, /* compute polyinstantiation membership decision */
    SEL_CHECKREQPROT, /* check requested protection, not kernel-applied one */
    SEL_COMPAT_NET, /* whether to use old compat network packet controls */
    SEL_REJECT_UNKNOWN, /* export unknown reject handling to userspace */
    SEL_DENY_UNKNOWN, /* export unknown deny handling to userspace */
    SEL_STATUS, /* export current status using mmap() */
    SEL_POLICY, /* allow userspace to read the in kernel policy */
    SEL_VALIDATE_TRANS, /* compute validatetrans decision */
    SEL_INO_NEXT, /* The next inode number to use */
};

typedef ssize_t (*write_op_fn)(struct file *, char *, size_t);

static write_op_fn *selinux_write_op;

static int security_context_to_sid_with_policy(struct selinux_policy *policy, const char *scontext, u32 scontext_len,
                                               u32 *sid, u32 def_sid, gfp_t gfp_flags, u32 *orig_sid_p, int *orig_rc_p);
static int security_sid_to_context_with_policy(struct selinux_policy *policy, u32 sid, char **scontext,
                                               u32 *scontext_len);
static void security_compute_av_user_with_policy(struct selinux_policy *policy, u32 ssid, u32 tsid, u16 tclass,
                                                 struct av_decision *avd);
// context_struct_compute_av and security_dump_masked_av are static kernel
// functions. We carry our own copies (below) instead of resolving and calling
// them through kallsyms: with LTO the compiler may change how it passes
// arguments to a static function while keeping its name, so a kallsyms call
// could run with a mismatched ABI. The copies are built against this kernel's
// headers, so they match the live policydb layout.
// The three below are global and not always exported (#4030); the setxattr
// hook falls back to the original when one is missing.
static int (*cap_capable_fn)(const struct cred *cred, struct user_namespace *targ_ns, int cap,
                             unsigned int opts) = NULL;
static void (*audit_log_n_untrustedstring_fn)(struct audit_buffer *ab, const char *string, size_t len) = NULL;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 6, 0)
static int (*security_validate_transition_fn)(u32 oldsid, u32 newsid, u32 tasksid, u16 tclass) = NULL;
#else
static int (*security_validate_transition_fn)(struct selinux_state *state, u32 oldsid, u32 newsid, u32 tasksid,
                                              u16 tclass) = NULL;
#endif

static write_op_fn *context_write, *access_write;
// Never cleared once set: a caller that loaded my_write_* before the unhook
// may still be on its way to calling these.
static write_op_fn orig_context_write, orig_access_write;
static bool context_write_hooked, access_write_hooked;

// https://cs.android.com/android/_/android/kernel/common/+/e67b79850fcc4eb5816d69d34fd82aeda350aca7
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
#define ksu_security_sid_to_context_compat(...) security_sid_to_context(__VA_ARGS__)
#else
#define ksu_security_sid_to_context_compat(...) security_sid_to_context(&selinux_state, __VA_ARGS__)
#endif

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 6, 0)
#define ksu_security_bounded_transition_compat(...) security_bounded_transition(__VA_ARGS__)
#define ksu_security_validate_transition_compat(...) security_validate_transition_fn(__VA_ARGS__)
#else
#define ksu_security_bounded_transition_compat(...) security_bounded_transition(&selinux_state, __VA_ARGS__)
#define ksu_security_validate_transition_compat(...) security_validate_transition_fn(&selinux_state, __VA_ARGS__)
#endif

#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 18, 0)
#define ksu_task_security_struct task_security_struct
#else
#define ksu_task_security_struct cred_security_struct
#endif

static ssize_t my_write_context(struct file *file, char *buf, size_t size)
{
    // apply to all app uids
    if (likely(current_uid().val < 10000)) {
        return orig_context_write(file, buf, size);
    }
    struct selinux_policy *policy;
    char *canon = NULL;
    u32 sid, live_sid, len;
    ssize_t length;
    int live_rc = -EINVAL;

    length =
        ksu_avc_has_perm_compat(current_sid(), SECINITSID_SECURITY, SECCLASS_SECURITY, SECURITY__CHECK_CONTEXT, NULL);
    if (length)
        goto out;
    policy = backup_get();
    // dropped after a turn-off this call raced with: answer as when off
    if (!policy)
        return orig_context_write(file, buf, size);
    length = security_context_to_sid_with_policy(policy, buf, size, &sid, SECSID_NULL, GFP_KERNEL, &live_sid, &live_rc);
    if (length) {
        goto out_put;
    }

    // Upstream #4129: go through the live SID so the string lands in the sid2str cache that
    // proc and xattr readers share, as stock does. The backup answers when the live policy
    // lacks the context, or was reloaded since and no longer knows the SID.
    length = live_rc ?: ksu_security_sid_to_context_compat(live_sid, &canon, &len);
    if (length && length != -ENOMEM)
        length = security_sid_to_context_with_policy(policy, sid, &canon, &len);
    if (length)
        goto out_put;

    length = -ERANGE;
    if (len > SIMPLE_TRANSACTION_LIMIT) {
        pr_err("SELinux: %s:  context size (%u) exceeds "
               "payload max\n",
               __func__, len);
        goto out_put;
    }

    memcpy(buf, canon, len);
    length = len;
out_put:
    backup_put();
out:
    kfree(canon);
    return length;
}

static ssize_t my_write_access(struct file *file, char *buf, size_t size)
{
    // apply to all app uids
    if (likely(current_uid().val < 10000)) {
        return orig_access_write(file, buf, size);
    }
    struct selinux_policy *policy;
    char *scon = NULL, *tcon = NULL;
    u32 ssid, tsid, sconlen, tconlen;
    u16 tclass;
    struct av_decision avd;
    ssize_t length;

    length = ksu_avc_has_perm_compat(current_sid(), SECINITSID_SECURITY, SECCLASS_SECURITY, SECURITY__COMPUTE_AV, NULL);
    if (length)
        goto out;

    length = -ENOMEM;
    scon = kzalloc(size + 1, GFP_KERNEL);
    if (!scon)
        goto out;

    length = -ENOMEM;
    tcon = kzalloc(size + 1, GFP_KERNEL);
    if (!tcon)
        goto out;

    length = -EINVAL;
    if (sscanf(buf, "%s %s %hu", scon, tcon, &tclass) != 3)
        goto out;

    sconlen = strlen(scon);
    tconlen = strlen(tcon);

    policy = backup_get();
    if (!policy) {
        length = orig_access_write(file, buf, size);
        goto out;
    }

    length = security_context_to_sid_with_policy(policy, scon, sconlen, &ssid, SECSID_NULL, GFP_KERNEL, NULL, NULL);
    if (length) {
        backup_put();
        goto out;
    }

    length = security_context_to_sid_with_policy(policy, tcon, tconlen, &tsid, SECSID_NULL, GFP_KERNEL, NULL, NULL);
    if (length) {
        backup_put();
        goto out;
    }

    security_compute_av_user_with_policy(policy, ssid, tsid, tclass, &avd);
    backup_put();

    // stock reads 1; a loader load_policy may have bumped the backup before we load
    avd.seqno = 1;
    length = scnprintf(buf, SIMPLE_TRANSACTION_LIMIT, "%x %x %x %x %u %x", avd.allowed, 0xffffffff, avd.auditallow,
                       avd.auditdeny, avd.seqno, avd.flags);
out:
    kfree(tcon);
    kfree(scon);
    return length;
}

static int my_setprocattr(const char *name, void *value, size_t size);
struct ksu_lsm_hook selinux_setprocattr_hook = KSU_LSM_HOOK_INIT(setprocattr, "selinux_setprocattr", my_setprocattr, 0);

/*
 * get the security ID of a set of credentials
 */
static inline u32 cred_sid(const struct cred *cred)
{
    const struct ksu_task_security_struct *tsec;

    tsec = selinux_cred(cred);
    return tsec->sid;
}

/*
 * get the objective security ID of a task
 */
static inline u32 task_sid_obj(const struct task_struct *task)
{
    u32 sid;

    rcu_read_lock();
    sid = cred_sid(__task_cred(task));
    rcu_read_unlock();
    return sid;
}

static u32 ptrace_parent_sid(void)
{
    u32 sid = 0;
    struct task_struct *tracer;

    rcu_read_lock();
    tracer = ptrace_parent(current);
    if (tracer)
        sid = task_sid_obj(tracer);
    rcu_read_unlock();

    return sid;
}

typedef int (*setprocattr_fn)(const char *name, void *value, size_t size);
static int __nocfi my_setprocattr(const char *name, void *value, size_t size)
{
    if (likely(current_uid().val < 10000)) {
        goto call_orig;
    }

    if (strcmp(name, "current")) {
        goto call_orig;
    }

    struct ksu_task_security_struct *tsec;
    struct cred *new;
    u32 mysid = current_sid(), sid = 0, tmp_sid, ptsid;
    int error, error2;
    char *str = value;

    // No context to parse, so nothing to hide: stock does it, in stock's time.
    // Duck's App Zygote timing compares this payload (a leading newline) with
    // an invalid context of the same length. Our copy of this path ran ~100 ns
    // faster than stock and the two-policy parse made the other one slower, so
    // apps saw invalid contexts cost more than they do on stock.
    if (!size || !str[0] || str[0] == '\n')
        goto call_orig;

    error = ksu_avc_has_perm_compat(mysid, mysid, SECCLASS_PROCESS, PROCESS__SETCURRENT, NULL);
    if (error)
        return error;

    /* Obtain a SID for the context. */
    {
        // A context valid in the backup is parsed once, against the backup to
        // decide whether to hide it; the SID the transition needs in the live
        // policy comes from the same parsed struct while the live policy is
        // one KSU derived from the backup (security_context_to_sid_with_policy),
        // so a normal transition costs stock's parse plus one more sidtab
        // lookup. Rejected and empty contexts already match stock (see the
        // early-out above). scripts/device_selinux_timing_test.sh tracks the
        // invalid-context gap, which is the one Duck times.
        struct selinux_policy *policy = backup_get();

        if (!policy)
            goto call_orig;
        if (str[size - 1] == '\n') {
            str[size - 1] = 0;
            size--;
        }
        error2 =
            security_context_to_sid_with_policy(policy, value, size, &tmp_sid, SECSID_NULL, GFP_KERNEL, &sid, &error);
        backup_put();
        if (error2 || error)
            return error2 ?: error;
    }

    new = prepare_creds();
    if (!new)
        return -ENOMEM;

    /* Permission checking based on the specified context is
	   performed during the actual operation (execve,
	   open/mkdir/...), when we know the full context of the
	   operation.  See selinux_bprm_creds_for_exec for the execve
	   checks and may_create for the file creation checks. The
	   operation will then fail if the context is not permitted. */
    tsec = selinux_cred(new);
    error = -EINVAL;
    if (sid == 0)
        goto abort_change;

    if (!current_is_single_threaded()) {
        error = ksu_security_bounded_transition_compat(tsec->sid, sid);
        if (error)
            goto abort_change;
    }

    /* Check permissions for the transition. */
    error = ksu_avc_has_perm_compat(tsec->sid, sid, SECCLASS_PROCESS, PROCESS__DYNTRANSITION, NULL);
    if (error)
        goto abort_change;

    /* Check for ptracing, and update the task SID if ok.
        Otherwise, leave SID unchanged and fail. */
    ptsid = ptrace_parent_sid();
    if (ptsid != 0) {
        error = ksu_avc_has_perm_compat(ptsid, sid, SECCLASS_PROCESS, PROCESS__PTRACE, NULL);
        if (error)
            goto abort_change;
    }

    tsec->sid = sid;

    commit_creds(new);
    return size;

abort_change:
    abort_creds(new);
    return error;

call_orig:
    return ((setprocattr_fn)selinux_setprocattr_hook.original)(name, value, size);
}

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 8, 0)
typedef int (*setselfattr_fn)(unsigned int attr, struct lsm_ctx *ctx, u32 size, u32 flags);
static int my_setselfattr(unsigned int attr, struct lsm_ctx *ctx, u32 size, u32 flags);
static struct ksu_lsm_hook selinux_setselfattr_hook =
    KSU_LSM_HOOK_INIT(setselfattr, "selinux_setselfattr", my_setselfattr, 0);

// lsm_set_self_attr(2) (kernel 6.8+) writes an attr through selinux_setselfattr
// -> selinux_lsm_setattr, not through setprocattr, so without this an app could
// set its context here and tell a root type apart by errno (EACCES when the live
// policy knows it, EINVAL when it does not) while the setprocattr hook hid it.
// selinux_lsm_setattr's LSM_ATTR_CURRENT branch is exactly what
// my_setprocattr("current", ...) reproduces, so route through it and keep one
// copy of the hide logic; other attrs and non-app uids go to the original.
static int __nocfi my_setselfattr(unsigned int attr, struct lsm_ctx *ctx, u32 size, u32 flags)
{
    if (attr == LSM_ATTR_CURRENT && current_uid().val >= 10000) {
        // selinux_setselfattr maps a positive return to 0 (see its caller)
        int rc = my_setprocattr("current", ctx->ctx, ctx->ctx_len);
        return rc > 0 ? 0 : rc;
    }
    return ((setselfattr_fn)selinux_setselfattr_hook.original)(attr, ctx, size, flags);
}
#endif

// Upstream #3996, adapted. Relabeling an inode the app owns (DexGuard uses a
// netlink socket) parses the requested context against the live policy, so
// EINVAL vs EACCES told whether the policy knows a root type. This copies
// selinux_inode_setxattr's path for security.selinux and parses like
// my_setprocattr: the backup decides acceptance, the live SID comes from the
// same parse. Permission checks run before the parse, as stock does.
// Cam: optional. When a symbol or the superblock offset is missing, this hook
// alone stays off (setxattr_hook_ready); upstream failed the whole feature.
static bool setxattr_hook_ready;
static int (*inode_doinit_with_dentry_fn)(struct inode *inode, struct dentry *dentry);
static struct ksu_lsm_hook selinux_inode_setxattr_hook;
typedef typeof(((union security_list_options *)0)->inode_setxattr) inode_setxattr_fn;

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
static int __nocfi my_inode_setxattr(struct mnt_idmap *idmap, struct dentry *dentry, const char *name,
                                     const void *value, size_t size, int flags)
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 12, 0)
static int __nocfi my_inode_setxattr(struct user_namespace *mnt_userns, struct dentry *dentry, const char *name,
                                     const void *value, size_t size, int flags)
#else
static int __nocfi my_inode_setxattr(struct dentry *dentry, const char *name, const void *value, size_t size, int flags)
#endif
{
    struct inode *inode = d_backing_inode(dentry);
    struct inode_security_struct *isec;
    struct superblock_security_struct *sbsec;
    struct selinux_policy *policy;
    struct common_audit_data ad;
    u32 sid = current_sid(), newsid = SECSID_NULL, backup_sid;
    int rc, live_rc = -EINVAL;

    if (likely(current_uid().val < 10000) || strcmp(name, XATTR_NAME_SELINUX))
        goto call_orig;

    // Keep native force parsing for callers with CAP_MAC_ADMIN
    if (!cap_capable_fn || !cap_capable_fn(current_cred(), &init_user_ns, CAP_MAC_ADMIN, CAP_OPT_NOAUDIT))
        goto call_orig;

    sbsec = ksu_selinux_superblock(inode->i_sb);
    if (IS_ERR_OR_NULL(sbsec))
        goto call_orig;
    if (!(sbsec->flags & SBLABEL_MNT))
        return -EOPNOTSUPP;

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
    if (!inode_owner_or_capable(idmap, inode))
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 12, 0)
    if (!inode_owner_or_capable(mnt_userns, inode))
#else
    if (!inode_owner_or_capable(inode))
#endif
        return -EPERM;

    // Cam: ksu_selinux_inode() is NULL without a blob; stock handles that inode
    isec = ksu_selinux_inode(inode);
    if (IS_ERR_OR_NULL(isec))
        goto call_orig;
    // Match backing_inode_security: keep old label if reload fails
    if (READ_ONCE(isec->initialized) != LABEL_INITIALIZED)
        inode_doinit_with_dentry_fn(inode, dentry);

    ad.type = LSM_AUDIT_DATA_DENTRY;
    ad.u.dentry = dentry;
    rc = ksu_avc_has_perm_compat(sid, isec->sid, isec->sclass, FILE__RELABELFROM, &ad);
    if (rc)
        return rc;

    // Keep context parsing after native relabelfrom check
    policy = backup_get();
    if (!policy)
        goto call_orig;
    rc = security_context_to_sid_with_policy(policy, value, size, &backup_sid, SECSID_NULL, GFP_KERNEL, &newsid,
                                             &live_rc);
    backup_put();
    rc = rc ?: live_rc;

    if (rc == -EINVAL) {
        struct audit_buffer *ab;
        size_t audit_size = value ? size : 0;

        if (!audit_log_n_untrustedstring_fn)
            goto call_orig;

        // Strip only final NUL so embedded NUL bytes remain in audit log
        if (audit_size && ((const char *)value)[audit_size - 1] == '\0')
            audit_size--;
        ab = audit_log_start(audit_context(), GFP_ATOMIC, AUDIT_SELINUX_ERR);
        if (ab) {
            audit_log_format(ab, "op=setxattr invalid_context=");
            audit_log_n_untrustedstring_fn(ab, value, audit_size);
            audit_log_end(ab);
        }
    }
    if (rc)
        return rc;

    rc = ksu_avc_has_perm_compat(sid, newsid, isec->sclass, FILE__RELABELTO, &ad);
    if (rc)
        return rc;
    if (!security_validate_transition_fn)
        goto call_orig;
    rc = ksu_security_validate_transition_compat(isec->sid, newsid, sid, isec->sclass);
    if (rc)
        return rc;
    return ksu_avc_has_perm_compat(newsid, sbsec->sid, SECCLASS_FILESYSTEM, FILESYSTEM__ASSOCIATE, &ad);

call_orig:
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
    return ((inode_setxattr_fn)selinux_inode_setxattr_hook.original)(idmap, dentry, name, value, size, flags);
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 12, 0)
    return ((inode_setxattr_fn)selinux_inode_setxattr_hook.original)(mnt_userns, dentry, name, value, size, flags);
#else
    return ((inode_setxattr_fn)selinux_inode_setxattr_hook.original)(dentry, name, value, size, flags);
#endif
}

static struct ksu_lsm_hook selinux_inode_setxattr_hook =
    KSU_LSM_HOOK_INIT(inode_setxattr, "selinux_inode_setxattr", my_inode_setxattr, 0);

static int selinux_hide_init_setxattr(void)
{
    int ret;

    if (setxattr_hook_ready)
        return 0;
    ret = ksu_selinux_superblock_init();
    if (ret)
        return ret;

    inode_doinit_with_dentry_fn = ksu_resolve_symbol_for_functable_hook("inode_doinit_with_dentry");
    // Set original before publishing callback to other CPUs
    selinux_inode_setxattr_hook.original = ksu_resolve_symbol_for_functable_hook("selinux_inode_setxattr");
    if (!inode_doinit_with_dentry_fn || !selinux_inode_setxattr_hook.original)
        return -ENOENT;
    setxattr_hook_ready = true;
    return 0;
}

// Upstream #4129: ss/sidtab_hash_stats counts every context in the live sidtab, ours included.
// Apps get the count without the contexts the backup policy does not know.
// https://github.com/torvalds/linux/commit/749153636643aaa793f14e84e864fdaf5ed0620d
// clang-format off
#define ksu_level_datum_level(lev)                                                                                     \
    _Generic((lev)->level, struct mls_level *: (lev)->level, struct mls_level: &(lev)->level)
// clang-format on

static bool live_policy_is_derived(struct selinux_policy *live);

static bool sidtab_entry_visible_in_backup_slow(struct policydb *live_db, struct policydb *backup_db,
                                                const struct context *ctx)
{
    struct user_datum *usr;
    struct role_datum *role;
    struct type_datum *typ;
    struct context backup_ctx;
    const char *name;

    if (live_db->mls_enabled != backup_db->mls_enabled)
        return false;
    if (!ctx->user || ctx->user > live_db->p_users.nprim || !ctx->role || ctx->role > live_db->p_roles.nprim ||
        !ctx->type || ctx->type > live_db->p_types.nprim)
        return false;

    name = sym_name(live_db, SYM_TYPES, ctx->type - 1);
    if (!name)
        return false;
    typ = symtab_search(&backup_db->p_types, name);
    if (!typ || typ->attribute)
        return false;
    name = sym_name(live_db, SYM_ROLES, ctx->role - 1);
    if (!name)
        return false;
    role = symtab_search(&backup_db->p_roles, name);
    if (!role)
        return false;
    name = sym_name(live_db, SYM_USERS, ctx->user - 1);
    if (!name)
        return false;
    usr = symtab_search(&backup_db->p_users, name);
    if (!usr)
        return false;

    backup_ctx = *ctx;
    backup_ctx.user = usr->value;
    backup_ctx.role = role->value;
    backup_ctx.type = typ->value;
    if (backup_db->mls_enabled) {
        int l;

        for (l = 0; l < 2; l++) {
            const struct mls_level *lev_mls;
            struct level_datum *lev;
            u32 sens = ctx->range.level[l].sens;

            if (!sens || sens > live_db->p_levels.nprim)
                return false;
            name = sym_name(live_db, SYM_LEVELS, sens - 1);
            if (!name)
                return false;
            lev = symtab_search(&backup_db->p_levels, name);
            if (!lev)
                return false;
            lev_mls = ksu_level_datum_level(lev);
            if (!lev_mls || !lev_mls->sens || lev_mls->sens > backup_db->p_levels.nprim ||
                !sym_name(backup_db, SYM_LEVELS, lev_mls->sens - 1))
                return false;
            backup_ctx.range.level[l].sens = lev_mls->sens;
        }
    }
    return policydb_context_isvalid(backup_db, &backup_ctx) != 0;
}

// https://cs.android.com/android/_/android/kernel/common/+/66f8e2f03c02e812002f8e9e465681cc62edda5b
static int security_sidtab_hash_stats_filtered(struct selinux_policy *backup, char *page)
{
    struct selinux_policy *policy;
    struct policydb *live_db, *backup_db;
    struct sidtab *sidtab;
    struct sidtab_entry *entry;
    u32 orig_users, orig_roles, orig_types;
    bool fast_type_mark;
    unsigned int i;
    unsigned int cur_bucket = 0;
    int chain_len = 0;
    int slots_used = 0;
    int entries = 0;
    int max_chain_len = 0;

    rcu_read_lock();
    policy = rcu_dereference(selinux_state.policy);
    if (unlikely(!policy || !policy->sidtab)) {
        rcu_read_unlock();
        return -EINVAL;
    }

    live_db = &policy->policydb;
    backup_db = &backup->policydb;
    orig_users = backup_db->p_users.nprim;
    orig_roles = backup_db->p_roles.nprim;
    orig_types = backup_db->p_types.nprim;
    // Cam: KSU's own edits only append symbols, so stock values are the ones within the backup
    fast_type_mark = orig_types && orig_types <= live_db->p_types.nprim && live_policy_is_derived(policy);

    sidtab = policy->sidtab;
    hash_for_each_rcu (sidtab->context_to_sid, i, entry, list) {
        const struct context *ctx = &entry->context;

        if (unlikely(ctx->len))
            continue;
        if (likely(fast_type_mark)) {
            if (!ctx->type || ctx->type > orig_types || !ctx->user || ctx->user > orig_users || !ctx->role ||
                ctx->role > orig_roles)
                continue;
        } else if (!sidtab_entry_visible_in_backup_slow(live_db, backup_db, ctx)) {
            continue;
        }
        entries++;
        if (i == cur_bucket) {
            chain_len++;
            if (chain_len == 1)
                slots_used++;
        } else {
            cur_bucket = i;
            if (chain_len > max_chain_len)
                max_chain_len = chain_len;
            chain_len = 0;
        }
    }
    rcu_read_unlock();

    if (chain_len > max_chain_len)
        max_chain_len = chain_len;

    return scnprintf(page, PAGE_SIZE,
                     "entries: %d\nbuckets used: %d/%d\n"
                     "longest chain: %d\n",
                     entries, slots_used, SIDTAB_HASH_BUCKETS, max_chain_len);
}

typedef typeof(((struct file_operations *)0)->read) sel_read_sidtab_hash_stats_fn;
// Never cleared once set, like orig_context_write
static sel_read_sidtab_hash_stats_fn orig_sel_read_sidtab_hash_stats, *sel_read_sidtab_hash_stats_slot;
static bool sidtab_hash_stats_hooked;

static ssize_t my_sel_read_sidtab_hash_stats(struct file *filp, char __user *buf, size_t count, loff_t *ppos)
{
    struct selinux_policy *backup;
    char *page;
    ssize_t length;

    if (likely(current_uid().val < 10000))
        return orig_sel_read_sidtab_hash_stats(filp, buf, count, ppos);

    page = (char *)__get_free_page(GFP_KERNEL);
    if (!page)
        return -ENOMEM;

    backup = backup_get();
    // dropped after a turn-off this call raced with: answer as when off
    if (!backup) {
        free_page((unsigned long)page);
        return orig_sel_read_sidtab_hash_stats(filp, buf, count, ppos);
    }
    length = security_sidtab_hash_stats_filtered(backup, page);
    backup_put();
    if (length >= 0)
        length = simple_read_from_buffer(buf, count, ppos, page, length);
    free_page((unsigned long)page);

    return length;
}

static DEFINE_STATIC_KEY_FALSE(fake_status_initialize_key);
static struct page *fake_status = NULL;

static void initialize_fake_status()
{
    mutex_lock(&selinux_state.status_lock);
    if (fake_status)
        goto out;
    if (!selinux_state.status_page) {
        pr_warn("initialize_fake_status: status_page not exist\n");
        goto out;
    }

    struct selinux_kernel_status *status = page_address(selinux_state.status_page);
    if (!status->enforcing && !ksu_late_loaded) {
        pr_warn("initialize_fake_status: skip not enforcing\n");
        goto out;
    }

    struct page *new_page = alloc_page(GFP_KERNEL | __GFP_ZERO);
    if (!new_page) {
        pr_err("initialize_fake_status: failed to allocate page\n");
        goto out;
    }

    struct selinux_kernel_status *new_status = page_address(new_page);
    memcpy(new_status, status, sizeof(*status));
    if (ksu_late_loaded) {
        // In late_load mode the loader may have reloaded sepolicy before us,
        // so the captured page is not stock. Serve what a stock boot ends
        // with instead: creation sentinel below 6.10, one load plus one
        // setenforce above.
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 10, 0)
        new_status->sequence = 4;
        new_status->policyload = 1;
#else
        new_status->sequence = 0;
        new_status->policyload = 0;
#endif
        if (!new_status->enforcing) {
            new_status->enforcing = 1;
        }
    }

    fake_status = new_page;
    pr_info("initialize_fake_status initialized: sequence=%d, policyload=%d, enforcing=%d\n", new_status->sequence,
            new_status->policyload, new_status->enforcing);

out:
    mutex_unlock(&selinux_state.status_lock);
}

typedef int (*sel_open_handle_status_fn)(struct inode *inode, struct file *filp);
// Never cleared once set, like orig_context_write: an open that entered our
// hook before the unhook still calls it.
static sel_open_handle_status_fn orig_sel_open_handle_status, *sel_open_handle_status_slot;
static bool status_open_hooked;
static int my_sel_open_handle_status(struct inode *inode, struct file *filp)
{
    int ret = orig_sel_open_handle_status(inode, filp);
    if (ret)
        return ret;

    // running, not enabled: a switch-on waiting for the next boot has no
    // context/access/attr hooks yet, so the fake page alone would not match them
    if (likely(current_uid().val >= 10000 && READ_ONCE(ksu_selinux_hide_running))) {
        void *data = fake_status;
        if (data) {
            filp->private_data = data;
            return 0;
        }
    }

    if (static_branch_unlikely(&fake_status_initialize_key) && !fake_status) {
        initialize_fake_status();
    }
    return 0;
}

static void hook_selinux_status_open();
static void unhook_selinux_status_open();
static void ksu_selinux_hide_unhook();
static int ksu_selinux_hide_enable()
{
    int ret;
    pr_info("selinux_hide: init selinux hide\n");
    if (!backup_sepolicy) {
        pr_err("no backup sepolicy available, please save feature and reboot to retry!\n");
        return -EAGAIN;
    }
    ret = selinux_hide_init_setxattr();
    if (ret)
        pr_warn("selinux_hide: setxattr helpers err: %d, security.selinux relabel stays unhidden\n", ret);
    selinux_write_op = find_kernel_symbol_exact("write_op");
    if (!selinux_write_op) {
        pr_err("selinux_hide: no write_op found!\n");
        return -ENOSYS;
    }
    hook_selinux_status_open();

    cap_capable_fn = find_kernel_symbol_exact("cap_capable");
    if (!cap_capable_fn) {
        pr_warn("cap_capable not found!\n");
    }
    audit_log_n_untrustedstring_fn = find_kernel_symbol_exact("audit_log_n_untrustedstring");
    if (!audit_log_n_untrustedstring_fn) {
        pr_warn("audit_log_n_untrustedstring not found!\n");
    }
    security_validate_transition_fn = find_kernel_symbol_exact("security_validate_transition");
    if (!security_validate_transition_fn) {
        pr_warn("security_validate_transition not found!\n");
    }

    write_op_fn my;
    // write_op is a generic symbol name; confirm the slots hold selinuxfs's own
    // write handlers before patching, so we never clobber another subsystem's
    // table that happens to share the name. A symbol we cannot resolve is not
    // treated as a mismatch (keep the older behaviour: patch unverified).
    write_op_fn want_context = (write_op_fn)find_kernel_symbol_exact("sel_write_context");
    write_op_fn want_access = (write_op_fn)find_kernel_symbol_exact("sel_write_access");
    context_write = &selinux_write_op[SEL_CONTEXT];
    pr_info("selinux_hide: context_write: 0x%lx [%pSb]\n", (unsigned long)*context_write, *context_write);
    // Keep backup once hooks may run, including failed enable attempts
    ksu_selinux_hide_keep_backup = true;
    // a failed restore leaves the slot pointing at us: do not take that as orig
    if (!context_write_hooked) {
        if (want_context && *context_write != want_context) {
            pr_err("selinux_hide: context_write slot [%pSb] is not sel_write_context, aborting\n", *context_write);
            ret = -ENXIO;
            goto unhook;
        }
        my = my_write_context;
        orig_context_write = *context_write;
        ret = ksu_patch_text(context_write, &my, sizeof(my), KSU_PATCH_TEXT_FLUSH_DCACHE);
        if (ret) {
            pr_err("selinux_hide: init: patch_text context_write err: %d\n", ret);
            goto unhook;
        }
        context_write_hooked = true;
    }

    access_write = &selinux_write_op[SEL_ACCESS];
    pr_info("selinux_hide: access_write: 0x%lx [%pSb]\n", (unsigned long)*access_write, *access_write);
    if (!access_write_hooked) {
        if (want_access && *access_write != want_access) {
            pr_err("selinux_hide: access_write slot [%pSb] is not sel_write_access, aborting\n", *access_write);
            ret = -ENXIO;
            goto unhook;
        }
        my = my_write_access;
        orig_access_write = *access_write;
        ret = ksu_patch_text(access_write, &my, sizeof(my), KSU_PATCH_TEXT_FLUSH_DCACHE);
        if (ret) {
            pr_err("selinux_hide: init: patch_text access_write err: %d\n", ret);
            goto unhook;
        }
        access_write_hooked = true;
    }

    // Optional: without it only the sidtab entry count shows
    if (!sel_read_sidtab_hash_stats_slot) {
        struct file_operations *stats_ops = find_kernel_symbol_exact("sel_sidtab_hash_stats_ops");
        if (stats_ops && stats_ops->read)
            sel_read_sidtab_hash_stats_slot = &stats_ops->read;
        else
            pr_warn("selinux_hide: sel_sidtab_hash_stats_ops not found\n");
    }
    if (sel_read_sidtab_hash_stats_slot && !sidtab_hash_stats_hooked) {
        sel_read_sidtab_hash_stats_fn my_read = my_sel_read_sidtab_hash_stats;

        orig_sel_read_sidtab_hash_stats = *sel_read_sidtab_hash_stats_slot;
        ret = ksu_patch_text(sel_read_sidtab_hash_stats_slot, &my_read, sizeof(my_read), KSU_PATCH_TEXT_FLUSH_DCACHE);
        if (ret)
            pr_err("selinux_hide: init: patch_text sel_read_sidtab_hash_stats err: %d\n", ret);
        else
            sidtab_hash_stats_hooked = true;
    }

    ret = ksu_lsm_hook(&selinux_setprocattr_hook);
    if (ret) {
        pr_err("selinux_hide: init: selinux_setprocattr_hook err: %d\n", ret);
        goto unhook;
    }

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 8, 0)
    // lsm_set_self_attr(2) reaches the same attr/current path without setprocattr
    ret = ksu_lsm_hook(&selinux_setselfattr_hook);
    if (ret) {
        pr_err("selinux_hide: init: selinux_setselfattr_hook err: %d\n", ret);
        goto unhook;
    }
#endif

    // Optional like its helpers: a failure leaves this hook off, not the feature
    if (setxattr_hook_ready) {
        ret = ksu_lsm_hook(&selinux_inode_setxattr_hook);
        if (ret)
            pr_err("selinux_hide: init: selinux_inode_setxattr_hook err: %d, relabel stays unhidden\n", ret);
    }

    return 0;

unhook:
    ksu_selinux_hide_unhook();
    return -ENOSYS;
}

static void ksu_selinux_hide_unhook()
{
    int ret;
    // no-op when it was never hooked (ksu_lsm_unhook checks hook->entry)
    ksu_lsm_unhook(&selinux_inode_setxattr_hook);
    if (context_write_hooked) {
        ret =
            ksu_patch_text(context_write, &orig_context_write, sizeof(orig_context_write), KSU_PATCH_TEXT_FLUSH_DCACHE);
        if (ret) {
            pr_err("selinux_hide: exit: patch_text context_write err: %d\n", ret);
        } else {
            context_write_hooked = false;
        }
    }
    if (access_write_hooked) {
        ret = ksu_patch_text(access_write, &orig_access_write, sizeof(orig_access_write), KSU_PATCH_TEXT_FLUSH_DCACHE);
        if (ret) {
            pr_err("selinux_hide: exit: patch_text access_write err: %d\n", ret);
        } else {
            access_write_hooked = false;
        }
    }
    if (sidtab_hash_stats_hooked) {
        ret = ksu_patch_text(sel_read_sidtab_hash_stats_slot, &orig_sel_read_sidtab_hash_stats,
                             sizeof(orig_sel_read_sidtab_hash_stats), KSU_PATCH_TEXT_FLUSH_DCACHE);
        if (ret) {
            pr_err("selinux_hide: exit: patch_text sel_read_sidtab_hash_stats err: %d\n", ret);
        } else {
            sidtab_hash_stats_hooked = false;
        }
    }
    // The status-open hook is owned by init/exit, not by enable/disable: it
    // also captures the stock page at its first open (fake_status_initialize_key)
    // and serves the fake page only while ksu_selinux_hide_running is set, so
    // it stays installed across enable failures and disable; only module exit
    // removes it.
    ksu_lsm_unhook(&selinux_setprocattr_hook);
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 8, 0)
    ksu_lsm_unhook(&selinux_setselfattr_hook);
#endif
}

static void ksu_selinux_hide_disable()
{
    pr_info("selinux_hide: exit selinux hide\n");
    ksu_selinux_hide_unhook();
}

// Read by reset_avc_cache() (selinux/rules.c) to drop the netlink policyload
// broadcast while hiding is active: stock never reloads policy after boot, so
// that notification is a tell on an app_zygote listener. A racy read of the
// bool is fine; the worst case is one notification at the toggle instant.
bool ksu_selinux_hide_is_running(void)
{
    return READ_ONCE(ksu_selinux_hide_running);
}

static int selinux_hide_feature_get(u64 *value)
{
    *value = ksu_selinux_hide_enabled ? 1 : 0;
    return 0;
}

static int selinux_hide_feature_set(u64 value)
{
    bool enable = value != 0;
    int ret = 0;
    pr_info("selinux_hide: set to %d\n", enable);
    mutex_lock(&selinux_hide_mutex);
    // The switch keeps what was asked even when the hooks cannot start: after
    // boot_completed the backup is gone and enable fails with -EAGAIN, and
    // camd feature save (the Manager runs it after every switch) persists this
    // value so the next boot starts hiding. Whether the hooks run is
    // ksu_selinux_hide_running, which the status-open hook checks.
    ksu_selinux_hide_enabled = enable;
    if (enable) {
        if (!ksu_selinux_hide_running) {
            ret = ksu_selinux_hide_enable();
            if (!ret) {
                WRITE_ONCE(ksu_selinux_hide_running, true);
            }
        }
    } else {
        if (ksu_selinux_hide_running) {
            // stop gating the netlink notify before tearing the hooks down
            WRITE_ONCE(ksu_selinux_hide_running, false);
            ksu_selinux_hide_disable();
        }
    }
    mutex_unlock(&selinux_hide_mutex);
    return ret;
}

static const struct ksu_feature_handler selinux_hide_handler = {
    .feature_id = KSU_FEATURE_SELINUX_HIDE,
    .name = "selinux_hide",
    .get_handler = selinux_hide_feature_get,
    .set_handler = selinux_hide_feature_set,
};

void ksu_selinux_hide_handle_second_stage()
{
    initialize_fake_status();
    // https://github.com/torvalds/linux/blame/e8c2f9fdadee7cbc75134dc463c1e0d856d6e5c7/security/selinux/selinuxfs.c#L2014
    if (fake_status) {
        static_key_disable(&fake_status_initialize_key.key);
    } else {
        pr_warn("selinux_hide: fake status need late initialization\n");
    }
}

void ksu_selinux_hide_handle_post_fs_data()
{
    static_key_disable(&fake_status_initialize_key.key);
    if (!fake_status) {
        pr_err("selinux_hide: fake status is not initialized after post-fs-data!\n");
    }
}

static void hook_selinux_status_open()
{
    // also covers a failed restore, whose slot still points at us
    if (status_open_hooked)
        return;
    if (!sel_open_handle_status_slot) {
        struct file_operations *ops = find_kernel_symbol_exact("sel_handle_status_ops");
        if (!ops) {
            pr_err("selinux_hide: sel_handle_status_ops not found, fake status will not work\n");
            return;
        }
        sel_open_handle_status_slot = &ops->open;
    }
    sel_open_handle_status_fn new_fn = my_sel_open_handle_status;
    orig_sel_open_handle_status = *sel_open_handle_status_slot;
    int ret = ksu_patch_text(sel_open_handle_status_slot, &new_fn, sizeof(new_fn), KSU_PATCH_TEXT_FLUSH_DCACHE);
    if (ret) {
        pr_err("selinux_hide: init: patch_text sel_open_handle_status err: %d\n", ret);
        return;
    }
    status_open_hooked = true;
}

static void unhook_selinux_status_open()
{
    int ret;
    if (!status_open_hooked)
        return;
    ret = ksu_patch_text(sel_open_handle_status_slot, &orig_sel_open_handle_status, sizeof(orig_sel_open_handle_status),
                         KSU_PATCH_TEXT_FLUSH_DCACHE);
    if (ret) {
        pr_err("selinux_hide: exit: patch_text sel_open_handle_status err: %d\n", ret);
        return;
    }
    status_open_hooked = false;
}

void __init ksu_selinux_hide_init()
{
    if (ksu_register_feature_handler(&selinux_hide_handler)) {
        pr_err("Failed to register selinux_hide feature handler\n");
    }
    if (ksu_late_loaded) {
        initialize_fake_status();
    } else {
        static_key_enable(&fake_status_initialize_key.key);
    }
    hook_selinux_status_open();
}

void __exit ksu_selinux_hide_exit()
{
    mutex_lock(&selinux_hide_mutex);
    if (ksu_selinux_hide_running) {
        WRITE_ONCE(ksu_selinux_hide_running, false);
        ksu_selinux_hide_disable();
    }
    // The status-open hook is installed by init whether or not the feature
    // ran and is left in place by enable/disable, so exit removes it here;
    // left in place it would point into the freed module.
    unhook_selinux_status_open();
    mutex_unlock(&selinux_hide_mutex);
    ksu_unregister_feature_handler(KSU_FEATURE_SELINUX_HIDE);
    // Leak the fake status page (4 KB) instead of freeing it: an app may still
    // map it (remap_pfn_range takes no reference) or hold a status fd whose
    // private_data points at it, and would then read a reused page.
    mutex_lock(&selinux_state.status_lock);
    fake_status = NULL;
    mutex_unlock(&selinux_state.status_lock);
}

void ksu_selinux_hide_drop_backup_if_unused()
{
    struct selinux_policy *backup;

    mutex_lock(&selinux_hide_mutex);
    if (!ksu_selinux_hide_keep_backup && backup_sepolicy) {
        pr_info("selinux_hide is not enabled - drop backup_sepolicy\n");
        // waits for hooks that entered before the feature was turned off
        down_write(&backup_sepolicy_sem);
        backup = backup_sepolicy;
        backup_sepolicy = NULL;
        up_write(&backup_sepolicy_sem);
        sidtab_destroy(backup->sidtab);
        kfree(backup->sidtab);
        ksu_destroy_sepolicy(backup);
    }
    mutex_unlock(&selinux_hide_mutex);
}

/*
 * Caveat:  Mutates scontext.
 */
static int string_to_context_struct(struct policydb *pol, struct sidtab *sidtabp, char *scontext, struct context *ctx,
                                    u32 def_sid)
{
    struct role_datum *role;
    struct type_datum *typdatum;
    struct user_datum *usrdatum;
    char *scontextp, *p, oldc;
    int rc = 0;

    context_init(ctx);

    /* Parse the security context. */

    rc = -EINVAL;
    scontextp = scontext;

    /* Extract the user. */
    p = scontextp;
    while (*p && *p != ':')
        p++;

    if (*p == 0)
        goto out;

    *p++ = 0;

    usrdatum = symtab_search(&pol->p_users, scontextp);
    if (!usrdatum)
        goto out;

    ctx->user = usrdatum->value;

    /* Extract role. */
    scontextp = p;
    while (*p && *p != ':')
        p++;

    if (*p == 0)
        goto out;

    *p++ = 0;

    role = symtab_search(&pol->p_roles, scontextp);
    if (!role)
        goto out;
    ctx->role = role->value;

    /* Extract type. */
    scontextp = p;
    while (*p && *p != ':')
        p++;
    oldc = *p;
    *p++ = 0;

    typdatum = symtab_search(&pol->p_types, scontextp);
    if (!typdatum || typdatum->attribute)
        goto out;

    ctx->type = typdatum->value;

    rc = mls_context_to_sid(pol, oldc, p, ctx, sidtabp, def_sid);
    if (rc)
        goto out;

    /* Check the validity of the new context. */
    rc = -EINVAL;
    if (!policydb_context_isvalid(pol, ctx))
        goto out;
    rc = 0;
out:
    if (rc)
        context_destroy(ctx);
    return rc;
}

// Whether the live policy came from the backup through KSU's own edits only (ksu_derived_policy
// in kernel/selinux/rules.c), which append symbols and keep every stock value: then a context
// parsed against the backup means the same in it. A pointer and a seqno compare, no parse.
static bool live_policy_is_derived(struct selinux_policy *live)
{
    return live == READ_ONCE(ksu_derived_policy) && live->latest_granting == READ_ONCE(ksu_derived_seqno);
}

static int security_context_to_sid_with_policy(struct selinux_policy *policy, const char *scontext, u32 scontext_len,
                                               u32 *sid, u32 def_sid, gfp_t gfp_flags, u32 *orig_sid_p, int *orig_rc_p)
{
    struct selinux_policy *orig_policy;
    struct policydb *policydb;
    struct sidtab *sidtab, *orig_sidtab;
    char *scontext2;
    struct context context, orig_context;
    int rc = 0, orig_rc = -EINVAL;
    u32 orig_sid;

    /* An empty security context is never valid. */
    if (!scontext_len)
        return -EINVAL;

    /* Copy the string to allow changes and ensure a NUL terminator */
    scontext2 = kmemdup_nul(scontext, scontext_len, gfp_flags);
    if (!scontext2)
        return -ENOMEM;

    // removed: if (!selinux_initialized())
    *sid = SECSID_NULL;
    if (orig_sid_p)
        *orig_sid_p = SECSID_NULL;

    // removed: if (force)
retry:
    rcu_read_lock();
    orig_policy = rcu_dereference(selinux_state.policy);
    orig_sidtab = orig_policy->sidtab;
    policydb = &policy->policydb;
    sidtab = policy->sidtab;
    rc = string_to_context_struct(policydb, sidtab, scontext2, &context, def_sid);
    if (!rc) {
        rc = sidtab_context_to_sid(sidtab, &context, sid);
        if (!rc) {
            // The backup (stock) policy decides acceptance, so a rejected
            // context costs what it costs stock: one copy, one parse. Apps time
            // that path (Duck's App Zygote attr/current timing). A context the
            // backup accepted is also synced into the live sidtab, as stock
            // does: stock grows the live sidtab for every context checked
            // through selinuxfs and an app (app_zygote) reads that growth in
            // ss/sidtab_hash_stats. When the live policy is one KSU derived
            // from the backup (it only appends types), a context valid in the
            // backup has identical symbol values in it: reuse the parsed struct
            // for the live sidtab instead of parsing the string a second time.
            // That second parse cost ~200ns only on the accepted path, which
            // skewed the accept/reject timing ratio -- the reject path already
            // matches stock, so a slower accept stood out to an app_zygote
            // probe that compares the two. A policy loaded some other way may
            // number its symbols differently: parse against it, and a context
            // it lacks gets no live SID. setprocattr additionally takes the
            // live SID for the transition (orig_sid_p); the other callers
            // discard it.
            if (likely(live_policy_is_derived(orig_policy))) {
                orig_rc = sidtab_context_to_sid(orig_sidtab, &context, &orig_sid);
            } else {
                memcpy(scontext2, scontext, scontext_len);
                orig_rc =
                    string_to_context_struct(&orig_policy->policydb, orig_sidtab, scontext2, &orig_context, def_sid);
                if (!orig_rc) {
                    orig_rc = sidtab_context_to_sid(orig_sidtab, &orig_context, &orig_sid);
                    context_destroy(&orig_context);
                }
            }
            if (!orig_rc && orig_sid_p)
                *orig_sid_p = orig_sid;
        }
        context_destroy(&context);
        if (!rc && orig_rc == -ESTALE) {
            // the live policy was reloaded under us: start over on the new one
            rcu_read_unlock();
            memcpy(scontext2, scontext, scontext_len);
            goto retry;
        }
    }
    rcu_read_unlock();
    if (orig_rc_p)
        *orig_rc_p = orig_rc;
    kfree(scontext2);
    return rc;
}

/*
 * Write the security context string representation of
 * the context structure `context' into a dynamically
 * allocated string of the correct size.  Set `*scontext'
 * to point to this string and set `*scontext_len' to
 * the length of the string.
 */
static int context_struct_to_string(struct policydb *p, struct context *context, char **scontext, u32 *scontext_len)
{
    char *scontextp;

    if (scontext)
        *scontext = NULL;
    *scontext_len = 0;

    if (context->len) {
        *scontext_len = context->len;
        if (scontext) {
            *scontext = kstrdup(context->str, GFP_ATOMIC);
            if (!(*scontext))
                return -ENOMEM;
        }
        return 0;
    }

    /* Compute the size of the context. */
    *scontext_len += strlen(sym_name(p, SYM_USERS, context->user - 1)) + 1;
    *scontext_len += strlen(sym_name(p, SYM_ROLES, context->role - 1)) + 1;
    *scontext_len += strlen(sym_name(p, SYM_TYPES, context->type - 1)) + 1;
    *scontext_len += mls_compute_context_len(p, context);

    if (!scontext)
        return 0;

    /* Allocate space for the context; caller must free this space. */
    scontextp = kmalloc(*scontext_len, GFP_ATOMIC);
    if (!scontextp)
        return -ENOMEM;
    *scontext = scontextp;

    /*
     * Copy the user name, role name and type name into the context.
     */
    scontextp += sprintf(scontextp, "%s:%s:%s", sym_name(p, SYM_USERS, context->user - 1),
                         sym_name(p, SYM_ROLES, context->role - 1), sym_name(p, SYM_TYPES, context->type - 1));

    mls_sid_to_context(p, context, &scontextp);

    *scontextp = 0;

    return 0;
}

static int sidtab_entry_to_string(struct policydb *p, struct sidtab *sidtab, struct sidtab_entry *entry,
                                  char **scontext, u32 *scontext_len)
{
    int rc = sidtab_sid2str_get(sidtab, entry, scontext, scontext_len);

    if (rc != -ENOENT)
        return rc;

    rc = context_struct_to_string(p, &entry->context, scontext, scontext_len);
    if (!rc && scontext)
        sidtab_sid2str_put(sidtab, entry, *scontext, *scontext_len);
    return rc;
}

static int security_sid_to_context_with_policy(struct selinux_policy *policy, u32 sid, char **scontext,
                                               u32 *scontext_len)
{
    struct policydb *policydb;
    struct sidtab *sidtab;
    struct sidtab_entry *entry;
    int rc = 0;

    if (scontext)
        *scontext = NULL;
    *scontext_len = 0;

    // removed: if (!selinux_initialized())
    // removed: rcu lock
    policydb = &policy->policydb;
    sidtab = policy->sidtab;

    // removed: force
    entry = sidtab_search_entry(sidtab, sid);
    if (!entry) {
        pr_err("SELinux: %s:  unrecognized SID %d\n", __func__, sid);
        rc = -EINVAL;
        goto out_unlock;
    }
    // removed: only_invalid

    rc = sidtab_entry_to_string(policydb, sidtab, entry, scontext, scontext_len);

out_unlock:
    return rc;
}

static void avd_init(struct selinux_policy *policy, struct av_decision *avd)
{
    avd->allowed = 0;
    avd->auditallow = 0;
    avd->auditdeny = 0xffffffff;
    if (policy)
        avd->seqno = policy->latest_granting;
    else
        avd->seqno = 0;
    avd->flags = 0;
}

static void context_struct_compute_av(struct policydb *policydb, struct context *scontext, struct context *tcontext,
                                      u16 tclass, struct av_decision *avd, struct extended_perms *xperms);

/*
 * security_boundary_permission - drops violated permissions
 * on boundary constraint.
 */
static void __nocfi type_attribute_bounds_av(struct policydb *policydb, struct context *scontext,
                                             struct context *tcontext, u16 tclass, struct av_decision *avd)
{
    struct context lo_scontext;
    struct context lo_tcontext, *tcontextp = tcontext;
    struct av_decision lo_avd;
    struct type_datum *source;
    struct type_datum *target;
    u32 masked = 0;

    source = policydb->type_val_to_struct[scontext->type - 1];
    BUG_ON(!source);

    if (!source->bounds)
        return;

    target = policydb->type_val_to_struct[tcontext->type - 1];
    BUG_ON(!target);

    memset(&lo_avd, 0, sizeof(lo_avd));

    memcpy(&lo_scontext, scontext, sizeof(lo_scontext));
    lo_scontext.type = source->bounds;

    if (target->bounds) {
        memcpy(&lo_tcontext, tcontext, sizeof(lo_tcontext));
        lo_tcontext.type = target->bounds;
        tcontextp = &lo_tcontext;
    }

    context_struct_compute_av(policydb, &lo_scontext, tcontextp, tclass, &lo_avd, NULL);

    masked = ~lo_avd.allowed & avd->allowed;

    if (likely(!masked))
        return; /* no masked permission */

    /* mask violated permissions */
    avd->allowed &= ~masked;

    // Stock logs the masked permissions to audit here (security_dump_masked_av,
    // a static kernel function). We drop the audit line: the masking itself is
    // done, and these decisions run against the backup policy for a hidden app,
    // so emitting an audit record would be its own tell.
}

/*
 * Return the boolean value of a constraint expression
 * when it is applied to the specified source and target
 * security contexts.
 *
 * xcontext is a special beast...  It is used by the validatetrans rules
 * only.  For these rules, scontext is the context before the transition,
 * tcontext is the context after the transition, and xcontext is the context
 * of the process performing the transition.  All other callers of
 * constraint_expr_eval should pass in NULL for xcontext.
 */
static int constraint_expr_eval(struct policydb *policydb, struct context *scontext, struct context *tcontext,
                                struct context *xcontext, struct constraint_expr *cexpr)
{
    u32 val1, val2;
    struct context *c;
    struct role_datum *r1, *r2;
    struct mls_level *l1, *l2;
    struct constraint_expr *e;
    int s[CEXPR_MAXDEPTH];
    int sp = -1;

    for (e = cexpr; e; e = e->next) {
        switch (e->expr_type) {
        case CEXPR_NOT:
            BUG_ON(sp < 0);
            s[sp] = !s[sp];
            break;
        case CEXPR_AND:
            BUG_ON(sp < 1);
            sp--;
            s[sp] &= s[sp + 1];
            break;
        case CEXPR_OR:
            BUG_ON(sp < 1);
            sp--;
            s[sp] |= s[sp + 1];
            break;
        case CEXPR_ATTR:
            if (sp == (CEXPR_MAXDEPTH - 1))
                return 0;
            switch (e->attr) {
            case CEXPR_USER:
                val1 = scontext->user;
                val2 = tcontext->user;
                break;
            case CEXPR_TYPE:
                val1 = scontext->type;
                val2 = tcontext->type;
                break;
            case CEXPR_ROLE:
                val1 = scontext->role;
                val2 = tcontext->role;
                r1 = policydb->role_val_to_struct[val1 - 1];
                r2 = policydb->role_val_to_struct[val2 - 1];
                switch (e->op) {
                case CEXPR_DOM:
                    s[++sp] = ebitmap_get_bit(&r1->dominates, val2 - 1);
                    continue;
                case CEXPR_DOMBY:
                    s[++sp] = ebitmap_get_bit(&r2->dominates, val1 - 1);
                    continue;
                case CEXPR_INCOMP:
                    s[++sp] =
                        (!ebitmap_get_bit(&r1->dominates, val2 - 1) && !ebitmap_get_bit(&r2->dominates, val1 - 1));
                    continue;
                default:
                    break;
                }
                break;
            case CEXPR_L1L2:
                l1 = &(scontext->range.level[0]);
                l2 = &(tcontext->range.level[0]);
                goto mls_ops;
            case CEXPR_L1H2:
                l1 = &(scontext->range.level[0]);
                l2 = &(tcontext->range.level[1]);
                goto mls_ops;
            case CEXPR_H1L2:
                l1 = &(scontext->range.level[1]);
                l2 = &(tcontext->range.level[0]);
                goto mls_ops;
            case CEXPR_H1H2:
                l1 = &(scontext->range.level[1]);
                l2 = &(tcontext->range.level[1]);
                goto mls_ops;
            case CEXPR_L1H1:
                l1 = &(scontext->range.level[0]);
                l2 = &(scontext->range.level[1]);
                goto mls_ops;
            case CEXPR_L2H2:
                l1 = &(tcontext->range.level[0]);
                l2 = &(tcontext->range.level[1]);
                goto mls_ops;
            mls_ops:
                switch (e->op) {
                case CEXPR_EQ:
                    s[++sp] = mls_level_eq(l1, l2);
                    continue;
                case CEXPR_NEQ:
                    s[++sp] = !mls_level_eq(l1, l2);
                    continue;
                case CEXPR_DOM:
                    s[++sp] = mls_level_dom(l1, l2);
                    continue;
                case CEXPR_DOMBY:
                    s[++sp] = mls_level_dom(l2, l1);
                    continue;
                case CEXPR_INCOMP:
                    s[++sp] = mls_level_incomp(l2, l1);
                    continue;
                default:
                    BUG();
                    return 0;
                }
                break;
            default:
                BUG();
                return 0;
            }

            switch (e->op) {
            case CEXPR_EQ:
                s[++sp] = (val1 == val2);
                break;
            case CEXPR_NEQ:
                s[++sp] = (val1 != val2);
                break;
            default:
                BUG();
                return 0;
            }
            break;
        case CEXPR_NAMES:
            if (sp == (CEXPR_MAXDEPTH - 1))
                return 0;
            c = scontext;
            if (e->attr & CEXPR_TARGET)
                c = tcontext;
            else if (e->attr & CEXPR_XTARGET) {
                c = xcontext;
                if (!c) {
                    BUG();
                    return 0;
                }
            }
            if (e->attr & CEXPR_USER)
                val1 = c->user;
            else if (e->attr & CEXPR_ROLE)
                val1 = c->role;
            else if (e->attr & CEXPR_TYPE)
                val1 = c->type;
            else {
                BUG();
                return 0;
            }

            switch (e->op) {
            case CEXPR_EQ:
                s[++sp] = ebitmap_get_bit(&e->names, val1 - 1);
                break;
            case CEXPR_NEQ:
                s[++sp] = !ebitmap_get_bit(&e->names, val1 - 1);
                break;
            default:
                BUG();
                return 0;
            }
            break;
        default:
            BUG();
            return 0;
        }
    }

    BUG_ON(sp != 0);
    return s[0];
}

/*
 * Compute access vectors and extended permissions based on a context
 * structure pair for the permissions in a particular class.
 */
static void context_struct_compute_av(struct policydb *policydb, struct context *scontext, struct context *tcontext,
                                      u16 tclass, struct av_decision *avd, struct extended_perms *xperms)
{
    struct constraint_node *constraint;
    struct role_allow *ra;
    struct avtab_key avkey;
    struct avtab_node *node;
    struct class_datum *tclass_datum;
    struct ebitmap *sattr, *tattr;
    struct ebitmap_node *snode, *tnode;
    unsigned int i, j;

    avd->allowed = 0;
    avd->auditallow = 0;
    avd->auditdeny = 0xffffffff;
    if (xperms) {
        memset(&xperms->drivers, 0, sizeof(xperms->drivers));
        xperms->len = 0;
    }

    if (unlikely(!tclass || tclass > policydb->p_classes.nprim)) {
        pr_warn_ratelimited("SELinux:  Invalid class %u\n", tclass);
        return;
    }

    tclass_datum = policydb->class_val_to_struct[tclass - 1];

    /*
     * If a specific type enforcement rule was defined for
     * this permission check, then use it.
     */
    avkey.target_class = tclass;
    avkey.specified = AVTAB_AV | AVTAB_XPERMS;
    sattr = &policydb->type_attr_map_array[scontext->type - 1];
    tattr = &policydb->type_attr_map_array[tcontext->type - 1];
    ebitmap_for_each_positive_bit(sattr, snode, i)
    {
        ebitmap_for_each_positive_bit(tattr, tnode, j)
        {
            avkey.source_type = i + 1;
            avkey.target_type = j + 1;
            for (node = avtab_search_node(&policydb->te_avtab, &avkey); node;
                 node = avtab_search_node_next(node, avkey.specified)) {
                if (node->key.specified == AVTAB_ALLOWED)
                    avd->allowed |= node->datum.u.data;
                else if (node->key.specified == AVTAB_AUDITALLOW)
                    avd->auditallow |= node->datum.u.data;
                else if (node->key.specified == AVTAB_AUDITDENY)
                    avd->auditdeny &= node->datum.u.data;
                else if (xperms && (node->key.specified & AVTAB_XPERMS))
                    services_compute_xperms_drivers(xperms, node);
            }

            /* Check conditional av table for additional permissions */
            cond_compute_av(&policydb->te_cond_avtab, &avkey, avd, xperms);
        }
    }

    /*
     * Remove any permissions prohibited by a constraint (this includes
     * the MLS policy).
     */
    constraint = tclass_datum->constraints;
    while (constraint) {
        if ((constraint->permissions & (avd->allowed)) &&
            !constraint_expr_eval(policydb, scontext, tcontext, NULL, constraint->expr)) {
            avd->allowed &= ~(constraint->permissions);
        }
        constraint = constraint->next;
    }

    /*
     * If checking process transition permission and the
     * role is changing, then check the (current_role, new_role)
     * pair.
     */
    if (tclass == policydb->process_class && (avd->allowed & policydb->process_trans_perms) &&
        scontext->role != tcontext->role) {
        for (ra = policydb->role_allow; ra; ra = ra->next) {
            if (scontext->role == ra->role && tcontext->role == ra->new_role)
                break;
        }
        if (!ra)
            avd->allowed &= ~policydb->process_trans_perms;
    }

    /*
     * If the given source and target types have boundary
     * constraint, lazy checks have to mask any violated
     * permission and notice it to userspace via audit.
     */
    type_attribute_bounds_av(policydb, scontext, tcontext, tclass, avd);
}

static void __nocfi security_compute_av_user_with_policy(struct selinux_policy *policy, u32 ssid, u32 tsid, u16 tclass,
                                                         struct av_decision *avd)
{
    struct policydb *policydb;
    struct sidtab *sidtab;
    struct context *scontext = NULL, *tcontext = NULL;

    // remove: rcu lock
    avd_init(policy, avd);
    // remove: if (!selinux_initialized())

    policydb = &policy->policydb;
    sidtab = policy->sidtab;

    scontext = sidtab_search(sidtab, ssid);
    if (!scontext) {
        pr_err("SELinux: %s:  unrecognized SID %d\n", __func__, ssid);
        goto out;
    }

    /* permissive domain? */
    if (ebitmap_get_bit(&policydb->permissive_map, scontext->type))
        avd->flags |= AVD_FLAGS_PERMISSIVE;

    tcontext = sidtab_search(sidtab, tsid);
    if (!tcontext) {
        pr_err("SELinux: %s:  unrecognized SID %d\n", __func__, tsid);
        goto out;
    }

#ifdef AVD_FLAGS_NEVERAUDIT
    // https://cs.android.com/android/_/android/kernel/common/+/1106896146d8711fdc899e6fc792e1d01f9b9f15
    /* neveraudit domain? */
    if (ebitmap_get_bit(&policydb->neveraudit_map, scontext->type))
        avd->flags |= AVD_FLAGS_NEVERAUDIT;

    /* both permissive and neveraudit => allow */
    if (avd->flags == (AVD_FLAGS_PERMISSIVE | AVD_FLAGS_NEVERAUDIT))
        goto allow;
#endif

    if (unlikely(!tclass)) {
        if (policydb->allow_unknown)
            goto allow;
        goto out;
    }

    context_struct_compute_av(policydb, scontext, tcontext, tclass, avd, NULL);
out:
#ifdef AVD_FLAGS_NEVERAUDIT
    if (avd->flags & AVD_FLAGS_NEVERAUDIT)
        avd->auditallow = avd->auditdeny = 0;
#endif
    return;
allow:
    avd->allowed = 0xffffffff;
    goto out;
}
