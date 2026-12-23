package com.miuicam.recorder.engine;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import com.miuicam.recorder.MainActivity;
import com.miuicam.recorder.R;

/** Camera foreground service. USB loss affects the source within the same take. */
public class RecordService extends Service {

    private static final String TAG = "MCAM_SVC";
    public static final String CHANNEL_ID = "recording";
    public static final int NOTIF_ID = 0x0601;

    public static final String ACTION_START = com.miuicam.recorder.BuildConfig.APPLICATION_ID + ".action.START";
    public static final String ACTION_STOP = com.miuicam.recorder.BuildConfig.APPLICATION_ID + ".action.STOP";

    /** 由 MainActivity 注入的引擎引用；服务只转发 USB 事件。 */
    private static volatile RecorderEngine sEngine;

    private BroadcastReceiver usbReceiver;
    public static final String WANT_AUDIO = "audio";

    public static void attachEngine(RecorderEngine e) {
        sEngine = e;
    }

    static void retryPreview(RecordingAudio expected) {
        RecorderEngine engine = sEngine;
        if (engine != null) engine.retryPreview(expected);
    }

    public static void audioPermissionChanged() {
        RecorderEngine engine = sEngine;
        if (engine != null) engine.refreshPreviewInput();
    }

    public static void detachEngine() {
        sEngine = null;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            int types = CaptureAccess.types(
                    checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                    checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                    intent != null && intent.getBooleanExtra(WANT_AUDIO, false),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            if (types == 0) throw new SecurityException("Camera unavailable");
            createChannel();
            startInForeground(types);
            if (usbReceiver == null) registerUsbReceiver();
        } catch (RuntimeException ex) {
            Log.w(TAG, "Foreground promotion refused", ex);
            stopForeground(true);
            stopSelf(startId);
            android.widget.Toast.makeText(this, "前台服务不可用，请在前台拍摄", android.widget.Toast.LENGTH_LONG).show();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (usbReceiver != null) {
            try {
                unregisterReceiver(usbReceiver);
            } catch (Throwable ignored) {
            }
            usbReceiver = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------ 通知

    private void startInForeground(int type) {
        Intent open = new Intent(this, MainActivity.class);
        int piFlags = Build.VERSION.SDK_INT >= 23
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, piFlags);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle(getString(R.string.notif_recording_title))
                .setContentText(getString(R.string.notif_recording_text))
                .setContentIntent(pi)
                .setOngoing(true);
        Notification n = b.build();

        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIF_ID, n, type);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                getString(R.string.notif_channel_recording), NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    // ------------------------------------------------------------ USB 热插拔

    private void registerUsbReceiver() {
        usbReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String a = intent != null ? intent.getAction() : null;
                if (a == null) {
                    return;
                }
                UsbDevice dev = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                Log.i(TAG, "usb event " + a + " device="
                        + (dev != null ? dev.getDeviceName() : "null"));
                RecorderEngine e = sEngine;
                if (e == null) {
                    return;
                }
                if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(a)) {
                    // 断开时继续同段录像，尝试系统回退
                    com.miuicam.recorder.usb.CameraUsbPermission.detached(dev);
                    e.onUsbTopologyChanged(dev, true);
                } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(a)) {
                    // 仅空闲预览可以重选，保留录制中的健康输入
                    e.onUsbTopologyChanged(dev, false);
                    if (e.canRequestUsbPermission()) {
                        com.miuicam.recorder.usb.CameraUsbPermission.requestIfNeeded(context,
                                new com.miuicam.recorder.settings.CameraSettings(context));
                    }
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                // USB 插拔是系统广播，必须 EXPORTED 才能收到
                registerReceiver(usbReceiver, f, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(usbReceiver, f);
            }
        } catch (Throwable t) {
            Log.w(TAG, "register usb receiver failed: " + t);
        }
    }
}
