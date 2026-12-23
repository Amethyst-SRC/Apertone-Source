package com.miuicam.recorder.watermark;

import android.media.MediaMetadataRetriever;
import android.util.Log;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把 EXIF 元数据写进 MP4（不是 JPEG）—— 只做规范允许的事。
 *
 * <h3>为什么 MP4 的 EXIF 要自己写</h3>
 * Android 的 {@code ExifInterface} 只支持 JPEG/PNG/WebP/HEIF，**不支持 MP4**。
 * {@code MediaMetadataRetriever} 只读不写。而本线又不能用 {@code MediaMuxer}
 * （thyme 上 MediaCodec.configure 失败，见 M1 文档）。
 *
 * <p>所以这里在 remux 完成后，往 MP4 的 {@code moov/udta} 下插入一个
 * {@code ©xyz}-风格的自定义 box 是不合规的写法。**正确做法**是写标准的
 * {@code moov/udta/meta/ilst} iTunes 风格标签，其中：
 * <ul>
 *   <li>{@code ©mak} → Make</li>
 *   <li>{@code ©mod} → Model</li>
 *   <li>{@code ©day} → DateTimeOriginal（ISO 8601）</li>
 *   <li>{@code ©xyz} → GPS（可选）</li>
 * </ul>
 * 光圈/ISO/曝光时间在 MP4 里没有标准位置，因此按行业惯例写进
 * {@code ©cmt}（comment）字段，格式与 ffprobe 能读出的键值对一致：
 * {@code aperture=f/1.69; iso=400; exposure=1/60}。
 *
 * <h3>实现约束</h3>
 * 直接改 {@code moov} 需要重排偏移。为避免动视频数据，本实现只支持
 * **moov 在文件末尾**的布局（我们自己的 remux 输出就是这个布局：
 * {@code ftyp | mdat | moov}），并且只往 moov 内部插 udta，不改变 mdat 位置。
 */
public final class Mp4ExifWriter {

    private static final String TAG = "MCAM_MP4EXIF";

    private Mp4ExifWriter() {
    }

    /** 要写入的字段。 */
    public static final class Fields {
        public String make = "";
        public String model = "";
        /** ISO 8601，如 2026-11-22T14:50:00+0800 */
        public String dateTimeOriginal = "";
        public float aperture;
        public int iso;
        /** 曝光时间分母形式，如 "1/60"。 */
        public String exposure = "";
        public float focalLengthMm;

        @Override
        public String toString() {
            return "make=" + make + " model=" + model + " dt=" + dateTimeOriginal
                    + " f/" + aperture + " iso=" + iso + " exp=" + exposure
                    + " focal=" + focalLengthMm;
        }
    }

