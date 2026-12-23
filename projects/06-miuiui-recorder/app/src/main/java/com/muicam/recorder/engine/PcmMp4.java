package com.miuicam.recorder.engine;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Appends integer PCM to a finalized, video-only MediaRecorder MP4. Original video
 * byte offsets stay unchanged, including co64, edits, rotation and capture metadata.
 * The shared native sowt muxer is limited to 16-bit words and a 16.16 sample rate.
 */
final class PcmMp4 {
    private final RandomAccessFile out;
    private final byte[] buffer = new byte[256 * 1024];

    private PcmMp4(RandomAccessFile out) { this.out = out; }

    static void mux(File video, File wav, File target, long offsetUs) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(video, "r");
             RandomAccessFile pcm = new RandomAccessFile(wav, "r");
             RandomAccessFile out = new RandomAccessFile(target, "rw")) {
            out.setLength(0);
            new PcmMp4(out).write(in, pcm, offsetUs);
        }
    }

    private static final class Box {
        final long start, body, end;
        final int type;
        final boolean openEnded;

        Box(RandomAccessFile file, long pos, long limit) throws IOException {
            start = pos;
            if (limit - pos < 8) throw new IOException("Incomplete MP4 box");
            file.seek(pos);
            long size = file.readInt() & 0xffff_ffffL;
            type = file.readInt();
            openEnded = size == 0;
            if (size == 1) size = file.readLong();
            if (openEnded) size = limit - pos;
            body = file.getFilePointer();
            if (size < body - pos || size > limit - pos) throw new IOException("Invalid MP4 box size");
            end = pos + size;
        }

        Box child(RandomAccessFile file, int wanted) throws IOException {
            for (long pos = body; pos < end;) {
                Box box = new Box(file, pos, end);
                if (box.type == wanted) return box;
                pos = box.end;
            }
            throw new IOException("Missing MP4 box " + Integer.toHexString(wanted));
        }

        long afterDates(RandomAccessFile file) throws IOException {
            file.seek(body);
            int version = file.readUnsignedByte();
            long pos = body + (version == 1 ? 20 : 12);
            if (version > 1 || pos + 4 > end) throw new IOException("Invalid MP4 header");
            return pos;
        }
    }

    private void write(RandomAccessFile in, RandomAccessFile pcm, long offsetUs) throws IOException {
        PcmFormat f = PcmFormat.read(pcm);
        long available = f.dataBytes(pcm) / f.frameBytes;
        long trim = Math.max(0, Math.round(-offsetUs * (f.rate / 1e6)));
        long frames = available - trim;
        if (frames <= 0) throw new IOException("Empty PCM track");

        Box movie = null;
        boolean media = false;
        // MediaRecorder may place moov at either end. Leave a free box if it precedes
        // media so all original chunk offsets are still valid without rewriting tables.
        long length = in.length();
        for (long pos = 0; pos < length;) {
            Box box = new Box(in, pos, length);
            if (box.type == 0x6d6f6f66) throw new IOException("Fragmented video"); // moof
            if (box.type == 0x6d6f6f76) { // moov
                if (movie != null) throw new IOException("Duplicate movie");
                movie = box;
                if (box.end < length) {
                    u32(box.end - pos);
                    out.writeBytes("free");
                    out.seek(box.end);
                }
            } else {
                if (box.type == 0x6d646174) media = true; // mdat
                if (box.openEnded) {
                    u32(box.end - pos);
                    copy(in, pos + 4, box.end - pos - 4);
                } else copy(in, pos, box.end - pos);
            }
            pos = box.end;
        }
        if (movie == null || !media) throw new IOException("Missing movie or media");
        Box header = movie.child(in, 0x6d766864); // mvhd
        long scaleAt = header.afterDates(in);
        in.seek(scaleAt);
        long timescale = in.readInt() & 0xffff_ffffL;
        if (timescale == 0 || header.end - scaleAt < 88) throw new IOException("Invalid movie header");
        long id = 1;
        for (long pos = movie.body; pos < movie.end;) {
            Box child = new Box(in, pos, movie.end);
            if (child.openEnded) throw new IOException("Unbounded movie child");
            if (child.type == 0x7472616b) { // trak
                Box track = child.child(in, 0x746b6864); // tkhd
                in.seek(track.afterDates(in));
                id = Math.max(id, (in.readInt() & 0xffff_ffffL) + 1);
                Box handler = child.child(in, 0x6d646961).child(in, 0x68646c72); // mdia/hdlr
                in.seek(handler.body + 8);
                if (in.readInt() == 0x736f756e) throw new IOException("Video already has audio");
            }
            pos = child.end;
        }
        long bytes = frames * f.frameBytes;
        u32(bytes + 8);
        out.writeBytes("mdat");
        long offset = out.getFilePointer();
        copy(pcm, 44 + trim * f.frameBytes, bytes);

        long moov = begin("moov");
        copy(in, movie.body, header.end - 4 - movie.body);
        u32(id + 1); // mvhd.next_track_ID
        copy(in, header.end, movie.end - header.end);
        long duration = Math.round(frames * (timescale / (double)f.rate));
        long delay = Math.max(0, Math.round(offsetUs * (timescale / 1e6)));
        track(f, id, frames, duration, delay, offset);
        end(moov);
    }

    private void track(PcmFormat f, long id, long frames, long duration, long delay, long offset)
            throws IOException {
        long trak = begin("trak");
        long tkhd = begin("tkhd");
        ints(7, 0, 0);
        u32(id);
        out.writeInt(0);
        u32(duration + delay);
        ints(0, 0, 0, 0x01000000); // reserved, layer/group, volume 1.0
        ints(65536, 0, 0, 0, 65536, 0, 0, 0, 0x40000000, 0, 0);
        end(tkhd);
        if (delay > 0) {
            long edts = begin("edts"), elst = begin("elst");
            ints(0, 2);
            u32(delay);
            ints(-1, 65536);
            u32(duration);
            ints(0, 65536);
            end(elst);
            end(edts);
        }
        long mdia = begin("mdia"), mdhd = begin("mdhd");
        ints(0, 0, 0, f.rate);
        u32(frames);
        out.writeInt(0x55c40000); // und
        end(mdhd);
        long hdlr = begin("hdlr");
        ints(0, 0);
        out.writeBytes("soun");
        ints(0, 0, 0);
        out.writeBytes("SoundHandler");
        out.writeByte(0);
        end(hdlr);
        long minf = begin("minf"), smhd = begin("smhd");
        ints(0, 0);
        end(smhd);
        long dinf = begin("dinf"), dref = begin("dref");
        ints(0, 1);
        long url = begin("url ");
        out.writeInt(1);
        end(url);
        end(dref);
        end(dinf);
        long stbl = begin("stbl");
        description(f);
        long stts = begin("stts");
        ints(0, 1, (int)frames, 1);
        end(stts);
        long stsc = begin("stsc");
        ints(0, 1, 1, (int)frames, 1);
        end(stsc);
        long stsz = begin("stsz");
        ints(0, f.frameBytes, (int)frames);
        end(stsz);
        long co64 = begin("co64");
        ints(0, 1);
        out.writeLong(offset);
        end(co64);
        end(stbl);
        end(minf);
        end(mdia);
        end(trak);
    }

    /** ISO integer PCM, little-endian, one packed sample per channel per frame. */
    private void description(PcmFormat f) throws IOException {
        boolean high = f.rate > 65535;
        long stsd = begin("stsd");
        ints(high ? 0x01000000 : 0, 1);
        long ipcm = begin("ipcm");
        ints(0, 1, high ? 65536 : 0, 0);
        out.writeShort(f.channels);
        out.writeShort(f.bits);
        ints(0, (high ? 48000 : f.rate) << 16);
        if (high) {
            long srat = begin("srat");
            ints(0, f.rate);
            end(srat);
        }
        long pcmC = begin("pcmC");
        out.writeInt(0);
        out.writeByte(1);
        out.writeByte(f.bits);
        end(pcmC);
        int bitRate = f.bytesPerSecond * 8;
        long btrt = begin("btrt");
        ints(0, bitRate, bitRate);
        end(btrt);
        end(ipcm);
        end(stsd);
    }

    private long begin(String name) throws IOException {
        long start = out.getFilePointer();
        out.writeInt(0);
        out.writeBytes(name);
        return start;
    }

    private void end(long start) throws IOException {
        long pos = out.getFilePointer();
        out.seek(start);
        u32(pos - start);
        out.seek(pos);
    }

    private void u32(long value) throws IOException {
        if (value < 0 || value > 0xffff_ffffL) throw new IOException("MP4 field overflow");
        out.writeInt((int)value);
    }

    private void ints(int... values) throws IOException {
        for (int value : values) out.writeInt(value);
    }

    private void copy(RandomAccessFile in, long start, long bytes) throws IOException {
        if (bytes < 0) throw new IOException("Invalid MP4 data range");
        in.seek(start);
        while (bytes > 0) {
            int n = (int)Math.min(bytes, buffer.length);
            in.readFully(buffer, 0, n);
            out.write(buffer, 0, n);
            bytes -= n;
        }
    }
}
