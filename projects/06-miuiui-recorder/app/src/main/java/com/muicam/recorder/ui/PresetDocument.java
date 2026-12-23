package com.miuicam.recorder.ui;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Start and cancel on the UI thread. The worker discards a stale response even after a blocking read. */
final class PresetDocument {
    static final int LIMIT = 256 * 1024;
    private volatile int generation;
    int begin() { return ++generation; }
    void cancel() { generation++; }
    boolean current(int token) { return token == generation; }
    String read(InputStream in,int token) throws IOException {
        if (in == null) throw new IOException("No input stream");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (current(token)) {
            int count = in.read(buf);
            if (!current(token)) break;
            if (count < 0) return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            if (count == 0 || bytes.size()+count > LIMIT) throw new IOException("Invalid document size");
            bytes.write(buf,0,count);
        }
        throw new InterruptedIOException("Page closed");
    }
}
