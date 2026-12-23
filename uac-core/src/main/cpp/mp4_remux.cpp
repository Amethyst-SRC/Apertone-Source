// mp4_remux.cpp — 通用 MP4 合成器：视频轨零重编码 + WAV PCM 音轨（流式 / 对输入布局无假设）
//
// 背景（为什么要自己写容器层）：
//   本机（Xiaomi HyperOS / Android 13）的 Java 媒体栈整体不可用——MediaCodec.createXxx() 与
//   MediaMuxer.addTrack() 都会在 android::MediaCodec 构造里 SEGV，所以不能靠 MediaMuxer 把
//   USB 直读的音轨合进 MediaRecorder 产出的 MP4。这里用纯文件 IO 重写容器。
//
// 设计要点（对任意合法 MP4 布局成立，不针对任何机型）：
//   1) 流式：只把 box 头读进内存，moov 整体读进内存（通常几十 KB），视频样本按 chunk 逐段
//      拷贝，全程不把 mdat 读进内存；所有偏移用 uint64 + 64 位 lseek，支持 >4GB 输入。
//   2) 任意布局：顶层 box 顺序任意（moov 前置/后置/夹在 free/skip/udta/meta 之间），
//      可以有多个 mdat，mdat 与 moov 交错，ftyp 变体原样透传。
//   3) 精确搬运：按 stsc（多 entry、samples-per-chunk 变化）+ stsz/stz2 算出每个 chunk 的
//      字节数，再按 stco/co64 的每个 offset 逐块 read/write，为每个 chunk 单独记录新 offset。
//      ——不再使用"整段 mdat 平移 + 单一 delta"的假设。
//   4) trak 取舍：只保留第一条 hdlr=vide 的 trak，其余 trak 全部丢弃（相机自带音轨正是要
//      被替换的那条），丢弃数量写日志。
//   5) 透传：edts/elst、ctts、stss、sdtp、saiz/saio、pasp、colr、btrt、stsd 等一律原样
//      拷贝，只改 stco/co64 的条目值（必要时把 stco 升级为 co64 以容纳 >4GB 的新偏移）。
//   6) 音轨：写未压缩 PCM（QuickTime 'sowt' = 16-bit LE interleaved）。WAV 支持任意 chunk
//      顺序、LIST/bext/junk 前置、奇数长度 padding、WAVE_FORMAT_EXTENSIBLE、
//      8/16/24/32-bit int 与 32/64-bit float 统一转 16-bit LE、data size=0xFFFFFFFF 时按
//      文件剩余长度处理。
//
// 输出布局：ftyp(原样) | mdat(64-bit largesize：视频 chunk 顺次 + PCM) | moov(视频 trak 平移 + 新音频 trak)
//
// 编译：
//   Android  : ndk-build（本文件由 Android.mk / CMakeLists.txt 直接编进 libusbaudio.so）
//   Win32 CLI: g++ -std=c++17 -O2 -DUAC_REMUX_CLI -o build\remux_cli.exe mp4_remux.cpp

// off_t 需要 64 位（Android armeabi-v7a 默认 32 位 off_t）。必须在任何系统头之前定义。
#if !defined(_WIN32) && !defined(_FILE_OFFSET_BITS)
#define _FILE_OFFSET_BITS 64
#endif

#include <cstdio>
#include <cstdint>
#include <cstring>
#include <cstdlib>
#include <string>
#include <vector>
#include <algorithm>

#if defined(_WIN32)
#include <io.h>
#else
#include <unistd.h>
#endif

#if defined(__ANDROID__)
#include <jni.h>
#include <android/log.h>
#endif

// ------------------------------------------------------------------ 日志

#define RTAG "Mp4Remux"

#if defined(__ANDROID__)
#define RLOGI(...) __android_log_print(ANDROID_LOG_INFO,  RTAG, __VA_ARGS__)
#define RLOGE(...) __android_log_print(ANDROID_LOG_ERROR, RTAG, __VA_ARGS__)
#else
// 主机 CLI：没有 log 库，退到 stderr
#define RLOGI(...) do { fprintf(stderr, "[Mp4Remux/I] "); fprintf(stderr, __VA_ARGS__); fputc('\n', stderr); } while (0)
#define RLOGE(...) do { fprintf(stderr, "[Mp4Remux/E] "); fprintf(stderr, __VA_ARGS__); fputc('\n', stderr); } while (0)
#endif

