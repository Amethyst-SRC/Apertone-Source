// usb_audio.cpp — Open Camera USB 音频旁路驱动（UAC1/UAC2 用户态直读）
//
// 数据路径：
//   Java: UsbManager.openDevice() → UsbDeviceConnection.getFileDescriptor()
//   JNI : libusb_wrap_sys_device(ctx, fd, &hdl)      ← 复用 Android 已授权的 usbfs fd
//   Native: 自解析 UAC 描述符 → SET_CUR 采样率 → claim + alt setting
//           → isochronous IN × 12 URB 常驻环 → 位深/声道规整 → 环形缓冲（16-bit LE 交错）
//   Java: nativeReadBlocking() 拉 PCM → MediaCodec AAC → MediaMuxer
//
// 完全不经过 AudioFlinger / audioserver / USB Audio HAL / snd-usb-audio。
// 端点上的字节就是设备 DMA 上来的原始 PCM，采样率由设备时钟域决定。
//
// 与原始 Audio_Drive 实现（Audio_Drive/app/cpp/native-lib.cpp）的差异：
//   1) 输出统一规整为 16-bit signed little-endian 交错 PCM（AAC 编码器契约），
//      24-in-24 / 24-in-32 / 32-bit 按 MSB 对齐截断到 16-bit。
//   2) 高声道（>2）降混到 2ch，低位深原样透传。
//   3) 环形缓冲按“整帧”推进，读端永远拿到 channel*2 对齐的数据。
//   4) 新增阻塞读（条件变量 + 超时），Java 侧不再忙轮询。
//   5) 非 AAC 支持的采样率（如 96000）由 Java 侧负责重采样，native 只报真实速率。

#include <jni.h>
#include <android/log.h>

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cstdint>
#include <cmath>
#include <string>
#include <vector>
#include <mutex>
#include <condition_variable>
#include <thread>
#include <chrono>
#include <atomic>
#include <algorithm>

#include <libusb.h>

#define TAG "UsbAudioNative"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN,  TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

// ==================================================================
// UAC 常量
// ==================================================================
constexpr uint8_t CS_AC_HEADER          = 0x01;
constexpr uint8_t CS_AC_INPUT_TERMINAL  = 0x02;
constexpr uint8_t CS_AC_OUTPUT_TERMINAL = 0x03;
constexpr uint8_t CS_AC_CLOCK_SOURCE    = 0x0A;
constexpr uint8_t CS_AC_CLOCK_SELECTOR  = 0x0B;

constexpr uint8_t CS_AS_GENERAL         = 0x01;
constexpr uint8_t CS_AS_FORMAT_TYPE     = 0x02;

constexpr uint8_t UAC_REQUEST_SET_CUR   = 0x01;
constexpr uint8_t UAC_REQUEST_GET_CUR   = 0x81;

// ==================================================================
// 状态
// ==================================================================
libusb_context       *g_ctx = nullptr;
libusb_device_handle *g_hdl = nullptr;

struct FormatInfo {
    int  channels = 0;
    int  subframe = 0;   // 每样本字节数 1..4
    int  bits     = 0;   // bBitResolution
    bool valid    = false;
};

struct AltInfo {
    int        iface    = -1;
    int        alt      = 0;
    int        ep       = -1;
    int        pktRaw   = 0;
    int        pkt      = 0;      // 已按 HS mult 展开的每包字节
    int        interval = 1;
    FormatInfo fmt;
    int        termLink = -1;
    int        clockId  = -1;
    int        uac      = 1;
};

std::vector<AltInfo> g_alts;
struct TerminalInfo { int id; int type; int clockId; };
std::vector<TerminalInfo> g_terms;
std::vector<int>          g_clocks;
std::vector<int>          g_clockSel;
int  g_acIface    = -1;
int  g_uacVersion = 1;
int  g_vid = 0, g_pid = 0;
int  g_busSpeed = 0;              // libusb_speed: 1=FS 2=LS 3=HS 4=SS
char g_product[160] = {0};
std::string g_descDump;

struct Chosen {
    int  iface = -1, alt = -1, ep = -1;
    int  pkt = 0, interval = 1;
    int  channels = 0, subframe = 0, bits = 0;
    int  uac = 1, clockId = -1, termLink = -1;
    int  rate = 48000;
    int  bytesPerSecIn = 0;    // 设备侧每声道字节数 × 声道 × 速率
    int  outChannels = 0;      // 输出（降混后）声道数，1 或 2
    int  outBytesPerSec = 0;   // 输出 16-bit 下的字节率
    int  frameBytesIn = 0;     // 设备侧一帧字节数
    int  frameBytesOut = 0;    // 输出一帧字节数
    std::string why;
};
Chosen g_chosen;

// ---- 环形缓冲（只存规整后的 16-bit LE 数据，按整帧推进） ----
std::mutex              g_lock;
std::condition_variable g_cv;
std::vector<uint8_t>    g_ring;
size_t                  g_w = 0, g_r = 0;
std::atomic<bool>       g_running{false};
std::atomic<bool>       g_eventRun{false};
std::atomic<int>        g_inflight{0};
std::atomic<uint64_t>   g_bytesIn{0};      // 设备侧原始字节
std::atomic<uint64_t>   g_bytesOut{0};     // 输出（16-bit）字节
std::atomic<uint64_t>   g_framesOut{0};    // 输出帧数
std::atomic<uint64_t>   g_dropped{0};      // 环形缓冲丢弃的字节
std::atomic<uint64_t>   g_packetsOk{0};
std::atomic<uint64_t>   g_packetsErr{0};
std::thread             g_evtThread;
std::vector<libusb_transfer*> g_transfers;

