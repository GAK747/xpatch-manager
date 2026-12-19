#include <android/log.h>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <fcntl.h>
#include <signal.h>
#include <sys/syscall.h>
#include <sys/types.h>
#include <ucontext.h>
#include <unistd.h>
#include <zlib.h>

namespace {

constexpr size_t HEADER_SIZE = 144;
constexpr size_t FRAME_SIZE = 28;
constexpr size_t MAP_SIZE = 48;
constexpr size_t MODULE_SIZE = 85;
constexpr size_t CRUMB_SIZE = 19;
constexpr size_t FOOTER_SIZE = 8;
constexpr size_t MAX_FRAMES = 64;
constexpr size_t MAX_MAPS = 128;
constexpr size_t MAX_MODULES = 16;
constexpr size_t MAX_CRUMBS = 64;
constexpr size_t RECORD_SIZE =
    HEADER_SIZE + MAX_FRAMES * FRAME_SIZE + MAX_MAPS * MAP_SIZE +
    MAX_MODULES * MODULE_SIZE + MAX_CRUMBS * CRUMB_SIZE + FOOTER_SIZE;
constexpr uint16_t VERSION = 1;
constexpr uint8_t ABI_ARM64 = 1;
constexpr uint8_t ABI_ARMV7 = 2;
constexpr uint8_t ABI_X86_64 = 3;
constexpr uint32_t MAP_INDEX_UNMAPPED = 0xFFFF;
constexpr uint32_t FLAG_CRUMB_OVERFLOW = 0x00000001;
constexpr uint32_t FLAG_FRAME_OVERFLOW = 0x00000002;
constexpr uint32_t FLAG_MAP_OVERFLOW = 0x00000004;

struct Frame {
    uint64_t pc;
    uint64_t sp;
    uint64_t fp;
    uint32_t map_index;
};

struct MapEntry {
    uint64_t start;
    uint64_t end;
    uint64_t offset;
    uint32_t module_id;
    uint8_t build_id[20];
};

struct ModuleEntry {
    uint32_t id;
    uint8_t kind;
    uint8_t package[64];
    uint64_t version_code;
    uint64_t fingerprint;
};

struct PreviousAction {
    uintptr_t handler;
    uint32_t flags;
    uintptr_t restorer;
    uint64_t mask;
};

struct Frames {
    Frame items[MAX_FRAMES];
    size_t len;
    bool truncated;
};

std::atomic<bool> g_in_handler{false};
std::atomic<bool> g_initialized{false};
std::atomic<uint32_t> g_crumb_count{0};
std::atomic<bool> g_crumb_overflow{false};
std::atomic<uint32_t> g_module_count{0};
std::atomic<uint32_t> g_next_module_id{1};
std::atomic<uint32_t> g_map_count{0};
std::atomic<bool> g_map_overflow{false};
std::atomic<bool> g_frame_overflow{false};

std::atomic<uint64_t> g_crumb_ts[MAX_CRUMBS]{};
std::atomic<uint64_t> g_crumb_payload[MAX_CRUMBS]{};
std::atomic<uint32_t> g_crumb_meta[MAX_CRUMBS]{};
std::atomic<uint32_t> g_crumb_seq[MAX_CRUMBS]{};
std::atomic<uint32_t> g_crumb_serial[MAX_CRUMBS]{};
std::atomic_flag g_crumb_lock[MAX_CRUMBS]{};
ModuleEntry g_modules[MAX_MODULES]{};
MapEntry g_maps[MAX_MAPS]{};
constexpr size_t MAX_READABLE_RANGES = 512;
std::atomic<uint64_t> g_readable_start[2][MAX_READABLE_RANGES]{};
std::atomic<uint64_t> g_readable_end[2][MAX_READABLE_RANGES]{};
std::atomic<uint32_t> g_readable_counts[2]{};
std::atomic<uint32_t> g_readable_active{0};
std::atomic<uint64_t> g_readable_generation{0};
std::atomic<bool> g_readable_overflow{false};
std::atomic_flag g_collect_maps_lock = ATOMIC_FLAG_INIT;
uint8_t g_buffer[RECORD_SIZE]{};
PreviousAction g_previous[6]{};
void *g_old_stack = nullptr;
size_t g_old_stack_size = 0;
int g_dir_fd = -1;
uint8_t g_process_name[64]{};
uint32_t g_sdk_int = 0;

constexpr int SIGNAL_LIST[6] = {SIGSEGV, SIGBUS, SIGILL, SIGFPE, SIGABRT, SIGTRAP};
static_assert(std::atomic<bool>::is_always_lock_free);
static_assert(std::atomic<uint32_t>::is_always_lock_free);
static_assert(std::atomic<uint64_t>::is_always_lock_free);
static_assert(RECORD_SIZE == 10664);

inline void put_u16(uint8_t *p, uint16_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFF);
    p[1] = static_cast<uint8_t>((v >> 8) & 0xFF);
}