namespace {

typedef uint64_t u64;
typedef int64_t  i64;

// ------------------------------------------------------------------ 端序 / 缓冲

static inline uint32_t rd32(const uint8_t *p) {
    return ((uint32_t) p[0] << 24) | ((uint32_t) p[1] << 16) | ((uint32_t) p[2] << 8) | p[3];
}
static inline uint16_t rd16(const uint8_t *p) {
    return (uint16_t) (((uint16_t) p[0] << 8) | p[1]);
}
// WAV/RIFF 是小端
static inline uint16_t rd16le(const uint8_t *p) {
    return (uint16_t) (((uint16_t) p[1] << 8) | p[0]);
}
static inline uint32_t rd32le(const uint8_t *p) {
    return ((uint32_t) p[3] << 24) | ((uint32_t) p[2] << 16) | ((uint32_t) p[1] << 8) | p[0];
}
static inline uint64_t rd64(const uint8_t *p) {
    return ((uint64_t) rd32(p) << 32) | rd32(p + 4);
}

static inline void putU32(std::vector<uint8_t> &v, uint32_t x) {
    v.push_back((uint8_t) (x >> 24)); v.push_back((uint8_t) (x >> 16));
    v.push_back((uint8_t) (x >> 8));  v.push_back((uint8_t) x);
}
static inline void putU16(std::vector<uint8_t> &v, uint16_t x) {
    v.push_back((uint8_t) (x >> 8)); v.push_back((uint8_t) x);
}
static inline void putU64(std::vector<uint8_t> &v, uint64_t x) {
    putU32(v, (uint32_t) (x >> 32)); putU32(v, (uint32_t) x);
}
static void putRaw(std::vector<uint8_t> &v, const void *p, size_t n) {
    if (!p || n == 0) return;
    const uint8_t *b = (const uint8_t *) p;
    v.insert(v.end(), b, b + n);
}
static void putZeros(std::vector<uint8_t> &v, size_t n) { v.insert(v.end(), n, 0); }
static void putFourcc(std::vector<uint8_t> &v, const char *s) { putRaw(v, s, 4); }

/** box 包装：total 超过 4GB 自动用 64-bit largesize（size=1） */
static void emitBox(std::vector<uint8_t> &out, const char *type,
                    const std::vector<uint8_t> &payload) {
    const u64 withLargesize = (u64) payload.size() + 16;
    if (withLargesize > 0xFFFFFFFFull) {
        putU32(out, 1);
        putFourcc(out, type);
        putU64(out, withLargesize);
    } else {
        putU32(out, (uint32_t) (payload.size() + 8));
        putFourcc(out, type);
    }
    putRaw(out, payload.data(), payload.size());
}

static inline bool fourccIs(const char *t, const char *s) { return memcmp(t, s, 4) == 0; }

// ------------------------------------------------------------------ 文件 IO
//
// 不用 stdio：32 位 Android（armeabi-v7a, minSdk 23）上 fseeko/ftello 自 API 24 起才存在，
// 而 fseek/ftell 的 long 参数只有 32 位，撑不住 >2GB。这里直接用 fd + 64 位 lseek，
// 并在上层加一层缓冲区，读写都是流式的。

#if defined(_WIN32)
#include <io.h>
#include <fcntl.h>
#include <sys/stat.h>
typedef int uac_fd;
#define UAC_OPEN_RO(p)   _open((p), _O_RDONLY | _O_BINARY)
#define UAC_CREATE(p)    _open((p), _O_WRONLY | _O_CREAT | _O_TRUNC | _O_BINARY, _S_IREAD | _S_IWRITE)
#define UAC_READ(fd,b,n)  _read((fd), (b), (unsigned) (n))
#define UAC_WRITE(fd,b,n) _write((fd), (b), (unsigned) (n))
#define UAC_SEEK(fd,o)   _lseeki64((fd), (__int64) (o), SEEK_SET)
#define UAC_CLOSE(fd)    _close(fd)
#define UAC_SYNC(fd)     _commit(fd)
#else
#include <fcntl.h>
#include <unistd.h>
typedef int uac_fd;
// 注意：RdFile/WrFile 有同名成员 read()/write()，宏里必须用 :: 限定到全局函数
#define UAC_OPEN_RO(p)   ::open((p), O_RDONLY)
#define UAC_CREATE(p)    ::open((p), O_WRONLY | O_CREAT | O_TRUNC, 0644)
#define UAC_READ(fd,b,n)  ::read((fd), (b), (n))
#define UAC_WRITE(fd,b,n) ::write((fd), (b), (n))
#define UAC_SEEK(fd,o)   ::lseek((fd), (off_t) (o), SEEK_SET)
#define UAC_CLOSE(fd)    ::close(fd)
#define UAC_SYNC(fd)     ::fsync(fd)
#endif

#define UAC_IO_BUF (256 * 1024)

static u64 fdSize(uac_fd fd) {
#if defined(_WIN32)
    const __int64 cur = _lseeki64(fd, 0, SEEK_CUR);
    const __int64 e = _lseeki64(fd, 0, SEEK_END);
    _lseeki64(fd, cur, SEEK_SET);
    return e < 0 ? 0 : (u64) e;
#else
    const off_t cur = lseek(fd, 0, SEEK_CUR);
    const off_t e = lseek(fd, 0, SEEK_END);
    lseek(fd, cur, SEEK_SET);
    return e < 0 ? 0 : (u64) e;
#endif
}

/** 只读文件：带 256KB 前向缓冲，随机定位由 seek() 声明，read() 按需重填 */
class RdFile {
public:
    ~RdFile() { closeFile(); }
    bool openFile(const char *path) {
        closeFile();
        fd_ = UAC_OPEN_RO(path);
        if (fd_ < 0) return false;
        size_ = fdSize(fd_);
        pos_ = 0;
        bufStart_ = 0;
        bufLen_ = 0;
        return true;
    }
    bool isOpen() const { return fd_ >= 0; }
    u64  size() const { return size_; }
    void seek(u64 off) { pos_ = off; }          // 懒定位
    void closeFile() {
        if (fd_ >= 0) { UAC_CLOSE(fd_); fd_ = -1; }
    }
    /** 从当前位置读 n 字节；越界/短读返回 false */
    bool read(void *dst, size_t n) {
        if (n == 0) return true;
        if (pos_ + n > size_) return false;
        uint8_t *out = (uint8_t *) dst;
        while (n > 0) {
            if (pos_ >= bufStart_ && pos_ < bufStart_ + bufLen_) {
                const size_t off = (size_t) (pos_ - bufStart_);
                const size_t k = std::min(n, bufLen_ - off);
                memcpy(out, buf_.data() + off, k);
                out += k;
                pos_ += k;
                n -= k;
                continue;
            }
            if (buf_.empty()) buf_.resize(UAC_IO_BUF);
            if ((i64) UAC_SEEK(fd_, pos_) < 0) return false;
            const long long got = (long long) UAC_READ(fd_, buf_.data(), buf_.size());
            if (got <= 0) return false;
            bufStart_ = pos_;
            bufLen_ = (size_t) got;
        }
        return true;
    }

private:
    uac_fd fd_ = -1;
    u64 size_ = 0, pos_ = 0;
    u64 bufStart_ = 0;
    size_t bufLen_ = 0;
    std::vector<uint8_t> buf_;
};

/** 只写文件：顺序写 + 256KB 缓冲 */
class WrFile {
public:
    ~WrFile() { if (fd_ >= 0) UAC_CLOSE(fd_); }
    bool create(const char *path) {
        fd_ = UAC_CREATE(path);
        buf_.resize(UAC_IO_BUF);
        bufLen_ = 0;
        written_ = 0;
        return fd_ >= 0;
    }
    bool write(const void *p, size_t n) {
        const uint8_t *b = (const uint8_t *) p;
        while (n > 0) {
            const size_t room = buf_.size() - bufLen_;
            const size_t k = std::min(n, room);
            memcpy(buf_.data() + bufLen_, b, k);
            bufLen_ += k;
            b += k;
            n -= k;
            written_ += k;
            if (bufLen_ == buf_.size() && !flush()) return false;
        }
        return true;
    }
    bool flush() {
        size_t off = 0;
        while (off < bufLen_) {
            const long long w = (long long) UAC_WRITE(fd_, buf_.data() + off, bufLen_ - off);
            if (w <= 0) return false;
            off += (size_t) w;
        }
        bufLen_ = 0;
        return true;
    }
    bool finish() {
        if (!flush()) return false;
        UAC_SYNC(fd_);
        const bool okClose = UAC_CLOSE(fd_) == 0;
        fd_ = -1;
        return okClose;
    }
    u64 written() const { return written_; }

private:
    uac_fd fd_ = -1;
    size_t bufLen_ = 0;
    u64 written_ = 0;
    std::vector<uint8_t> buf_;
};

static bool readAt(RdFile &f, u64 off, void *p, size_t n) {
    f.seek(off);
    return f.read(p, n);
}

/** 从 in 的 srcOff 处拷 len 字节到 out（分段流式，不整体入内存） */
static bool copyRange(RdFile &in, u64 srcOff, u64 len, WrFile &out, std::vector<uint8_t> &buf) {
    in.seek(srcOff);
    while (len > 0) {
        const size_t n = (size_t) std::min<u64>(len, (u64) buf.size());
        if (!in.read(buf.data(), n)) return false;
        if (!out.write(buf.data(), n)) return false;
        len -= n;
    }
    return true;
}

// ------------------------------------------------------------------ 内存里的 box 头

struct MemBox {
    char     type[5];
    size_t   start;       // 相对缓冲区
    size_t   hdr;         // 8 或 16
    size_t   size;        // 含 header
    size_t   payload;     // = start + hdr
    size_t   payloadLen;  // = size - hdr
};

static void setType(char *dst, const uint8_t *p) {
    memcpy(dst, p, 4);
    dst[4] = 0;
}

/** 解析缓冲区里的一个 box 头；size==0（到末尾）与 size==1（largesize）都支持 */
static bool memBoxAt(const std::vector<uint8_t> &d, size_t pos, size_t limit, MemBox &b) {
    if (pos + 8 > limit || limit > d.size()) return false;
    u64 size = rd32(&d[pos]);
    size_t hdr = 8;
    if (size == 1) {
        if (pos + 16 > limit) return false;
        size = rd64(&d[pos + 8]);
        hdr = 16;
    } else if (size == 0) {
        size = (u64) (limit - pos);
    }
    if (size < hdr || pos + size > limit) return false;
    b.start = pos;
    b.hdr = hdr;
    b.size = (size_t) size;
    b.payload = pos + hdr;
    b.payloadLen = (size_t) size - hdr;
    setType(b.type, &d[pos + 4]);
    return true;
}

// ------------------------------------------------------------------ 输入扫描

struct MdatRange {
    u64 payloadStart = 0;
    u64 payloadLen = 0;
};

struct InputScan {
    u64 fileSize = 0;
    std::vector<uint8_t> ftyp;      // 原样保留；缺省时由调用方合成
    std::vector<uint8_t> moov;      // 整块（含 header）
    size_t moovHdr = 8;             // moov header 长度
    std::vector<MdatRange> mdats;
    std::vector<std::string> skippedTop;   // 被丢弃的顶层 box 类型（free/skip/udta/meta/...）
};

/** 流式扫描顶层 box：只读 box 头，ftyp/moov 读进内存，mdat 只记录范围 */
static bool scanTopLevel(const std::string &path, InputScan &in) {
    RdFile f;
    if (!f.openFile(path.c_str())) { RLOGE("open video failed: %s", path.c_str()); return false; }
    const u64 sz = f.size();
    if (sz < 16) return false;
    in.fileSize = sz;

    u64 pos = 0;
    bool haveMoov = false, haveMdat = false;
    uint8_t hdr[16];
    while (pos + 8 <= sz) {
        if (!readAt(f, pos, hdr, 8)) break;
        u64 size = rd32(hdr);
        size_t hlen = 8;
        if (size == 1) {
            if (!readAt(f, pos, hdr, 16)) break;
            size = rd64(hdr + 8);
            hlen = 16;
        } else if (size == 0) {
            size = sz - pos;             // 到文件末尾
        }
        if (size < hlen) { RLOGE("bad box size at %llu", (unsigned long long) pos); break; }
        if (pos + size > sz) {           // 截断的 box：按剩余长度处理（容忍坏尾部）
            RLOGE("box '%.4s' @%llu truncated: size=%llu left=%llu", (const char *) (hdr + 4),
                  (unsigned long long) pos, (unsigned long long) size,
                  (unsigned long long) (sz - pos));
            size = sz - pos;
            if (size < hlen) break;
        }
        char type[5];
        setType(type, hdr + 4);

        if (fourccIs(type, "ftyp")) {
            if (size <= (u64) (1u << 20)) {
                in.ftyp.resize((size_t) size);
                if (!readAt(f, pos, in.ftyp.data(), in.ftyp.size())) return false;
            } else {
                RLOGE("ftyp too large (%llu) — ignored", (unsigned long long) size);
            }
        } else if (fourccIs(type, "moov")) {
            if (size > (u64) (256u << 20)) { RLOGE("moov too large (%llu)", (unsigned long long) size); return false; }
            in.moov.resize((size_t) size);
            if (!readAt(f, pos, in.moov.data(), in.moov.size())) return false;
            in.moovHdr = hlen;
            haveMoov = true;
        } else if (fourccIs(type, "mdat")) {
            MdatRange r;
            r.payloadStart = pos + hlen;
            r.payloadLen = size - hlen;
            in.mdats.push_back(r);
            haveMdat = true;
        } else {
            in.skippedTop.push_back(std::string(type));
        }
        pos += size;
    }
    f.closeFile();
    if (!haveMoov || !haveMdat) {
        RLOGE("parse: moov=%d mdat=%d", (int) haveMoov, (int) haveMdat);
        return false;
    }
    RLOGI("input: %llu B, moov=%zu B, mdats=%zu", (unsigned long long) sz,
          in.moov.size(), in.mdats.size());
    for (size_t i = 0; i < in.mdats.size(); i++)
        RLOGI("  mdat[%zu] payload @%llu len=%llu", i,
              (unsigned long long) in.mdats[i].payloadStart,
              (unsigned long long) in.mdats[i].payloadLen);
    return true;
}

// ------------------------------------------------------------------ trak 扫描

struct TrakScan {
    size_t   start = 0, size = 0;
    char     handler[5] = {0, 0, 0, 0, 0};
    uint32_t trackId = 0;
    uint32_t timescale = 0;
    u64      duration = 0;
    uint8_t  tkhdVer = 0;
    size_t   tkhdStart = 0, tkhdSize = 0;

