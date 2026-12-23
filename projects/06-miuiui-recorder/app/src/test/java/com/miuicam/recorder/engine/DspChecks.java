package com.miuicam.recorder.engine;

import com.nbrecorder.audio.*;
import java.io.*;
import java.util.*;

public final class DspChecks {
    static int jump(byte[] bytes) {
        int previous=0, max=0;
        for(int i=0;i<bytes.length;i+=4) {
            int sample=PcmProcessor.readSigned(bytes,i,2);
            if(i>0)max=Math.max(max,Math.abs(sample-previous));
            previous=sample;
        }
        return max;
    }
    public static void main(String[] args) throws Exception {
        FxConfig flat=new FxConfig(); flat.limiter=false;
        TakeEffects p=new TakeEffects(48000,2,2,16,16,flat);
        p.autoGain=true;
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] input=new byte[480*4];
        for(int i=0;i<input.length;i+=2)input[i+1]=2;
        for(int i=0;i<350;i++){
            if(i==300){p.update(flat);p.autoGain=false;}
            byte[] b=p.process(input,input.length);
            if(i>=290)all.write(b);
        }
        assert jump(all.toByteArray()) < 8;
        System.out.println("steady 512 AGC on->off max adjacent change="+jump(all.toByteArray()));
        FxConfig eq=flat.copy();eq.eq=true;eq.bands.clear();
        for(int i=0;i<16;i++) {
            FxConfig.Band b=new FxConfig.Band(1000);
            b.type=1;b.gain=24;b.q=20;eq.bands.add(b);
        }
        assert TakeEffects.excessive(eq);
        assert !TakeEffects.excessive(flat);
        FxProcessor proc=new FxProcessor(48000,2,2,16,16,TakeEffects.checked(eq));
        byte[] sound=new byte[48000*4];
        for(int i=0;i<48000;i++){
            int s=(int)(30000*Math.sin(2*Math.PI*1000*i/48000));
            sound[i*4]=(byte)s;sound[i*4+1]=(byte)(s>>8);
        }
        proc.process(sound,sound.length);
        assert Float.isFinite(proc.peak) && Float.isFinite(proc.postGainLevelDb);
        System.out.println("16 legal shelves peak="+proc.peak+" meter="+proc.postGainLevelDb);
        for(int hz : new int[]{44100,48000,96000,192000}) {
            for(int type=0;type<6;type++) {
                for(FxConfig.Band b:eq.bands) { b.type=type; b.q=20; }
                FxProcessor sweep=new FxProcessor(hz,2,2,16,16,TakeEffects.checked(eq));
                for(int i=0;i<48000;i++){
                    int v=(int)(29000*Math.sin(2*Math.PI*(20+i*.2)*i/hz));
                    sound[i*4]=(byte)v;sound[i*4+1]=(byte)(v>>8);
                }
                sweep.process(sound,sound.length);
                assert Float.isFinite(sweep.postGainLevelDb) && Float.isFinite(sweep.peak);
            }
        }
        System.out.println("PASS EQ guard, 6 filter types x 4 rates sweep, extreme settings bypassed");
        for(double strength:new double[]{0,.01,1}) {
            FxConfig gate=flat.copy();gate.denoise=true; gate.noiseMode=1;
            TakeEffects.gate(gate,true);gate.noiseStrength=strength;
            FxProcessor q=new FxProcessor(48000,2,2,16,16,gate);
            for(int i=0;i<48000;i++){
                int s=(int)(30*Math.sin(2*Math.PI*500*i/48000));
                sound[i*4]=(byte)s;sound[i*4+1]=(byte)(s>>8);
            }
            byte[] out=q.process(sound,sound.length);
            int peak=0;
            for(int i=out.length-4800*4;i<out.length;i+=4)
                peak=Math.max(peak,Math.abs(PcmProcessor.readSigned(out,i,2)));
            assert peak<8;
            System.out.println("gate strength="+strength+" tail peak="+peak);
        }
    }
}