inline void put_u32(uint8_t *p, uint32_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFF);
    p[1] = static_cast<uint8_t>((v >> 8) & 0xFF);
    p[2] = static_cast<uint8_t>((v >> 16) & 0xFF);
    p[3] = static_cast<uint8_t>((v >> 24) & 0xFF);
}

inline void put_u64(uint8_t *p, uint64_t v) {
    put_u32(p, static_cast<uint32_t>(v & 0xFFFFFFFFu));
    put_u32(p + 4, static_cast<uint32_t>(v >> 32));
}

void copy_c_str(const uint8_t *src, size_t src_cap, uint8_t *dst, size_t dst_cap) {
    size_t len = 0;
    while (len < src_cap && src[len] != 0) ++len;
    if (len > dst_cap) len = dst_cap;
    if (len > 0) std::memcpy(dst, src, len);
}

uint32_t thread_id_u32() {
    return static_cast<uint32_t>(syscall(SYS_gettid));
}

uint64_t now_ms() {
    timespec ts{};
    clock_gettime(CLOCK_REALTIME, &ts);
    return static_cast<uint64_t>(ts.tv_sec) * 1000u +
           static_cast<uint64_t>(ts.tv_nsec) / 1000000u;
}

uint8_t abi_of_target() {
#if defined(__aarch64__)
    return ABI_ARM64;
#elif defined(__arm__)
    return ABI_ARMV7;
#elif defined(__x86_64__)
    return ABI_X86_64;
#else
    return 0;
#endif
}

int signal_index(int sig) {
    for (int i = 0; i < 6; ++i) {
        if (SIGNAL_LIST[i] == sig) return i;
    }
    return -1;
}

int record_crumb(uint8_t kind, uint16_t code, uint64_t payload) {
    uint32_t number = g_crumb_count.fetch_add(1, std::memory_order_acq_rel);
    if (number >= MAX_CRUMBS) g_crumb_overflow.store(true, std::memory_order_relaxed);
    size_t index = static_cast<size_t>(number) % MAX_CRUMBS;
    if (g_crumb_lock[index].test_and_set(std::memory_order_acquire)) return 0;
    uint32_t seq = g_crumb_seq[index].load(std::memory_order_relaxed);
    g_crumb_seq[index].store(seq + 1, std::memory_order_release);
    g_crumb_ts[index].store(now_ms(), std::memory_order_relaxed);
    g_crumb_payload[index].store(payload, std::memory_order_relaxed);
    g_crumb_meta[index].store(
        static_cast<uint32_t>(kind) | (static_cast<uint32_t>(code) << 8),
        std::memory_order_relaxed);
    g_crumb_serial[index].store(number, std::memory_order_release);
    g_crumb_seq[index].store(seq + 2, std::memory_order_release);
    g_crumb_lock[index].clear(std::memory_order_release);
    return 0;
}

int register_module(uint64_t start, uint64_t end, uint8_t kind, const char *package,
                    uint64_t version_code, uint64_t fingerprint) {
    uint32_t count = g_module_count.load(std::memory_order_relaxed);
    if (static_cast<size_t>(count) >= MAX_MODULES) return -1;
    uint32_t id = g_next_module_id.fetch_add(1, std::memory_order_relaxed);
    ModuleEntry entry{};
    entry.id = id;
    entry.kind = kind;
    const uint8_t *package_bytes = reinterpret_cast<const uint8_t *>(package);
    size_t package_len = 0;
    while (package_len < 64 && package_bytes[package_len] != 0) ++package_len;
    std::memcpy(entry.package, package_bytes, package_len);
    entry.version_code = version_code;
    entry.fingerprint = fingerprint;
    g_modules[count] = entry;
    g_module_count.store(count + 1, std::memory_order_relaxed);
    (void) start;
    (void) end;
    return 0;
}

bool map_for_address(uint64_t pc, size_t *out_index, uint32_t *out_module) {
    uint32_t count = g_map_count.load(std::memory_order_relaxed);
    if (count > MAX_MAPS) count = MAX_MAPS;
    for (uint32_t i = 0; i < count; ++i) {
        const MapEntry &map = g_maps[i];
        if (pc >= map.start && pc < map.end) {
            *out_index = i;
            *out_module = map.module_id;
            return true;
        }
    }
    return false;
}

