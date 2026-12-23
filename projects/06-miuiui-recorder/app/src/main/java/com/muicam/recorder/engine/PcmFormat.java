package com.miuicam.recorder.engine;

import java.io.IOException;
import java.io.RandomAccessFile;

/** Packed little-endian integer PCM. A USB subslot may be wider than a stored word. */
final class PcmFormat {
    static final PcmFormat SYSTEM = new PcmFormat(48000, 2, 16);
    static final long MAX_DATA = 0xffff_ffffL - 37;
    final int rate, channels, bits, width, frameBytes, bytesPerSecond, fadeFrames;

    PcmFormat(int rate, int channels, int bits) {
        if (rate < 8000 || rate > 192000 || channels < 1 || channels > 8
                || (bits != 16 && bits != 24 && bits != 32))
            throw new IllegalArgumentException("Unsupported integer PCM format");
        this.rate = rate;
        this.channels = channels;
        this.bits = bits;
        width = bits / 8;
        frameBytes = channels * width;
        bytesPerSecond = rate * frameBytes;
        fadeFrames = rate / 200;
    }

    long maxFrames() { return MAX_DATA / frameBytes; }

    void header(RandomAccessFile out, long frames) throws IOException {
        if (frames < 0 || frames > maxFrames()) throw new IOException("PCM reached RIFF size limit");
        long bytes = frames * frameBytes;
        out.seek(0);
        out.writeBytes("RIFF");
        out.writeInt(Integer.reverseBytes((int)(36 + bytes + (bytes & 1))));
        out.writeBytes("WAVEfmt ");
        out.writeInt(Integer.reverseBytes(16));
        out.write(new byte[]{1, 0, (byte)channels, 0});
        out.writeInt(Integer.reverseBytes(rate));
        out.writeInt(Integer.reverseBytes(bytesPerSecond));
        out.write(new byte[]{(byte)frameBytes, 0, (byte)bits, 0});
        out.writeBytes("data");
        out.writeInt(Integer.reverseBytes((int)bytes));
        out.seek(44 + bytes);
        if ((bytes & 1) != 0) {
            out.write(0);
            out.seek(44 + bytes);
        }
    }

    /** Only the private 44-byte header above is accepted. Excludes a possible RIFF pad byte. */
    static PcmFormat read(RandomAccessFile file) throws IOException {
        file.seek(0);
        if (file.readInt() != 0x52494646 || file.skipBytes(4) != 4 || file.readInt() != 0x57415645
                || file.readInt() != 0x666d7420 || file.readInt() != 0x10000000 || file.readShort() != 256)
            throw new IOException("Invalid timeline WAV header");
        int channels = Short.reverseBytes(file.readShort());
        int rate = Integer.reverseBytes(file.readInt());
        int bytesPerSecond = Integer.reverseBytes(file.readInt());
        int frameBytes = Short.reverseBytes(file.readShort());
        int bits = Short.reverseBytes(file.readShort());
        PcmFormat f;
        try { f = new PcmFormat(rate, channels, bits); }
        catch (IllegalArgumentException e) { throw new IOException("Invalid timeline PCM", e); }
        if (file.readInt() != 0x64617461 || frameBytes != f.frameBytes || bytesPerSecond != f.bytesPerSecond)
            throw new IOException("Invalid timeline PCM alignment");
        f.dataBytes(file);
        file.seek(0);
        return f;
    }

    long dataBytes(RandomAccessFile file) throws IOException {
        file.seek(40);
        long bytes = Integer.reverseBytes(file.readInt()) & 0xffff_ffffL;
        if (bytes % frameBytes != 0 || 44 + bytes + (bytes & 1) != file.length())
            throw new IOException("Incomplete timeline PCM");
        return bytes;
    }

    static int floatsToPcm32(float[] input, int samples, byte[] pcm) {
        for (int i = 0; i < samples; i++) {
            float value = input[i];
            if (Float.isNaN(value) || Float.isInfinite(value)) value = 0;
            int sample = (int)Math.max(Integer.MIN_VALUE,
                    Math.min(Integer.MAX_VALUE, Math.round(value * 2147483648.0)));
            for (int b = 0; b < 4; b++) pcm[i * 4 + b] = (byte)(sample >> (8 * b));
        }
        return samples * 4;
    }

    static int signed(byte[] data, int at, int width) {
        int value = data[at + width - 1];
        for (int j = width - 2; j >= 0; j--) value = (value << 8) | (data[at + j] & 255);
        return value;
    }

    void put(byte[] data, int at, double sample) {
        long scale = 1L << (bits - 1);
        long value = Math.max(-scale, Math.min(scale - 1, Math.round(sample)));
        for (int j = 0; j < width; j++) data[at + j] = (byte)(value >> (j * 8));
    }

    void fade(byte[] data, int frame, double gain) {
        for (int ch = 0; ch < channels; ch++) {
            int at = frame * frameBytes + ch * width;
            put(data, at, signed(data, at, width) * gain);
        }
    }
}