int           g_pktsPerUrb = 8;
constexpr int URB_COUNT    = 12;
constexpr int EVT_TIMEOUT_MS = 2;

// 规整用的中间缓冲（只在 iso 回调线程使用，避免每包 malloc）
std::vector<uint8_t> g_convBuf;

// ==================================================================
// 描述符解析
// ==================================================================
struct Cursor {
    const uint8_t *p;
    int            len;
    int            pos = 0;
    bool next(uint8_t &dlen, uint8_t &dtype) {
        if (pos + 2 > len) return false;
        dlen = p[pos];
        dtype = p[pos + 1];
        if (dlen < 2 || pos + dlen > len) return false;
        return true;
    }
    void advance(uint8_t dlen) { pos += dlen; }
    const uint8_t *at() const { return p + pos; }
};

static inline bool csIf(const uint8_t *x) { return x[1] == 0x24; }

static int parseFormatType(const uint8_t *x, int dlen, int uac, FormatInfo &out) {
    if (dlen < 7) return -1;
    if (!csIf(x) || x[2] != CS_AS_FORMAT_TYPE) return -2;
    if (x[3] != 0x01) return -3;                 // FORMAT_TYPE_I = PCM
    if (uac >= 2) {
        if (dlen < 11) return -4;
        out.channels = x[8];
        out.subframe = x[9];
        out.bits     = x[10];
    } else {
        out.channels = x[4];
        out.subframe = x[5];
        out.bits     = x[6];
    }
    out.valid = (out.channels > 0 && out.channels <= 32 &&
                 out.subframe >= 1 && out.subframe <= 4 &&
                 out.bits > 0 && out.bits <= 32);
    return out.valid ? 0 : -5;
}

static void parseAcInterface(const libusb_interface_descriptor *id, int &uacOut) {
    Cursor c{(const uint8_t *) id->extra, id->extra_length};
    uint8_t dl, dt;
    while (c.next(dl, dt)) {
        const uint8_t *x = c.at();
        if (csIf(x)) {
            uint8_t sub = x[2];
            if (sub == CS_AC_HEADER && dl >= 5) {
                int bcd = x[3] | (x[4] << 8);
                uacOut = (bcd >= 0x0200) ? 2 : 1;
                LOGI("AC_HEADER bcdADC=0x%04x → UAC%d", bcd, uacOut);
            } else if (sub == CS_AC_INPUT_TERMINAL && dl >= 7) {
                int clockId = (uacOut >= 2 && dl >= 8) ? x[7] : -1;
                g_terms.push_back(TerminalInfo{x[3], x[4] | (x[5] << 8), clockId});
                LOGI("INPUT_TERMINAL id=%d type=0x%04x clock=%d",
                     x[3], x[4] | (x[5] << 8), clockId);
            } else if (sub == CS_AC_OUTPUT_TERMINAL && dl >= 7) {
                int clockId = (uacOut >= 2 && dl >= 8) ? x[7] : -1;
                g_terms.push_back(TerminalInfo{x[3], x[4] | (x[5] << 8), clockId});
            } else if (sub == CS_AC_CLOCK_SOURCE && dl >= 4) {
                g_clocks.push_back(x[3]);
                LOGI("CLOCK_SOURCE id=%d", x[3]);
            } else if (sub == CS_AC_CLOCK_SELECTOR && dl >= 4) {
                g_clockSel.push_back(x[3]);
                LOGI("CLOCK_SELECTOR id=%d", x[3]);
            }
        }
        c.advance(dl);
    }
}

static void parseAsInterface(const libusb_interface_descriptor *id, int uacHint) {
    int termLink = -1;
    FormatInfo fmt;

    Cursor c{(const uint8_t *) id->extra, id->extra_length};
    uint8_t dl, dt;
    while (c.next(dl, dt)) {
        const uint8_t *x = c.at();
        if (!csIf(x)) { c.advance(dl); continue; }
        uint8_t sub = x[2];
        if (sub == CS_AS_GENERAL && dl >= 4) {
            termLink = x[3];
        } else if (sub == CS_AS_FORMAT_TYPE) {
            FormatInfo f;
            if (parseFormatType(x, dl, uacHint, f) == 0) fmt = f;
        }
        c.advance(dl);
    }

    for (int e = 0; e < id->bNumEndpoints; e++) {
        const libusb_endpoint_descriptor *ep = &id->endpoint[e];
        if ((ep->bEndpointAddress & 0x80) == 0) continue;     // IN
        if ((ep->bmAttributes & 0x03) != 0x01) continue;      // isochronous
        if ((ep->bmAttributes & 0x30) != 0) continue;         // 跳过 feedback

        AltInfo a;
        a.iface    = id->bInterfaceNumber;
        a.alt      = id->bAlternateSetting;
        a.ep       = ep->bEndpointAddress;
        a.interval = ep->bInterval ? ep->bInterval : 1;
        a.pktRaw   = ep->wMaxPacketSize;
        a.pkt      = (ep->wMaxPacketSize & 0x7FF) * (1 + ((ep->wMaxPacketSize >> 11) & 0x03));
        a.fmt      = fmt;
        a.termLink = termLink;
        a.uac      = uacHint;
        g_alts.push_back(a);
        LOGI("AS IN iface=%d alt=%d ep=0x%02x pkt=%d ch=%d sf=%d bits=%d",
             a.iface, a.alt, a.ep, a.pkt, a.fmt.channels, a.fmt.subframe, a.fmt.bits);
    }
}

