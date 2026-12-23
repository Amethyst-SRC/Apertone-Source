package com.miuicam.recorder.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.miuicam.recorder.usb.CameraUsbPermission;
import com.miuicam.recorder.engine.AudioChecks;
import com.nbrecorder.audio.UacDescriptors.Mode;
import com.nbrecorder.audio.UsbSession;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Active only while the video settings or a USB format picker is visible. */
final class UsbMicMonitor extends BroadcastReceiver {
    interface Listener { void onMicChanged(Info info); }

    static final class Info {
        static final Info DISCONNECTED = new Info("USB 麦克风", "未连接", null, null);
        final String name, message;
        final UsbDevice pending;
        final UsbFormats formats;
        Info(String name, String message, UsbDevice pending, UsbFormats formats) {
            this.name = name;
            this.message = message;
            this.pending = pending;
            this.formats = formats;
        }
    }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(
            r -> new Thread(r, "MCAM_UsbFormats"));
    private final Context app;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable permissionChanged = this::refresh;
    // Some devices deliver USB attach only to an activity. Also watch system audio ports.
    private final AudioDeviceCallback ports = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] inputs) {
            for (AudioDeviceInfo input : inputs) {
                int type = input.getType();
                if (input.isSource() && (type == AudioDeviceInfo.TYPE_USB_DEVICE
                        || type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_ACCESSORY)) {
                    refresh();
                    return;
                }
            }
        }
    };
    private boolean active;
    private int generation;
    private Future<?> task;

    UsbMicMonitor(Context context, Listener listener) {
        app = context.getApplicationContext();
        this.listener = listener;
    }

    void setActive(boolean enabled) {
        if (active == enabled) return;
        active = enabled;
        AudioManager audio = app.getSystemService(AudioManager.class);
        if (enabled) {
            IntentFilter filter = new IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED);
            filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(this, filter, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(this, filter);
            if (audio != null) audio.registerAudioDeviceCallback(ports, main);
            CameraUsbPermission.observeChanges(permissionChanged, true);
            refresh();
        } else {
            CameraUsbPermission.observeChanges(permissionChanged, false);
            if (audio != null) audio.unregisterAudioDeviceCallback(ports);
            app.unregisterReceiver(this);
            generation++;
            if (task != null) task.cancel(true);
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(intent.getAction())) {
            CameraUsbPermission.detached(intent.getParcelableExtra(UsbManager.EXTRA_DEVICE));
        }
        refresh();
    }

    void refresh() {
        if (!active) return;
        if (task != null) task.cancel(true);
        int token = ++generation;
        task = IO.submit(() -> {
            Info result = read();
            main.post(() -> {
                if (active && token == generation) listener.onMicChanged(result);
            });
        });
    }

    private Info read() {
        UsbManager usb = app.getSystemService(UsbManager.class);
        if (usb == null) return new Info("USB 麦克风", "设备不支持 USB 主机模式", null, null);
        Info unavailable = null;
        try {
            for (UsbDevice d : UsbSession.devices(usb)) {
                String name = d.getProductName();
                if (name == null || name.trim().isEmpty()) name = "USB 麦克风";
                else name = name.replace('\n', ' ').replace('\r', ' ').trim();
                if (!usb.hasPermission(d)) {
                    if (unavailable == null) unavailable = new Info(name, "点按授权以读取麦克风规格", d, null);
                    continue;
                }
                try {
                    // A settings transition can precede the final URB drain. Do not probe a live input.
                    long deadline=android.os.SystemClock.elapsedRealtime()+1200;
                    while(AudioChecks.inputInUse()&&android.os.SystemClock.elapsedRealtime()<deadline){
                        try{Thread.sleep(50);}catch(InterruptedException e){
                            Thread.currentThread().interrupt();return Info.DISCONNECTED;
                        }
                    }
                    if(Thread.currentThread().isInterrupted())return Info.DISCONNECTED;
                    if(AudioChecks.inputInUse())return new Info(name,"输入正在使用，结束后点按重试",null,null);
                    StringBuilder product=new StringBuilder();
                    if (!AudioChecks.acquire()) return new Info(name,"输入正在使用，结束后点按重试",null,null);
                    List<Mode> modes;
                    try {
                        modes = UsbSession.inspect(usb, d, product, () -> Thread.currentThread().isInterrupted());
                    } finally {
                        AudioChecks.releaseInspection();
                    }
                    if(product.toString().trim().length()>0)
                        name=product.toString().replace('\n',' ').replace('\r',' ').trim();
                    if (modes.isEmpty()) {
                        unavailable = new Info(name, "未找到兼容的 PCM 输入档位", null, null);
                        continue;
                    }
                    UsbFormats formats = new UsbFormats(modes);
                    return new Info(name, formats.summary, null, formats);
                } catch (IOException | RuntimeException | LinkageError ex) {
                    if(Thread.currentThread().isInterrupted())return Info.DISCONNECTED;
                    Log.w("MCAM_USB", "Could not inspect " + d.getDeviceName(), ex);
                    unavailable = new Info(name, "暂时无法读取，点按重试", null, null);
                }
            }
        } catch (RuntimeException ex) {
            Log.w("MCAM_USB", "USB enumeration failed", ex);
            return new Info("USB 麦克风", "暂时无法读取，点按重试", null, null);
        }
        return unavailable != null ? unavailable : Info.DISCONNECTED;
    }
}
