package com.miuicam.recorder.engine;

import com.nbrecorder.audio.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class TransportChecks {
    public static void main(String[] args) throws Exception {
        UacDescriptors.Mode mode=new UacDescriptors.Mode();
        mode.rates.add(44100); mode.rates.add(48000);
        assert UsbSelection.rate(mode,0,44100)==44100;
        assert UsbSelection.rate(mode,48000,44100)==0;
        assert UsbSelection.rate(mode,0,0)==48000;
        mode.maxTransportRate=40000;
        assert UsbSelection.rate(mode,0,44100)==0;
        byte[] raw=HexFormat.of().parseHex(new String(Files.readAllBytes(Path.of("app/src/test/resources/usb/t3-otg.hex")),java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s",""));
        var modes=UacDescriptors.parse(raw,1).modes;
        String first=modes.get(0).key(); UsbSelection.order(modes);
        assert modes.get(0).key().equals(first) && modes.size()==2;
        assert modes.get(0).bits==16 && modes.get(1).bits==24;
        System.out.println("t3 "+first+" then "+modes.get(1).key());
        MonitorWrites w=new MonitorWrites();
        assert w.accept(400,400);
        assert !w.accept(400,200) && !w.accept(400,0) && !w.accept(400,-1);
        assert w.written==150 && w.dropped==250 && w.full==1 && w.zero==1 && w.partial==1 && w.error==1;
        byte[] data=new byte[4800*6];
        for(int i=0;i<4800;i++) data[6*i+5]=40;
        File wav=Files.createTempFile("third",".wav").toFile();
        PcmTimeline.Clock clock=new PcmTimeline.Clock(); clock.origin=1000000000L;
        try(PcmTimeline t=new PcmTimeline(wav,true,null,new PcmTimeline.Tap(){
            public void boundary(){}
            public void accept(byte[] block,int size,long frame){assert size>0;for(int i=0;i<size;i++)assert block[i]==0;}
        })){
            t.startUsb(48000,3,16);
            t.accept(data,data.length,3,2,16,true,clock.origin,1e9/48000,clock,Long.MAX_VALUE);
        }
        assert Files.readAllBytes(wav.toPath())[44+6*400+5]==40;
        System.out.println("PASS read-only rate, bandwidth, order, writes, third-channel signal and silent monitor");
    }
}
