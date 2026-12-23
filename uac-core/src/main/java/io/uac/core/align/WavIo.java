package io.uac.core.align;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 极简 WAV 读写（16-bit PCM 为主，兼容 8/24/32-bit 与 float32）。
 *
 * <p>纯 Java、零 android 依赖，主机 JVM 与 Android 都能跑。存在的理由：
 * 我们需要"把一段 short[] 落成 WAV 交给 native remux"和"把任意 WAV 读成单声道 PCM 做对齐"，
 * 而 {@code io.uac.core.PcmResampler / UacWavWriter} 是给 native 采集链路用的 byte[] 版本，
 * 且 {@code UacWavWriter} 带 {@code System.loadLibrary}（主机 JVM 上会炸）。
 *
 * <h3>对真实素材的兼容点（都是从 device_out 里的真机文件踩出来的）</h3>
 * <ul>
 *   <li><b>data 块长度不可信</b>：真机文件 {@code oc_usbvideo_1794032120888.usbaudio.wav}
 *       的 {@code data size} 恰好等于"文件长度 - 44"（1347946 字节 = 673973 帧），没问题；
 *       但录制被打断时头里可能是 0 或 0xFFFFFFFF，也可能写得比实际可读的多。
 *       所以 {@link Info#dataBytes} 一律取"按文件长度夹紧后的真实可读字节数"，
 *       头里声明值另存 {@link Info#declaredDataBytes} 便于诊断。</li>
 *   <li>{@code data size = 0 / 0xFFFFFFFF}（流式录制被打断）→ 用"文件长度 - data 起点"顶上。</li>
 *   <li>LIST / junk / fact / id3 等任意填充块：一律按 8 字节头 + 长度 + 奇数补 1 字节跳过。</li>
 *   <li>WAVE_FORMAT_EXTENSIBLE（0xFFFE）：标准字段位置与 PCM 相同，直接按 PCM 处理。</li>
 * </ul>
 */
public final class WavIo {

    private WavIo() {
    }

    /** WAV 头信息 + 可读数据范围。 */
    public static final class Info {
        /** 采样率（Hz）。 */
        public int sampleRate;
        /** 声道数。 */
        public int channels;
        /** 每样本位数（按容器字节数，如 24-bit 存 3 字节）。 */
        public int bitsPerSample;
        /** 实际可读的 data 字节数（已按文件长度夹紧）。 */
        public long dataBytes;
        /** data 负载在文件里的起始偏移。 */
        public long dataOffset;
        /** 头里声明的 data 长度（可能为 0 / 0xFFFFFFFF / 大于文件）。 */
        public long declaredDataBytes;
        /** 格式标签：1 = PCM，3 = IEEE float，0xFFFE = EXTENSIBLE。 */
        public int formatTag;

        /** 完整帧数（一帧 = channels × bitsPerSample/8 字节）。 */
        public long frames() {
            int fb = frameBytes();
            return fb <= 0 ? 0 : dataBytes / fb;
        }

        /** 一帧的字节数。 */
        public int frameBytes() {
            int b = bitsPerSample / 8;
            if (b <= 0) {
                b = (bitsPerSample + 7) / 8;
            }
            return b * Math.max(1, channels);
        }

        public String describe() {
            return String.format(Locale.US,
                    "rate=%d ch=%d bits=%d tag=%d dataOff=%d dataBytes=%d(declared %d) frames=%d",
                    sampleRate, channels, bitsPerSample, formatTag, dataOffset, dataBytes,
                    declaredDataBytes, frames());
        }

        @Override
        public String toString() {
            return "WavInfo(" + describe() + ")";
        }
    }

    // ------------------------------------------------------------------ probe

    /** 读 WAV 头。不做采样数据解析，只定位 fmt / data。 */
    public static Info probe(String path) throws IOException {
        File f = new File(path);
        if (!f.isFile()) {
            throw new IOException("文件不存在: " + path);
        }
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            long flen = raf.length();
            if (flen < 12) {
                throw new IOException("太短，不是 WAV: " + path);
            }
            byte[] h = new byte[12];
            raf.readFully(h);
            boolean riff = isTag(h, 0, "RIFF") || isTag(h, 0, "RF64");
            if (!riff || !isTag(h, 8, "WAVE")) {
                throw new IOException("不是 RIFF/WAVE: " + path);
            }
            Info info = new Info();
            long p = 12;
            byte[] hdr = new byte[8];
            while (p + 8 <= flen) {
                raf.seek(p);
                int got = raf.read(hdr);
                if (got < 8) {
                    break;
                }
                String id = new String(hdr, 0, 4, StandardCharsets.US_ASCII);
                long sz = u32(hdr, 4);
                long body = p + 8;
                if ("fmt ".equals(id)) {
                    int n = (int) Math.min(Math.max(sz, 16), 64L);
                    if (body + n > flen) {
                        n = (int) Math.max(0, flen - body);
                    }
                    if (n >= 16) {
                        byte[] b = new byte[n];
                        raf.seek(body);
                        raf.readFully(b);
                        info.formatTag = u16(b, 0);
                        info.channels = u16(b, 2);
                        info.sampleRate = (int) u32(b, 4);
                        info.bitsPerSample = u16(b, 14);
                        if (info.bitsPerSample == 0) {
                            // EXTENSIBLE 且 bits 字段缺失时，用容器大小反推
                            int containerBits = u16(b, 12) / Math.max(1, info.channels);
                            info.bitsPerSample = containerBits > 0 ? containerBits : 16;
                        }
                    }
                } else if ("data".equals(id)) {
                    info.dataOffset = body;
                    info.declaredDataBytes = sz;
                    long avail = Math.max(0, flen - body);
                    if (sz == 0 || sz == 0xFFFFFFFFL || sz > avail) {
                        info.dataBytes = avail;
                    } else {
                        info.dataBytes = sz;
                    }
                }
                long next = body + sz + (sz & 1L); // RIFF 块按 2 字节对齐
                if (next <= p) {
                    break; // 坏文件，别死循环
                }
                p = next;
                if (info.dataOffset > 0 && info.sampleRate > 0) {
                    break; // fmt + data 都拿到了
                }
            }
            if (info.sampleRate <= 0 || info.channels <= 0) {
                throw new IOException("WAV 缺 fmt 块或字段非法: " + path + " / " + info.describe());
            }
            if (info.dataOffset <= 0) {
                throw new IOException("WAV 缺 data 块: " + path);
            }
            return info;
        }
    }

    // ------------------------------------------------------------------ read

    /**
     * 读成单声道 16-bit。
     *
     * @param targetRate 目标采样率；&lt;= 0 表示保持原始采样率
     */
    public static short[] readMono(String path, int targetRate) throws IOException {
        Info info = probe(path);
        int bps = info.bitsPerSample / 8;
        if (bps <= 0) {
            bps = (info.bitsPerSample + 7) / 8;
        }
        int ch = Math.max(1, info.channels);
        int frameBytes = bps * ch;
        long frames = info.dataBytes / frameBytes;
        if (frames <= 0) {
            return new short[0];
        }
        if (frames > Integer.MAX_VALUE - 16L) {
            throw new IOException("WAV 太长（>2G 帧），请分段处理: " + path);
        }
        short[] mono = new short[(int) frames];
        try (RandomAccessFile raf = new RandomAccessFile(new File(path), "r")) {
            raf.seek(info.dataOffset);
            int perBlock = Math.max(1, 65536 / frameBytes);
            byte[] buf = new byte[perBlock * frameBytes];
            int w = 0;
            long left = frames;
            while (left > 0) {
                int want = (int) Math.min(perBlock, left) * frameBytes;
                int got = readFully(raf, buf, want);
                int nf = got / frameBytes;
                if (nf <= 0) {
                    break;
                }
                for (int s = 0; s < nf; s++) {
                    int sum = 0;
                    int base = s * frameBytes;
                    for (int c = 0; c < ch; c++) {
                        sum += sampleAt(buf, base + c * bps, bps, info.formatTag);
                    }
                    mono[w++] = (short) clamp(sum / ch);
                }
                left -= nf;
            }
            if (w == mono.length) {
                return targetRate > 0 ? resampleMono(mono, info.sampleRate, targetRate) : mono;
            }
            short[] cut = new short[w];
            System.arraycopy(mono, 0, cut, 0, w);
            return targetRate > 0 ? resampleMono(cut, info.sampleRate, targetRate) : cut;
        }
    }

    /** 取一个样本（已归一化到 16-bit 范围）。 */
    private static int sampleAt(byte[] b, int off, int bps, int formatTag) {
        switch (bps) {
            case 1:
                return ((b[off] & 0xFF) - 128) << 8; // 8-bit 是无符号
            case 2:
                if (formatTag == 3) {
                    // 理论上 float 不会只占 2 字节，保险起见当整数
                    return (short) ((b[off] & 0xFF) | (b[off + 1] & 0xFF) << 8);
                }
                return (short) ((b[off] & 0xFF) | (b[off + 1] & 0xFF) << 8);
            case 3: {
                int v = (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8) | ((b[off + 2] & 0xFF) << 16);
                if ((v & 0x800000) != 0) {
                    v -= 0x1000000;
                }
                return v >> 8; // 24 → 16 bit
            }
            case 4:
                if (formatTag == 3) {
                    int bits = (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
                            | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
                    float fv = Float.intBitsToFloat(bits);
                    int v = Math.round(fv * 32767f);
                    return clamp(v);
                }
                int iv = (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
                        | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
                return clamp(iv >> 16);
            default:
                return 0;
        }
    }

    private static int readFully(RandomAccessFile raf, byte[] buf, int want) throws IOException {
        int total = 0;
        while (total < want) {
            int n;
            try {
                n = raf.read(buf, total, want - total);
            } catch (EOFException e) {
                break;
            }
            if (n < 0) {
                break;
            }
            total += n;
        }
        return total;
    }

    // ------------------------------------------------------------- resample

    /**
     * 单声道重采样。
     * <ul>
     *   <li>采样率相同：原样返回（零拷贝）。</li>
     *   <li>整数倍降采样：盒式平均（矩形低通 + 抽取），无浮点相位误差。</li>
     *   <li>其余：双精度相位的线性插值。</li>
     * </ul>
     */
    public static short[] resampleMono(short[] in, int srcRate, int dstRate) {
        if (in == null || in.length == 0 || srcRate <= 0 || dstRate <= 0 || srcRate == dstRate) {
            return in;
        }
        if (srcRate > dstRate && srcRate % dstRate == 0) {
            int f = srcRate / dstRate;
            int n = in.length / f;
            short[] out = new short[n];
            for (int k = 0; k < n; k++) {
                int s = 0;
                int base = k * f;
                for (int i = 0; i < f; i++) {
                    s += in[base + i];
                }
                out[k] = (short) clamp(s / f);
            }
            return out;
        }
        double step = (double) srcRate / dstRate;
        int n = (int) Math.floor(in.length / step);
        if (n <= 0) {
            return new short[0];
        }
        short[] out = new short[n];
        for (int k = 0; k < n; k++) {
            double pos = k * step;
            int i = (int) pos;
            double fr = pos - i;
            int a = in[i];
            int b = (i + 1 < in.length) ? in[i + 1] : a;
            out[k] = (short) clamp((int) Math.round(a + (b - a) * fr));
        }
        return out;
    }

    // ---------------------------------------------------------------- write

    /** 写 16-bit 单声道 WAV（44 字节规范头）。 */
    public static void writeMono(String path, short[] pcm, int sampleRate) throws IOException {
        if (sampleRate <= 0) {
            throw new IOException("sampleRate <= 0: " + sampleRate);
        }
        int n = pcm == null ? 0 : pcm.length;
        long dataBytes = (long) n * 2L;
        File f = new File(path);
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("无法创建目录: " + dir);
        }
        try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
            raf.setLength(0);
            byte[] h = new byte[44];
            w32(h, 0, 0x46464952L);              // "RIFF"
            w32(h, 4, Math.min(0xFFFFFFFFL, 36L + dataBytes));
            w32(h, 8, 0x45564157L);              // "WAVE"
            w32(h, 12, 0x20746D66L);             // "fmt "
            w32(h, 16, 16);                      // fmt 块长度
            w16(h, 20, 1);                       // PCM
            w16(h, 22, 1);                       // 单声道
            w32(h, 24, sampleRate);
            w32(h, 28, sampleRate * 2L);         // byte rate
            w16(h, 32, 2);                       // block align
            w16(h, 34, 16);                      // bits
            w32(h, 36, 0x61746164L);             // "data"
            w32(h, 40, Math.min(0xFFFFFFFFL, dataBytes));
            raf.write(h);
            byte[] buf = new byte[65536];
            int w = 0;
            for (int i = 0; i < n; i++) {
                int v = pcm[i];
                buf[w++] = (byte) v;
                buf[w++] = (byte) (v >> 8);
                if (w >= buf.length - 2) {
                    raf.write(buf, 0, w);
                    w = 0;
                }
            }
            if (w > 0) {
                raf.write(buf, 0, w);
            }
        }
    }

    /** 写 16-bit 双声道 WAV（左右相同），给只接受立体声的下游用。 */
    public static void writeStereo(String path, short[] mono, int sampleRate) throws IOException {
        int n = mono == null ? 0 : mono.length;
        short[] st = new short[n * 2];
        for (int i = 0; i < n; i++) {
            st[2 * i] = mono[i];
            st[2 * i + 1] = mono[i];
        }
        int sr = sampleRate;
        long dataBytes = (long) n * 4L;
        File f = new File(path);
        try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
            raf.setLength(0);
            byte[] h = new byte[44];
            w32(h, 0, 0x46464952L);
            w32(h, 4, 36L + dataBytes);
            w32(h, 8, 0x45564157L);
            w32(h, 12, 0x20746D66L);
            w32(h, 16, 16);
            w16(h, 20, 1);
            w16(h, 22, 2);
            w32(h, 24, sr);
            w32(h, 28, sr * 4L);
            w16(h, 32, 4);
            w16(h, 34, 16);
            w32(h, 36, 0x61746164L);
            w32(h, 40, dataBytes);
            raf.write(h);
            byte[] buf = new byte[65536];
            int w = 0;
            for (int i = 0; i < st.length; i++) {
                int v = st[i];
                buf[w++] = (byte) v;
                buf[w++] = (byte) (v >> 8);
                if (w >= buf.length - 2) {
                    raf.write(buf, 0, w);
                    w = 0;
                }
            }
            if (w > 0) {
                raf.write(buf, 0, w);
            }
        }
    }

    // ---------------------------------------------------------------- 小工具

    private static int clamp(int v) {
        if (v > 32767) {
            return 32767;
        }
        if (v < -32768) {
            return -32768;
        }
        return v;
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }

    private static long u32(byte[] b, int o) {
        return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8)
                | ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
    }

    private static void w16(byte[] b, int o, int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >>> 8);
    }

    private static void w32(byte[] b, int o, long v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >>> 8);
        b[o + 2] = (byte) (v >>> 16);
        b[o + 3] = (byte) (v >>> 24);
    }

    private static boolean isTag(byte[] b, int off, String ascii) {
        if (b.length < off + 4) {
            return false;
        }
        byte[] t = ascii.getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < 4; i++) {
            if (b[off + i] != t[i]) {
                return false;
            }
        }
        return true;
    }
}