    // stbl 内的样本表
    size_t   stblStart = 0, stblSize = 0;
    size_t   stsdStart = 0, stsdSize = 0;
    size_t   stscStart = 0, stscPayload = 0, stscPayloadLen = 0;
    size_t   stszStart = 0, stszPayload = 0, stszPayloadLen = 0;
    size_t   stz2Start = 0, stz2Payload = 0, stz2PayloadLen = 0;
    size_t   stcoStart = 0, stcoSize = 0, stcoPayload = 0, stcoPayloadLen = 0;
    bool     stcoIs64 = false;
    uint32_t stcoCount = 0;
    bool     hasStbl = false;
};

static void scanStbl(const std::vector<uint8_t> &d, size_t stblStart, size_t stblSize,
                     TrakScan &tk) {
    tk.hasStbl = true;
    tk.stblStart = stblStart;
    tk.stblSize = stblSize;
    size_t p = stblStart + 8, end = stblStart + stblSize;
    while (p + 8 <= end) {
        MemBox b;
        if (!memBoxAt(d, p, end, b)) break;
        if (fourccIs(b.type, "stsd")) {
            tk.stsdStart = b.start; tk.stsdSize = b.size;
        } else if (fourccIs(b.type, "stsc")) {
            tk.stscStart = b.start; tk.stscPayload = b.payload; tk.stscPayloadLen = b.payloadLen;
        } else if (fourccIs(b.type, "stsz")) {
            tk.stszStart = b.start; tk.stszPayload = b.payload; tk.stszPayloadLen = b.payloadLen;
        } else if (fourccIs(b.type, "stz2")) {
            tk.stz2Start = b.start; tk.stz2Payload = b.payload; tk.stz2PayloadLen = b.payloadLen;
        } else if (fourccIs(b.type, "stco") || fourccIs(b.type, "co64")) {
            if (!tk.stcoSize) {                       // 规范上每条 trak 只有一个
                tk.stcoStart = b.start; tk.stcoSize = b.size;
                tk.stcoPayload = b.payload; tk.stcoPayloadLen = b.payloadLen;
                tk.stcoIs64 = fourccIs(b.type, "co64");
                tk.stcoCount = b.payloadLen >= 8 ? rd32(&d[b.payload + 4]) : 0;
            } else {
                RLOGE("trak has multiple stco/co64 (unexpected), ignored extra");
            }
        }
        p = b.start + b.size;
    }
}

static void scanTrak(const std::vector<uint8_t> &d, size_t trakStart, size_t trakSize,
                     TrakScan &tk) {
    tk.start = trakStart;
    tk.size = trakSize;
    size_t p = trakStart + 8, end = trakStart + trakSize;
    while (p + 8 <= end) {
        MemBox b;
        if (!memBoxAt(d, p, end, b)) break;
        if (fourccIs(b.type, "tkhd")) {
            tk.tkhdStart = b.start; tk.tkhdSize = b.size;
            if (b.payloadLen >= 24) {
                tk.tkhdVer = d[b.payload];
                tk.trackId = rd32(&d[b.payload + (tk.tkhdVer == 0 ? 12 : 20)]);
            }
        } else if (fourccIs(b.type, "mdia")) {
            size_t q = b.payload, qe = b.start + b.size;
            while (q + 8 <= qe) {
                MemBox c;
                if (!memBoxAt(d, q, qe, c)) break;
                if (fourccIs(c.type, "mdhd") && c.payloadLen >= 24) {
                    const uint8_t *pl = &d[c.payload];
                    if (pl[0] == 0) {
                        tk.timescale = rd32(pl + 12);
                        tk.duration = rd32(pl + 16);
                    } else if (c.payloadLen >= 32) {
                        tk.timescale = rd32(pl + 20);
                        tk.duration = rd64(pl + 24);
                    }
                } else if (fourccIs(c.type, "hdlr") && c.payloadLen >= 12) {
                    setType(tk.handler, &d[c.payload + 8]);
                } else if (fourccIs(c.type, "minf")) {
                    size_t r = c.payload, re = c.start + c.size;
                    while (r + 8 <= re) {
                        MemBox s;
                        if (!memBoxAt(d, r, re, s)) break;
                        if (fourccIs(s.type, "stbl")) scanStbl(d, s.start, s.size, tk);
                        r = s.start + s.size;
                    }
                }
                q = c.start + c.size;
            }
        }
        p = b.start + b.size;
    }
}

// ------------------------------------------------------------------ 样本表 / chunk 计算

struct StscEntry {
    uint32_t firstChunk = 1;
    uint32_t samplesPerChunk = 1;
    uint32_t sdi = 1;
};

struct Chunk {
    u64 src = 0;    // 输入文件里的绝对偏移（来自 stco/co64）
    u64 len = 0;    // 该 chunk 的字节数（stsc + stsz 算出）
    u64 dst = 0;    // 输出 mdat payload 内的绝对偏移（后填）
};

struct SampleTable {
    std::vector<StscEntry> stsc;
    uint32_t stszSampleSize = 0;
    uint32_t stszCount = 0;
    const uint8_t *stszTable = nullptr;   // 可变大小时指向 moov 缓冲区里的表
    // stz2（紧凑样本大小）
    int stz2FieldSize = 0;                // 4/8/16
    const uint8_t *stz2Table = nullptr;
    uint32_t stz2Count = 0;
};

static bool parseSampleTable(const std::vector<uint8_t> &d, const TrakScan &tk, SampleTable &st) {
    // ---- stsc ----
    if (tk.stscPayloadLen >= 8) {
        const uint8_t *p = &d[tk.stscPayload];
        uint32_t n = rd32(p + 4);
        if (8 + (u64) n * 12 > tk.stscPayloadLen) {
            RLOGE("stsc entries (%u) exceed payload", n);
            return false;
        }
        st.stsc.resize(n);
        for (uint32_t i = 0; i < n; i++) {
            const uint8_t *e = p + 8 + (size_t) i * 12;
            st.stsc[i].firstChunk = rd32(e);
            st.stsc[i].samplesPerChunk = rd32(e + 4);
            st.stsc[i].sdi = rd32(e + 8);
        }
    }

    // ---- stsz ----
    if (tk.stszPayloadLen >= 12) {
        const uint8_t *p = &d[tk.stszPayload];
        st.stszSampleSize = rd32(p + 4);
        st.stszCount = rd32(p + 8);
        if (st.stszSampleSize == 0) {
            u64 need = 12 + (u64) st.stszCount * 4;
            if (need > tk.stszPayloadLen) {
                RLOGE("stsz table truncated: need %llu have %zu",
                      (unsigned long long) need, tk.stszPayloadLen);
                return false;
            }
            st.stszTable = p + 12;
        }
    } else if (tk.stz2PayloadLen >= 12) {
        const uint8_t *p = &d[tk.stz2Payload];
        st.stz2FieldSize = p[7];
        st.stz2Count = rd32(p + 8);
        if (st.stz2FieldSize != 4 && st.stz2FieldSize != 8 && st.stz2FieldSize != 16) {
            RLOGE("stz2 field_size=%d unsupported", st.stz2FieldSize);
            return false;
        }
        u64 need = 12 + ((u64) st.stz2Count * st.stz2FieldSize + 7) / 8;
        if (need > tk.stz2PayloadLen) {
            RLOGE("stz2 table truncated");
            return false;
        }
        st.stz2Table = p + 12;
    } else {
        RLOGE("no stsz/stz2 in video trak");
        return false;
    }
    return true;
}

static uint32_t sampleIndexCount(const SampleTable &st) {
    return st.stszTable || st.stszSampleSize ? st.stszCount : st.stz2Count;
}

static uint32_t sampleSizeAt(const SampleTable &st, uint32_t idx) {
    if (st.stz2Table) {
        switch (st.stz2FieldSize) {
            case 4: {
                uint8_t b = st.stz2Table[idx >> 1];
                return (idx & 1) ? (uint32_t) (b & 0x0F) : (uint32_t) (b >> 4);
            }
            case 8:
                return st.stz2Table[idx];
            case 16:
                return rd16(st.stz2Table + (size_t) idx * 2);
            default:
                return 0;
        }
    }
    if (st.stszSampleSize != 0) return st.stszSampleSize;
    return rd32(st.stszTable + (size_t) idx * 4);
}

/** 按 stsc + stsz/stz2 精确算出每个 chunk 的 (源偏移, 字节数)；不假设任何单一 delta */
static bool buildChunks(const std::vector<uint8_t> &d, const TrakScan &tk,
                        std::vector<Chunk> &out) {
    SampleTable st;
    if (!parseSampleTable(d, tk, st)) return false;
    if (tk.stcoCount == 0) {
        RLOGE("video trak has no chunk offsets");
        return false;
    }
    const uint32_t nSamples = sampleIndexCount(st);
    if (nSamples == 0) {
        RLOGE("video trak has no samples");
        return false;
    }

    // stsc 缺省：全部样本在 1 个 chunk
    std::vector<StscEntry> stsc = st.stsc;
    if (stsc.empty()) {
        StscEntry e;
        e.firstChunk = 1;
        e.samplesPerChunk = nSamples;
        e.sdi = 1;
        stsc.push_back(e);
        RLOGI("stsc missing — assuming single chunk of %u samples", nSamples);
    }

    out.clear();
    out.reserve(tk.stcoCount);

    const uint8_t *offs = tk.stcoIs64 ? nullptr : &d[tk.stcoPayload + 8];
    const uint8_t *offs64 = tk.stcoIs64 ? &d[tk.stcoPayload + 8] : nullptr;

    uint32_t sampleIdx = 0;
    size_t   stscPos = 0;
    for (uint32_t c = 0; c < tk.stcoCount; c++) {
        const uint32_t chunkNo = c + 1;
        while (stscPos + 1 < stsc.size() && stsc[stscPos + 1].firstChunk <= chunkNo) stscPos++;
        uint32_t spc = stsc[stscPos].samplesPerChunk;

        if (sampleIdx + spc > nSamples) {
            RLOGE("stsc says chunk %u has %u samples but only %u left (total %u)",
                  chunkNo, spc, nSamples - sampleIdx, nSamples);
            spc = (nSamples > sampleIdx) ? (nSamples - sampleIdx) : 0;
        }
        u64 len = 0;
        for (uint32_t k = 0; k < spc; k++) len += sampleSizeAt(st, sampleIdx + k);

        Chunk ch;
        ch.src = tk.stcoIs64 ? rd64(offs64 + (size_t) c * 8) : (u64) rd32(offs + (size_t) c * 4);
        ch.len = len;
        out.push_back(ch);
        sampleIdx += spc;
    }
    if (sampleIdx != nSamples) {
        RLOGE("chunk walk covered %u of %u samples", sampleIdx, nSamples);
        return false;
    }
    return true;
}

// ------------------------------------------------------------------ WAV 解析

struct WavFmt {
    uint16_t tag = 0;          // 1=PCM 3=IEEE float（EXTENSIBLE 解析后的实际值）
    uint16_t channels = 0;
    uint32_t sampleRate = 0;
    uint16_t blockAlign = 0;
    uint16_t bits = 0;
    bool     isFloat = false;
    u64      dataOff = 0;
    u64      dataLen = 0;
    u64 frames() const { return blockAlign ? (dataLen / blockAlign) : 0; }
};

static bool wavBitsOk(uint16_t bits, bool isFloat) {
    if (isFloat) return bits == 32 || bits == 64;
    return bits == 8 || bits == 16 || bits == 24 || bits == 32;
}

/**
 * 加固的 WAV 头解析：
 *  - chunk 顺序任意（fmt 可以在 data 之后），LIST/bext/junk/fact 等前置块任意；
 *  - 奇数长度 chunk 按 RIFF 规范 skip 1 字节 padding；
 *  - WAVE_FORMAT_EXTENSIBLE(0xFFFE) 取 SubFormat GUID 前 2 字节作为真实格式；
 *  - data size 为 0xFFFFFFFF 或超过文件剩余长度时按文件剩余长度处理（>4GB / 流式写出的 WAV）。
 */
static bool parseWav(const std::string &path, WavFmt &wf) {
    RdFile f;
    if (!f.openFile(path.c_str())) { RLOGE("open wav failed: %s", path.c_str()); return false; }
    const u64 sz = f.size();
    if (sz < 12) { RLOGE("wav too small: %llu", (unsigned long long) sz); return false; }

    uint8_t h[12];
    if (!readAt(f, 0, h, 12)) return false;
    if (memcmp(h, "RIFF", 4) != 0 && memcmp(h, "RF64", 4) != 0) {
        RLOGE("wav: not RIFF/RF64");
        return false;
    }
    if (memcmp(h + 8, "WAVE", 4) != 0) {
        RLOGE("wav: not WAVE");
        return false;
    }

    bool haveFmt = false, haveData = false;
    u64 pos = 12;
    uint8_t ch[8];
    while (pos + 8 <= sz) {
        if (!readAt(f, pos, ch, 8)) break;
        const uint64_t csize = rd32le(ch + 4);
        const u64 body = pos + 8;
        const u64 avail = sz - body;
        u64 clen = csize;
        bool toEof = false;
        if (csize == 0xFFFFFFFFull || clen > avail) { clen = avail; toEof = true; }

        if (memcmp(ch, "fmt ", 4) == 0) {
            uint8_t fb[64];
            size_t take = (size_t) std::min<u64>(clen, sizeof(fb));
            memset(fb, 0, sizeof(fb));
            if (take < 16 || !readAt(f, body, fb, take)) {
                RLOGE("wav: fmt chunk too short (%zu)", take);
                return false;
            }
            uint16_t tag = rd16le(fb);
            wf.channels = rd16le(fb + 2);
            wf.sampleRate = rd32le(fb + 4);
            wf.blockAlign = rd16le(fb + 12);
            wf.bits = rd16le(fb + 14);
            if (tag == 0xFFFE && take >= 26) tag = rd16le(fb + 24);   // SubFormat
            wf.tag = tag;
            wf.isFloat = (tag == 3);
            if (tag != 1 && tag != 3) {
                RLOGE("wav: unsupported format tag 0x%04X (need PCM/IEEE float)", tag);
                return false;
            }
            if (wf.channels == 0 || wf.sampleRate == 0) {
                RLOGE("wav: bad channels/rate (%u/%u)", wf.channels, wf.sampleRate);
                return false;
            }
            if (!wavBitsOk(wf.bits, wf.isFloat)) {
                RLOGE("wav: unsupported bits=%u float=%d", wf.bits, (int) wf.isFloat);
                return false;
            }
            if (wf.blockAlign == 0) {
                wf.blockAlign = (uint16_t) (wf.channels * ((wf.bits + 7) / 8));
            }
            haveFmt = true;
        } else if (memcmp(ch, "data", 4) == 0) {
            wf.dataOff = body;
            wf.dataLen = clen;
            haveData = true;
        }
        if (toEof) break;                              // 长度未知 = 到文件末尾，后面没有块了
        pos = body + clen + (clen & 1);                // 奇数长度按 RIFF 规范补 1 字节
        if (haveFmt && haveData) break;
    }
    f.closeFile();

    if (!haveFmt || !haveData) {
        RLOGE("wav: fmt=%d data=%d", (int) haveFmt, (int) haveData);
        return false;
    }
    if (wf.dataLen < wf.blockAlign) {
        RLOGE("wav: data too short (%llu)", (unsigned long long) wf.dataLen);
        return false;
    }
    RLOGI("wav: %u Hz / %u ch / %u bit%s / %llu frames (%.3f s), dataOff=%llu",
          wf.sampleRate, wf.channels, wf.bits, wf.isFloat ? " float" : "",
          (unsigned long long) wf.frames(),
          wf.sampleRate ? (double) wf.frames() / wf.sampleRate : 0.0,
          (unsigned long long) wf.dataOff);
    return true;
}

static inline int16_t toS16(const uint8_t *p, uint16_t bits, bool isFloat) {
    if (isFloat) {
        if (bits == 32) {
            float fv;
            memcpy(&fv, p, 4);
            if (!(fv == fv)) fv = 0.0f;                        // NaN
            if (fv > 1.0f) fv = 1.0f;
            if (fv < -1.0f) fv = -1.0f;
            return (int16_t) (fv * 32767.0f + (fv >= 0 ? 0.5f : -0.5f));
        }
        if (bits == 64) {
            double dv;
            memcpy(&dv, p, 8);
            if (!(dv == dv)) dv = 0.0;
            if (dv > 1.0) dv = 1.0;
            if (dv < -1.0) dv = -1.0;
            return (int16_t) (dv * 32767.0 + (dv >= 0 ? 0.5 : -0.5));
        }
        return 0;
    }
    switch (bits) {
        case 8:  return (int16_t) (((int) p[0] - 128) << 8);      // 8-bit 是无符号
        case 16: return (int16_t) ((uint16_t) (p[0] | ((uint16_t) p[1] << 8)));
        case 24: return (int16_t) (p[1] | ((uint16_t) p[2] << 8));
        case 32: {
            int32_t v;
            memcpy(&v, p, 4);
            return (int16_t) (v >> 16);
        }
        default: return 0;
    }
}

/** 把 WAV 数据流式转成 16-bit LE interleaved 写入 out；返回写入字节数 */
static bool copyPcmAsS16le(RdFile &in, const WavFmt &wf, u64 skipFrames, u64 frames,
                           WrFile &out, std::vector<uint8_t> &buf, u64 &writtenBytes) {
    writtenBytes = 0;
    if (frames == 0) return true;
    const size_t bps = (size_t) ((wf.bits + 7) / 8);
    const size_t ch = wf.channels;
    if (wf.blockAlign != bps * ch) {
        RLOGE("wav: blockAlign(%u) != ch*bps(%zu) — using blockAlign for strides",
              wf.blockAlign, bps * ch);
    }
    in.seek(wf.dataOff + skipFrames * (u64) wf.blockAlign);

    const size_t kBlockBytes = 256 * 1024;
    if (buf.size() < kBlockBytes) buf.resize(kBlockBytes);
    size_t framesPerBlock = buf.size() / wf.blockAlign;
    if (framesPerBlock == 0) framesPerBlock = 1;

    // 16-bit LE 且 blockAlign 正常时可以直接整块写（最常见路径）
    const bool passthrough = (!wf.isFloat && wf.bits == 16 && ch > 0);

    if (passthrough) {
        u64 left = frames * (u64) wf.blockAlign;
        while (left > 0) {
            size_t n = (size_t) std::min<u64>(left, (u64) buf.size());
            if (!in.read(buf.data(), n)) return false;
            if (!out.write(buf.data(), n)) return false;
            writtenBytes += n;
            left -= n;
        }
        return true;
    }

    std::vector<uint8_t> s16(framesPerBlock * ch * 2 + 16);
    u64 leftFrames = frames;
    while (leftFrames > 0) {
        size_t nf = (size_t) std::min<u64>(leftFrames, (u64) framesPerBlock);
        size_t want = nf * (size_t) wf.blockAlign;
        if (!in.read(buf.data(), want)) return false;
        uint8_t *o = s16.data();
        const size_t nSamp = nf * ch;
        for (size_t i = 0; i < nSamp; i++) {
            int16_t s = toS16(buf.data() + i * bps, wf.bits, wf.isFloat);
            o[0] = (uint8_t) (s & 0xFF);
            o[1] = (uint8_t) ((uint16_t) s >> 8);
            o += 2;
        }
        size_t outN = nSamp * 2;
        if (!out.write(s16.data(), outN)) return false;
        writtenBytes += outN;
        leftFrames -= nf;
    }
    return true;
}

// ------------------------------------------------------------------ 音频 trak 构造

/** stsd 里的 sowt（16-bit LE PCM）采样描述 */
static void buildSowtStsd(std::vector<uint8_t> &out, const WavFmt &wf) {
    std::vector<uint8_t> sowt;
    putZeros(sowt, 6);
    putU16(sowt, 1);                                    // data_reference_index
    putU16(sowt, 0);                                    // version
    putU16(sowt, 0);                                    // revision
    putU32(sowt, 0);                                    // vendor
    putU16(sowt, wf.channels);
    putU16(sowt, 16);                                   // samplesize
    putU16(sowt, 0);                                    // compression id
    putU16(sowt, 0);                                    // packet size
    putU32(sowt, (uint32_t) wf.sampleRate << 16);       // 16.16 sample rate

    std::vector<uint8_t> stsd;
    putU32(stsd, 0);
    putU32(stsd, 1);
    emitBox(stsd, "sowt", sowt);
    emitBox(out, "stsd", stsd);
}

struct AudioTrakArgs {
    WavFmt   wf;
    u64      frames = 0;          // 输出音轨的样本帧数（已裁剪）
    uint32_t trackId = 2;
    uint32_t movieTimescale = 1000;
    u64      tkhdDuration = 0;    // movie timescale
    u64      mediaDuration = 0;   // 音频 timescale（= sampleRate）
    u64      delayMovieTs = 0;    // >0 时写 elst 空 edit（音频整体推迟）
    u64      chunkOffset = 0;
};

/** edts > elst（version 1，64 位 segment_duration / media_time），用于音频相对视频延迟 */
static void buildDelayEdts(std::vector<uint8_t> &out, u64 delayMovieTs, u64 audioDurMovieTs) {
    std::vector<uint8_t> elst;
    putU32(elst, 0x01000000);          // version=1, flags=0
    putU32(elst, 2);                   // entry_count
    putU64(elst, delayMovieTs);        // 第一段：空 edit（推迟开始）
    putU64(elst, (u64) -1);            //   media_time = -1
    putU16(elst, 1);                   //   media_rate = 1.0
    putU16(elst, 0);
    putU64(elst, audioDurMovieTs);     // 第二段：真实媒体
    putU64(elst, 0);                   //   media_time = 0
    putU16(elst, 1);
    putU16(elst, 0);

    std::vector<uint8_t> body;
    emitBox(body, "elst", elst);
    emitBox(out, "edts", body);
}

/**
 * 构造音频 trak：sowt（16-bit LE interleaved PCM），单 chunk。
 * 所有表都按 frames 精确生成，因此裁剪头部时不需要额外补 edit。
 */
static std::vector<uint8_t> buildAudioTrak(const AudioTrakArgs &a) {
    const uint32_t nFrames32 = (uint32_t) std::min<u64>(a.frames, 0xFFFFFFFFull);
    const uint32_t bytesPerFrame = (uint32_t) (a.wf.channels * 2);

    // ---- stbl ----
    std::vector<uint8_t> stbl;

    buildSowtStsd(stbl, a.wf);

    // stts：每个样本 delta=1（PCM，1 帧 = 1 个时间单位）
    {
        std::vector<uint8_t> stts;
        putU32(stts, 0);
        if (nFrames32 > 0) {
            putU32(stts, 1);
            putU32(stts, nFrames32);
            putU32(stts, 1);
        } else {
            putU32(stts, 0);
        }
        emitBox(stbl, "stts", stts);
    }
    // stsc：单 chunk 装全部样本
    {
        std::vector<uint8_t> stsc;
        putU32(stsc, 0);
        putU32(stsc, 1);
        putU32(stsc, 1);             // first_chunk
        putU32(stsc, nFrames32);     // samples_per_chunk
        putU32(stsc, 1);             // sample_description_index
        emitBox(stbl, "stsc", stsc);
    }
    // stsz：定长样本
    {
        std::vector<uint8_t> stsz;
        putU32(stsz, 0);
        putU32(stsz, bytesPerFrame);  // sample_size（channels*2）
        putU32(stsz, nFrames32);
        emitBox(stbl, "stsz", stsz);
    }
    // stco / co64：音频数据的绝对偏移
    {
        std::vector<uint8_t> sto;
        putU32(sto, 0);
        putU32(sto, 1);
        if (a.chunkOffset > 0xFFFFFFFEull) {
            putU64(sto, a.chunkOffset);
            emitBox(stbl, "co64", sto);
        } else {
            putU32(sto, (uint32_t) a.chunkOffset);
            emitBox(stbl, "stco", sto);
        }
    }

    // 包成 stbl
    std::vector<uint8_t> stblBox;
    emitBox(stblBox, "stbl", stbl);

    // ---- dinf > dref > url ----
    std::vector<uint8_t> dinf;
    {
        std::vector<uint8_t> url;
        putU32(url, 1);              // flags=1 self-contained
        std::vector<uint8_t> dref;
        putU32(dref, 0);
        putU32(dref, 1);
        emitBox(dref, "url ", url);
        emitBox(dinf, "dref", dref);
    }

    // ---- minf ----
    std::vector<uint8_t> minf;
    {
        std::vector<uint8_t> smhd;
        putU32(smhd, 0);
        putU16(smhd, 0);            // balance
        putU16(smhd, 0);
        emitBox(minf, "smhd", smhd);
        putRaw(minf, dinf.data(), dinf.size());
        putRaw(minf, stblBox.data(), stblBox.size());
    }
    std::vector<uint8_t> minfBox;
    emitBox(minfBox, "minf", minf);

    // ---- mdia ----
    std::vector<uint8_t> mdia;
    {
        std::vector<uint8_t> mdhd;
        putU32(mdhd, 0);            // v0
        putU32(mdhd, 0);
        putU32(mdhd, 0);
        putU32(mdhd, a.wf.sampleRate);
        putU32(mdhd, (uint32_t) std::min<u64>(a.mediaDuration, 0xFFFFFFFFull));
        putU16(mdhd, 0x55C4);       // language "und"
        putU16(mdhd, 0);
        emitBox(mdia, "mdhd", mdhd);

        std::vector<uint8_t> hdlr;
        putU32(hdlr, 0);
        putU32(hdlr, 0);
        putFourcc(hdlr, "soun");
        putZeros(hdlr, 12);
        putRaw(hdlr, "SoundHandler", 13);
        emitBox(mdia, "hdlr", hdlr);

        putRaw(mdia, minfBox.data(), minfBox.size());
    }
    std::vector<uint8_t> mdiaBox;
    emitBox(mdiaBox, "mdia", mdia);

    // ---- tkhd ----
    std::vector<uint8_t> trak;
    {
        std::vector<uint8_t> tkhd;
        putU32(tkhd, 0x00000007);   // v0, flags=7（enabled|in movie|in preview）
        putU32(tkhd, 0);
        putU32(tkhd, 0);
        putU32(tkhd, a.trackId);
        putU32(tkhd, 0);
        putU32(tkhd, (uint32_t) std::min<u64>(a.tkhdDuration, 0xFFFFFFFFull));
        putU32(tkhd, 0);
        putU32(tkhd, 0);
        putU16(tkhd, 0);            // layer
        putU16(tkhd, 1);            // alternate group
        putU16(tkhd, 0x0100);       // volume 1.0
        putU16(tkhd, 0);
        const uint32_t unity[9] = {0x00010000, 0, 0, 0, 0x00010000, 0, 0, 0, 0x40000000};
        for (int i = 0; i < 9; i++) putU32(tkhd, unity[i]);
        putU32(tkhd, 0);            // width
        putU32(tkhd, 0);            // height
        emitBox(trak, "tkhd", tkhd);

        if (a.delayMovieTs > 0) {
            std::vector<uint8_t> edts;
            buildDelayEdts(edts, a.delayMovieTs,
                           a.tkhdDuration > a.delayMovieTs ? a.tkhdDuration - a.delayMovieTs : 0);
            putRaw(trak, edts.data(), edts.size());
        }
        putRaw(trak, mdiaBox.data(), mdiaBox.size());
    }

    std::vector<uint8_t> out;
    emitBox(out, "trak", trak);
    return out;
}

// ------------------------------------------------------------------ 视频 trak 重写（只改 stco/co64）

/** 输出一个（可能已升级为 co64 的）chunk offset 表 */
static void emitOffsetTable(const std::vector<uint8_t> &d, const TrakScan &tk,
                            const std::vector<Chunk> &chunks, std::vector<uint8_t> &out) {
    bool need64 = tk.stcoIs64;
    for (size_t i = 0; i < chunks.size() && !need64; i++) {
        if (chunks[i].dst > 0xFFFFFFFEull) need64 = true;
    }
    std::vector<uint8_t> pl;
    putU32(pl, 0);
    putU32(pl, (uint32_t) chunks.size());
    for (size_t i = 0; i < chunks.size(); i++) {
        if (need64) putU64(pl, chunks[i].dst);
        else        putU32(pl, (uint32_t) chunks[i].dst);
    }
    if (need64 && !tk.stcoIs64)
        RLOGI("stco -> co64 upgrade (new offset > 4GB)");
    emitBox(out, need64 ? "co64" : "stco", pl);
    (void) d;
}

/** stbl：只替换 stco/co64，其他 box（stsd/stts/ctts/stss/sdtp/saiz/saio/stsc/stsz...）原样透传 */
static std::vector<uint8_t> rewriteStbl(const std::vector<uint8_t> &d, const TrakScan &tk,
                                        const std::vector<Chunk> &chunks) {
    std::vector<uint8_t> pl;
    size_t pos = tk.stblStart + 8;
    const size_t end = tk.stblStart + tk.stblSize;
    while (pos + 8 <= end) {
        MemBox b;
        if (!memBoxAt(d, pos, end, b)) break;
        if (fourccIs(b.type, "stco") || fourccIs(b.type, "co64")) {
            emitOffsetTable(d, tk, chunks, pl);
        } else {
            putRaw(pl, &d[b.start], b.size);
        }
        pos = b.start + b.size;
    }
    std::vector<uint8_t> out;
    emitBox(out, "stbl", pl);
    return out;
}

/** minf：替换 stbl，其余（vmhd/smhd/dinf/hdlr...）原样 */
static std::vector<uint8_t> rewriteMinf(const std::vector<uint8_t> &d, size_t minfStart,
                                        size_t minfSize, const TrakScan &tk,
                                        const std::vector<Chunk> &chunks) {
    std::vector<uint8_t> pl;
    size_t pos = minfStart + 8;
    const size_t end = minfStart + minfSize;
    while (pos + 8 <= end) {
        MemBox b;
        if (!memBoxAt(d, pos, end, b)) break;
        if (fourccIs(b.type, "stbl")) {
            std::vector<uint8_t> stbl = rewriteStbl(d, tk, chunks);
            putRaw(pl, stbl.data(), stbl.size());
        } else {
            putRaw(pl, &d[b.start], b.size);
        }
        pos = b.start + b.size;
    }
    std::vector<uint8_t> out;
    emitBox(out, "minf", pl);
    return out;
}

/** mdia：替换 minf，其余（mdhd/hdlr/elng...）原样 */
static std::vector<uint8_t> rewriteMdia(const std::vector<uint8_t> &d, size_t mdiaStart,
                                        size_t mdiaSize, const TrakScan &tk,
                                        const std::vector<Chunk> &chunks) {
    std::vector<uint8_t> pl;
    size_t pos = mdiaStart + 8;
    const size_t end = mdiaStart + mdiaSize;
    while (pos + 8 <= end) {
        MemBox b;
        if (!memBoxAt(d, pos, end, b)) break;
        if (fourccIs(b.type, "minf")) {
            std::vector<uint8_t> minf = rewriteMinf(d, b.start, b.size, tk, chunks);
            putRaw(pl, minf.data(), minf.size());
        } else {
            putRaw(pl, &d[b.start], b.size);
        }
        pos = b.start + b.size;
    }
    std::vector<uint8_t> out;
    emitBox(out, "mdia", pl);
    return out;
}

/** 重写视频 trak：tkhd/edts/tref/udta 等原样，mdia 内只改 stco/co64 */
static std::vector<uint8_t> rewriteVideoTrak(const std::vector<uint8_t> &d, const TrakScan &tk,
                                             const std::vector<Chunk> &chunks) {
    std::vector<uint8_t> body;
    size_t pos = tk.start + 8;
    const size_t end = tk.start + tk.size;
    while (pos + 8 <= end) {
        MemBox b;
        if (!memBoxAt(d, pos, end, b)) break;
        if (fourccIs(b.type, "mdia")) {
            std::vector<uint8_t> mdia = rewriteMdia(d, b.start, b.size, tk, chunks);
            putRaw(body, mdia.data(), mdia.size());
        } else {
            putRaw(body, &d[b.start], b.size);
        }
        pos = b.start + b.size;
    }
    std::vector<uint8_t> out;
    emitBox(out, "trak", body);
    return out;
}

/** mvhd 只改 duration，timescale/matrix/next_track_id 原样 */
static std::vector<uint8_t> rewriteMvhd(const std::vector<uint8_t> &d, size_t start, size_t size,
                                        u64 newDuration) {
    std::vector<uint8_t> pl(&d[start + 8], &d[start + size]);
    if (pl.size() >= 20 && pl[0] == 0) {
        uint32_t v = (uint32_t) std::min<u64>(newDuration, 0xFFFFFFFFull);
        pl[16] = (uint8_t) (v >> 24); pl[17] = (uint8_t) (v >> 16);
        pl[18] = (uint8_t) (v >> 8);  pl[19] = (uint8_t) v;
    } else if (pl.size() >= 32 && pl[0] == 1) {
        for (int i = 0; i < 8; i++) pl[24 + i] = (uint8_t) (newDuration >> (56 - 8 * i));
    }
    std::vector<uint8_t> out;
    emitBox(out, "mvhd", pl);
    return out;
}

// ------------------------------------------------------------------ 主流程

/** 默认 ftyp（输入没有 ftyp 时用） */
static std::vector<uint8_t> defaultFtyp() {
    std::vector<uint8_t> pl;
    putFourcc(pl, "isom");
    putU32(pl, 0x200);
    putFourcc(pl, "isom");
    putFourcc(pl, "iso2");
    putFourcc(pl, "avc1");
    putFourcc(pl, "mp41");
    std::vector<uint8_t> out;
    emitBox(out, "ftyp", pl);
    return out;
}

/**
 * 核心：把 videoPath 的第一条视频 trak + wavPath 的 PCM 合成 outPath。
 * @param audioOffsetUs >0：音频首样本相对视频延迟该微秒数（写 edts/elst 空 edit 实现）；
 *                       <0：裁掉音频开头 |audioOffsetUs| 微秒的样本。
 * @return 0 成功；-1 参数；-2 解析；-3 读写；-4 WAV/音频解析
 */
static int remuxCore(const std::string &videoPath, const std::string &wavPath,
                     const std::string &outPath, i64 audioOffsetUs) {
    if (videoPath.empty() || wavPath.empty() || outPath.empty()) return -1;

    // ---- 1. 扫描输入（只读 box 头 + moov）----
    InputScan in;
    if (!scanTopLevel(videoPath, in)) return -2;
    const std::vector<uint8_t> &moov = in.moov;
    const size_t moovEnd = moov.size();

    // ---- 2. moov 顶层：mvhd + 全部 trak ----
    std::vector<TrakScan> traks;
    size_t mvhdStart = 0, mvhdSize = 0;
    uint32_t movieTimescale = 1000;
    u64 movieDuration = 0;
    {
        size_t pos = in.moovHdr;
        while (pos + 8 <= moovEnd) {
            MemBox b;
            if (!memBoxAt(moov, pos, moovEnd, b)) break;
            if (fourccIs(b.type, "trak")) {
                TrakScan tk;
                scanTrak(moov, b.start, b.size, tk);
                traks.push_back(tk);
            } else if (fourccIs(b.type, "mvhd") && b.payloadLen >= 20) {
                mvhdStart = b.start;
                mvhdSize = b.size;
                const uint8_t *pl = &moov[b.payload];
                if (pl[0] == 0) {
                    movieTimescale = rd32(pl + 12);
                    movieDuration = rd32(pl + 16);
                } else if (b.payloadLen >= 32) {
                    movieTimescale = rd32(pl + 20);
                    movieDuration = rd64(pl + 24);
                }
            } else if (fourccIs(b.type, "mvex")) {
                RLOGE("input is fragmented MP4 (mvex) — unsupported");
                return -2;
            }
            pos = b.start + b.size;
        }
    }
    if (movieTimescale == 0) movieTimescale = 1000;
    if (traks.empty()) { RLOGE("no trak in moov"); return -2; }

    // 选第一条 hdlr=vide 且带 chunk offset 的 trak
    int vIdx = -1;
    for (size_t i = 0; i < traks.size(); i++) {
        if (fourccIs(traks[i].handler, "vide") && traks[i].stcoCount > 0) { vIdx = (int) i; break; }
    }
    if (vIdx < 0) {
        RLOGE("no video trak with chunk offsets (trak count=%zu)", traks.size());
        return -2;
    }
    TrakScan &vt = traks[(size_t) vIdx];
    if (vt.timescale == 0) { RLOGE("video mdhd timescale == 0"); return -2; }
    RLOGI("video trak #%d: trackId=%u timescale=%u dur=%llu chunks=%u stco=%s",
          vIdx, vt.trackId, vt.timescale, (unsigned long long) vt.duration,
          vt.stcoCount, vt.stcoIs64 ? "co64" : "stco");

    // 被丢弃的 trak 数（相机自带音轨等）
    int dropped = 0;
    uint32_t maxTrackId = 0;
    for (size_t i = 0; i < traks.size(); i++) {
        if ((int) i != vIdx) dropped++;
        if (traks[i].trackId > maxTrackId) maxTrackId = traks[i].trackId;
    }
    if (dropped > 0) RLOGI("dropped %d non-primary trak(s)", dropped);

    // ---- 3. chunk 表（stsc + stsz 精确算长）----
    std::vector<Chunk> chunks;
    if (!buildChunks(moov, vt, chunks)) return -2;
    {
        u64 total = 0;
        for (size_t i = 0; i < chunks.size(); i++) total += chunks[i].len;
        RLOGI("chunks=%zu total sample bytes=%llu", chunks.size(),
              (unsigned long long) total);
    }

    // ---- 4. WAV ----
    WavFmt wf;
    if (!parseWav(wavPath, wf)) return -4;
    const u64 wavFrames = wf.frames();
    u64 trimFrames = 0;
    u64 delayMovieTs = 0;
    if (audioOffsetUs < 0) {
        long double us = (long double) (-audioOffsetUs);
        long double f = us * (long double) wf.sampleRate / 1000000.0L;
        trimFrames = (u64) f;
        if (trimFrames > wavFrames) trimFrames = wavFrames;
        RLOGI("audio offset %lld us -> trim %llu frames from head",
              (long long) audioOffsetUs, (unsigned long long) trimFrames);
    } else if (audioOffsetUs > 0) {
        delayMovieTs = (u64) ((long double) audioOffsetUs *
                              (long double) movieTimescale / 1000000.0L + 0.5L);
        RLOGI("audio offset %lld us -> elst empty edit %llu (movie ts %u)",
              (long long) audioOffsetUs, (unsigned long long) delayMovieTs, movieTimescale);
    }
    const u64 outFrames = wavFrames - trimFrames;
    if (outFrames == 0) { RLOGE("no audio frames after trim"); return -4; }
    const u64 audioBytes = outFrames * (u64) wf.channels * 2;

    // ---- 5. 输出布局 ----
    std::vector<uint8_t> ftyp = in.ftyp.empty() ? defaultFtyp() : in.ftyp;
    const u64 ftypLen = (u64) ftyp.size();
    const u64 mdatHdrLen = 16;                       // size=1 + 'mdat' + largesize(8)
    const u64 dataStart = ftypLen + mdatHdrLen;      // 新 mdat payload 绝对起点
    u64 videoBytes = 0;
    for (size_t i = 0; i < chunks.size(); i++) {
        chunks[i].dst = dataStart + videoBytes;      // 每个 chunk 自己算，不用单一 delta
        videoBytes += chunks[i].len;
    }
    const u64 audioChunkOffset = dataStart + videoBytes;
    const u64 mdatTotal = mdatHdrLen + videoBytes + audioBytes;

    // 校验：源 chunk 必须落在某个 mdat payload 里（只告警，不阻断）
    {
        size_t outside = 0;
        for (size_t i = 0; i < chunks.size(); i++) {
            bool inRange = false;
            for (size_t k = 0; k < in.mdats.size() && !inRange; k++) {
                const MdatRange &r = in.mdats[k];
                if (chunks[i].len == 0) { inRange = true; break; }
                if (chunks[i].src >= r.payloadStart &&
                    chunks[i].src + chunks[i].len <= r.payloadStart + r.payloadLen) inRange = true;
            }
            if (!inRange) outside++;
        }
        if (outside) RLOGE("%zu chunk(s) outside any mdat payload (input unusual)", outside);
    }

    // ---- 6. 时长 ----
    const u64 audioDurMedia = outFrames;             // 音频 timescale = sampleRate
    const u64 audioDurMovie = (u64) ((long double) outFrames *
                                     (long double) movieTimescale /
                                     (long double) wf.sampleRate + 0.5L);
    const u64 tkhdDur = delayMovieTs + audioDurMovie;
    const u64 videoDurMovie = (u64) ((long double) vt.duration *
                                     (long double) movieTimescale /
                                     (long double) vt.timescale + 0.5L);
    const u64 newMovieDur = std::max<u64>(std::max<u64>(movieDuration, videoDurMovie), tkhdDur);

    // ---- 7. 重建 moov ----
    std::vector<uint8_t> moovBody;
    {
        size_t pos = in.moovHdr;
        int ordinal = 0;
        while (pos + 8 <= moovEnd) {
            MemBox b;
            if (!memBoxAt(moov, pos, moovEnd, b)) break;
            if (fourccIs(b.type, "mvhd") && mvhdSize) {
                std::vector<uint8_t> mv = rewriteMvhd(moov, mvhdStart, mvhdSize, newMovieDur);
                putRaw(moovBody, mv.data(), mv.size());
            } else if (fourccIs(b.type, "trak")) {
                if (ordinal == vIdx) {
                    std::vector<uint8_t> tk = rewriteVideoTrak(moov, vt, chunks);
                    putRaw(moovBody, tk.data(), tk.size());
                }
                // 其余 trak 丢弃（相机自带音轨正是要被替换的那条）
                ordinal++;
            } else {
                putRaw(moovBody, &moov[b.start], b.size);   // udta / meta / iods / free ...
            }
            pos = b.start + b.size;
        }

        // 追加新音频 trak
        AudioTrakArgs aa;
        aa.wf = wf;
        aa.frames = outFrames;
        aa.trackId = maxTrackId + 1;
        aa.movieTimescale = movieTimescale;
        aa.tkhdDuration = tkhdDur;
        aa.mediaDuration = audioDurMedia;
        aa.delayMovieTs = delayMovieTs;
        aa.chunkOffset = audioChunkOffset;
        std::vector<uint8_t> atrak = buildAudioTrak(aa);
        putRaw(moovBody, atrak.data(), atrak.size());
    }
    std::vector<uint8_t> moovOut;
    emitBox(moovOut, "moov", moovBody);

    // ---- 8. 写输出 ----
    RdFile fin;
    if (!fin.openFile(videoPath.c_str())) { RLOGE("reopen video failed"); return -3; }
    WrFile fout;
    if (!fout.create(outPath.c_str())) {
        RLOGE("create out failed: %s", outPath.c_str());
        return -3;
    }

    bool ok = true;
    std::vector<uint8_t> buf(1u << 20);

    if (ok) ok = fout.write(ftyp.data(), ftyp.size());
    if (ok) {
        uint8_t h[16];
        h[0] = 0; h[1] = 0; h[2] = 0; h[3] = 1;      // size == 1 → largesize
        memcpy(h + 4, "mdat", 4);
        for (int i = 0; i < 8; i++) h[8 + i] = (uint8_t) (mdatTotal >> (56 - 8 * i));
        ok = fout.write(h, 16);
    }

    // 视频：把源偏移连续的 chunk 合并成一次连续拷贝，减少 seek/read 次数
    if (ok) {
        size_t i = 0;
        while (i < chunks.size()) {
            u64 runStart = chunks[i].src;
            u64 runLen = chunks[i].len;
            size_t j = i + 1;
            while (j < chunks.size() && chunks[j].len > 0 && chunks[j].src == runStart + runLen) {
                runLen += chunks[j].len;
                j++;
            }
            if (!copyRange(fin, runStart, runLen, fout, buf)) {
                RLOGE("copy video chunk run failed (src=%llu len=%llu)",
                      (unsigned long long) runStart, (unsigned long long) runLen);
                ok = false;
                break;
            }
            i = j;
        }
    }
    fin.closeFile();

    // 音频 PCM（流式转换 → 16-bit LE）
    if (ok) {
        RdFile fwin;
        if (!fwin.openFile(wavPath.c_str())) {
            RLOGE("reopen wav failed");
            ok = false;
        } else {
            u64 written = 0;
            if (!copyPcmAsS16le(fwin, wf, trimFrames, outFrames, fout, buf, written)) {
                RLOGE("copy pcm failed");
                ok = false;
            } else if (written != audioBytes) {
                RLOGE("pcm size mismatch: wrote %llu expected %llu",
                      (unsigned long long) written, (unsigned long long) audioBytes);
                ok = false;
            }
            fwin.closeFile();
        }
    }

    if (ok) ok = fout.write(moovOut.data(), moovOut.size());
    const u64 totalWritten = fout.written();
    if (!fout.finish()) ok = false;

    if (!ok) {
        RLOGE("write failed: %s", outPath.c_str());
        remove(outPath.c_str());
        return -3;
    }
    (void) totalWritten;

    RLOGI("remux OK -> %s  ftyp=%llu mdat=%llu (video=%llu audio=%llu) moov=%zu "
          "chunks=%zu frames=%llu dur(movie)=%llu",
          outPath.c_str(), (unsigned long long) ftypLen, (unsigned long long) mdatTotal,
          (unsigned long long) videoBytes, (unsigned long long) audioBytes,
          moovOut.size(), chunks.size(), (unsigned long long) outFrames,
          (unsigned long long) newMovieDur);
    return 0;
}

} // namespace