uint32_t map_index_for(uint64_t pc) {
    size_t index = 0;
    uint32_t module = 0;
    if (map_for_address(pc, &index, &module)) return static_cast<uint32_t>(index);
    return MAP_INDEX_UNMAPPED;
}

bool parse_hex(const char *line, size_t len, size_t *pos, uint64_t *out) {
    uint64_t value = 0;
    size_t digits = 0;
    while (*pos < len) {
        char c = line[*pos];
        uint64_t digit;
        if (c >= '0' && c <= '9') {
            digit = static_cast<uint64_t>(c - '0');
        } else if (c >= 'a' && c <= 'f') {
            digit = static_cast<uint64_t>(c - 'a' + 10);
        } else if (c >= 'A' && c <= 'F') {
            digit = static_cast<uint64_t>(c - 'A' + 10);
        } else {
            break;
        }
        if (value > (UINT64_MAX - digit) / 16) return false;
        value = value * 16 + digit;
        ++digits;
        ++*pos;
    }
    if (digits == 0) return false;
    *out = value;
    return true;
}

bool parse_dec(const char *line, size_t len, size_t *pos, uint64_t *out) {
    uint64_t value = 0;
    size_t digits = 0;
    while (*pos < len) {
        char c = line[*pos];
        if (c < '0' || c > '9') break;
        uint64_t digit = static_cast<uint64_t>(c - '0');
        if (value > (UINT64_MAX - digit) / 10) return false;
        value = value * 10 + digit;
        ++digits;
        ++*pos;
    }
    if (digits == 0) return false;
    *out = value;
    return true;
}

uint32_t module_id_for_path(const char *path, size_t path_len) {
    if (path_len == 0) return 0;
    uint32_t count = g_module_count.load(std::memory_order_relaxed);
    for (uint32_t i = 0; i < count; ++i) {
        const ModuleEntry &module = g_modules[i];
        size_t package_len = 0;
        while (package_len < 64 && module.package[package_len] != 0) ++package_len;
        if (package_len > 0 && path_len >= package_len &&
            std::memcmp(path, module.package, package_len) == 0) {
            return module.id;
        }
    }
    return 0;
}

bool parse_map_line(const char *line, size_t len, MapEntry *out) {
    if (len < 10) return false;
    size_t pos = 0;
    uint64_t start = 0;
    uint64_t end = 0;
    uint64_t offset = 0;
    if (!parse_hex(line, len, &pos, &start)) return false;
    if (pos >= len || line[pos] != '-') return false;
    ++pos;
    if (!parse_hex(line, len, &pos, &end)) return false;
    if (pos >= len || line[pos] != ' ') return false;
    ++pos;
    if (pos + 4 > len) return false;
    if (line[pos + 2] != 'x') return false;
    pos += 4;
    if (pos >= len || line[pos] != ' ') return false;
    ++pos;
    if (!parse_hex(line, len, &pos, &offset)) return false;
    while (pos < len && line[pos] == ' ') ++pos;
    while (pos < len && line[pos] != ' ') ++pos;
    while (pos < len && line[pos] == ' ') ++pos;
    uint64_t inode = 0;
    if (!parse_dec(line, len, &pos, &inode)) return false;
    (void) inode;
    while (pos < len && line[pos] == ' ') ++pos;
    size_t path_start = pos;
    while (pos < len && line[pos] != ' ') ++pos;
    const char *path = line + path_start;
    size_t path_len = pos - path_start;
    out->start = start;
    out->end = end;
    out->offset = offset;
    out->module_id = module_id_for_path(path, path_len);
    std::memset(out->build_id, 0, sizeof(out->build_id));
    return true;
}

bool parse_map_range(const char *line, size_t len, uint64_t *start, uint64_t *end,
                     bool *readable) {
    size_t pos = 0;
    if (!parse_hex(line, len, &pos, start)) return false;
    if (pos >= len || line[pos] != '-') return false;
    ++pos;
    if (!parse_hex(line, len, &pos, end)) return false;
    if (pos >= len || line[pos] != ' ') return false;
    ++pos;
    if (pos >= len) return false;
    *readable = line[pos] == 'r';
    return true;
}

