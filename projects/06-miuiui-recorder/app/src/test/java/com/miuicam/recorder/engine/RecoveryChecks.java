package com.miuicam.recorder.engine;

import com.nbrecorder.audio.UsbOpenGate;
import java.io.*;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

public final class RecoveryChecks {
    public static void main(String[] args) throws Exception {
        assert InputRecovery.compatible(48000,2,2,48000,2,2);
        for (int[] v : new int[][]{{0,0,0},{44100,2,2},{48000,1,2},{48000,2,4}})
            assert !InputRecovery.compatible(48000,2,2,v[0],v[1],v[2]);
        InputRecovery retry = new InputRecovery();
        File raw = Files.createTempFile("recover",".wav").toFile();
        PcmTimeline.Clock clock = new PcmTimeline.Clock();
        PcmTimeline stream = new PcmTimeline(raw,true,null);
        try (PcmTimeline t = stream) {
            t.startUsb(96000,4,24);
            byte[] first = new byte[9600*16];
            t.input("UAC", "start");
            t.accept(first,first.length,4,4,24,true,1000000000L,1e9/96000,clock,Long.MAX_VALUE);
            assert t.sources.isEmpty();
            clock.origin=1000000000L;
            t.accept(first,first.length,4,4,24,true,clock.origin,1e9/96000,clock,Long.MAX_VALUE);
            t.startSystem();
            for(int i=0;i<3;i++) assert retry.awaitRetry();
            byte[] mono = new byte[9600];
            for(int i=1;i<mono.length;i+=2)mono[i]=31;
            t.input("Bluetooth","after retries");
            t.accept(mono,mono.length,1,2,16,true,clock.origin+800000000L,1e9/48000,clock,Long.MAX_VALUE);
            t.sourceBoundary();
            t.input("built-in","reroute");
            for(int i=1;i<mono.length;i+=2)mono[i]=19;
            t.accept(mono,mono.length,1,2,16,true,clock.origin+900000000L,1e9/48000,clock,Long.MAX_VALUE);
            assert t.sources.size()==4 && t.silentFrames==67200 && t.frames()==96000;
            assert t.sources.get(1).source.equals("no_input") && t.sources.get(3).start==86400;
            assert t.committedUsb && t.committedSystem;
        }
        try (RandomAccessFile in = new RandomAccessFile(raw,"r")) {
            PcmFormat f = PcmFormat.read(in);
            assert f.channels==4 && f.bits==24 && f.rate==96000;
            for(int i=0;i<2;i++) {
                in.seek(44+(80000+i*9600)*12);
                byte[] b = new byte[12]; in.readFully(b);
                assert b[2]==(i==0?31:19) && b[5]==b[2] && b[8]==0 && b[11]==0;
            }
        }
        retry.stop();
        assert !retry.awaitRetry() && InputRecovery.delay(1000)==5000;
        UsbOpenGate gate = new UsbOpenGate(Runnable::run);
        AtomicInteger fired = new AtomicInteger();
        try (var lease=gate.submit("port",new UsbOpenGate.Op<String>() {
            public String open(){return "open";} public void dispose(String v){}
            public String invalid(){return null;} public long remainingMs(){return 10;}
        })) {
            assert lease.await().equals("open") && gate.state("port").equals("OWNED");
            gate.afterRelease("port",()->fired.addAndGet(10));
            gate.afterRelease("port",fired::incrementAndGet);
            assert fired.get()==0;
        }
        assert fired.get()==1 && gate.state("port").equals("FREE");
        System.out.println("PASS client formats, backoff/stop, UAC -> 67200 gap frames -> Bluetooth -> built-in markers, fixed 96k 4ch, release once");
    }
}
