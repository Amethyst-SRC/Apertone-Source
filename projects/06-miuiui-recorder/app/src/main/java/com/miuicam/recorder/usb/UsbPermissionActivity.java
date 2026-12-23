package com.miuicam.recorder.usb;

import android.app.Activity;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.util.Log;

import io.uac.core.UacManager;

/**
 * USB 设备权限的承接 Activity（透明、noHistory、无 UI）。
 *
 * <p>为什么要它：{@code UsbManager.requestPermission()} 的 PendingIntent 指向
 * BroadcastReceiver 时，部分 ROM 既不弹框也不发广播；而带
 * {@code USB_DEVICE_ATTACHED} intent-filter 的 Activity 被系统拉起时，
 * {@code UsbService} 会直接把该设备的访问权授予它。所以这条兜底路径的落点是这里：
 * 本 Activity 拿到设备后确认权限、记一笔到 {@link UacManager}，然后立刻 finish。
 *
 * <p>本类不含任何机型判断：不区分设备、不看厂商，只把结果回灌，
 * 具体能不能直采完全由 USB 描述符本身决定（UAC1 / UAC2 自动解析）。
 */
public final class UsbPermissionActivity extends Activity {

    private static final String TAG = "MCAM_USBPERM";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Intent it = getIntent();
            UsbDevice dev = it != null
                    ? (UsbDevice) it.getParcelableExtra(UsbManager.EXTRA_DEVICE) : null;
            if (dev == null) {
                // 兜底：系统拉起本 Activity 时若没带 EXTRA_DEVICE，取第一个已连接设备
                UsbManager um = (UsbManager) getSystemService(USB_SERVICE);
                if (um != null) {
                    for (UsbDevice d : um.getDeviceList().values()) {
                        dev = d;
                        break;
                    }
                }
            }
            if (dev != null) {
                UacManager mgr = UacManager.get(this);
                // 把本类登记为权限入口，让 uac-core 的"阶段 2 主动拉起"走同一条路
                mgr.setPermissionActivityClass(getClass().getName());
                boolean granted = mgr.hasPermission(dev);
                if (granted) {
                    mgr.notePermissionGranted(dev);
                }
                Log.i(TAG, "device=" + dev.getDeviceName() + " granted=" + granted);
            } else {
                Log.w(TAG, "no UsbDevice extra and no attached device");
            }
        } catch (Throwable t) {
            Log.e(TAG, "handle failed", t);
        }
        finish();
    }
}
