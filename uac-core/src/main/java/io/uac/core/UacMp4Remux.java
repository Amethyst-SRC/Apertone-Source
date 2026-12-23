package io.uac.core;

/**
 * 原生 MP4 合成器（不依赖 MediaCodec / MediaMuxer）。
 *
 * <p>本机（Xiaomi HyperOS / Android 13, thyme）的 Java 媒体栈不可用：{@code MediaMuxer.addTrack()}
 * 和 {@code MediaCodec.createXxx()} 都会在 {@code android::MediaCodec} 构造里 SEGV。
 * 所以用纯文件 IO 重写容器：
 *
 * <pre>
 *   ftyp | mdat(视频轨 sample 字节按 chunk 顺序搬移) + mdat(PCM) | moov(重建)
 * </pre>
 *
 * <p>输入**不假设**任何布局：moov 前置/后置、多个 mdat、多 chunk（stsc 多 entry）、
 * co64、64-bit box、ctts/edts/stss 等都在支持范围内；只保留第一条视频 trak，
 * 其余 trak（相机自带的音轨）丢弃 —— 这正是 AD-3 旁挂"替换音轨"要的语义。
 *
 * <p>视频轨**零重编码**（H.264 sample 原字节拷贝），音频轨写成未压缩 PCM
 * （QuickTime {@code sowt} = 16-bit little-endian 交错），因为 AAC 需要 MediaCodec。
 *
 * <p>全程流式（fd + 64 位偏移），不把 mdat 读进内存，支持 &gt;4 GB 输入/输出。
 */
public final class UacMp4Remux {

    static {
        System.loadLibrary("usbaudio");
    }

    private UacMp4Remux() {
    }

    /**
     * 把视频 MP4 与 WAV（16-bit PCM）合成单文件 MP4（音频相对视频偏移 0）。
     *
     * @param videoMp4 任意布局的 MP4（含相机自带音轨也可，音轨会被丢弃）
     * @param wavPath  USB 直读的 WAV（16-bit PCM，1/2 声道）
     * @param outMp4   输出路径（会覆盖）
     * @return 0 成功；-1 参数错误；-2 视频解析失败；-3 读写失败；-4 WAV 不支持
     */
    public static native int nativeRemux(String videoMp4, String wavPath, String outMp4);

    /**
     * 带音频时间偏移的合成（AD-3 旁挂用）。
     *
     * @param audioOffsetUs &gt;0：音频轨相对视频延迟该值（补"先按录像后开麦"的偏差）；
     *                      &lt;0：裁掉音频开头相应时长；0：与 {@link #nativeRemux} 等价
     * @return 同 {@link #nativeRemux}
     */
    public static native int nativeRemuxEx(String videoMp4, String wavPath, String outMp4,
                                           long audioOffsetUs);
}