size_t collect_maps() {
    size_t count = 0;
    size_t range_count = 0;
    if (g_collect_maps_lock.test_and_set(std::memory_order_acquire)) {
        return g_map_count.load(std::memory_order_relaxed);
    }
    int fd = open("/proc/self/maps", O_RDONLY);
    if (fd < 0) {
        g_collect_maps_lock.clear(std::memory_order_release);
        return 0;
    }
    uint32_t target = g_readable_active.load(std::memory_order_relaxed) == 0 ? 1 : 0;
    uint8_t buf[8192];
    uint8_t carry[256];
    size_t carry_len = 0;
    uint8_t data[8448];
    while (true) {
        ssize_t n = read(fd, buf, sizeof(buf));
        if (n <= 0) break;
        size_t total = carry_len + static_cast<size_t>(n);
        if (total > sizeof(data)) total = sizeof(data);
        if (carry_len > 0) std::memcpy(data, carry, carry_len);
        size_t copy = total - carry_len;
        if (copy > static_cast<size_t>(n)) copy = static_cast<size_t>(n);
        std::memcpy(data + carry_len, buf, copy);
        size_t start = 0;
        while (start < total) {
            size_t end = start;
            while (end < total && data[end] != '\n') ++end;
            if (end > start) {
                uint64_t range_start = 0;
                uint64_t range_end = 0;
                bool readable = false;
                if (parse_map_range(reinterpret_cast<const char *>(data + start), end - start,
                                    &range_start, &range_end, &readable) &&
                    readable) {
                    if (range_count < MAX_READABLE_RANGES) {
                        g_readable_start[target][range_count].store(
                            range_start, std::memory_order_relaxed);
                        g_readable_end[target][range_count].store(
                            range_end, std::memory_order_relaxed);
                        ++range_count;
                    } else {
                        g_readable_overflow.store(true, std::memory_order_relaxed);
                    }
                }
                MapEntry map{};
                if (parse_map_line(reinterpret_cast<const char *>(data + start), end - start, &map)) {
                    if (count < MAX_MAPS) {
                        g_maps[count] = map;
                        ++count;
                    } else {
                        g_map_overflow.store(true, std::memory_order_relaxed);
                    }
                }
            }
            if (end < total) {
                start = end + 1;
            } else {
                carry_len = total - start;
                if (carry_len > sizeof(carry)) carry_len = sizeof(carry);
                std::memcpy(carry, data + start, carry_len);
                break;
            }
        }
    }
    close(fd);
    g_readable_counts[target].store(static_cast<uint32_t>(range_count), std::memory_order_release);
    g_readable_active.store(target, std::memory_order_release);
    g_readable_generation.fetch_add(1, std::memory_order_release);
    g_map_count.store(static_cast<uint32_t>(count), std::memory_order_relaxed);
    g_collect_maps_lock.clear(std::memory_order_release);
    return count;
}

bool is_readable_range(uint64_t address, size_t size) {
    for (int attempt = 0; attempt < 3; ++attempt) {
        uint64_t generation = g_readable_generation.load(std::memory_order_acquire);
        uint32_t active = g_readable_active.load(std::memory_order_acquire);
        uint32_t count = g_readable_counts[active].load(std::memory_order_acquire);
        bool found = false;
        for (uint32_t i = 0; i < count; ++i) {
            uint64_t start = g_readable_start[active][i].load(std::memory_order_relaxed);
            uint64_t end = g_readable_end[active][i].load(std::memory_order_relaxed);
            if (address >= start && address <= end && size <= end - address) {
                found = true;
                break;
            }
        }
        if (g_readable_generation.load(std::memory_order_acquire) == generation) return found;
    }
    return false;
}

uint64_t read_u64(uint64_t address) {
    uint64_t value = 0;
    std::memcpy(&value, reinterpret_cast<const void *>(address), sizeof(value));
    return value;
}

void push_frame(Frames *frames, uint64_t pc, uint64_t sp, uint64_t fp) {
    if (frames->len < MAX_FRAMES) {
        frames->items[frames->len] = Frame{pc, sp, fp, MAP_INDEX_UNMAPPED};
        ++frames->len;
    } else {
        frames->truncated = true;
    }
}

void capture_frame_pointer(uint64_t fp, Frames *frames) {
    uint64_t current_fp = fp;
    uint64_t previous = 0;
    size_t count = 0;
    while (current_fp != 0 && count < MAX_FRAMES) {
        if (current_fp % 8 != 0 || current_fp < 0x1000) break;
        if (!is_readable_range(current_fp, 16)) break;
        uint64_t next_fp = read_u64(current_fp);
        uint64_t return_pc = read_u64(current_fp + 8);
        if (return_pc == 0 || return_pc == previous) break;
        push_frame(frames, return_pc, 0, current_fp);
        previous = current_fp;
        current_fp = next_fp;
        ++count;
    }
}

Frames capture_frames(uint64_t pc, uint64_t sp, uint64_t fp) {
    Frames frames{};
    frames.len = 0;
    frames.truncated = false;
    if (pc != 0) push_frame(&frames, pc, sp, fp);
    if (frames.len < 3) capture_frame_pointer(fp, &frames);
    for (size_t i = 0; i < frames.len; ++i) {
        frames.items[i].map_index = map_index_for(frames.items[i].pc);
    }
    return frames;
}

