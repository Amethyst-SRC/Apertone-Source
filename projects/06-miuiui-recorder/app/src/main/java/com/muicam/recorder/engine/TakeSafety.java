package com.miuicam.recorder.engine;

import java.io.*;

/** Only inspect files after writer handoff, or at the first open in the main process. */
final class TakeSafety {
    private static boolean scanned;

    static boolean readable(File file, PcmFormat expected, long frames) {
        if (file == null || frames <= 0) return false;
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            PcmFormat f = PcmFormat.read(in);
            return f.rate == expected.rate && f.channels == expected.channels && f.bits == expected.bits
                    && f.dataBytes(in) == frames * f.frameBytes;
        } catch (IOException ex) { return false; }
    }

    static File aligned(File raw, long duration, long offset) throws IOException {
        File out = File.createTempFile("fit_", ".wav", raw.getParentFile());
        try {
            try (FileInputStream in = new FileInputStream(raw); FileOutputStream dest = new FileOutputStream(out)) {
                byte[] buf = new byte[262144];
                for (int n; (n = in.read(buf)) > 0;) dest.write(buf, 0, n);
            }
            if (out.length() != raw.length()) throw new IOException("Incomplete WAV copy");
            PcmTimeline.fitToVideo(out, duration, offset);
            return out;
        } catch (IOException | RuntimeException failure) {
            out.delete();
            throw failure;
        }
    }

    // No blind republish. A receipt may describe a successful insert whose response was lost.
    static synchronized String inventory(File dir) {
        if (scanned) return null;
        scanned = true;
        int wav = 0, uncertain = 0, tickets = 0, pictures = 0, movies = 0;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            String name = f.getName();
            if (name.endsWith(".publish")) tickets++;
            else if (name.endsWith(".jpg")) pictures++;
            else if (name.endsWith(".mp4")) movies++;
            else if (name.startsWith("audio_") && name.endsWith(".wav")) {
                try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
                    if (PcmFormat.read(in).dataBytes(in) > 0) wav++;
                    else uncertain++;
                } catch (IOException ex) { uncertain++; }
            }
        }
        if (wav + uncertain + tickets + movies + pictures == 0) return null;
        return "上次工作文件已保留 · 可读音频 " + wav + " · 待核音频 " + uncertain
                + " · 视频文件 " + movies + " · 照片 " + pictures + " · 提交记录 " + tickets;
    }

    static boolean disposable(boolean closed, boolean clean, boolean muxed, boolean confirmed) {
        return closed && clean && muxed && confirmed;
    }
}