// ------------------------------------------------------------------ JNI 入口（仅 Android）

#if defined(__ANDROID__)
extern "C" {

/**
 * 把 videoMp4 与 wavPath（USB 直读 PCM）合成单文件 MP4。等价于 audioOffsetUs = 0。
 * @return 0 成功；-1 参数/-2 解析/-3 读写/-4 WAV 解析
 */
JNIEXPORT jint JNICALL
Java_io_uac_core_UacMp4Remux_nativeRemux(JNIEnv *env, jclass, jstring videoMp4, jstring wavPath,
                                        jstring outMp4) {
    if (!videoMp4 || !wavPath || !outMp4) return -1;
    const char *cV = env->GetStringUTFChars(videoMp4, nullptr);
    const char *cW = env->GetStringUTFChars(wavPath, nullptr);
    const char *cO = env->GetStringUTFChars(outMp4, nullptr);
    std::string sV = cV ? cV : "";
    std::string sW = cW ? cW : "";
    std::string sO = cO ? cO : "";
    if (cV) env->ReleaseStringUTFChars(videoMp4, cV);
    if (cW) env->ReleaseStringUTFChars(wavPath, cW);
    if (cO) env->ReleaseStringUTFChars(outMp4, cO);
    return (jint) remuxCore(sV, sW, sO, 0);
}

/**
 * 带音频时间轴偏移的版本。
 * @param audioOffsetUs >0 音频相对视频延迟该微秒数（edts/elst 空 edit）；<0 裁掉音频开头相应时长
 * @return 同 nativeRemux
 */
JNIEXPORT jint JNICALL
Java_io_uac_core_UacMp4Remux_nativeRemuxEx(JNIEnv *env, jclass, jstring videoMp4, jstring wavPath,
                                          jstring outMp4, jlong audioOffsetUs) {
    if (!videoMp4 || !wavPath || !outMp4) return -1;
    const char *cV = env->GetStringUTFChars(videoMp4, nullptr);
    const char *cW = env->GetStringUTFChars(wavPath, nullptr);
    const char *cO = env->GetStringUTFChars(outMp4, nullptr);
    std::string sV = cV ? cV : "";
    std::string sW = cW ? cW : "";
    std::string sO = cO ? cO : "";
    if (cV) env->ReleaseStringUTFChars(videoMp4, cV);
    if (cW) env->ReleaseStringUTFChars(wavPath, cW);
    if (cO) env->ReleaseStringUTFChars(outMp4, cO);
    return (jint) remuxCore(sV, sW, sO, (i64) audioOffsetUs);
}

} // extern "C"
#endif // __ANDROID__

// ------------------------------------------------------------------ 主机 CLI

#ifdef UAC_REMUX_CLI
int main(int argc, char **argv) {
    if (argc < 4) {
        fprintf(stderr,
                "usage: %s <video.mp4> <in.wav> <out.mp4> [audioOffsetUs]\n"
                "  audioOffsetUs > 0 : 音频相对视频延迟该微秒数（elst 空 edit）\n"
                "  audioOffsetUs < 0 : 裁掉音频开头 |audioOffsetUs| 微秒\n",
                argv[0]);
        return 2;
    }
    i64 off = 0;
    if (argc >= 5) off = (i64) strtoll(argv[4], nullptr, 10);
    const int rc = remuxCore(argv[1], argv[2], argv[3], off);
    fprintf(stderr, "remux result: %d\n", rc);
    return rc == 0 ? 0 : 1;
}
#endif