void fill_header(uint8_t *buffer, uint32_t signal, uint32_t sigcode, uint64_t fault_addr,
                 const uint8_t *process, size_t process_len, const uint8_t *thread_name,
                 size_t thread_name_len, uint32_t sdk_int, uint16_t frames_len,
                 uint16_t maps_len, uint16_t modules_len, uint16_t crumbs_len,
                 uint32_t record_size, uint32_t flags) {
    uint8_t proc_buf[64]{};
    uint8_t name_buf[16]{};
    copy_c_str(process, process_len, proc_buf, sizeof(proc_buf));
    copy_c_str(thread_name, thread_name_len, name_buf, sizeof(name_buf));
    buffer[0] = 'X';
    buffer[1] = 'P';
    buffer[2] = 'C';
    buffer[3] = 'R';
    put_u16(buffer + 4, VERSION);
    buffer[6] = abi_of_target();
    buffer[7] = static_cast<uint8_t>(sizeof(void *));
    put_u32(buffer + 8, flags);
    put_u32(buffer + 12, static_cast<uint32_t>(getpid()));
    put_u32(buffer + 16, static_cast<uint32_t>(getuid()));
    put_u32(buffer + 20, thread_id_u32());
    put_u32(buffer + 24, sdk_int);
    put_u64(buffer + 28, now_ms());
    put_u32(buffer + 36, signal);
    put_u32(buffer + 40, sigcode);
    put_u64(buffer + 44, fault_addr);
    std::memcpy(buffer + 52, proc_buf, 64);
    std::memcpy(buffer + 116, name_buf, 16);
    put_u16(buffer + 132, frames_len);
    put_u16(buffer + 134, maps_len);
    put_u16(buffer + 136, modules_len);
    put_u16(buffer + 138, crumbs_len);
    put_u32(buffer + 140, record_size);
}

void write_frames(uint8_t *buffer, const Frames &frames) {
    size_t offset = HEADER_SIZE;
    for (size_t i = 0; i < frames.len; ++i) {
        const Frame &frame = frames.items[i];
        put_u64(buffer + offset, frame.pc);
        put_u64(buffer + offset + 8, frame.sp);
        put_u64(buffer + offset + 16, frame.fp);
        put_u32(buffer + offset + 24, frame.map_index);
        offset += FRAME_SIZE;
    }
}

void write_maps(uint8_t *buffer, size_t count) {
    if (count > MAX_MAPS) count = MAX_MAPS;
    size_t offset = HEADER_SIZE + MAX_FRAMES * FRAME_SIZE;
    for (size_t i = 0; i < count; ++i) {
        const MapEntry &map = g_maps[i];
        put_u64(buffer + offset, map.start);
        put_u64(buffer + offset + 8, map.end);
        put_u64(buffer + offset + 16, map.offset);
        put_u32(buffer + offset + 24, map.module_id);
        std::memcpy(buffer + offset + 28, map.build_id, 20);
        offset += MAP_SIZE;
    }
}

void write_modules(uint8_t *buffer, size_t count) {
    if (count > MAX_MODULES) count = MAX_MODULES;
    size_t offset = HEADER_SIZE + MAX_FRAMES * FRAME_SIZE + MAX_MAPS * MAP_SIZE;
    for (size_t i = 0; i < count; ++i) {
        const ModuleEntry &module = g_modules[i];
        put_u32(buffer + offset, module.id);
        buffer[offset + 4] = module.kind;
        std::memcpy(buffer + offset + 5, module.package, 64);
        put_u64(buffer + offset + 69, module.version_code);
        put_u64(buffer + offset + 77, module.fingerprint);
        offset += MODULE_SIZE;
    }
}

