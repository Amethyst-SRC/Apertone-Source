package com.miuicam.recorder.usb;

/** Host check for the UI refresh fan-out. No Android receiver or USB operation is invoked. */
public final class PermissionRefreshChecks {
    public static void main(String[] args) {
        int[] calls = {0, 0};
        Runnable first = () -> calls[0]++;
        Runnable second = new Runnable() {
            @Override public void run() {
                calls[1]++;
                CameraUsbPermission.observeChanges(this, false);
            }
        };
        CameraUsbPermission.observeChanges(first, true);
        CameraUsbPermission.observeChanges(first, true);
        CameraUsbPermission.observeChanges(second, true);
        CameraUsbPermission.notifySettings();
        CameraUsbPermission.notifySettings();
        check(calls, 2, 1);
        CameraUsbPermission.observeChanges(first, false);
        CameraUsbPermission.observeChanges(first, false);
        CameraUsbPermission.notifySettings();
        check(calls, 2, 1);
        CameraUsbPermission.observeChanges(first, true);
        CameraUsbPermission.notifySettings();
        CameraUsbPermission.observeChanges(first, false);
        check(calls, 3, 1);
        System.out.println("PASS duplicate registration, two listeners, self-removal, pause and resume");
    }

    private static void check(int[] calls, int a, int b) {
        if (calls[0] != a || calls[1] != b) throw new AssertionError(calls[0] + "/" + calls[1]);
    }
}
