package io.uac.core;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * USB 音频设备门面：枚举 / 授权 / 打开 / 交给 native。
 *
 * <p>关键约束（踩过的坑，来自 Audio_Drive 实测）：
 * <ul>
 *   <li>{@link UsbDeviceConnection} **必须被强引用持有**，一旦被 GC 回收，fd 关闭，
 *       libusb 句柄立刻失效（后续 submit 全部报 -ENODEV / -99）。</li>
 *   <li>授权是异步的：{@code requestPermission} 之后要等 {@code ACTION_USB_PERMISSION} 广播，
 *       不能在同一个调用里假设已授权。</li>
 *   <li>本类不做任何录音逻辑，只负责把 fd 递进 native 并保持生命周期。</li>
 * </ul>
 *
 * <p>线程模型：所有方法都可以在主线程调用（openDevice 会做少量磁盘/内核操作，通常 <20ms）。
 * 唯一的回调 {@link PermissionCallback} 在主线程触发。
 */
public final class UacManager {

    private static final String TAG = "UacManager";
    private static final String ACTION_USB_PERMISSION =
            "io.uac.core.USB_PERMISSION";

    /** 授权回调 */
    public interface PermissionCallback {
        void onPermissionResult(UsbDevice device, boolean granted);
    }

    /** 设备摘要，供 UI / 日志使用 */
    public static final class DeviceInfo {
        public final UsbDevice device;
        public final String name;
        public final int vendorId;
        public final int productId;
        public final int audioStreamingInterfaces;
        public final boolean hasInputEndpoint;

        DeviceInfo(UsbDevice d, int asIfaces, boolean hasIn) {
            this.device = d;
            this.name = d.getProductName() != null ? d.getProductName() : d.getDeviceName();
            this.vendorId = d.getVendorId();
            this.productId = d.getProductId();
            this.audioStreamingInterfaces = asIfaces;
            this.hasInputEndpoint = hasIn;
        }

        @Override
        public String toString() {
            return String.format("%s [%04x:%04x] AS-if=%d in-ep=%s",
                    name, vendorId, productId, audioStreamingInterfaces, hasInputEndpoint);
        }
    }

    private static UacManager sInstance;

    private final Context appContext;
    private final UsbManager usbManager;

    // 必须强引用：GC 掉就丢 fd
    private UsbDeviceConnection connection;
    private UsbDevice openDevice;
    private boolean nativeOpened;

    /** 宿主注入的 USB 授权入口 Activity（见 setPermissionActivityClass） */
    private String permissionActivityClass;

    private PermissionCallback pendingCallback;
    private UsbDevice pendingDevice;
    private boolean receiverRegistered;

    /**
     * 本进程内"已经确认授权"的设备（deviceId 集合）。
     *
     * <p>背景：部分 ROM（实测 Xiaomi HyperOS / Android 13）上 {@code requestPermission} 不弹框、
     * 广播也收不到，但通过 {@code USB_DEVICE_ATTACHED} 启动带 intent-filter 的 Activity 时
     * 系统会授予该 Activity 对应设备的访问权。{@code UsbPermissionActivity} 确认拿到权限后
     * 调用 {@link #notePermissionGranted(UsbDevice)} 记一笔，避免再次探测失败。
     */
    private final java.util.Set<Integer> grantedDeviceIds =
            java.util.Collections.synchronizedSet(new java.util.HashSet<Integer>());

