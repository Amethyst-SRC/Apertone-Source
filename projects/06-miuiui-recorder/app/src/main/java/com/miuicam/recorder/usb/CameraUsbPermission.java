package com.miuicam.recorder.usb;

import android.app.PendingIntent;
import com.miuicam.recorder.engine.AudioJournal;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.util.Log;

import com.miuicam.recorder.settings.CameraSettings;
import com.miuicam.recorder.engine.AudioDevices;
import com.miuicam.recorder.engine.RecordService;
import com.nbrecorder.audio.UsbSession;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/** Prompts are only started by the visible camera, never by its recording worker. */
public final class CameraUsbPermission extends BroadcastReceiver {
    private static final String RESULT = com.miuicam.recorder.BuildConfig.APPLICATION_ID + ".USB_AUDIO_PERMISSION";
    private static final Set<String> requested = new HashSet<>();
    // The result receiver and visible settings run on the main thread of the same process.
    private static final Set<Runnable> settingsListeners = new CopyOnWriteArraySet<>();

    public static void observeChanges(Runnable listener, boolean active) {
        if (active) settingsListeners.add(listener);
        else settingsListeners.remove(listener);
    }

    static void notifySettings() {
        for (Runnable listener : settingsListeners) listener.run();
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!RESULT.equals(intent.getAction())) return;
        try { handlePermission(context, intent); }
        catch (RuntimeException ex) { Log.w("MCAM_USBPERM", "Permission query unavailable", ex); }
    }

    private void handlePermission(Context context, Intent intent) {
        UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager != null && device != null) {
            String cid=intent.getStringExtra("connection");
            AudioJournal journal=AudioJournal.instance;
            if(!journal.current(device,cid)||!manager.getDeviceList().containsKey(device.getDeviceName())){
                journal.mark("STALE_PERMISSION_RESULT",device,cid);return;
            }
            journal.mark(manager.hasPermission(device)?"PERMISSION_GRANTED":"PERMISSION_DENIED",device,cid);
            Log.i("MCAM_USBPERM", "USB audio permission device=" + device.getDeviceName()
                    + " granted=" + manager.hasPermission(device));
            if (manager.hasPermission(device)) RecordService.audioPermissionChanged();
            notifySettings();
        }
    }

    public static void detached(UsbDevice device) {
        if (device != null) {
            requested.remove(device.getDeviceName());
            UsbSession.forgetClock(device);
        }
    }

    public static void requestIfNeeded(Context context, CameraSettings settings) {
        try { requestVisible(context, settings); }
        catch (RuntimeException ex) { Log.w("MCAM_USBPERM", "Host query unavailable", ex); }
    }

    private static void requestVisible(Context context, CameraSettings settings) {
        if (!AudioDevices.prefersUsb(settings)) {
            requested.clear();
            return;
        }
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager == null) return;
        java.util.List<UsbDevice> devices = UsbSession.devices(manager);
        requested.retainAll(manager.getDeviceList().keySet());
        for (UsbDevice device : devices) {
            if (manager.hasPermission(device)) return;
        }
        for (UsbDevice device : devices) {
            if (!requested.contains(device.getDeviceName())) {
                request(context, device, false);
                return;
            }
        }
    }

    /** Explicit taps in settings may retry a denied permission, without changing the input route. */
    public static void request(Context context, UsbDevice device, boolean retry) {
        if (!requested.add(device.getDeviceName()) && !retry) return;
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager == null) return;
        Intent result = new Intent(context, CameraUsbPermission.class).setAction(RESULT);
        String cid=AudioJournal.instance.connection(device);
        result.putExtra(UsbManager.EXTRA_DEVICE, device).putExtra("connection",cid);
        result.setData(android.net.Uri.parse("recorder-usb://permission/"+cid));
        AudioJournal.instance.mark("PERMISSION_REQUESTED",device,cid);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        try {
            manager.requestPermission(device, PendingIntent.getBroadcast(context, device.getDeviceId(), result, flags));
        } catch (RuntimeException ex) {
            AudioJournal.instance.mark("PERMISSION_REQUEST_FAILED",device,cid);
            Log.w("MCAM_USBPERM", "Permission request failed for " + device.getDeviceName(), ex);
        }
    }
}
