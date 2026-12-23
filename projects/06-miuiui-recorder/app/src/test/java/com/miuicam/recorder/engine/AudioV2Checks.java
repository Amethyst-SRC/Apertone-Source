package com.miuicam.recorder.engine;

import com.nbrecorder.audio.UacDescriptors;
import java.util.*;
import java.nio.file.*;

public final class AudioV2Checks {
    private static int tests;
    static void check(boolean ok,String title){if(!ok)throw new AssertionError(title);tests++;}
    static byte[] fixture(String dir,String name)throws Exception{
        return HexFormat.of().parseHex(new String(Files.readAllBytes(Path.of(dir,name+".hex")),java.nio.charset.StandardCharsets.UTF_8).trim());
    }
    static void descriptors(String dir)throws Exception{
        byte[] a=fixture(dir,"vincent"),b=fixture(dir,"e2x2");
        check(HexFormat.of().formatHex(a,8,12).equals("2a262391"),"Vincent VID/PID");
        var modes=UacDescriptors.parse(a,1).modes;
        check(modes.size()==2,"capture alts only, exclude feedback");
        Set<String> combos=new HashSet<>();
        for(var m:modes){
            check(m.version==2&&m.controlInterface==1&&m.iface==3&&m.endpoint==0x82&&m.clockEntity==2,"AC/AS/EP/clock");
            check(m.channels==2&&m.alt>=1&&m.alt<=2&&m.bits==8*(1+m.alt)&&m.subslot==1+m.alt,"slots");
            check(m.selectableRates().isEmpty(),"static UAC2 rates unknown");
            m.limitBandwidth(8000);
            for(int rate:new int[]{44100,48000,88200,96000,176400,192000})m.rates.add(rate);
            for(int rate:m.selectableRates())combos.add(m.key()+"/"+rate);
        }
        check(combos.size()==12,"synthetic clock rates, both alts");
        var e=UacDescriptors.parse(b,1);
        check(e.modes.size()==1,"identical repeated configuration");
        var m=e.modes.get(0);
        check(m.clockEntity==40&&m.subslot==4&&m.bits==24&&m.channelConfig==0&&m.channels==2,"E2x2");
        for(int i=0;i<b.length;i++){
            try{UacDescriptors.parse(Arrays.copyOf(b,i),1);}
            catch(IllegalArgumentException expected){}
        }
        for(byte[] bad:new byte[][]{null,{0,4},{1,2},{9,4,1}}){
            boolean failed=false;
            try{UacDescriptors.parse(bad);}catch(IllegalArgumentException expected){failed=true;}
            check(failed,"malformed header");
        }
    }
    static void vectors(int slot,int bits){
        int up=slot*8-bits;
        long scale=1L<<(bits-1);
        long[] values={0,1,-1,scale-1,-scale,scale/2,-scale/2,2,-2};
        byte[] buf=new byte[values.length*2*slot+1];
        for(int i=0;i<values.length;i++)for(int c=0;c<2;c++){
            long v=values[(i+c)%values.length],word=(v<<up)|((1L<<up)-1);
            int pos=(i*2+c)*slot;
            for(int j=0;j<slot;j++)buf[pos+j]=(byte)(word>>(8*j));
            check(ChannelStats.integer(buf,pos,slot,bits)==v,"integer LE sign/padding");
        }
        ChannelStats a=new ChannelStats();a.add(buf,buf.length,2,slot,bits);
        check(a.frames==values.length&&a.unequal==values.length&&a.incomplete==1,"stride");
        check(a.minL==-1&&a.maxL==(scale-1)/(double)scale&&a.clipR==2,"normalization");
    }
    public static void main(String[] args)throws Exception{
        descriptors(args[0]);
        vectors(2,16);vectors(3,24);vectors(4,24);vectors(4,32);
        byte[] b=new byte[8*192000];
        ChannelStats a=new ChannelStats();
        a.add(b,0,2,3,24);a.add(null,10,2,4,24);a.add(b,64,0,2,16);a.add(b,64,9,2,16);a.add(b,12,2,2,24);
        check(a.invalid==4&&a.frames==0,"invalid inputs");
        a.add(b,b.length,2,2,16);check(a.total==384000&&a.frames==192000&&Double.isNaN(a.correlation()),"window and silence");
        float[] x={Float.NaN,Float.POSITIVE_INFINITY,-2,2,0,.5f,-.5f};
        int[] wanted={0,0,Integer.MIN_VALUE,Integer.MAX_VALUE,0,1<<30,-(1<<30)};
        check(PcmFormat.floatsToPcm32(x,x.length,b)==28,"float sample count");
        for(int i=0;i<x.length;i++)check(PcmFormat.signed(b,i*4,4)==wanted[i],"float saturation");
        for(int hz:new int[]{44100,48000,96000,192000}){
            StereoProbe probe=new StereoProbe(hz);
            for(int i=0;i<probe.N;i++)for(int c=0;c<2;c++)
                PcmFormat.SYSTEM.put(b,i*4+c*2,12000*Math.sin(2*Math.PI*(c==0?400:1000)*i/hz));
            probe.add(b,probe.N*4,2,16);
            double[] l=probe.fft(0),r=probe.fft(1);
            check(StereoProbe.mapping(l,r).contains("通过"),"split tones");
            check(StereoProbe.mapping(r,l).contains("反向"),"swap");
            check(StereoProbe.mapping(l,l).contains("不足"),"duplication");
        }
        System.out.println("Audio V2 checks passed: "+tests);
    }
}