void write_crumbs(uint8_t *buffer, size_t count) {
    (void) count;
    size_t offset = HEADER_SIZE + MAX_FRAMES * FRAME_SIZE + MAX_MAPS * MAP_SIZE +
                    MAX_MODULES * MODULE_SIZE;
    uint32_t total = g_crumb_count.load(std::memory_order_relaxed);
    size_t available = total < MAX_CRUMBS ? total : MAX_CRUMBS;
    uint32_t start = total - static_cast<uint32_t>(available);
    for (size_t i = 0; i < available; ++i) {
        uint32_t number = start + static_cast<uint32_t>(i);
        size_t index = static_cast<size_t>(number) % MAX_CRUMBS;
        std::memset(buffer + offset, 0, CRUMB_SIZE);
        if (g_crumb_serial[index].load(std::memory_order_acquire) != number) {
            offset += CRUMB_SIZE;
            continue;
        }
        uint32_t seq = g_crumb_seq[index].load(std::memory_order_acquire);
        if ((seq & 1u) != 0) {
            offset += CRUMB_SIZE;
            continue;
        }
        uint64_t ts = g_crumb_ts[index].load(std::memory_order_acquire);
        uint64_t payload = g_crumb_payload[index].load(std::memory_order_acquire);
        uint32_t meta = g_crumb_meta[index].load(std::memory_order_acquire);
        if (g_crumb_seq[index].load(std::memory_order_acquire) == seq) {
            put_u64(buffer + offset, ts);
            buffer[offset + 8] = static_cast<uint8_t>(meta & 0xFFu);
            put_u16(buffer + offset + 9, static_cast<uint16_t>(meta >> 8));
            put_u64(buffer + offset + 11, payload);
        }
        offset += CRUMB_SIZE;
    }
}

uint32_t compute_flags() {
    uint32_t flags = 0;
    if (g_crumb_overflow.load(std::memory_order_relaxed)) flags |= FLAG_CRUMB_OVERFLOW;
    if (g_map_overflow.load(std::memory_order_relaxed)) flags |= FLAG_MAP_OVERFLOW;
    if (g_frame_overflow.load(std::memory_order_relaxed)) flags |= FLAG_FRAME_OVERFLOW;
    return flags;
}

uint32_t crc32_bytes(const uint8_t *data, size_t len) {
    uLong crc = crc32(0L, Z_NULL, 0);
    crc = crc32(crc, reinterpret_cast<const Bytef *>(data), static_cast<uInt>(len));
    return static_cast<uint32_t>(crc);
}

void write_footer(uint8_t *buffer, size_t length, bool truncated) {
    uint32_t crc = crc32_bytes(buffer, length - FOOTER_SIZE);
    put_u32(buffer + length - 8, crc);
    buffer[length - 4] = truncated ? 1 : 0;
    buffer[length - 3] = 0;
    buffer[length - 2] = 0;
    buffer[length - 1] = 0;
}

void read_signal_context(void *context, uint64_t *pc, uint64_t *sp, uint64_t *fp) {
    *pc = 0;
    *sp = 0;
    *fp = 0;
    if (context == nullptr) return;
    const ucontext_t *uc = static_cast<const ucontext_t *>(context);
#if defined(__aarch64__)
    *pc = static_cast<uint64_t>(uc->uc_mcontext.pc);
    *sp = static_cast<uint64_t>(uc->uc_mcontext.sp);
    *fp = static_cast<uint64_t>(uc->uc_mcontext.regs[29]);
#elif defined(__x86_64__)
    *pc = static_cast<uint64_t>(uc->uc_mcontext.gregs[REG_RIP]);
    *sp = static_cast<uint64_t>(uc->uc_mcontext.gregs[REG_RSP]);
    *fp = static_cast<uint64_t>(uc->uc_mcontext.gregs[REG_RBP]);
#elif defined(__arm__)
    *pc = static_cast<uint64_t>(uc->uc_mcontext.arm_pc);
    *sp = static_cast<uint64_t>(uc->uc_mcontext.arm_sp);
    *fp = static_cast<uint64_t>(uc->uc_mcontext.arm_fp);
#endif
}

uint64_t fault_address(void *context) {
    if (context == nullptr) return 0;
    const ucontext_t *uc = static_cast<const ucontext_t *>(context);
#if defined(__aarch64__)
    return static_cast<uint64_t>(uc->uc_mcontext.fault_address);
#elif defined(__x86_64__)
    return static_cast<uint64_t>(uc->uc_mcontext.gregs[REG_CR2]);
#else
    (void) uc;
    return 0;
#endif
}

PreviousAction prev_action(int sig) {
    int index = signal_index(sig);
    if (index < 0) return PreviousAction{};
    return g_previous[index];
}

void set_prev_action(int sig, PreviousAction action) {
    int index = signal_index(sig);
    if (index >= 0) g_previous[index] = action;
}

