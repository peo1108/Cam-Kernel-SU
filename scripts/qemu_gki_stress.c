// Stress for the code the fixed GKI kernel patches (gki/y700g5-088/fixes): MADV_DONTNEED under the
// per-VMA lock, TLB flushes, the page size migration hook of Android's library loader, and binder's
// buffer allocator. scripts/qemu_gki_stress.sh runs it as init in QEMU; it also runs as root on the
// tablet: `qemu_gki_stress SECONDS BINDER_DEVICE`, with a device of a binderfs mounted for it, never
// the system's.
//
// Each test checks the data it reads back and prints "GS <test> ... wrong N"; the kernel log is the
// other half of the result.
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/android/binder.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/mount.h>
#include <sys/stat.h>
#include <sys/sysmacros.h>
#include <sys/wait.h>
#include <unistd.h>

#ifndef MADV_COLLAPSE
#define MADV_COLLAPSE 25
#endif

#define PAGE 4096
#define HUGE (2 << 20)

static int secs = 12;
static atomic_int stop;
static atomic_long ops, bad;

// init also writes to the kernel log: the console mixes both, and only that one is in order
static void say(const char *fmt, ...)
{
    char line[400] = "<3>GS ";
    size_t n = strlen(line);
    va_list ap;

    va_start(ap, fmt);
    vsnprintf(line + n, sizeof(line) - n, fmt, ap);
    va_end(ap);
    n = strlen(line);
    (void)!write(1, line + 3, n - 3);
    if (getpid() == 1) {
        int kmsg = open("/kmsg", O_WRONLY);

        if (kmsg >= 0) {
            (void)!write(kmsg, line, n);
            close(kmsg);
        }
    }
}

static void drop_caches(const char *what)
{
    int fd = open("/proc/sys/vm/drop_caches", O_WRONLY);

    if (fd >= 0) {
        (void)!write(fd, what, 1);
        close(fd);
    }
}

// 1. Memory: each worker writes, frees and rereads pages of its own slice of one mapping, while
// other threads collapse it into huge pages and split VMAs next to it, and children fork from it.

#define WORKERS 6
#define SLICE (1 << 20)

static char *region;

static void *mem_worker(void *arg)
{
    long id = (long)arg;
    char *slice = region + id * SLICE;
    uint32_t mark = 0xC0DE0000u + id;
    unsigned int seed = id + 1;

    while (!stop) {
        int first = rand_r(&seed) % 192;
        int count = 1 + rand_r(&seed) % 64;
        int i;

        for (i = first; i < first + count; i++)
            *(uint32_t *)(slice + i * PAGE) = mark;
        for (i = first; i < first + count; i++)
            if (*(uint32_t *)(slice + i * PAGE) != mark)
                bad++;
        if (madvise(slice + first * PAGE, count * PAGE, MADV_DONTNEED))
            bad++;
        for (i = first; i < first + count; i++)
            if (*(uint32_t *)(slice + i * PAGE) != 0)
                bad++;
        ops++;
    }
    return NULL;
}

static void *mem_collapse(void *arg)
{
    while (!stop) {
        madvise(region, (WORKERS + 2) * SLICE, MADV_COLLAPSE);
        usleep(500);
    }
    return NULL;
}

