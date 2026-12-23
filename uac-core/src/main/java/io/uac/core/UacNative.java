package io.uac.core;

/**
 * USB 音频旁路驱动的 JNI 桥（native 实现在 app/src/main/cpp/usb_audio.cpp）。
 *
 * <p>数据路径：{@code UsbManager.openDevice()} → {@code UsbDeviceConnection.getFileDescriptor()}
 * → {@code libusb_wrap_sys_device()} → 自解析 UAC1/UAC2 描述符 → SET_CUR 采样率
 * → isochronous IN URB 环 → 环形缓冲（16-bit signed LE 交错 PCM）。
 *
 * <p>整条链路不经过 AudioFlinger / audioserver / USB Audio HAL / snd-usb-audio，
 * 拿到的是设备时钟域的原始 PCM，没有任何重采样。
 *
 * <p>线程模型：nativeReadBlocking 会阻塞调用线程（编码线程），其余方法都是快速返回。
 * 所有方法在 native 侧用同一组全局句柄保护，**同一时刻只支持一个 USB 设备**。
 */
public final class UacNative {

    static {
        System.loadLibrary("usbaudio");
    }

    private UacNative() {
    }

    /**
     * 用 Android 已授权的 usbfs fd 初始化 libusb 并解析描述符。
     *
     * @param fd             {@code UsbDeviceConnection.getFileDescriptor()}
     * @param rawDescriptors {@code UsbDeviceConnection.getRawDescriptors()}，仅用于日志核对
     * @return 0 成功；负值为 libusb 错误码
     */
    public static native int nativeOpen(int fd, byte[] rawDescriptors);

    /** 当前选流摘要："uac=2 rate=48000 ch=1 out_ch=1 bits=24 subframe=3 iface=1 alt=1 ep=0x81 ..." */
    public static native String nativeDeviceInfo();

    /** 完整描述符树（诊断用） */
    public static native String nativeDump();

    /** 只选流，不设采样率。返回 0 成功 */
    public static native int nativeSelectStream(int rate, int preferChannels, int preferSubframe);

    /** 选流 + SET_CUR 采样率 + 切 alt setting。返回 0 成功 */
    public static native int nativeSetStream(int rate, int preferChannels, int preferSubframe);

    /** 开 iso 环。ringMs 环形缓冲时长，pktsPerUrb 1..8。返回已提交 URB 数（>0 成功） */
    public static native int nativeStart(int ringMs, int pktsPerUrb);

    /** 非阻塞读，返回整帧对齐的字节数，0 表示暂无数据 */
    public static native int nativeRead(byte[] out, int off, int want);

    /** 阻塞读，最多等 timeoutMs（<0 = 无限）。返回字节数，0=超时，-1=已停止 */
    public static native int nativeReadBlocking(byte[] out, int off, int want, int timeoutMs);

    /** 环形缓冲里当前可读的帧数（不是字节） */
    public static native long nativeAvailable();

    /** "bytesIn=… bytesOut=… frames=… dropped=… ok=… err=… rate=… ch=… running=…" */
    public static native String nativeStats();

    /** 环形缓冲累计丢弃字节数（overrun 指标） */
    public static native long nativeDropped();

    /** 已输出的总帧数（用于对齐/漂移统计） */
    public static native long nativeFrames();

    /** 停 iso 环并回收 URB（幂等） */
    public static native void nativeStop();

    /** 停流 + 关闭 libusb 句柄和上下文（幂等） */
    public static native void nativeClose();
}