static void parseAll() {
    g_alts.clear(); g_terms.clear(); g_clocks.clear(); g_clockSel.clear();
    g_descDump.clear();
    g_uacVersion = 1;
    g_acIface = -1;

    libusb_device *dev = libusb_get_device(g_hdl);
    libusb_device_descriptor dd{};
    libusb_get_device_descriptor(dev, &dd);
    g_vid = dd.idVendor;
    g_pid = dd.idProduct;
    g_busSpeed = (int) libusb_get_device_speed(dev);
    LOGI("bus speed=%d (1=FS 2=LS 3=HS 4=SS)", g_busSpeed);
    if (dd.iProduct && libusb_get_string_descriptor_ascii(
            g_hdl, dd.iProduct, (unsigned char *) g_product, sizeof(g_product) - 1) < 0) {
        g_product[0] = 0;
    }
    LOGI("device %04x:%04x bcdUSB=0x%04x product=%s", g_vid, g_pid, dd.bcdUSB, g_product);

    libusb_config_descriptor *cfg = nullptr;
    int rc = libusb_get_active_config_descriptor(dev, &cfg);
    if (rc != 0) {
        LOGE("get_active_config_descriptor rc=%d", rc);
        return;
    }

    int uacFromAc = 0, uacFromAs = 0;
    for (int i = 0; i < cfg->bNumInterfaces; i++) {
        const libusb_interface *itf = &cfg->interface[i];
        for (int a = 0; a < itf->num_altsetting; a++) {
            const libusb_interface_descriptor *id = &itf->altsetting[a];
            if (id->bInterfaceClass != LIBUSB_CLASS_AUDIO) continue;
            if (id->bInterfaceSubClass == 1) {
                int v = 0;
                parseAcInterface(id, v);
                if (v) uacFromAc = v;
                if (g_acIface < 0) g_acIface = id->bInterfaceNumber;
            } else if (id->bInterfaceSubClass == 2 && id->bInterfaceProtocol == 0x20) {
                uacFromAs = 2;
            }
        }
    }
    g_uacVersion = uacFromAc ? uacFromAc : (uacFromAs ? 2 : 1);

    for (int i = 0; i < cfg->bNumInterfaces; i++) {
        const libusb_interface *itf = &cfg->interface[i];
        for (int a = 0; a < itf->num_altsetting; a++) {
            const libusb_interface_descriptor *id = &itf->altsetting[a];
            if (id->bInterfaceClass != LIBUSB_CLASS_AUDIO) continue;
            if (id->bInterfaceSubClass == 2 && id->bNumEndpoints > 0) {
                parseAsInterface(id, g_uacVersion);
            }
        }
    }
    libusb_free_config_descriptor(cfg);

    // AS_GENERAL.terminalLink → INPUT_TERMINAL.bCSourceID（UAC2 时钟）
    for (auto &a : g_alts) {
        if (a.uac >= 2) {
            for (auto &t : g_terms) {
                if (t.id == a.termLink && t.clockId > 0) { a.clockId = t.clockId; break; }
            }
            if (a.clockId < 0 && !g_clocks.empty()) a.clockId = g_clocks.front();
        }
    }

    char line[256];
    snprintf(line, sizeof(line), "UAC%d %04x:%04x %s alts=%zu clocks=%zu terms=%zu",
             g_uacVersion, g_vid, g_pid, g_product, g_alts.size(),
             g_clocks.size(), g_terms.size());
    g_descDump = line;
    LOGI("%s", g_descDump.c_str());
}

// ==================================================================
// 选流
// ==================================================================
static int bytesPerSecFor(int rate, int ch, int subframe) {
    return rate * ch * subframe;
}

// bInterval 的语义由总线速度决定：
//   FS(12M)  : 1 帧 = 1 ms    -> 1000 包/秒
//   HS(480M) : 1 微帧 = 125us -> 8000 包/秒（bInterval 以微帧计）
//   SS(5G)   : 同样 125us 微帧 -> 8000 包/秒
// 早期版本统一按 1000 估，会把 HS 设备的可用带宽低估 8 倍。
static double pktsPerSec(int interval) {
    double per = std::pow(2.0, (double) (interval > 0 ? interval - 1 : 0));
    double framesPerSec = (g_busSpeed >= 3) ? 8000.0 : 1000.0;
    return framesPerSec / per;
}

