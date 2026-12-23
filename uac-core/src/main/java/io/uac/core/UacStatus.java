package io.uac.core;

/**
 * UAC 采集链路的状态码。
 *
 * <h3>为什么要状态码，而不是布尔值</h3>
 * 上层（Open Camera / hook 模块 / 旁挂编排）需要决定"下一步走哪条路"，而失败原因是决策依据：
 * <ul>
 *   <li>{@link #NEED_PERMISSION} → 弹/预授 USB 授权，重试即可</li>
 *   <li>{@link #RATE_STALL} → 设备固定速率，不是错误，继续用原生速率</li>
 *   <li>{@link #ZERO_PACKETS} → 设备枚举成功但不出数据（典型：UMIK-1 一类），策略层转 AD-3 旁挂
 *       或退回系统链路；<b>不允许</b>按 VID 拉黑设备</li>
 *   <li>{@link #ENCODE_RATE_UNAVAILABLE} → 本机 AAC 编码器不支持该采样率，落 WAV</li>
 * </ul>
 *
 * <p>这些都是"行为探测"的结果，与机型 / ROM / 设备型号无关。
 */
public enum UacStatus {

    /** 还没开始 */
    IDLE(0, "idle"),
    /** 已起流，正常供数 */
    RUNNING(1, "running"),
    /** 本机没有 USB host / OTG 能力 */
    NO_HOST(2, "no usb host"),
    /** 没有插着带录音端点的 UAC 设备 */
    NO_DEVICE(3, "no uac device"),
    /** 设备在线但本进程没有访问授权 */
    NEED_PERMISSION(4, "need permission"),
    /** openDevice / libusb 打不开（多为 fd 或内核占用） */
    OPEN_FAILED(5, "open failed"),
    /** 控制传输失败（选流） */
    STREAM_FAILED(6, "stream select failed"),
    /**
     * 设备 STALL 了 SET_CUR 采样率请求 → 设备固定速率。
     * 这不是错误：保持设备原生速率继续。
     */
    RATE_STALL(7, "rate control stalled (device fixed rate)"),
    /** iso 环起不来 */
    RING_FAILED(8, "iso ring start failed"),
    /**
     * 枚举成功但连续多个 URB 零数据。行为探测结论：这台设备在这个配置下不出数据。
     * 策略层应据此转旁挂/系统链路，而不是把设备按 VID 拉黑。
     */
    ZERO_PACKETS(9, "zero packets from device"),
    /** 设备在录制中被拔出 */
    DETACHED(10, "device detached"),
    /** 本机 AAC 编码器不支持可用采样率（含交集为空）→ 自动落 WAV */
    ENCODE_RATE_UNAVAILABLE(11, "aac encode rate unavailable"),
    /** 编码器初始化/运行失败 */
    ENCODER_FAILED(12, "encoder failed"),
    /** 文件 IO 失败（WAV/临时文件） */
    IO_FAILED(13, "io failed"),
    /** 正常结束（stop 且收到过数据） */
    ENDED(14, "ended"),
    /** 正常结束但一帧都没收到 */
    EMPTY(15, "ended without data"),
    /** 上层主动放弃 */
    ABORTED(16, "aborted");

    public final int code;
    public final String text;

    UacStatus(int code, String text) {
        this.code = code;
        this.text = text;
    }

    /** 是否属于"链路不可用但不算 bug"的情形（策略层应降级）。 */
    public boolean isDegradable() {
        switch (this) {
            case NO_HOST:
            case NO_DEVICE:
            case NEED_PERMISSION:
            case OPEN_FAILED:
            case STREAM_FAILED:
            case RING_FAILED:
            case ZERO_PACKETS:
            case DETACHED:
            case ENCODE_RATE_UNAVAILABLE:
            case ENCODER_FAILED:
            case IO_FAILED:
                return true;
            default:
                return false;
        }
    }

    @Override
    public String toString() {
        return name() + "(" + code + ", " + text + ")";
    }
}
