// wav_writer.cpp — 原生 WAV 落盘（16-bit PCM，小端）
//
// 为什么需要它：本机（Xiaomi HyperOS / Android 13，thyme）的 Java 媒体栈整体不可用——
// MediaCodec.createXxx() 和 MediaMuxer.addTrack() 都会在 android::MediaCodec 构造里
// SEGV（同一 fault 地址 0x2c71defeaa3599，系统语音助手也一样崩），所以"USB PCM →
// MediaCodec AAC → MediaMuxer" 这条路在这台机器上走不通。
//
// 这里提供一条不依赖任何解码器/封装器的出口：native 环形缓冲 → WAV 文件。
// WAV 是无损、可被 ffmpeg/ffprobe/Audacity 直接验证的容器，用来：
//   1) 证明 UAC 直读链路真的在工作（采样率/声道/帧数可测）；
//   2) 作为"音轨原料"，之后在 PC 侧或第二阶段的 MP4 合成器里与视频轨合并。

#include <jni.h>
#include <android/log.h>

#include <cstdio>
#include <cstdint>
#include <cstring>
#include <cstdlib>
#include <mutex>
#include <string>
#include <vector>
#include <sys/stat.h>
#include <unistd.h>

namespace {

#define WAV_TAG "UsbWavWriter"
#define WLOGI(...) __android_log_print(ANDROID_LOG_INFO,  WAV_TAG, __VA_ARGS__)
#define WLOGE(...) __android_log_print(ANDROID_LOG_ERROR, WAV_TAG, __VA_ARGS__)

struct WavState {
    FILE        *fp = nullptr;
    std::string  path;
    int          sampleRate = 48000;
    int          channels = 1;
    long long    dataBytes = 0;
    std::mutex   lock;
};

WavState g_wav;

static void writeLE16(uint8_t *p, uint16_t v) { p[0] = (uint8_t)(v & 0xFF); p[1] = (uint8_t)(v >> 8); }
static void writeLE32(uint8_t *p, uint32_t v) {
    p[0] = (uint8_t)(v & 0xFF); p[1] = (uint8_t)((v >> 8) & 0xFF);
    p[2] = (uint8_t)((v >> 16) & 0xFF); p[3] = (uint8_t)((v >> 24) & 0xFF);
}

static void writeHeader() {
    uint8_t h[44];
    const uint32_t dataLen = (uint32_t) (g_wav.dataBytes & 0xFFFFFFFFu);
    memcpy(h + 0, "RIFF", 4);
    writeLE32(h + 4, 36u + dataLen);
    memcpy(h + 8, "WAVEfmt ", 8);
    writeLE32(h + 16, 16);                                   // fmt chunk size
    writeLE16(h + 20, 1);                                    // PCM
    writeLE16(h + 22, (uint16_t) g_wav.channels);
    writeLE32(h + 24, (uint32_t) g_wav.sampleRate);
    writeLE32(h + 28, (uint32_t) (g_wav.sampleRate * g_wav.channels * 2));  // byte rate
    writeLE16(h + 32, (uint16_t) (g_wav.channels * 2));      // block align
    writeLE16(h + 34, 16);                                   // bits per sample
    memcpy(h + 36, "data", 4);
    writeLE32(h + 40, dataLen);
    fseek(g_wav.fp, 0, SEEK_SET);
    fwrite(h, 1, sizeof(h), g_wav.fp);
    fflush(g_wav.fp);
}

} // namespace

extern "C" {

JNIEXPORT jint JNICALL
Java_io_uac_core_UacWavWriter_nativeOpen(JNIEnv *env, jclass,
                                                                 jstring path, jint sampleRate,
                                                                 jint channels) {
    std::lock_guard<std::mutex> g(g_wav.lock);
    if (g_wav.fp) {
        WLOGE("nativeOpen: already open (%s)", g_wav.path.c_str());
        return -1;
    }
    if (!path || sampleRate <= 0 || channels <= 0) return -2;
    const char *cpath = env->GetStringUTFChars(path, nullptr);
    if (!cpath) return -3;
    g_wav.path = cpath;
    env->ReleaseStringUTFChars(path, cpath);

    g_wav.fp = fopen(g_wav.path.c_str(), "wb+");
    if (!g_wav.fp) {
        WLOGE("nativeOpen: fopen failed for %s", g_wav.path.c_str());
        g_wav.path.clear();
        return -4;
    }
    g_wav.sampleRate = sampleRate;
    g_wav.channels = channels;
    g_wav.dataBytes = 0;
    writeHeader();
    WLOGI("opened %s  %d Hz / %d ch / 16-bit", g_wav.path.c_str(), sampleRate, channels);
    return 0;
}

JNIEXPORT jint JNICALL
Java_io_uac_core_UacWavWriter_nativeWrite(JNIEnv *env, jclass,
                                                                 jbyteArray data, jint off,
                                                                 jint len) {
    std::lock_guard<std::mutex> g(g_wav.lock);
    if (!g_wav.fp || !data || len <= 0) return 0;
    jsize cap = env->GetArrayLength(data);
    if (off < 0 || off > cap) return 0;
    if (len > cap - off) len = cap - off;
    if (len <= 0) return 0;

    std::vector<jbyte> tmp((size_t) len);
    env->GetByteArrayRegion(data, off, len, tmp.data());
    size_t written = fwrite(tmp.data(), 1, (size_t) len, g_wav.fp);
    g_wav.dataBytes += (long long) written;
    return (jint) written;
}

JNIEXPORT jlong JNICALL
Java_io_uac_core_UacWavWriter_nativeBytes(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> g(g_wav.lock);
    return (jlong) g_wav.dataBytes;
}

JNIEXPORT jstring JNICALL
Java_io_uac_core_UacWavWriter_nativePath(JNIEnv *env, jclass) {
    std::lock_guard<std::mutex> g(g_wav.lock);
    return env->NewStringUTF(g_wav.path.c_str());
}

JNIEXPORT void JNICALL
Java_io_uac_core_UacWavWriter_nativeClose(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> g(g_wav.lock);
    if (!g_wav.fp) return;
    // 收尾：回填 RIFF/data 两个长度，保证长时间录音后头部正确
    writeHeader();
    fflush(g_wav.fp);
    fsync(fileno(g_wav.fp));
    fclose(g_wav.fp);
    g_wav.fp = nullptr;
    WLOGI("closed %s  dataBytes=%lld  (%lld ms)", g_wav.path.c_str(), g_wav.dataBytes,
          g_wav.sampleRate > 0
          ? (long long) (g_wav.dataBytes * 1000 / (g_wav.sampleRate * g_wav.channels * 2))
          : 0);
}

} // extern "C"