    /**
     * 写入 EXIF。返回是否成功（失败不影响成片可用性，只少元数据）。
     */
    public static boolean write(File mp4, Fields f) {
        if (mp4 == null || !mp4.exists() || f == null) {
            return false;
        }
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(mp4, "rw");
            long len = raf.length();

            // 1) 扫顶层 box，找 moov 与它是否在末尾
            long moovStart = -1;
            long moovSize = 0;
            long pos = 0;
            while (pos + 8 <= len) {
                raf.seek(pos);
                long size = readU32(raf);
                int type = readU32Int(raf);
                if (size == 1) {
                    size = raf.readLong();          // 64-bit largesize
                } else if (size == 0) {
                    size = len - pos;
                }
                if (size < 8) {
                    break;
                }
                if (type == fourcc("moov")) {
                    moovStart = pos;
                    moovSize = size;
                    break;
                }
                pos += size;
            }
            if (moovStart < 0) {
                Log.w(TAG, "moov not found");
                return false;
            }
            boolean moovAtEnd = (moovStart + moovSize) == len;
            if (!moovAtEnd) {
                // 不在末尾：追加 udta 会需要移动 mdat，超出本类职责范围
                Log.w(TAG, "moov not at EOF (moovEnd=" + (moovStart + moovSize)
                        + " len=" + len + ")，跳过 EXIF 写入");
                return false;
            }

            // 2) 在 moov 内找 udta；没有就追加一个
            byte[] moovTail = readBytes(raf, moovStart, (int) moovSize);
            int udtaOffsetInMoov = findBox(moovTail, 8, (int) moovSize, "udta");

            byte[] udta = buildUdta(f);
            byte[] newMoov;
            if (udtaOffsetInMoov >= 0) {
                // 已有 udta：替换（简单策略：在它前面拼新 udta，把旧的整体跳过）
                int oldUdtaSize = readSize(moovTail, udtaOffsetInMoov);
                newMoov = concat(
                        slice(moovTail, 0, udtaOffsetInMoov),
                        udta,
                        slice(moovTail, udtaOffsetInMoov + oldUdtaSize, moovTail.length));
            } else {
                // 没有 udta：插到 moov 末尾
                newMoov = concat(slice(moovTail, 0, moovTail.length), udta);
            }
            // 3) 修正 moov 的 size
            writeU32(newMoov, 0, newMoov.length);

            // 4) 覆写 moov 区（moov 在末尾，长度变化不影响 mdat）
            raf.seek(moovStart);
            raf.write(newMoov);
            raf.setLength(moovStart + newMoov.length);

            Log.i(TAG, "EXIF written: " + f + "  moov " + moovSize + " -> " + newMoov.length);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "write failed", t);
            return false;
        } finally {
            if (raf != null) {
                try {
                    raf.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    // ------------------------------------------------------------ box 构造

    private static byte[] buildUdta(Fields f) {
        // udta > meta(handler=mdir, keys, ilst)
        byte[] ilst = buildIlst(f);
        byte[] hdlr = buildHdlr();
        byte[] meta = buildBox("meta", concat(new byte[]{0, 0, 0, 0}, hdlr, ilst));
        return buildBox("udta", meta);
    }

    private static byte[] buildHdlr() {
        // hdlr（ISO 14496-12 §8.4.3）：
        //   version/flags(4) | pre_defined(4) | handler_type(4) | reserved(12) | name(变长, 以 0 结尾)
        //
        // 【踩坑】handler_type 必须是 'mdir'，且 reserved 必须是 12 字节 0。
        // 第一版写对了，但 meta box 的 version/flags 位置影响了子 box 起点：
        // meta 是 "full box"，4 字节 version/flags 之后才并列 hdlr / ilst。
        // 读取端（ffprobe）也按这个规则找子 box，两边必须一致。
        ByteBuffer bb = ByteBuffer.allocate(4 + 4 + 4 + 12 + 1);
        bb.order(ByteOrder.BIG_ENDIAN);
        bb.putInt(0);                 // version/flags
        bb.putInt(0);                 // pre_defined
        bb.put("mdir".getBytes(StandardCharsets.ISO_8859_1));
        bb.put(new byte[12]);         // reserved
        bb.put((byte) 0);             // empty name
        return buildBox("hdlr", bb.array());
    }

    private static byte[] buildIlst(Fields f) {
        byte[] mak = buildTextItem("\u00A9mak", f.make);
        byte[] mod = buildTextItem("\u00A9mod", f.model);
        byte[] day = buildTextItem("\u00A9day", f.dateTimeOriginal);
        // 光圈/ISO/曝光/焦距：MP4 无标准键，按 ffprobe 可读的键值对放 comment
        String comment = String.format(java.util.Locale.US,
                "aperture=f/%.2f; iso=%d; exposure=%s; focal=%.1fmm",
                f.aperture, f.iso, f.exposure, f.focalLengthMm);
        byte[] cmt = buildTextItem("\u00A9cmt", comment);
        return buildBox("ilst", concat(mak, mod, day, cmt));
    }

    /**
     * 构造一个 iTunes 文本项：{@code [size]['©xxx'][data box]}。
     *
     * <p>【踩坑四次，最终以 ffmpeg 的输出逐字节对齐定案 —— 这是最后一版】
     *
     * <p>权威对照（{@code ffmpeg -metadata date=... -c copy} 的输出）：
     * <pre>
     *   00 00 00 30 '©day'
     *     00 00 00 28 'data'
     *       00 00 00 01   ← version=0, flags/type=1 (UTF-8)
     *       00 00 00 00   ← locale / reserved，固定 0
     *       '2026-11-22T14:55:00+0800'   ← payload
     * </pre>
     *
     * <p>前几版分别写了 4 / 12 / 16 字节头，症状各不相同但都错：
     * <ul>
     *   <li>4 字节：ffprobe 读出的值少了开头几个字符（它按 8 字节算偏移）；</li>
     *   <li>12 / 16 字节：值是空串。</li>
     * </ul>
     * 正确是 **8 字节头**：{@code version+flags(4)} + {@code locale(4)}，然后紧跟 payload。
     *
     * <p>这条经验值得留着：MP4 box 的"头长度"不能靠猜，用 ffmpeg 生成一个参考文件
     * 再 hexdump 出 32 个字节，比查任何文档都快。
     */
    private static byte[] buildTextItem(String fourcc, String value) {
        byte[] data = value != null ? value.getBytes(StandardCharsets.UTF_8) : new byte[0];
        ByteBuffer dbb = ByteBuffer.allocate(8 + data.length);
        dbb.order(ByteOrder.BIG_ENDIAN);
        dbb.putInt(1);          // version=0, flags/type=1 (UTF-8)
        dbb.putInt(0);          // locale
        dbb.put(data);
        byte[] dataBox = buildBox("data", dbb.array());
        return buildBoxRaw(fourccBytes(fourcc), dataBox);
    }

    /** iTunes 的 '©' 是 0xA9 单字节，不是 UTF-8 的 0xC2 0xA9。 */
    private static byte[] fourccBytes(String s) {
        byte[] out = new byte[4];
        for (int i = 0; i < 4 && i < s.length(); i++) {
            char c = s.charAt(i);
            out[i] = (byte) (c <= 0xFF ? c : '?');
        }
        return out;
    }

    private static byte[] buildBox(String type, byte[] payload) {
        byte[] t = type.getBytes(StandardCharsets.ISO_8859_1);
        return buildBoxRaw(t, payload);
    }

    private static byte[] buildBoxRaw(byte[] type4, byte[] payload) {
        ByteBuffer bb = ByteBuffer.allocate(8 + payload.length);
        bb.order(ByteOrder.BIG_ENDIAN);
        bb.putInt(8 + payload.length);
        bb.put(type4, 0, 4);
        bb.put(payload);
        return bb.array();
    }

    // ------------------------------------------------------------ 工具

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int off = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, off, p.length);
            off += p.length;
        }
        return out;
    }

    private static byte[] slice(byte[] src, int from, int to) {
        if (from < 0) {
            from = 0;
        }
        if (to > src.length) {
            to = src.length;
        }
        if (to <= from) {
            return new byte[0];
        }
        byte[] out = new byte[to - from];
        System.arraycopy(src, from, out, 0, out.length);
        return out;
    }

    private static int findBox(byte[] buf, int start, int end, String type) {
        int pos = start;
        byte[] t = type.getBytes(StandardCharsets.ISO_8859_1);
        while (pos + 8 <= end) {
            int size = readSize(buf, pos);
            if (size < 8) {
                return -1;
            }
            boolean match = true;
            for (int i = 0; i < 4; i++) {
                if (buf[pos + 4 + i] != t[i]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return pos;
            }
            pos += size;
        }
        return -1;
    }

    private static int readSize(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    private static void writeU32(byte[] b, int off, int v) {
        b[off] = (byte) (v >>> 24);
        b[off + 1] = (byte) (v >>> 16);
        b[off + 2] = (byte) (v >>> 8);
        b[off + 3] = (byte) v;
    }

    private static long readU32(RandomAccessFile raf) throws java.io.IOException {
        int a = raf.read();
        int b = raf.read();
        int c = raf.read();
        int d = raf.read();
        return ((long) (a & 0xFF) << 24) | ((b & 0xFF) << 16) | ((c & 0xFF) << 8) | (d & 0xFF);
    }

    private static int readU32Int(RandomAccessFile raf) throws java.io.IOException {
        return (int) readU32(raf);
    }

    private static int fourcc(String s) {
        return (s.charAt(0) << 24) | (s.charAt(1) << 16) | (s.charAt(2) << 8) | s.charAt(3);
    }

    private static byte[] readBytes(RandomAccessFile raf, long off, int len)
            throws java.io.IOException {
        byte[] b = new byte[len];
        raf.seek(off);
        raf.readFully(b);
        return b;
    }

    /**
     * 读回成片里的元数据，供 verification 使用。
     *
     * <p>注意：{@code MediaMetadataRetriever} **没有** Make/Model 的 key
     * （只有 AUTHOR/DATE/WRITER 等）。所以这里读的是它能给的字段，
     * Make/Model 由 {@link #readIlstTags} 直接从 moov 里解析 —— 两边一起才能覆盖
     * 判据要求的六项。
     */
    public static Map<String, String> readBack(File mp4) {
        Map<String, String> out = new LinkedHashMap<>();
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(mp4.getAbsolutePath());
            putIf(out, "date", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE));
            putIf(out, "writer", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_WRITER));
            putIf(out, "duration",
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            putIf(out, "width", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            putIf(out, "height",
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
        } catch (Throwable t) {
            Log.w(TAG, "readBack failed: " + t);
        } finally {
            try {
                r.release();
            } catch (Throwable ignored) {
            }
        }
        // 直接解析 moov/udta/meta/ilst，拿 Make/Model/comment
        out.putAll(readIlstTags(mp4));
        return out;
    }

    /**
     * 从 MP4 的 {@code moov/udta/meta/ilst} 里读回我们写入的键值。
     *
     * <p>这是 {@link #readBack} 的补充路径：{@code MediaMetadataRetriever} 不暴露
     * Make/Model，所以我们自己扫 box 把 {@code ©mak / ©mod / ©day / ©cmt} 读出来。
     * 这样"写进去 → 读回来"形成闭环，判据不依赖外部工具。
     */
    public static Map<String, String> readIlstTags(File mp4) {
        Map<String, String> out = new LinkedHashMap<>();
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(mp4, "r");
            long len = raf.length();
            long pos = 0;
            long moovStart = -1;
            int moovSize = 0;
            while (pos + 8 <= len) {
                raf.seek(pos);
                long size = readU32(raf);
                int type = readU32Int(raf);
                if (size == 1) {
                    size = raf.readLong();
                } else if (size == 0) {
                    size = len - pos;
                }
                if (size < 8) {
                    break;
                }
                if (type == fourcc("moov")) {
                    moovStart = pos;
                    moovSize = (int) Math.min(size, Integer.MAX_VALUE);
                    break;
                }
                pos += size;
            }
            if (moovStart < 0) {
                return out;
            }
            byte[] moov = readBytes(raf, moovStart, moovSize);
            // 在 moov 里找 udta/meta/ilst
            int udta = findBox(moov, 8, moov.length, "udta");
            if (udta < 0) {
                return out;
            }
            int meta = findBox(moov, udta + 8, moov.length, "meta");
            if (meta < 0) {
                return out;
            }
            // meta 的 version/flags(4) 之后才是子 box
            int ilst = findBox(moov, meta + 12, moov.length, "ilst");
            if (ilst < 0) {
                return out;
            }
            // 遍历 ilst 的子项
            int p = ilst + 8;
            int ilstEnd = ilst + readSize(moov, ilst);
            while (p + 8 <= ilstEnd) {
                int itemSize = readSize(moov, p);
                if (itemSize < 8) {
                    break;
                }
                String key = new String(moov, p + 4, 4, StandardCharsets.ISO_8859_1);
                // 子 data box
                int dataOff = p + 8;
                if (dataOff + 16 <= moov.length) {
                    int dataSize = readSize(moov, dataOff);
                    // data: size(4) 'data'(4) version+flags(4) locale(4) payload
                    // payload 偏移 = 16（size+type 8 字节 + 头 8 字节）
                    int payloadOff = dataOff + 16;
                    int payloadLen = Math.max(0, dataSize - 16);
                    if (payloadOff + payloadLen <= moov.length && payloadLen > 0) {
                        String val = new String(moov, payloadOff, payloadLen,
                                StandardCharsets.UTF_8);
                        out.put(normalizeKey(key), val);
                    }
                }
                p += itemSize;
            }
        } catch (Throwable t) {
            Log.w(TAG, "readIlstTags failed: " + t);
        } finally {
            if (raf != null) {
                try {
                    raf.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    /** '©mak' → "mak"，便于断言。 */
    private static String normalizeKey(String fourcc) {
        String s = fourcc;
        if (!s.isEmpty() && (s.charAt(0) == '\u00A9' || (s.charAt(0) & 0xFF) == 0xA9)) {
            s = s.substring(1);
        }
        return s;
    }

    private static void putIf(Map<String, String> m, String k, String v) {
        if (v != null && !v.isEmpty()) {
            m.put(k, v);
        }
    }
}
