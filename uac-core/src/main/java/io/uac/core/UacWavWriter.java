package io.uac.core;

/**
 * 原生 WAV 落盘（不依赖 MediaCodec / MediaMuxer）。
 *
 * <p>本机（Xiaomi HyperOS / Android 13，thyme）的 Java 媒体栈整体不可用：
 * {@code MediaCodec.createXxx()} 与 {@code MediaMuxer.addTrack()} 都会在
 * {@code android::MediaCodec} 构造里触发 SEGV（系统语音助手也崩在同一地址），
 * 所以"USB PCM → MediaCodec AAC → MediaMuxer"这条链在这台机器上无法使用。
 *
 * <p>这个类提供一条只依赖 POSIX 文件 IO 的出口：native 环形缓冲直接写 WAV。
 * WAV 是无损容器，可被 ffmpeg/ffprobe/Audacity 直接验证采样率、声道、帧数与电平，
 * 用来证明 UAC 直读链路（绕过 AudioFlinger / HAL / SRC）确实在工作。
 *
 * <p>线程模型：{@code needleWrite} 只由采集线程调用；打开/关闭由主线程调用。
 */
public final class UacWavWriter {

    static {
        System.loadLibrary("usbaudio");
    }

    private UacWavWriter() {
    }

    /**
     * 创建 WAV 并写入 44 字节头。重复调用返回 -1。
     *
     * @param sampleRate 设备实际采样率
     * @param channels   输出声道数（1 或 2）
     * @return 0 成功
     */
    public static native int nativeOpen(String path, int sampleRate, int channels);

    /** 追加 PCM（16-bit signed LE 交错）。返回实际写入字节数。 */
    public static native int nativeWrite(byte[] data, int off, int len);

    /** 已写入的音频数据字节数（不含 44 字节头）。 */
    public static native long nativeBytes();

    /** 当前文件路径（未打开时为空串）。 */
    public static native String nativePath();

    /** 回填长度并关闭（幂等）。 */
    public static native void nativeClose();
}
