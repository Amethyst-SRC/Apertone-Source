package com.miuicam.recorder.engine;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.widget.Toast;
import java.io.IOException;

import com.miuicam.recorder.settings.CameraPalette;
import com.miuicam.recorder.settings.CameraSettings;
import java.util.ArrayList;
import java.util.List;

/** Device identities come from Android AudioManager and never from an assumed default route. */
public final class AudioDevices {
    public static final String INPUT = "audio.input";
    public static final String AUTO = "自动";
    public static final String SYSTEM = "系统默认";
    public static final String PHONE = "手机麦克风";
    public static final String USB = "USB UAC";
    public static final String BLUETOOTH = "蓝牙麦克风";
    public static final String MONITOR = "audio.monitor.enabled";
    public static final String OUTPUT = "audio.monitor.device";

    private AudioDevices() {}

    public static boolean prefersUsb(CameraSettings settings) {
        String input = settings.get(INPUT, AUTO);
        return USB.equals(input) || (AUTO.equals(input) && "true".equals(settings.get("uac.enabled", "true")));
    }

    static boolean bluetoothMic(int type) {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLE_HEADSET;
    }

    /** Share communication routing when the same headset supplies input and monitoring. */
    static final class CommunicationRoute implements AutoCloseable {
        private static CommunicationRoute active;
        private final AudioManager manager;
        private final int outputId;
        private int references = 1;

        private CommunicationRoute(AudioManager manager, int outputId) {
            this.manager = manager;
            this.outputId = outputId;
        }

        static synchronized CommunicationRoute acquire(AudioManager manager, AudioDeviceInfo output)
                throws IOException {
            if (active != null) {
                if (output != null && active.outputId != -1 && active.outputId != output.getId())
                    throw new IOException("Another Bluetooth communication device is in use");
                active.references++;
                return active;
            }
            if (manager.getMode() != AudioManager.MODE_NORMAL)
                throw new IOException("Communication audio is in use");
            AudioDeviceInfo target = null;
            if (Build.VERSION.SDK_INT >= 31) {
                for (AudioDeviceInfo device : manager.getAvailableCommunicationDevices()) {
                    if (bluetoothMic(device.getType()) && (output == null || output.getId() == device.getId())) {
                        target = device;
                        break;
                    }
                }
                if (target == null) throw new IOException("No connected communication headset");
            } else if (!manager.isBluetoothScoAvailableOffCall()) {
                throw new IOException("Bluetooth calls unavailable on this device");
            }
            manager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            boolean selected = false;
            try {
                if (Build.VERSION.SDK_INT >= 31) {
                    if (!manager.setCommunicationDevice(target))
                        throw new IOException("Bluetooth communication route refused");
                } else {
                    manager.startBluetoothSco();
                }
                selected = true;
                active = new CommunicationRoute(manager, target != null ? target.getId()
                        : output != null ? output.getId() : -1);
                return active;
            } finally {
                if (!selected) manager.setMode(AudioManager.MODE_NORMAL);
            }
        }

        @Override public void close() {
            synchronized (CommunicationRoute.class) {
                if (--references != 0) return;
                active = null;
                try {
                    if (Build.VERSION.SDK_INT >= 31) manager.clearCommunicationDevice();
                    else manager.stopBluetoothSco();
                } finally {
                    if (manager.getMode() == AudioManager.MODE_IN_COMMUNICATION)
                        manager.setMode(AudioManager.MODE_NORMAL);
                }
            }
        }
    }

    static boolean privateOutput(int type) {
        return bluetoothMic(type) || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                || type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_DEVICE;
    }

    static AudioDeviceInfo input(AudioManager manager, boolean bluetooth) {
        if (manager != null) for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if (bluetooth ? bluetoothMic(device.getType()) : device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC)
                return device;
        }
        return null;
    }

    static AudioDeviceInfo output(AudioManager manager, String key) {
        if (manager != null && !key.isEmpty())
            for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
                if (privateOutput(device.getType()) && key.equals(identity(device))) return device;
        return null;
    }

    static String identity(AudioDeviceInfo device) {
        String address = Build.VERSION.SDK_INT >= 28 ? device.getAddress() : "";
        return device.getType() + "|" + (address.isEmpty() ? device.getProductName() : address);
    }

    private static String label(AudioDeviceInfo device) {
        switch (device.getType()) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return device.getProductName() + " · 蓝牙媒体";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return device.getProductName() + " · 蓝牙通话";
            case AudioDeviceInfo.TYPE_BLE_HEADSET: return device.getProductName() + " · 蓝牙 LE";
            default: return device.getProductName().toString();
        }
    }

    public static String outputLabel(Context context, CameraSettings settings) {
        String key = settings.get(OUTPUT, "");
        AudioDeviceInfo selected = output(context.getSystemService(AudioManager.class), key);
        return selected == null ? (key.isEmpty() ? "未选择" : "设备未连接") : label(selected);
    }

    public static void chooseOutput(Activity activity, CameraSettings settings, Runnable changed) {
        AudioManager manager = activity.getSystemService(AudioManager.class);
        List<AudioDeviceInfo> devices = new ArrayList<>();
        if (manager != null) for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
            if (privateOutput(device.getType())) devices.add(device);
        if (devices.isEmpty()) {
            Toast.makeText(activity, "请连接有线、USB 或蓝牙耳机", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[devices.size()];
        String selected = settings.get(OUTPUT, "");
        int checked = -1;
        for (int i = 0; i < devices.size(); i++) {
            names[i] = label(devices.get(i));
            if (selected.equals(identity(devices.get(i)))) checked = i;
        }
        new AlertDialog.Builder(CameraPalette.settingsContext(activity, settings)).setTitle("耳返输出设备")
                .setSingleChoiceItems(names, checked, (dialog, index) -> {
                    settings.set(OUTPUT, identity(devices.get(index)));
                    dialog.dismiss();
                    changed.run();
                }).setNegativeButton("取消", null).show();
    }
}