    private final BroadcastReceiver permissionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (ACTION_USB_PERMISSION.equals(action)) {
                UsbDevice dev = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                Log.i(TAG, "permission broadcast: " + dev + " granted=" + granted);
                deliverPermission(dev != null ? dev : pendingDevice, granted);
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                UsbDevice dev = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (dev != null && isSameDevice(dev, openDevice)) {
                    Log.w(TAG, "open device detached → closing");
                    close();
                }
            }
        }
    };

    private UacManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.usbManager = (UsbManager) appContext.getSystemService(Context.USB_SERVICE);
    }

    public static synchronized UacManager get(Context context) {
        if (sInstance == null) sInstance = new UacManager(context);
        return sInstance;
    }

    // ------------------------------------------------------------------ 枚举

    /** 是否声明了 USB host 特性（设备没有 OTG 时直接给 UI 提示） */
    public boolean hasUsbHostSupport() {
        return appContext.getPackageManager()
                .hasSystemFeature(PackageManager.FEATURE_USB_HOST);
    }

    /** 列出当前插着的、带 AudioStreaming(IN) 端点的 USB 设备 */
    public List<DeviceInfo> listAudioInputDevices() {
        List<DeviceInfo> out = new ArrayList<>();
        if (usbManager == null) return out;
        HashMap<String, UsbDevice> all = usbManager.getDeviceList();
        if (all == null) return out;
        for (Map.Entry<String, UsbDevice> e : all.entrySet()) {
            UsbDevice d = e.getValue();
            int asIf = 0;
            boolean hasIn = false;
            for (int i = 0; i < d.getInterfaceCount(); i++) {
                UsbInterface itf = d.getInterface(i);
                if (itf.getInterfaceClass() == UsbConstants.USB_CLASS_AUDIO
                        && itf.getInterfaceSubclass() == 2) {   // AudioStreaming
                    asIf++;
                    for (int p = 0; p < itf.getEndpointCount(); p++) {
                        if (itf.getEndpoint(p).getDirection() == UsbConstants.USB_DIR_IN) hasIn = true;
                    }
                }
            }
            if (hasIn) out.add(new DeviceInfo(d, asIf, true));
        }
        return out;
    }

    /** 任意 USB 音频设备（含只有 playback 的），用于 UI 提示排查 */
    public List<DeviceInfo> listAllUsbAudioDevices() {
        List<DeviceInfo> out = new ArrayList<>();
        if (usbManager == null) return out;
        for (UsbDevice d : usbManager.getDeviceList().values()) {
            int asIf = 0;
            for (int i = 0; i < d.getInterfaceCount(); i++) {
                UsbInterface itf = d.getInterface(i);
                if (itf.getInterfaceClass() == UsbConstants.USB_CLASS_AUDIO) asIf++;
            }
            if (asIf > 0) out.add(new DeviceInfo(d, asIf, false));
        }
        return out;
    }

    public boolean hasPermission(UsbDevice device) {
        if (usbManager == null || device == null) return false;
        if (usbManager.hasPermission(device)) return true;
        return grantedDeviceIds.contains(device.getDeviceId());
    }

    /**
     * 记录"该设备已授权"。由 {@link UsbPermissionActivity} 在系统确实授予访问权后调用。
     * 同一 deviceId 重复调用是幂等的。
     */
    public void notePermissionGranted(UsbDevice device) {
        if (device == null) return;
        grantedDeviceIds.add(device.getDeviceId());
        Log.i(TAG, "notePermissionGranted deviceId=" + device.getDeviceId()
                + " (" + device.getDeviceName() + ")");
    }

    /** 设备拔出/关闭后清掉缓存，避免 deviceId 复用导致误判 */
    private void forgetPermission(UsbDevice device) {
        if (device != null) grantedDeviceIds.remove(device.getDeviceId());
    }

    // ------------------------------------------------------------------ 授权

    /**
     * 异步申请 USB 权限。已授权时回调会立刻以 granted=true 触发。
     * 需要调用方保证同一时刻只有一个 pending 请求。
     */
    public void requestPermission(UsbDevice device, PermissionCallback callback) {
        if (usbManager == null || device == null) {
            if (callback != null) callback.onPermissionResult(device, false);
            return;
        }
        if (usbManager.hasPermission(device)) {
            if (callback != null) callback.onPermissionResult(device, true);
            return;
        }
        registerReceiverIfNeeded();
        pendingCallback = callback;
        pendingDevice = device;

        Intent intent = new Intent(ACTION_USB_PERMISSION).setPackage(appContext.getPackageName());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(appContext, 0, intent, flags);
        usbManager.requestPermission(device, pi);
        Log.i(TAG, "requestPermission sent for " + device.getDeviceName());
    }

    private void deliverPermission(UsbDevice device, boolean granted) {
        PermissionCallback cb = pendingCallback;
        pendingCallback = null;
        pendingDevice = null;
        if (cb != null) cb.onPermissionResult(device, granted);
    }

    // ------------------------------------------------------------------ 授权兜底

    /**
     * 宿主提供的"USB 授权入口 Activity"（可为空）。
     *
     * <p>为什么需要：部分 ROM（实测 Xiaomi HyperOS）上 {@code UsbManager.requestPermission()}
     * 返回了但系统既不弹框也不发广播；而带 {@code USB_DEVICE_ATTACHED} intent-filter 的 Activity
     * 被系统作为"打开该 USB 设备"的目标启动时，系统会**自动**给这个 Activity 授予该设备的访问权
     * （UsbService.grantPermissionToActivity）。所以超时兜底就是主动 startActivity 我们自己那个
     * 无 UI 的授权入口，而不是去猜 ROM。
     *
     * <p>uac-core 不认识宿主类名，由宿主通过这里注入（不注入 = 跳过该兜底步骤）。
     */
    public void setPermissionActivityClass(String fqcn) {
        this.permissionActivityClass = fqcn;
    }

    public String getPermissionActivityClass() {
        return permissionActivityClass;
    }

    /**
     * 带兜底与重试的授权请求（异步，回调在主线程）。
     *
     * <p>三个阶段，任何一步成功即回调 granted=true：
     * <ol>
     *   <li>{@code requestPermission()} + 等广播；</li>
     *   <li>超时 → startActivity(授权入口 Activity)，系统自动授权；</li>
     *   <li>再超时 → 直接 re-check {@link UsbManager#hasPermission}（部分 ROM 静默授权），
     *       仍失败则回调 granted=false（交策略层降级到 AD-3 旁挂）。</li>
     * </ol>
     *
     * @param timeoutMs 单个阶段的最长等待（默认 1500ms）
     */
    public void requestPermissionRobust(final UsbDevice device, final PermissionCallback callback,
                                        long timeoutMs) {
        if (usbManager == null || device == null) {
            if (callback != null) callback.onPermissionResult(device, false);
            return;
        }
        if (hasPermission(device)) {
            if (callback != null) callback.onPermissionResult(device, true);
            return;
        }
        final long stage = timeoutMs > 0 ? timeoutMs : 1500L;
        final Handler main = new Handler(Looper.getMainLooper());

        requestPermission(device, new PermissionCallback() {
            @Override
            public void onPermissionResult(UsbDevice d, boolean granted) {
                if (granted || callback == null) {
                    if (callback != null) callback.onPermissionResult(d, granted);
                    return;
                }
                // 阶段 2：主动拉起授权入口 Activity
                launchPermissionActivity(d);
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        // 阶段 3：静默授权 re-check
                        if (hasPermission(device)) {
                            notePermissionGranted(device);
                            callback.onPermissionResult(device, true);
                        } else {
                            callback.onPermissionResult(device, false);
                        }
                    }
                }, stage);
            }
        });
        // 阶段 1 的超时：广播一直不来（HyperOS 常见）时不能无限等
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (pendingDevice != null && pendingCallback != null) {
                    Log.w(TAG, "permission broadcast timeout for " + device.getDeviceName());
                    PermissionCallback stuck = pendingCallback;
                    pendingCallback = null;
                    pendingDevice = null;
                    stuck.onPermissionResult(device, false);
                }
            }
        }, stage);
    }

    /** 启动宿主注入的授权入口 Activity（未注入则静默跳过）。 */
    private void launchPermissionActivity(UsbDevice device) {
        final String fqcn = permissionActivityClass;
        if (fqcn == null || fqcn.isEmpty()) {
            Log.i(TAG, "no permission activity configured, skipping fallback");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setClassName(appContext, fqcn);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.putExtra(UsbManager.EXTRA_DEVICE, device);
            i.putExtra("vendor", device.getVendorId());
            i.putExtra("product", device.getProductId());
            appContext.startActivity(i);
            Log.i(TAG, "launched permission activity " + fqcn + " for " + device.getDeviceName());
        } catch (Throwable t) {
            Log.w(TAG, "launchPermissionActivity failed: " + t);
        }
    }

    private void registerReceiverIfNeeded() {
        if (receiverRegistered) return;
        IntentFilter f = new IntentFilter();
        f.addAction(ACTION_USB_PERMISSION);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) {
            // MUST be RECEIVER_EXPORTED: since Android 13 (and enforced for targetSdk 34+),
            // RECEIVER_NOT_EXPORTED filters out *system* broadcasts too. The USB permission
            // result is delivered by the system as a protected broadcast carrying our
            // PendingIntent, so NOT_EXPORTED would make us silently miss it - the system then
            // treats the grant as unconfirmed and drops it (observed on Xiaomi HyperOS 13:
            // UsbPermissionActivity finishes but hasPermission() stays false).
            appContext.registerReceiver(permissionReceiver, f, Context.RECEIVER_EXPORTED);
        } else {
            appContext.registerReceiver(permissionReceiver, f);
        }
        receiverRegistered = true;
    }

    // ------------------------------------------------------------------ 打开 / 关闭

    /**
     * 打开设备并把 fd 交给 native（内部完成描述符解析，此时还没选流）。
     *
     * @return 0 成功；否则为错误码（-1 未授权/无连接，其它为 libusb 错误码）
     */
    public synchronized int open(UsbDevice device) {
        if (device == null) return -1;
        if (connection != null) {
            if (isSameDevice(device, openDevice)) return 0;
            close();
        }
        if (!hasPermission(device)) {
            Log.w(TAG, "open(): no permission for " + device.getDeviceName());
            return -1;
        }
        UsbDeviceConnection conn = usbManager.openDevice(device);
        if (conn == null) {
            Log.e(TAG, "openDevice() returned null");
            return -1;
        }
        // ★ 强引用，绝不能丢
        connection = conn;
        openDevice = device;

        byte[] raw = null;
        try {
            raw = conn.getRawDescriptors();
        } catch (Exception e) {
            Log.w(TAG, "getRawDescriptors failed: " + e);
        }
        int rc = UacNative.nativeOpen(conn.getFileDescriptor(), raw);
        nativeOpened = (rc == 0);
        Log.i(TAG, "nativeOpen rc=" + rc + " fd=" + conn.getFileDescriptor()
                + " raw=" + (raw != null ? raw.length : 0) + "B");
        if (rc != 0) {
            close();
            return rc;
        }
        Log.i(TAG, "device info: " + UacNative.nativeDeviceInfo());
        return 0;
    }

    /** native 句柄是否已经建好 */
    public boolean isNativeOpen() {
        return nativeOpened;
    }

    /**
     * 只关闭 native 侧（libusb 句柄/上下文），保留 {@link UsbDeviceConnection} 与 fd。
     * 给"先停流、稍后再整设备关闭"的收尾路径用，避免二次 close 竞态。
     */
    public synchronized void closeNativeOnly() {
        try {
            if (nativeOpened) UacNative.nativeClose();
        } catch (Throwable t) {
            Log.w(TAG, "nativeClose failed: " + t);
        }
        nativeOpened = false;
    }

    public UsbDevice getOpenDevice() {
        return openDevice;
    }

    public synchronized void close() {
        try {
            if (nativeOpened) UacNative.nativeClose();
        } catch (Throwable t) {
            Log.w(TAG, "nativeClose failed: " + t);
        }
        nativeOpened = false;
        if (connection != null) {
            try {
                connection.close();
            } catch (Throwable ignored) {
            }
        }
        forgetPermission(openDevice);
        connection = null;
        openDevice = null;
        Log.i(TAG, "closed");
    }

    // ------------------------------------------------------------------ 选流 / 起停

    /** 选流摘要，格式见 {@link UacNative#nativeDeviceInfo()} */
    public String deviceInfo() {
        return nativeOpened ? UacNative.nativeDeviceInfo() : "not open";
    }

    public String dump() {
        return nativeOpened ? UacNative.nativeDump() : "not open";
    }

    public String stats() {
        return nativeOpened ? UacNative.nativeStats() : "not open";
    }

    /** 选流并设采样率，返回 0 成功 */
    public int configure(int sampleRate, int preferChannels, int preferSubframe) {
        if (!nativeOpened) return -1;
        return UacNative.nativeSetStream(sampleRate, preferChannels, preferSubframe);
    }

    public boolean start(int ringMs, int packetsPerUrb) {
        if (!nativeOpened) return false;
        return UacNative.nativeStart(ringMs, packetsPerUrb) > 0;
    }

    public void stop() {
        if (nativeOpened) UacNative.nativeStop();
    }

    /**
     * 从 "uac=… rate=… ch=… out_ch=… …" 里取某个字段。
     * native 不返回 Json，避免在 JNI 里拼字符串，这里做个简单解析。
     */
    public static String field(String info, String key) {
        if (info == null) return null;
        String[] parts = info.split(" ");
        for (String p : parts) {
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).equals(key)) return p.substring(eq + 1);
        }
        return null;
    }

    public static int intField(String info, String key, int def) {
        try {
            String v = field(info, key);
            return v == null ? def : Integer.parseInt(v);
        } catch (Exception e) {
            return def;
        }
    }

    private static boolean isSameDevice(UsbDevice a, UsbDevice b) {
        if (a == null || b == null) return false;
        return a.getDeviceId() == b.getDeviceId()
                && a.getVendorId() == b.getVendorId()
                && a.getProductId() == b.getProductId();
    }
}
