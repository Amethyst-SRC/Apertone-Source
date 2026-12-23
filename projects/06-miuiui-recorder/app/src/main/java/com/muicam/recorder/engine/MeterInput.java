package com.miuicam.recorder.engine;

/** Published only after validating the active PCM route. */
public final class MeterInput {
    public final String name,source;
    public final int channels,rate,bits;
    MeterInput(String name,int channels,int rate,int bits,String source){
        this.name=name;this.channels=channels;this.rate=rate;this.bits=bits;this.source=source;
        SessionStats.put("audio.lastConfirmed",info());
        SessionStats.put("audio.meterChannels",channels>1?2:1);
        SessionStats.trace("audio.input","source",source,"channels",channels,"rate",rate,"bits",bits);
        SessionStats.event("音频输入已确认 · "+source,null);
    }
    public String info(){
        String title=name.startsWith("UAC-")?name.substring(4):name;
        return (source.equals(title)?"":source+" · ")+title+" · "+(rate%1000==0?String.valueOf(rate/1000):String.valueOf(rate/1000f))
            +" kHz · "+(bits==32&&!source.equals("UAC")?"Float32":bits+" bit")+" · "+channels+" ch";
    }
}