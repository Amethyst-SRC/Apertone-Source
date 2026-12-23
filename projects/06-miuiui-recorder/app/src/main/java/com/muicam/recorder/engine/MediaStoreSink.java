package com.miuicam.recorder.engine;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Confirmation requires a closed stream and a verified destination. */
public final class MediaStoreSink {

    private static final String TAG = "MCAM_SINK";

    public static final String RELATIVE_PATH = Environment.DIRECTORY_DCIM + "/Recorder";
    private static final String MIME_MP4 = "video/mp4";

    private final Context app;

    public MediaStoreSink(Context ctx) {
        this.app = ctx.getApplicationContext();
    }

    /** 一次发布的产物，供 UI 显示与后续校验。 */
    public static final class Published {
        public final Uri uri;
        public final String displayName;
        public final long bytes;

        Published(Uri uri, String name, long bytes) {
            this.uri = uri;
            this.displayName = name;
            this.bytes = bytes;
        }

        @Override
        public String toString() {
            return displayName + " (" + bytes + " B) " + uri;
        }
    }

    public enum State { CONFIRMED, FAILED, UNKNOWN }

    public static final class Result {
        public final State state;
        public final Published saved;
        private Result(State state, Published saved) { this.state = state; this.saved = saved; }
    }

    private static final Result FAILED = new Result(State.FAILED, null);
    private static final Result UNKNOWN = new Result(State.UNKNOWN, null);

    public Published publish(File src, String name) { return submit(src, name).saved; }

    // A private work file has one durable receipt. Never reinsert on an uncertain commit.
    private static File receipt(File src) { return new File(src.getPath() + ".publish"); }

    public static void discardConfirmedSource(File src) {
        if (src.delete()) receipt(src).delete();
    }

    public Result submit(File src, String name) {
        if (src == null || !src.isFile() || src.length() == 0) return FAILED;
        File ticket = receipt(src);
        try {
            if (!ticket.createNewFile()) return reconcile(src, ticket);
            return Build.VERSION.SDK_INT >= 29 ? publishQ(src, name, ticket) : publishLegacy(src, name, ticket);
        } catch (IOException | RuntimeException ex) {
            Log.w(TAG, "Publication incomplete", ex);
            return UNKNOWN;
        }
    }

    private static void record(File ticket, String phase, String target, long size, String name) throws IOException {
        try (FileOutputStream stream = new FileOutputStream(ticket, true);
             java.io.DataOutputStream data = new java.io.DataOutputStream(stream)) {
            data.writeUTF(phase);
            data.writeUTF(target);
            data.writeLong(size);
            data.writeUTF(name);
            stream.getFD().sync();
        }
    }

    private Result reconcile(File src, File ticket) throws IOException {
        String phase = "", target = "", name = "";
        long size = -1;
        try (java.io.DataInputStream in = new java.io.DataInputStream(new FileInputStream(ticket))) {
            while (in.available() > 0) {
                phase = in.readUTF();
                target = in.readUTF();
                size = in.readLong();
                name = in.readUTF();
            }
        }
        if (size != src.length()) return UNKNOWN;
        if ("legacy".equals(phase)) return scan(new File(target), size);
        if (!"closed".equals(phase) || Build.VERSION.SDK_INT < 29) return UNKNOWN;
        return confirm(app.getContentResolver(), Uri.parse(target), name, size);
    }

    private static int pending(ContentResolver cr, Uri item, long size) {
        String[] fields = {MediaStore.Video.Media.IS_PENDING, MediaStore.Video.Media.SIZE};
        try (android.database.Cursor c = cr.query(item, fields, null, null, null)) {
            if (c == null || !c.moveToNext() || c.isNull(0)) return -1;
            int state = (int)c.getLong(0);
            if (c.isNull(1) || c.getLong(1) != size) {
                // A pending row can still have pre-write metadata until the provider scans it.
                if (state != 1) return -1;
                try (ParcelFileDescriptor fd = cr.openFileDescriptor(item,"r")) {
                    if (fd == null || fd.getStatSize() != size) return -1;
                } catch (IOException unavailable) { return -1; }
            }
            return c.moveToNext() ? -1 : state;
        }
    }