void get_thread_name(uint8_t out[16]) {
    std::memset(out, 0, 16);
    const char prefix[] = "/proc/self/task/";
    char path[64]{};
    size_t cursor = 0;
    const size_t prefix_len = sizeof(prefix) - 1;
    std::memcpy(path, prefix, prefix_len);
    cursor = prefix_len;
    int32_t tid = static_cast<int32_t>(syscall(SYS_gettid));
    char digits[12];
    size_t index = sizeof(digits);
    uint32_t value = static_cast<uint32_t>(tid);
    if (tid > 0) {
        while (value > 0 && index > 0) {
            --index;
            digits[index] = static_cast<char>('0' + value % 10);
            value /= 10;
        }
    }
    for (size_t i = index; i < sizeof(digits); ++i) path[cursor++] = digits[i];
    path[cursor++] = 'c';
    path[cursor++] = 'o';
    path[cursor++] = 'm';
    path[cursor++] = 'm';
    path[cursor] = 0;
    int fd = open(path, O_RDONLY);
    if (fd >= 0) {
        uint8_t buffer[256];
        ssize_t n = read(fd, buffer, sizeof(buffer));
        close(fd);
        if (n > 0) {
            size_t length = static_cast<size_t>(n);
            if (length > 16) length = 16;
            std::memcpy(out, buffer, length);
            for (size_t i = 0; i < 16; ++i) {
                if (out[i] == '\n' || out[i] == '\r') {
                    out[i] = 0;
                    break;
                }
            }
        }
    }
}

void logcat_line(const char *message) {
    __android_log_print(ANDROID_LOG_ERROR, "XPatchCrash", "%s", message);
}

void append_number(char *out, size_t *index, size_t cap, uint64_t value) {
    char digits[20];
    size_t count = 0;
    if (value == 0) {
        digits[count++] = '0';
    } else {
        while (value > 0) {
            digits[count++] = static_cast<char>('0' + value % 10);
            value /= 10;
        }
    }
    size_t i = count;
    while (i > 0) {
        --i;
        if (*index < cap) out[(*index)++] = digits[i];
    }
}

void format_name(char out[64], uint64_t ts, uint32_t pid, uint32_t tid) {
    std::memset(out, 0, 64);
    size_t index = 0;
    append_number(out, &index, 63, ts);
    if (index < 64) out[index++] = '-';
    append_number(out, &index, 63, pid);
    if (index < 64) out[index++] = '-';
    append_number(out, &index, 63, tid);
    if (index < 64) out[index++] = '.';
    const char suffix[] = "xpcr";
    for (size_t i = 0; i < 4 && index < 63; ++i) out[index++] = suffix[i];
}

void publish_record(const uint8_t *buffer, size_t length, int dir_fd, uint32_t pid, uint32_t tid,
                    uint64_t ts) {
    char name[64];
    format_name(name, ts, pid, tid);
    int fd = openat(dir_fd, name, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd < 0) {
        logcat_line("openat failed");
        return;
    }
    size_t written = 0;
    while (written < length) {
        ssize_t n = write(fd, buffer + written, length - written);
        if (n <= 0) break;
        written += static_cast<size_t>(n);
    }
    close(fd);
}

void forward_default(int sig, siginfo_t *info, void *context) {
    (void) info;
    (void) context;
    struct sigaction action{};
    action.sa_handler = SIG_DFL;
    sigemptyset(&action.sa_mask);
    action.sa_flags = 0;
    sigaction(sig, &action, nullptr);
    pid_t pid = getpid();
    long tid = syscall(SYS_gettid);
    syscall(SYS_tgkill, pid, tid, sig);
}

void forward_previous(int sig, siginfo_t *info, void *context) {
    PreviousAction previous = prev_action(sig);
    if (previous.handler == 0) {
        forward_default(sig, info, context);
        return;
    }
    if (previous.handler == reinterpret_cast<uintptr_t>(SIG_DFL) ||
        previous.handler == reinterpret_cast<uintptr_t>(SIG_IGN)) {
        forward_default(sig, info, context);
        return;
    }
    auto fn = reinterpret_cast<void (*)(int, siginfo_t *, void *)>(previous.handler);
    fn(sig, info, context);
}