static bool selectStream(int rate, int preferCh, int preferSf, std::string &why) {
    if (g_alts.empty()) { why = "no isochronous IN alt"; return false; }

    std::vector<const AltInfo *> mic, other;
    for (const auto &a : g_alts) {
        bool isMic = false;
        if (a.termLink >= 0) {
            for (const auto &t : g_terms) {
                if (t.id == a.termLink && (t.type & 0xFF00) == 0x0200) { isMic = true; break; }
            }
        }
        (isMic ? mic : other).push_back(&a);
    }
    const std::vector<const AltInfo *> &pool = mic.empty() ? other : mic;

    std::vector<const AltInfo *> cand;
    for (const AltInfo *a : pool) if (a->fmt.valid) cand.push_back(a);
    if (cand.empty()) { why = "no alt with valid FORMAT_TYPE_I"; return false; }

    int iface = cand.front()->iface;
    std::vector<const AltInfo *> sameIface;
    for (const AltInfo *a : cand) if (a->iface == iface) sameIface.push_back(a);

    std::vector<const AltInfo *> fits;
    for (const AltInfo *a : sameIface) {
        double capacity = (double) a->pkt * pktsPerSec(a->interval);
        double required = (double) bytesPerSecFor(rate, a->fmt.channels, a->fmt.subframe);
        if (capacity + 1.0 >= required) fits.push_back(a);
    }
    const std::vector<const AltInfo *> &use = fits.empty() ? sameIface : fits;

    const AltInfo *best = use.front();
    for (const AltInfo *a : use) {
        int aWidth = a->fmt.channels * a->fmt.subframe;
        int bWidth = best->fmt.channels * best->fmt.subframe;
        bool take = false;
        if (preferCh > 0 && preferSf > 0) {
            if (a->fmt.channels == preferCh && a->fmt.subframe == preferSf) take = true;
            else if (best->fmt.channels == preferCh && best->fmt.subframe == preferSf) take = false;
        }
        if (take || aWidth > bWidth ||
            (aWidth == bWidth && a->fmt.bits > best->fmt.bits) ||
            (aWidth == bWidth && a->fmt.bits == best->fmt.bits && a->alt > best->alt)) {
            best = a;
        }
    }

    g_chosen.iface    = best->iface;
    g_chosen.alt      = best->alt;
    g_chosen.ep       = best->ep;
    g_chosen.pkt      = best->pkt;
    g_chosen.interval = best->interval;
    g_chosen.channels = best->fmt.channels;
    g_chosen.subframe = best->fmt.subframe;
    g_chosen.bits     = best->fmt.bits;
    g_chosen.uac      = best->uac;
    g_chosen.clockId  = best->clockId;
    g_chosen.termLink = best->termLink;
    g_chosen.rate     = rate;
    g_chosen.bytesPerSecIn = bytesPerSecFor(rate, g_chosen.channels, g_chosen.subframe);
    g_chosen.outChannels   = g_chosen.channels > 2 ? 2 : g_chosen.channels;
    g_chosen.frameBytesIn  = g_chosen.channels * g_chosen.subframe;
    g_chosen.frameBytesOut = g_chosen.outChannels * 2;
    g_chosen.outBytesPerSec = rate * g_chosen.frameBytesOut;

    char buf[320];
    snprintf(buf, sizeof(buf),
             "chosen iface=%d alt=%d ep=0x%02x pkt=%d rate=%d ch=%d(sub %d) sf=%d bits=%d "
             "uac=%d clock=%d fits=%s out=%dch/16bit",
             g_chosen.iface, g_chosen.alt, g_chosen.ep, g_chosen.pkt, rate,
             g_chosen.channels, g_chosen.outChannels, g_chosen.subframe, g_chosen.bits,
             g_chosen.uac, g_chosen.clockId, fits.empty() ? "no(best-effort)" : "yes",
             g_chosen.outChannels);
    why = buf;
    LOGI("%s", buf);
    return true;
}

// ==================================================================
// 采样率
// ==================================================================
static int setUac1Rate(int rate) {
    uint8_t d[3] = {(uint8_t) (rate & 0xFF), (uint8_t) ((rate >> 8) & 0xFF),
                    (uint8_t) ((rate >> 16) & 0xFF)};
    uint8_t cur[3] = {0};
    int rcur = libusb_control_transfer(g_hdl, 0xA2, UAC_REQUEST_GET_CUR, 0x0100,
                                       g_chosen.ep, cur, 3, 1000);
    LOGI("UAC1 GET_CUR ep=0x%02x rc=%d → %u Hz", g_chosen.ep, rcur,
         rcur >= 3 ? (unsigned) (cur[0] | cur[1] << 8 | cur[2] << 16) : 0u);
    int rc = libusb_control_transfer(g_hdl, 0x22, UAC_REQUEST_SET_CUR, 0x0100,
                                     g_chosen.ep, d, 3, 1000);
    LOGI("UAC1 SET_CUR ep=0x%02x rate=%d rc=%d", g_chosen.ep, rate, rc);
    if (rc == LIBUSB_ERROR_PIPE) {
        // 设备把 SET_CUR 请求 STALL 了：典型是"固定采样率"的麦克风
        // （miniDSP UMIK-1 等），或端点 bmAttributes bit0=0 表示不支持改频。
        // 这不是失败：按设备自己声明的速率采集即可。
        LOGW("UAC1 SET_CUR stalled (fixed-rate device) — keep device native rate");
        return 0;
    }
    return rc;
}

static int setUac2Rate(int rate) {
    if (g_chosen.clockId < 0) { LOGE("UAC2: no clock source id"); return -1; }

    for (int sel : g_clockSel) {
        uint8_t v = 1;
        int r = libusb_control_transfer(g_hdl, 0x21, UAC_REQUEST_SET_CUR, 0x0100, sel,
                                        &v, 1, 1000);
        LOGI("UAC2 clock selector id=%d SET_CUR=1 rc=%d", sel, r);
        if (r == LIBUSB_ERROR_PIPE) {
            LOGW("UAC2 clock selector SET_CUR stalled — ignored");
        }
    }

    uint8_t d[4] = {(uint8_t) (rate & 0xFF), (uint8_t) ((rate >> 8) & 0xFF),
                    (uint8_t) ((rate >> 16) & 0xFF), (uint8_t) ((rate >> 24) & 0xFF)};
    uint8_t cur[4] = {0};
    int rcur = libusb_control_transfer(g_hdl, 0xA1, UAC_REQUEST_GET_CUR, 0x0100,
                                       g_chosen.clockId, cur, 4, 1000);
    uint32_t curv = (uint32_t) (cur[0] | cur[1] << 8 | cur[2] << 16 | (uint32_t) cur[3] << 24);
    LOGI("UAC2 GET_CUR clock=%d rc=%d → %u Hz", g_chosen.clockId, rcur, curv);

    int rc = libusb_control_transfer(g_hdl, 0x21, UAC_REQUEST_SET_CUR, 0x0100,
                                     g_chosen.clockId, d, 4, 1000);
    LOGI("UAC2 SET_CUR clock=%d rate=%d rc=%d", g_chosen.clockId, rate, rc);
    if (rc == LIBUSB_ERROR_PIPE) {
        LOGW("UAC2 SET_CUR stalled (fixed-rate device) — keep device native rate");
        return 0;
    }
    if (rc >= 0) {
        uint8_t rb[4] = {0};
        int r2 = libusb_control_transfer(g_hdl, 0xA1, UAC_REQUEST_GET_CUR, 0x0100,
                                         g_chosen.clockId, rb, 4, 1000);
        uint32_t v2 = (uint32_t) (rb[0] | rb[1] << 8 | rb[2] << 16 | (uint32_t) rb[3] << 24);
        LOGI("UAC2 readback rate=%u rc=%d", v2, r2);
    }
    return rc;
}