    private static Result confirm(ContentResolver cr, Uri item, String name, long size) {
        int state = pending(cr, item, size);
        if (state == 1) {
            ContentValues done = new ContentValues();
            done.put(MediaStore.Video.Media.IS_PENDING, 0);
            if (cr.update(item, done, null, null) != 1) return UNKNOWN;
            state = pending(cr, item, size);
        }
        return state == 0 ? new Result(State.CONFIRMED, new Published(item, name, size)) : UNKNOWN;
    }

    private Result publishQ(File src, String name, File ticket) throws IOException {
        ContentResolver cr = app.getContentResolver();
        boolean photo = name.endsWith(".jpg");
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Video.Media.MIME_TYPE, photo ? "image/jpeg" : MIME_MP4);
        cv.put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_PATH);
        cv.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri collection = photo ? MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        long size = src.length();
        Uri item = cr.insert(collection, cv);
        if (item == null) { ticket.delete(); return FAILED; }
        record(ticket, "writing", item.toString(), size, name);
        ParcelFileDescriptor pfd = cr.openFileDescriptor(item, "w");
        if (pfd == null) return FAILED;
        try (OutputStream os = new ParcelFileDescriptor.AutoCloseOutputStream(pfd);
             InputStream is = new FileInputStream(src)) {
            if (copy(is, os) != size) return FAILED;
        }
        record(ticket, "closed", item.toString(), size, name);
        return confirm(cr, item, name, size);
    }

    private Result publishLegacy(File src, String name, File ticket) throws IOException {
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DCIM), "Recorder");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) { ticket.delete(); return FAILED; }
        long size = src.length();
        File temp = File.createTempFile(".rec-", ".part", dir);
        try {
            try {
                writeChecked(src, temp, size);
            } catch (IOException | RuntimeException failure) {
                // No public destination has been reserved yet. The source can be retried.
                ticket.delete();
                throw failure;
            }
            // renameTo may overwrite a concurrent winner. Reserve the final name exclusively.
            int dot = name.lastIndexOf('.');
            for (int i = 0; i < 10000; i++) {
                String candidate = i == 0 ? name : name.substring(0, dot) + "_" + i + name.substring(dot);
                File dst = new File(dir, candidate);
                if (!dst.createNewFile()) continue;
                try {
                    writeChecked(temp, dst, size);
                } catch (IOException | RuntimeException failure) {
                    if (dst.delete()) ticket.delete();
                    throw failure;
                }
                record(ticket, "legacy", dst.getAbsolutePath(), size, candidate);
                return scan(dst, size);
            }
            ticket.delete();
            return FAILED;
        } finally {
            temp.delete();
        }
    }

    private static void writeChecked(File src, File dst, long size) throws IOException {
        try (InputStream is = new FileInputStream(src);
             FileOutputStream os = new FileOutputStream(dst, true)) {
            if (dst.length() != 0 || copy(is, os) != size) throw new IOException("Incomplete copy");
            os.getFD().sync();
        }
        if (dst.length() != size) throw new IOException("Unexpected size");
    }

    private Result scan(File dst, long size) {
        if (!dst.isFile() || dst.length() != size) return UNKNOWN;
        android.media.MediaScannerConnection.scanFile(app, new String[]{dst.getAbsolutePath()},
                new String[]{dst.getName().endsWith(".jpg") ? "image/jpeg" : MIME_MP4}, null);
        // API 23–28 confirms the public file. Scanner indexing is asynchronous.
        return new Result(State.CONFIRMED, new Published(Uri.fromFile(dst), dst.getName(), size));
    }

    private static long copy(InputStream is, OutputStream os) throws IOException {
        byte[] buf = new byte[256 * 1024];
        long total = 0;
        int n;
        while ((n = is.read(buf)) > 0) {
            os.write(buf, 0, n);
            total += n;
        }
        os.flush();
        return total;
    }

    /** 输出用的文件名：REC_yyyyMMdd_HHmmss.mp4 */
    public static String fileName(long epochMs) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                "yyyyMMdd_HHmmss", java.util.Locale.US);
        return "REC_" + f.format(new java.util.Date(epochMs)) + ".mp4";
    }
}