void xp_crash_handler(int sig, siginfo_t *info, void *context) {
    if (g_in_handler.exchange(true, std::memory_order_seq_cst)) {
        forward_default(sig, info, context);
        return;
    }
    uint64_t pc = 0;
    uint64_t sp = 0;
    uint64_t fp = 0;
    read_signal_context(context, &pc, &sp, &fp);
    uint64_t fault = fault_address(context);
    uint32_t sigcode = info == nullptr ? 0 : static_cast<uint32_t>(info->si_code);
    Frames frames = capture_frames(pc, sp, fp);
    uint32_t map_count = g_map_count.load(std::memory_order_relaxed);
    if (map_count > MAX_MAPS) map_count = MAX_MAPS;
    uint32_t module_count = g_module_count.load(std::memory_order_relaxed);
    if (module_count > MAX_MODULES) module_count = MAX_MODULES;
    uint32_t crumb_count = g_crumb_count.load(std::memory_order_relaxed);
    if (crumb_count > MAX_CRUMBS) crumb_count = MAX_CRUMBS;
    uint32_t flags = compute_flags();
    if (frames.truncated) flags |= FLAG_FRAME_OVERFLOW;
    size_t frames_len = frames.len;
    if (frames_len > MAX_FRAMES) frames_len = MAX_FRAMES;
    uint32_t record_size = static_cast<uint32_t>(
        HEADER_SIZE + frames_len * FRAME_SIZE + map_count * MAP_SIZE +
        module_count * MODULE_SIZE + crumb_count * CRUMB_SIZE + FOOTER_SIZE);
    uint8_t thread_name[16];
    get_thread_name(thread_name);
    fill_header(g_buffer, static_cast<uint32_t>(sig), sigcode, fault, g_process_name, 64,
                thread_name, 16, g_sdk_int, static_cast<uint16_t>(frames_len),
                static_cast<uint16_t>(map_count), static_cast<uint16_t>(module_count),
                static_cast<uint16_t>(crumb_count), record_size, flags);
    write_frames(g_buffer, frames);
    write_maps(g_buffer, map_count);
    write_modules(g_buffer, module_count);
    write_crumbs(g_buffer, crumb_count);
    write_footer(g_buffer, record_size, frames.truncated);
    publish_record(g_buffer, record_size, g_dir_fd, static_cast<uint32_t>(getpid()),
                   thread_id_u32(), now_ms());
    forward_previous(sig, info, context);
    g_in_handler.store(false, std::memory_order_release);
}

void install_handlers() {
    for (int i = 0; i < 6; ++i) {
        struct sigaction action{};
        action.sa_flags = SA_SIGINFO | SA_ONSTACK;
        sigemptyset(&action.sa_mask);
        action.sa_sigaction = xp_crash_handler;
        struct sigaction previous{};
        int rc = sigaction(SIGNAL_LIST[i], &action, &previous);
        if (rc != 0) continue;
        PreviousAction previous_action{};
        previous_action.handler = reinterpret_cast<uintptr_t>(previous.sa_sigaction);
        previous_action.flags = static_cast<uint32_t>(previous.sa_flags);
        set_prev_action(SIGNAL_LIST[i], previous_action);
    }
}

void init_alt_stack() {
    size_t size = static_cast<size_t>(SIGSTKSZ) > 16 * 1024 ? static_cast<size_t>(SIGSTKSZ)
                                                            : 16 * 1024;
    void *stack = std::malloc(size);
    if (stack == nullptr) return;
    stack_t alt{};
    alt.ss_sp = stack;
    alt.ss_flags = 0;
    alt.ss_size = size;
    if (sigaltstack(&alt, nullptr) != 0) {
        std::free(stack);
        return;
    }
    g_old_stack = stack;
    g_old_stack_size = size;
}

}

extern "C" int xp_crash_init(const char *dir, uint32_t sdk_int, const char *process) {
    if (g_initialized.load(std::memory_order_seq_cst)) return 0;
    if (dir == nullptr) return -1;
    int fd = open(dir, O_RDONLY | O_DIRECTORY | O_CLOEXEC);
    if (fd < 0) return -2;
    int probe = openat(fd, ".probe", O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0600);
    if (probe < 0) {
        close(fd);
        return -3;
    }
    unlinkat(fd, ".probe", 0);
    g_dir_fd = fd;
    g_sdk_int = sdk_int;
    if (process != nullptr) {
        size_t len = 0;
        while (len < 64 && process[len] != 0) ++len;
        std::memcpy(g_process_name, process, len);
    }
    for (size_t i = 0; i < MAX_CRUMBS; ++i) {
        g_crumb_serial[i].store(0xFFFFFFFFu, std::memory_order_relaxed);
    }
    (void) crc32(0L, Z_NULL, 0);
    collect_maps();
    if (g_readable_overflow.load(std::memory_order_relaxed)) {
        __android_log_print(ANDROID_LOG_WARN, "XPatchCrash", "readable maps overflow");
    }
    install_handlers();
    init_alt_stack();
    g_initialized.store(true, std::memory_order_seq_cst);
    return 0;
}

extern "C" int xp_crash_crumb(uint8_t kind, uint16_t code, uint64_t payload) {
    if (!g_initialized.load(std::memory_order_seq_cst)) return -1;
    return record_crumb(kind, code, payload);
}

extern "C" int xp_crash_register_module(uint64_t start, uint64_t end, uint8_t kind,
                                         const char *package, uint64_t version_code,
                                         uint64_t fingerprint) {
    if (package == nullptr) return -1;
    int result = register_module(start, end, kind, package, version_code, fingerprint);
    if (result == 0) collect_maps();
    return result;
}