static int applyRate(int rate) {
    if (g_chosen.iface < 0) return -1;

    if (g_acIface >= 0 && g_acIface != g_chosen.iface) {
        int rac = libusb_claim_interface(g_hdl, g_acIface);
        LOGI("claim AC interface(%d) rc=%d", g_acIface, rac);
    }
    int rcClip = libusb_claim_interface(g_hdl, g_chosen.iface);
    if (rcClip == LIBUSB_ERROR_BUSY) {
        int dr = libusb_detach_kernel_driver(g_hdl, g_chosen.iface);
        LOGI("claim busy → detach rc=%d, retry", dr);
        rcClip = libusb_claim_interface(g_hdl, g_chosen.iface);
    }
    LOGI("claim_interface(%d) rc=%d", g_chosen.iface, rcClip);
    if (rcClip != 0 && rcClip != LIBUSB_ERROR_BUSY) return rcClip;

    // 顺序：降 alt 0（零带宽）→ SET_CUR → 切目标 alt
    int r0 = libusb_set_interface_alt_setting(g_hdl, g_chosen.iface, 0);
    LOGI("alt→0 rc=%d", r0);
    int rc = (g_chosen.uac >= 2) ? setUac2Rate(rate) : setUac1Rate(rate);
    int r1 = libusb_set_interface_alt_setting(g_hdl, g_chosen.iface, g_chosen.alt);
    LOGI("alt→%d rc=%d", g_chosen.alt, r1);
    if (r1 != 0) return r1;
    return rc;
}

// ==================================================================
// 位深 / 声道规整：设备帧 → 16-bit LE 交错（outChannels 声道）
// ==================================================================
static inline int16_t sat16(int32_t v) {
    if (v > 32767) return 32767;
    if (v < -32768) return -32768;
    return (int16_t) v;
}

// 取第 c 声道第 i 帧在其帧内的原始样本值（左侧对齐到 32-bit 有符号整数域）
static inline int32_t readSample(const uint8_t *p, int sf, int bits) {
    switch (sf) {
        case 1: {          // 8-bit 无符号（UAC 的 bSubframeSize=1 是 unsigned）
            return ((int32_t) p[0] - 128) << 8;
        }
        case 2: {          // 16-bit
            int16_t v; memcpy(&v, p, 2); return v;
        }
        case 3: {          // 24-bit packed，左对齐 → 右移 8 得 16-bit 量级
            int32_t v = (int32_t) ((uint32_t) p[0] << 8 | (uint32_t) p[1] << 16 |
                                   (uint32_t) p[2] << 24);
            return v >> 16;   // 24-bit → 16-bit 量级
        }
        case 4: {          // 24-in-32 / 32-bit：取高 16 位
            int32_t v; memcpy(&v, p, 4);
            if (bits <= 24) return v >> 16;   // 24-bit 有效位在 MSB
            return v >> 16;                    // 32-bit 也取高 16 位（饱和）
        }
        default: return 0;
    }
}

// 把 len 字节的设备数据转换后追加到环形缓冲。返回输出字节数。
static size_t convertAndPush(const uint8_t *src, size_t len) {
    const int sf         = g_chosen.subframe;
    const int chIn       = g_chosen.channels;
    const int chOut      = g_chosen.outChannels;
    const size_t frameIn = (size_t) g_chosen.frameBytesIn;
    if (frameIn == 0 || sf <= 0) return 0;
    size_t frames = len / frameIn;
    if (frames == 0) return 0;

    const size_t need = frames * (size_t) g_chosen.frameBytesOut;
    if (g_convBuf.size() < need) g_convBuf.resize(need, 0);

    uint8_t *dst = g_convBuf.data();
    for (size_t f = 0; f < frames; f++) {
        const uint8_t *base = src + f * frameIn;
        int32_t v[2] = {0, 0};
        if (chIn == 1) {
            v[0] = v[1] = readSample(base, sf, g_chosen.bits);
        } else {
            v[0] = readSample(base, sf, g_chosen.bits);
            v[1] = readSample(base + sf, sf, g_chosen.bits);
            if (chIn > 2) {   // 简单降混：第 3..N 声道分别叠到 L/R 后平均
                int32_t l = v[0], r = v[1];
                for (int c = 2; c < chIn; c++) {
                    int32_t s = readSample(base + (size_t) c * sf, sf, g_chosen.bits);
                    if ((c & 1) == 0) l += s; else r += s;
                }
                int half = chIn / 2;
                if (half < 1) half = 1;
                v[0] = l / half;
                v[1] = r / half;
            }
        }
        int16_t s0 = sat16(v[0]);
        memcpy(dst + f * (size_t) g_chosen.frameBytesOut, &s0, 2);
        if (chOut == 2) {
            int16_t s1 = sat16(v[1]);
            memcpy(dst + f * (size_t) g_chosen.frameBytesOut + 2, &s1, 2);
        }
    }

    // 写入环形缓冲：满则覆盖最旧数据（按整帧丢）
    std::lock_guard<std::mutex> g(g_lock);
    size_t cap = g_ring.size();
    if (cap == 0) return 0;
    size_t outLen = need;
    if (outLen > cap) outLen = (cap / (size_t) g_chosen.frameBytesOut) *
                               (size_t) g_chosen.frameBytesOut;
    if (outLen == 0) return 0;

    size_t freeSpace = (g_r + cap - g_w - 1) % cap;
    if (outLen > freeSpace) {
        size_t over = outLen - freeSpace;
        over -= over % (size_t) g_chosen.frameBytesOut;
        if (over == 0) over = (size_t) g_chosen.frameBytesOut;
        g_r = (g_r + over) % cap;
        g_dropped += outLen - freeSpace;
    }
    size_t first = std::min(outLen, cap - g_w);
    memcpy(&g_ring[g_w], dst, first);
    if (outLen > first) memcpy(&g_ring[0], dst + first, outLen - first);
    g_w = (g_w + outLen) % cap;

    g_bytesOut += outLen;
    g_framesOut += outLen / (size_t) g_chosen.frameBytesOut;
    g_cv.notify_one();
    return outLen;
}

