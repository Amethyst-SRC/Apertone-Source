package com.miuicam.recorder.engine;

import java.io.*;
import java.nio.file.*;

public final class PreservationChecks {
    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("pcm").toFile();
        File raw = new File(dir, "audio_1.wav");
        PcmTimeline.Clock c = new PcmTimeline.Clock();
        c.origin = 1000000000L;
        PcmTimeline t = new PcmTimeline(raw, true, null, new PcmTimeline.Tap() {
            public void boundary() {}
            public void accept(byte[] data, int bytes, long start) { throw new IllegalStateException("monitor"); }
        });
        try (PcmTimeline owned = t) {
            byte[] data = new byte[4800*4];
            data[501] = 33;
            owned.accept(data,data.length,2,2,16,true,c.origin,1e9/48000,c,Long.MAX_VALUE);
            throw new AssertionError("failure expected");
        } catch (IllegalStateException expected) { assert "monitor".equals(expected.getMessage()); }
        assert t.closeOk() && t.hasAudio() && t.frames()==4800 && t.spans().get(0).end==4800;
        assert TakeSafety.readable(raw, t.format(), 4800);
        byte[] original = Files.readAllBytes(raw.toPath());
        File fit = TakeSafety.aligned(raw, 50000, 0);
        assert TakeSafety.readable(fit, t.format(), 2400);
        assert java.util.Arrays.equals(original, Files.readAllBytes(raw.toPath()));
        File empty = new File(dir, "audio_empty.wav");
        try (PcmTimeline blank = new PcmTimeline(empty)) { assert !blank.hasAudio(); }
        assert !TakeSafety.readable(empty, t.format(), 0);
        assert TakeSafety.inventory(dir).contains("可读音频 1 · 待核音频 1");
        assert TakeSafety.inventory(dir)==null;
        for(int i=0;i<16;i++) assert TakeSafety.disposable((i&1)!=0,(i&2)!=0,(i&4)!=0,(i&8)!=0)==(i==15);
        for(int i=0;i<8;i++) assert CaptureAccess.types((i&1)!=0,(i&2)!=0,(i&4)!=0,64,128)
                == ((i&1)==0 ? 0 : i==7 ? 192 : 64);
        System.out.println("PASS 4800 written then monitor exception, WAV/empty/fit/inventory, 16 cleanup and 8 permission combinations");
    }
}
