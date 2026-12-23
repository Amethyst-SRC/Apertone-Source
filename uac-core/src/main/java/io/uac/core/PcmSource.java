package io.uac.core;

/**
 * PcmSource —— 16-bit signed little-endian、交错 PCM 的只读来源抽象。
 *
 * <p>用途：把"音频样本从哪来"和"样本怎么编码/怎么落文件"解耦。
 * 目前唯一实现是 {@link UacPcmSource}（USB Audio Class 直读，绕过 AudioFlinger）；
 * 单元测试或回退路径可以给一个文件/内存实现。
 *
 * <p>线程模型：约定 {@link #read(byte[], int, int)} 由单一"读线程"循环调用
 * （{@link UacRecorder} 的后台线程），实现方不需要支持多线程并发 read；
 * 但 {@link #close()} 与 {@link #getSampleRate()}/{@link #getChannels()}/
 * {@link #isRunning()} 允许从其它线程调用。close() 必须能打断阻塞中的 read。
 *
 * <p>时间戳策略：接口本身不带时间戳。样本的时间轴完全由"累计样本数 / sampleRate"
 * 推导（见 {@link AacAudioEncoder}），因此 read() 只要保证<b>按顺序、不重复、不丢
 * 整帧</b>即可，实现方不需要附带任何时戳。
 */
public interface PcmSource {

    /**
     * 尽力读取最多 len 字节到 buf[off..)。
     *
     * <p>返回的字节数保证是"一个完整帧"的整数倍（frame = channels * 2 字节），
     * 除非返回 -1。实现方要自己暂存跨帧的零头。
     *
     * @param buf 目标缓冲
     * @param off 起始偏移
     * @param len 最多可写字节数
     * @return &gt;0 实际写入的字节数；0 表示此刻没有数据（超时/欠载，调用者可重试）；
     *         -1 表示数据流已经结束，不会再有任何数据
     */
    int read(byte[] buf, int off, int len);

    /** 采集采样率（设备真实采样率，不是编码器采样率）。 */
    int getSampleRate();

    /** 采集声道数（1 或 2；超过 2 的实现方负责降混）。 */
    int getChannels();

    /** 是否还在供数。false 表示 read() 将返回 -1 或持续 0。 */
    boolean isRunning();

    /** 关闭并释放底层资源。幂等，可从任意线程调用，必须打断阻塞中的 read。 */
    void close();
}
