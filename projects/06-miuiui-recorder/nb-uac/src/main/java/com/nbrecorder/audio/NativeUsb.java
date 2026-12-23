package com.nbrecorder.audio;

import java.io.IOException;

public final class NativeUsb {
    static { System.loadLibrary("nb_usb"); }
    private NativeUsb() {}
    static native int busTicks(int fd);
    public static native long open(int fd,int streamingInterface,int controlInterface,boolean allowDriverDetach) throws IOException;
    static native int detached(long handle);
    /** Activate a UAC1 endpoint before frequency controls; start() preserves this selected alt. */
    public static native void selectAlt(long handle,int alt) throws IOException;
    static native void watchPrefix(long handle,int channels,int slot,int bits);
    static native double[] prefix(long handle);
    public static native void start(long handle,int alt,int endpoint,int packetSize,int interval,int rate,int frameBytes) throws IOException;
    public static native int read(long handle,byte[] target,long[] timing) throws IOException;
    /** First completed URB arrival (CLOCK_BOOTTIME), failed packets, silence frames, received bytes. */
    public static native long[] stats(long handle);
    public static native void stop(long handle);
    static native int[] release(long handle);
    public static native void close(long handle);
}