static void *mem_split(void *arg)
{
    char *spare = region + WORKERS * SLICE + 8 * PAGE;

    while (!stop) {
        char *other;

        mprotect(spare, 8 * PAGE, PROT_READ);
        mprotect(spare, 8 * PAGE, PROT_READ | PROT_WRITE);
        other = mmap(NULL, 16 * PAGE, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        other[0] = 1;
        munmap(other, 16 * PAGE);
    }
    return NULL;
}

static void mem_test(void)
{
    pthread_t threads[WORKERS + 2];
    long i;
    char *map = mmap(NULL, (WORKERS + 2) * SLICE + HUGE, PROT_READ | PROT_WRITE,
                     MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);

    region = (char *)(((uintptr_t)map + HUGE - 1) & ~(uintptr_t)(HUGE - 1));
    madvise(region, WORKERS * SLICE, MADV_HUGEPAGE);
    stop = 0;
    ops = bad = 0;
    for (i = 0; i < WORKERS; i++)
        pthread_create(&threads[i], NULL, mem_worker, (void *)i);
    pthread_create(&threads[WORKERS], NULL, mem_collapse, NULL);
    pthread_create(&threads[WORKERS + 1], NULL, mem_split, NULL);
    for (i = 0; i < secs * 4; i++) {
        usleep(250000);
        if (!fork()) {
            for (int k = 0; k < WORKERS; k++)
                (void)*(volatile char *)(region + k * SLICE);
            _exit(0);
        }
        while (waitpid(-1, NULL, WNOHANG) > 0)
            ;
    }
    stop = 1;
    for (i = 0; i < WORKERS + 2; i++)
        pthread_join(threads[i], NULL);
    while (wait(NULL) > 0)
        ;
    say("mem ops %ld wrong %ld\n", ops, bad);
}

// 2. Binder: many threads fill one server's buffer at once while the shrinker takes its free pages
// back. The server answers with a checksum of what it got.

#define BUFFER (1 << 20)
#define SERVERS 6
#define CLIENTS 3
#define CLIENT_THREADS 4

static char binder_dev[64];
static int binder_fd;

static int binder_open(void)
{
    int fd = open(binder_dev, O_RDWR | O_CLOEXEC);

    if (fd < 0 || mmap(NULL, BUFFER, PROT_READ, MAP_PRIVATE | MAP_NORESERVE, fd, 0) == MAP_FAILED) {
        say("open %s errno %d\n", binder_dev, errno);
        _exit(3);
    }
    return fd;
}

static int binder_io(void *out, size_t out_len, void *in, size_t in_len, size_t *got)
{
    struct binder_write_read bwr = {
        .write_size = out_len,
        .write_buffer = (uintptr_t)out,
        .read_size = in_len,
        .read_buffer = (uintptr_t)in,
    };
    int ret;

    do {
        ret = ioctl(binder_fd, BINDER_WRITE_READ, &bwr);
    } while (ret < 0 && errno == EINTR);
    if (got)
        *got = bwr.read_consumed;
    return ret;
}

struct __attribute__((packed)) transaction_cmd {
    uint32_t cmd;
    struct binder_transaction_data data;
};

struct __attribute__((packed)) free_cmd {
    uint32_t cmd;
    uint64_t ptr;
};

struct __attribute__((packed)) free_and_reply_cmd {
    struct free_cmd free;
    struct transaction_cmd reply;
};

static uint32_t checksum(const unsigned char *p, size_t n)
{
    uint32_t h = 2166136261u;

    for (size_t i = 0; i < n; i++)
        h = (h ^ p[i]) * 16777619u;
    return h;
}

static void *binder_server(void *arg)
{
    uint32_t enter = BC_ENTER_LOOPER;
    char in[1024];
    size_t got, at;

    binder_io(&enter, sizeof(enter), NULL, 0, NULL);
    for (;;) {
        got = 0;
        if (binder_io(NULL, 0, in, sizeof(in), &got) < 0)
            return NULL;
        for (at = 0; at + 4 <= got;) {
            uint32_t cmd;

            memcpy(&cmd, in + at, sizeof(cmd));
            at += 4;
            if (cmd == BR_TRANSACTION) {
                struct binder_transaction_data t;
                uint32_t sum;

                memcpy(&t, in + at, sizeof(t));
                sum = checksum((void *)(uintptr_t)t.data.ptr.buffer, t.data_size);
                struct free_and_reply_cmd out = {
                    .free = { BC_FREE_BUFFER, t.data.ptr.buffer },
                    .reply = { BC_REPLY, { .data_size = sizeof(sum), .data.ptr.buffer = (uintptr_t)&sum } },
                };
                binder_io(&out, sizeof(out), NULL, 0, NULL);
            }
            at += _IOC_SIZE(cmd);
        }
    }
}

static void *binder_client(void *arg)
{
    unsigned int seed = (unsigned int)(uintptr_t)arg * 7919 + getpid();
    unsigned char *data = malloc(65536);
    char in[512];

    while (!stop) {
        size_t len = 1 + rand_r(&seed) % 60000;
        unsigned int fill = rand_r(&seed);
        uint32_t want;
        int done = 0;

        for (size_t i = 0; i < len; i++)
            data[i] = (unsigned char)(i * 31 + fill);
        want = checksum(data, len);
        struct transaction_cmd call = {
            BC_TRANSACTION,
            { .target.handle = 0, .data_size = len, .data.ptr.buffer = (uintptr_t)data },
        };
        size_t out_len = sizeof(call);

        while (!done) {
            size_t got = 0, at;

            if (binder_io(&call, out_len, in, sizeof(in), &got) < 0) {
                bad++;
                break;
            }
            out_len = 0;
            for (at = 0; at + 4 <= got;) {
                uint32_t cmd;

                memcpy(&cmd, in + at, sizeof(cmd));
                at += 4;
                if (cmd == BR_REPLY) {
                    struct binder_transaction_data t;

                    memcpy(&t, in + at, sizeof(t));
                    if (*(uint32_t *)(uintptr_t)t.data.ptr.buffer != want)
                        bad++;
                    struct free_cmd release = { BC_FREE_BUFFER, t.data.ptr.buffer };
                    binder_io(&release, sizeof(release), NULL, 0, NULL);
                    ops++;
                    done = 1;
                } else if (cmd == BR_FAILED_REPLY || cmd == BR_DEAD_REPLY) {
                    // the buffer is full: expected, try another call
                    done = 1;
                    usleep(200);
                }
                at += _IOC_SIZE(cmd);
            }
        }
    }
    free(data);
    return NULL;
}

static void binder_round(int seconds, long *calls, long *wrong)
{
    int result[2], i;
    pid_t server = fork();

    if (!server) {
        uint32_t max = 0;
        pthread_t t;

        binder_fd = binder_open();
        ioctl(binder_fd, BINDER_SET_MAX_THREADS, &max);
        if (ioctl(binder_fd, BINDER_SET_CONTEXT_MGR, 0) < 0) {
            say("context manager errno %d\n", errno);
            _exit(3);
        }
        for (i = 1; i < SERVERS; i++)
            pthread_create(&t, NULL, binder_server, NULL);
        binder_server(NULL);
        _exit(0);
    }
    usleep(300000);
    (void)!pipe(result);
    for (int c = 0; c < CLIENTS; c++) {
        if (fork())
            continue;
        pthread_t threads[CLIENT_THREADS];
        long counts[2];

        binder_fd = binder_open();
        stop = 0;
        ops = bad = 0;
        for (long n = 0; n < CLIENT_THREADS; n++)
            pthread_create(&threads[n], NULL, binder_client, (void *)(n + 1));
        sleep(seconds);
        stop = 1;
        for (i = 0; i < CLIENT_THREADS; i++)
            pthread_join(threads[i], NULL);
        counts[0] = ops;
        counts[1] = bad;
        (void)!write(result[1], counts, sizeof(counts));
        _exit(0);
    }
    // the reader below must see the end of the pipe when a client died
    close(result[1]);
    for (i = 0; i < seconds * 20; i++) {
        usleep(50000);
        drop_caches("2");
    }
    for (int c = 0; c < CLIENTS; c++) {
        long counts[2];

        if (read(result[0], counts, sizeof(counts)) == sizeof(counts)) {
            *calls += counts[0];
            *wrong += counts[1];
        } else {
            ++*wrong;
        }
    }
    kill(server, SIGKILL);
    while (wait(NULL) > 0)
        ;
    close(result[0]);
}

static void binder_test(void)
{
    long calls = 0, wrong = 0;

    for (int i = 0; i < 3; i++)
        binder_round(secs / 3, &calls, &wrong);
    // no call at all is a failure too
    say("binder ops %ld wrong %ld\n", calls, calls ? wrong : wrong + 1);
}

// 3. What Android's library loader does: MADV_DONTNEED on the tail of a private .so mapping, from
// /system/bin/linker64, while other threads change that mapping and the loader's own code mapping.
// Without the page size migration patches the kernel warns in find_vma() here.

#define LIB_SIZE (32 * PAGE)
#define LIB_PADDING (8 * PAGE) // the hook ignores 16 pages and more

static char *lib;

static void *loader_drop(void *arg)
{
    while (!stop) {
        if (madvise(lib + LIB_SIZE - LIB_PADDING, LIB_PADDING, MADV_DONTNEED) && errno != ENOMEM)
            bad++;
        ops++;
    }
    return NULL;
}

static void *loader_protect_lib(void *arg)
{
    while (!stop) {
        mprotect(lib, LIB_SIZE, PROT_READ | PROT_WRITE);
        mprotect(lib, LIB_SIZE, PROT_READ);
    }
    return NULL;
}

static void *loader_protect_self(void *arg)
{
    char *code = (char *)((uintptr_t)loader_protect_self & ~(uintptr_t)(PAGE - 1));

    while (!stop) {
        mprotect(code, PAGE, PROT_READ | PROT_WRITE | PROT_EXEC);
        mprotect(code, PAGE, PROT_READ | PROT_EXEC);
        usleep(50);
    }
    return NULL;
}

static int loader_main(int seconds)
{
    void *(*const work[])(void *) = { loader_drop, loader_drop, loader_drop, loader_protect_lib,
                                      loader_protect_self };
    pthread_t threads[5];
    int fd = open("lib.so", O_RDWR | O_CREAT, 0644);
    int i;

    (void)!ftruncate(fd, LIB_SIZE);
    lib = mmap(NULL, LIB_SIZE, PROT_READ, MAP_PRIVATE, fd, 0);
    for (i = 0; i < 5; i++)
        pthread_create(&threads[i], NULL, work[i], NULL);
    sleep(seconds);
    stop = 1;
    for (i = 0; i < 5; i++)
        pthread_join(threads[i], NULL);
    say("loader ops %ld wrong %ld\n", ops, bad);
    return bad || !ops;
}

static void loader_test(void)
{
    static char buf[65536];
    int from = open("/proc/self/exe", O_RDONLY), to, status = -1;
    ssize_t n;
    pid_t pid;

    mkdir("/system", 0755);
    mkdir("/system/bin", 0755);
    to = open("/system/bin/linker64", O_WRONLY | O_CREAT, 0755);
    while ((n = read(from, buf, sizeof(buf))) > 0)
        (void)!write(to, buf, n);
    close(from);
    close(to);
    pid = fork();
    if (!pid) {
        execl("/system/bin/linker64", "linker64", "loader", "5", (char *)NULL);
        _exit(9);
    }
    for (int i = 0; i < 200; i++) {
        if (waitpid(pid, &status, WNOHANG) == pid) {
            say("loader done wrong %d\n", WIFEXITED(status) ? WEXITSTATUS(status) : 1);
            return;
        }
        usleep(100000);
    }
    say("loader hung, a deadlock: wrong 1\n");
}

int main(int argc, char **argv)
{
    int init = getpid() == 1;

    setvbuf(stdout, NULL, _IONBF, 0);
    if (argc == 3 && !strcmp(argv[1], "loader"))
        return loader_main(atoi(argv[2]));
    if (init) {
        char version[256] = { 0 };
        int fd;

        secs = 6;
        mknod("/kmsg", S_IFCHR | 0600, makedev(1, 11));
        mkdir("/proc", 0755);
        mkdir("/binder", 0755);
        mount("proc", "/proc", "proc", 0, NULL);
        if (mount("binder", "/binder", "binder", 0, NULL))
            say("binderfs errno %d\n", errno);
        strcpy(binder_dev, "/binder/binder");
        fd = open("/proc/version", O_RDONLY);
        (void)!read(fd, version, sizeof(version) - 1);
        close(fd);
        say("%s", version);
        loader_test();
    } else {
        if (argc != 3) {
            fprintf(stderr, "usage: %s SECONDS BINDER_DEVICE\n", argv[0]);
            return 2;
        }
        secs = atoi(argv[1]);
        snprintf(binder_dev, sizeof(binder_dev), "%s", argv[2]);
    }
    mem_test();
    binder_test();
    say("DONE\n");
    if (init) {
        int fd = open("/proc/sysrq-trigger", O_WRONLY);

        sleep(1);
        (void)!write(fd, "o", 1);
        sleep(20);
    }
    return 0;
}