// ==================================================================
// iso 环
// ==================================================================
static void LIBUSB_CALL isoCallback(libusb_transfer *t) {
    if (!g_running.load(std::memory_order_relaxed)) {
        g_inflight--;
        return;
    }
    for (int i = 0; i < t->num_iso_packets; i++) {
        libusb_iso_packet_descriptor *p = &t->iso_packet_desc[i];
        if (p->status != LIBUSB_TRANSFER_COMPLETED) {
            if (p->status != LIBUSB_TRANSFER_CANCELLED) g_packetsErr++;
            continue;
        }
        if (p->actual_length == 0) continue;
        g_packetsOk++;
        g_bytesIn += p->actual_length;
        uint8_t *buf = libusb_get_iso_packet_buffer_simple(t, i);
        convertAndPush(buf, p->actual_length);
    }
    if (g_running.load(std::memory_order_relaxed)) {
        libusb_submit_transfer(t);
    } else {
        g_inflight--;
    }
}

} // namespace

// ==================================================================
// JNI  —  io.uac.core.UacNative
// ==================================================================
extern "C" {

JNIEXPORT jint JNICALL
Java_io_uac_core_UacNative_nativeOpen(JNIEnv *env, jclass,
                                                                  jint fd, jbyteArray raw) {
    if (g_hdl) return 0;

    // untrusted_app 域读不到 /sys/bus/usb（SELinux），默认 init 会在扫描阶段 EACCES。
    struct libusb_init_option opts[2];
    opts[0].option = LIBUSB_OPTION_LOG_LEVEL;
    opts[0].value.ival = LIBUSB_LOG_LEVEL_WARNING;
    opts[1].option = LIBUSB_OPTION_NO_DEVICE_DISCOVERY;
    opts[1].value.ival = 1;

    errno = 0;
    int irc = libusb_init_context(&g_ctx, opts, 2);
    if (irc != 0) {
        LOGE("libusb_init_context rc=%d (%s) errno=%d", irc, libusb_error_name(irc), errno);
        return irc;
    }
    if (fd < 0) { LOGE("bad fd %d", fd); return -2; }

    int rc = libusb_wrap_sys_device(g_ctx, (intptr_t) fd, &g_hdl);
    if (rc != 0) {
        LOGE("libusb_wrap_sys_device(fd=%d) rc=%d (%s)", fd, rc, libusb_error_name(rc));
        return rc;
    }
    LOGI("libusb_wrap_sys_device(fd=%d) → ok", fd);

    // snd-usb-audio / USB Audio HAL 常已绑定音频接口 → claim 会 BUSY，自动 detach
    int ad = libusb_set_auto_detach_kernel_driver(g_hdl, 1);
    LOGI("set_auto_detach_kernel_driver rc=%d", ad);

    if (raw) LOGI("rawDescriptors %d bytes from Android", (int) env->GetArrayLength(raw));
    parseAll();
    return 0;
}

JNIEXPORT jstring JNICALL
Java_io_uac_core_UacNative_nativeDeviceInfo(JNIEnv *env, jclass) {
    char buf[512];
    snprintf(buf, sizeof(buf),
             "uac=%d rate=%d ch=%d out_ch=%d bits=%d subframe=%d iface=%d alt=%d ep=0x%02x "
             "pkt=%d interval=%d clock=%d vidpid=%04x:%04x product=%s",
             g_chosen.uac, g_chosen.rate, g_chosen.channels, g_chosen.outChannels,
             g_chosen.bits, g_chosen.subframe, g_chosen.iface, g_chosen.alt,
             g_chosen.ep, g_chosen.pkt, g_chosen.interval, g_chosen.clockId,
             g_vid, g_pid, g_product);
    return env->NewStringUTF(buf);
}

JNIEXPORT jstring JNICALL
Java_io_uac_core_UacNative_nativeDump(JNIEnv *env, jclass) {
    std::string s = g_descDump;
    char line[256];
    for (const auto &a : g_alts) {
        snprintf(line, sizeof(line),
                 "\n  iface%d alt%d ep0x%02x pkt%d int%d ch%d sf%d bits%d uac%d clk%d term%d",
                 a.iface, a.alt, a.ep, a.pkt, a.interval,
                 a.fmt.channels, a.fmt.subframe, a.fmt.bits, a.uac, a.clockId, a.termLink);
        s += line;
    }
    return env->NewStringUTF(s.c_str());
}

JNIEXPORT jint JNICALL
Java_io_uac_core_UacNative_nativeSelectStream(JNIEnv *, jclass,
                                                                          jint rate, jint ch,
                                                                          jint sf) {
    if (!g_hdl) return -1;
    std::string why;
    return selectStream(rate, ch, sf, why) ? 0 : -1;
}

JNIEXPORT jint JNICALL
Java_io_uac_core_UacNative_nativeSetStream(JNIEnv *, jclass,
                                                                       jint rate, jint ch,
                                                                       jint sf) {
    if (!g_hdl) return -1;
    std::string why;
    if (!selectStream(rate, ch, sf, why)) return -1;
    return applyRate(rate);
}

JNIEXPORT jint JNICALL
Java_io_uac_core_UacNative_nativeStart(JNIEnv *, jclass,
                                                                    jint ringMs,
                                                                    jint pktsPerUrb) {
    if (!g_hdl || g_chosen.iface < 0) return -1;
    if (g_running.load()) return -2;
    g_pktsPerUrb = (pktsPerUrb >= 1 && pktsPerUrb <= 8) ? pktsPerUrb : 8;

    if (g_acIface >= 0 && g_acIface != g_chosen.iface) {
        int rac = libusb_claim_interface(g_hdl, g_acIface);
        LOGI("claim AC interface(%d) rc=%d", g_acIface, rac);
    }
    int rc = libusb_claim_interface(g_hdl, g_chosen.iface);
    if (rc == LIBUSB_ERROR_BUSY) {
        int dr = libusb_detach_kernel_driver(g_hdl, g_chosen.iface);
        LOGI("claim busy → detach rc=%d", dr);
        rc = libusb_claim_interface(g_hdl, g_chosen.iface);
    }
    LOGI("claim_interface(%d) rc=%d", g_chosen.iface, rc);
    if (rc != 0) return rc;

    rc = libusb_set_interface_alt_setting(g_hdl, g_chosen.iface, g_chosen.alt);
    LOGI("set alt %d rc=%d", g_chosen.alt, rc);

    // 至少 64KB；默认 2000ms；上限 8MB 防呆
    int ms = ringMs > 0 ? ringMs : 2000;
    size_t ringBytes = (size_t) g_chosen.outBytesPerSec * (size_t) ms / 1000;
    if (ringBytes < 64 * 1024) ringBytes = 64 * 1024;
    if (ringBytes > 8 * 1024 * 1024) ringBytes = 8 * 1024 * 1024;
    ringBytes -= ringBytes % (size_t) g_chosen.frameBytesOut;
    {
        std::lock_guard<std::mutex> g(g_lock);
        g_ring.assign(ringBytes, 0);
        g_w = g_r = 0;
    }
    g_bytesIn = 0; g_bytesOut = 0; g_framesOut = 0;
    g_dropped = 0; g_packetsOk = 0; g_packetsErr = 0;
    g_running = true;
    g_eventRun = true;

    int urbsOk = 0;
    for (int i = 0; i < URB_COUNT; i++) {
        libusb_transfer *t = libusb_alloc_transfer(g_pktsPerUrb);
        if (!t) break;
        int bufLen = g_pktsPerUrb * g_chosen.pkt;
        uint8_t *buf = (uint8_t *) malloc((size_t) bufLen);
        if (!buf) { libusb_free_transfer(t); break; }
        libusb_fill_iso_transfer(t, g_hdl, (unsigned char) g_chosen.ep, buf, bufLen,
                                 g_pktsPerUrb, isoCallback, nullptr, 1000);
        libusb_set_iso_packet_lengths(t, (unsigned int) g_chosen.pkt);
        int s = libusb_submit_transfer(t);
        if (s == 0) { g_transfers.push_back(t); g_inflight++; urbsOk++; }
        else { LOGE("submit_transfer rc=%d", s); free(buf); libusb_free_transfer(t); }
    }
    LOGI("iso started: %d urbs pkt=%d ring=%zu bytes out=%dHz/%dch",
         urbsOk, g_chosen.pkt, ringBytes, g_chosen.rate, g_chosen.outChannels);

    g_evtThread = std::thread([] {
        while (g_eventRun.load(std::memory_order_relaxed)) {
            timeval tv{0, EVT_TIMEOUT_MS * 1000};
            libusb_handle_events_timeout(g_ctx, &tv);
        }
    });
    return urbsOk;
}

// 非阻塞读：返回实际拷贝字节数（整帧对齐）
JNIEXPORT jint JNICALL
Java_io_uac_core_UacNative_nativeRead(JNIEnv *env, jclass,
                                                                  jbyteArray out, jint off,
                                                                  jint want) {
    if (!out || g_ring.empty()) return 0;
    jsize cap = env->GetArrayLength(out);
    if (off < 0 || off > cap) return 0;
    if (want > cap - off) want = cap - off;
    if (want <= 0) return 0;

    std::lock_guard<std::mutex> g(g_lock);
    size_t rl = g_ring.size();
    size_t avail = (g_w + rl - g_r) % rl;
    size_t n = std::min<size_t>((size_t) want, avail);
    n -= n % (size_t) g_chosen.frameBytesOut;
    if (n == 0) return 0;

    size_t first = std::min<size_t>(n, rl - g_r);
    env->SetByteArrayRegion(out, off, (jsize) first, (const jbyte *) &g_ring[g_r]);
    if (n > first) {
        env->SetByteArrayRegion(out, off + (jsize) first, (jsize) (n - first),
                                (const jbyte *) &g_ring[0]);
    }
    g_r = (g_r + n) % rl;
    return (jint) n;
}

// 阻塞读：等到有数据或超时（timeoutMs<0 表示无限等）。返回字节数，0=超时，-1=已停止
JNIEXPORT jint JNICALL
Java_io_uac_core_UacNative_nativeReadBlocking(
        JNIEnv *env, jclass, jbyteArray out, jint off, jint want, jint timeoutMs) {
    if (!out) return -1;
    jsize cap = env->GetArrayLength(out);
    if (off < 0 || off > cap) return -1;
    if (want > cap - off) want = cap - off;
    if (want <= 0) return -1;
    if (g_ring.empty() || !g_running.load()) return -1;

    std::unique_lock<std::mutex> lk(g_lock);
    auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(
            timeoutMs < 0 ? 1 : timeoutMs);
    size_t frameOut = (size_t) g_chosen.frameBytesOut;
    while (true) {
        size_t rl = g_ring.size();
        size_t avail = (g_w + rl - g_r) % rl;
        if (avail >= frameOut) break;
        if (!g_running.load()) return -1;
        if (timeoutMs >= 0) {
            if (g_cv.wait_until(lk, deadline) == std::cv_status::timeout) return 0;
        } else {
            g_cv.wait(lk);
        }
    }

    size_t rl = g_ring.size();
    size_t avail = (g_w + rl - g_r) % rl;
    size_t n = std::min<size_t>((size_t) want, avail);
    n -= n % frameOut;
    if (n == 0) return 0;

    size_t first = std::min<size_t>(n, rl - g_r);
    env->SetByteArrayRegion(out, off, (jsize) first, (const jbyte *) &g_ring[g_r]);
    if (n > first) {
        env->SetByteArrayRegion(out, off + (jsize) first, (jsize) (n - first),
                                (const jbyte *) &g_ring[0]);
    }
    g_r = (g_r + n) % rl;
    return (jint) n;
}

JNIEXPORT jlong JNICALL
Java_io_uac_core_UacNative_nativeAvailable(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> g(g_lock);
    if (g_ring.empty()) return 0;
    size_t rl = g_ring.size();
    return (jlong) (((g_w + rl - g_r) % rl) / (size_t) std::max(1, g_chosen.frameBytesOut));
}

JNIEXPORT jstring JNICALL
Java_io_uac_core_UacNative_nativeStats(JNIEnv *env, jclass) {
    char buf[384];
    snprintf(buf, sizeof(buf),
             "bytesIn=%llu bytesOut=%llu frames=%llu dropped=%llu ok=%llu err=%llu "
             "rate=%d ch=%d running=%d",
             (unsigned long long) g_bytesIn.load(), (unsigned long long) g_bytesOut.load(),
             (unsigned long long) g_framesOut.load(), (unsigned long long) g_dropped.load(),
             (unsigned long long) g_packetsOk.load(), (unsigned long long) g_packetsErr.load(),
             g_chosen.rate, g_chosen.outChannels, (int) g_running.load());
    return env->NewStringUTF(buf);
}

JNIEXPORT jlong JNICALL
Java_io_uac_core_UacNative_nativeDropped(JNIEnv *, jclass) {
    return (jlong) g_dropped.load();
}

JNIEXPORT jlong JNICALL
Java_io_uac_core_UacNative_nativeFrames(JNIEnv *, jclass) {
    return (jlong) g_framesOut.load();
}

JNIEXPORT void JNICALL
Java_io_uac_core_UacNative_nativeStop(JNIEnv *, jclass) {
    if (!g_running.exchange(false)) return;
    g_cv.notify_all();

    for (auto *t : g_transfers) libusb_cancel_transfer(t);

    int waitedMs = 0;
    while (waitedMs < 1500) {
        if (g_inflight.load() <= 0) break;
        std::this_thread::sleep_for(std::chrono::milliseconds(3));
        waitedMs += 3;
    }
    LOGI("cancel reaped=%d/%zu in %d ms", (int) g_transfers.size() - g_inflight.load(),
         g_transfers.size(), waitedMs);

    g_eventRun = false;
    if (g_evtThread.joinable()) g_evtThread.join();
    for (auto *t : g_transfers) {
        free(t->buffer);
        libusb_free_transfer(t);
    }
    g_transfers.clear();
    if (g_hdl && g_chosen.iface >= 0)
        libusb_set_interface_alt_setting(g_hdl, g_chosen.iface, 0);
    LOGI("stopped bytesIn=%llu bytesOut=%llu frames=%llu dropped=%llu ok=%llu err=%llu",
         (unsigned long long) g_bytesIn.load(), (unsigned long long) g_bytesOut.load(),
         (unsigned long long) g_framesOut.load(), (unsigned long long) g_dropped.load(),
         (unsigned long long) g_packetsOk.load(), (unsigned long long) g_packetsErr.load());
}

JNIEXPORT void JNICALL
Java_io_uac_core_UacNative_nativeClose(JNIEnv *env, jclass cls) {
    if (g_running.load()) {
        Java_io_uac_core_UacNative_nativeStop(env, cls);
    }
    if (g_hdl) { libusb_close(g_hdl); g_hdl = nullptr; }
    if (g_ctx) { libusb_exit(g_ctx); g_ctx = nullptr; }
}

} // extern "C"
