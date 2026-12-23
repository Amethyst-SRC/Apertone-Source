package com.miuicam.recorder.engine;

import android.content.Context;
import android.hardware.usb.*;
import android.media.*;
import android.os.*;
import java.io.*;
import java.util.*;
import org.json.*;
import com.nbrecorder.audio.*;

/** Explicit, exclusive tests. No USB interface is claimed during passive enumeration. */
public final class AudioChecks {
    public static JSONObject obj(Object... v){
        JSONObject o=new JSONObject();
        for(int i=0;i<v.length;i+=2)try{o.put((String)v[i],v[i+1]==null?JSONObject.NULL:v[i+1]);}catch(JSONException ignored){}
        return o;
    }
    public static JSONObject stats(ChannelStats a){
        long n=Math.max(1,a.frames);
        return obj("deliveredFrames",a.total,"analyzedFrames",a.frames,"analysisTruncated",a.total>a.frames,"limit",ChannelStats.LIMIT,
            "invalidBlocks",a.invalid,"differenceRms",a.count==2?a.diff():null,"equalFraction",a.count==2&&a.frames>0?1-a.unequal/(double)n:null,
            "left",obj("min",a.minL,"max",a.maxL,"dc",a.l/n,"zeroFraction",a.zeroL/(double)n,"clips",a.clipL,"oddLSB",a.oddL),
            "right",a.count<2?null:obj("min",a.minR,"max",a.maxR,"dc",a.r/n,"zeroFraction",a.zeroR/(double)n,"clips",a.clipR,"oddLSB",a.oddR),
            "gainDeltaDb",Math.min(a.rms(false),a.rms(true))>0?StereoProbe.db(a.rms(false)/a.rms(true)):null,
            "frames",a.frames,"channels",a.count,"incompleteBytes",a.incomplete,
            "rmsL",a.rms(false),"peakL",a.peakL,"rmsR",a.count<2?null:a.rms(true),"peakR",a.count<2?null:a.peakR,
            "unequal",a.unequal,"correlation",Double.isNaN(a.correlation())?null:a.correlation(),"result",a.verdict());
    }
    private static JSONObject mode(UacDescriptors.Mode m){
        JSONArray ranges=new JSONArray();
        for(UacDescriptors.RateRange r:m.ranges)ranges.put(obj("low",r.low,"high",r.high,"step",r.step));
        return obj("key",m.key(),"configuration",m.config,"terminal",m.terminal,"type","Type I PCM LE left aligned",
            "ranges",ranges,"rateControlUac1",m.rateControl,"currentRateOnly",m.currentRateOnly,"cachedClock",m.cachedClock,
            "frameBytes",m.channels*m.subslot,"attributes",m.attributes,"interval",m.interval,"wMaxPacketSize",m.rawMaxPacket,
            "ticksPerSecond",m.ticksPerSecond,"maxTransportRate",m.ticksPerSecond==0?null:m.maxTransportRate,
            "serviceUs",m.ticksPerSecond==0?null:1e6*(1<<(m.interval-1))/m.ticksPerSecond,"uac",m.version,"stream",m.iface,"control",m.controlInterface,"alt",m.alt,"endpoint",m.endpoint,
            "packetBytes",m.packetBytes,"channels",m.channels,"configMask",m.channelConfig<0?null:m.channelConfig,
            "validBits",m.bits,"slotBytes",m.subslot,"rates",new JSONArray(m.selectableRates()),
            "clock",m.clockEntity,"rateMin",m.rateMin,"rateMax",m.rateMax);
    }
    public static JSONObject session(UsbSession s){
        return obj("sessionId",s.sessionId,"rateReport",s.sampleRateDiagnostics,"expectedBytesPerSecond",s.sampleRate*s.mode.subslot*s.mode.channels,"format",mode(s.mode),"ownedInterfaces",new JSONArray(s.ownedAudioInterfaces),"rate",s.sampleRate,
            "clock",s.sampleRateEvidence,"frameBytes",s.mode.subslot*s.mode.channels,"native","libnb_usb.so");
    }
    public static JSONObject counters(long[] c,int stride){
        JSONObject j=obj("firstNs",c[0],"failedPackets",c[1],"concealedFrames",c[2],"queuedBytesIncludingConcealment",c[3]);
        String[] keys={"submittedTransfers","completedTransfers","failedTransfers","successfulPackets","emptyPackets","malformedPackets","receivedBytes","deliveredBytes","firstTransferNs","lastValidNs","minNonemptyBytes","maxPacketBytes","queueCapacity","queuedBytes","queueHighWater","overruns","readTimeouts","lastErrorCode","lastJniDelayNs"};
        for(int i=4;i<c.length&&i-4<keys.length;i++)AudioJournal.put(j,keys[i-4],c[i]);
        if(c.length>=23&&stride>0){
            AudioJournal.put(j,"receivedFrames",c[10]/stride);
            AudioJournal.put(j,"deliveredFramesIncludingCompensation",c[11]/stride);
            AudioJournal.put(j,"meanPacketBytes",c[7]==0?null:c[10]/(double)c[7]);
            AudioJournal.put(j,"arrivalWindowNs",c[13]>c[0]?c[13]-c[0]:null);
        }
        return j;
    }
    /** Descriptive topology only. Unknown records remain reachable by offset in descriptorHex. */
    static JSONArray topology(byte[] raw){
        JSONArray table=new JSONArray();
        int config=-1,iface=-1,alt=-1,sub=-1,protocol=0;
        for(int p=0;p+1<raw.length&&table.length()<256;){
            int n=raw[p]&255,t=raw[p+1]&255;
            if(n<2||n>raw.length-p){table.put(obj("malformedOffset",p));break;}
            int st=n>2?raw[p+2]&255:-1;
            String kind=null;
            if(t==2&&n>=9){config=raw[p+5]&255;sub=iface=alt=-1;}
            if(t==11&&n>=8&&(raw[p+4]&255)==1){
                table.put(obj("offset",p,"configuration",config,"kind","IAD","first",st,"count",raw[p+3]&255));
            }
            if(t==4&&n>=9){
                iface=st;alt=raw[p+3]&255;sub=raw[p+5]==1?raw[p+6]&255:-1;protocol=raw[p+7]&255;
            }
            if(t==0x24&&sub==1&&n>=4){
                switch(st){
                    case 1:kind="AC Header";break;
                    case 2:kind="Input Terminal";break;
                    case 3:kind="Output Terminal";break;
                    case 4:kind="Mixer";break;
                    case 5:kind="Selector";break;
                    case 6:kind="Feature";break;
                    case 10:if(protocol==32)kind="Clock Source";break;
                    case 11:if(protocol==32)kind="Clock Selector";break;
                    case 12:if(protocol==32)kind="Clock Multiplier";break;
                }
            }else if(t==0x24&&sub==2)kind=st==1?"AS General":st==2?"Format Type":"AS Other";
            else if(t==0x25&&sub==2)kind="CS Endpoint";
            else if(t==5&&sub==2&&n>=7){
                int attr=raw[p+3]&255;
                table.put(obj("offset",p,"configuration",config,"interface",iface,"alt",alt,"address",st,
                    "direction",(st&128)==0?"OUT":"IN","transfer",attr&3,"sync",(attr>>2)&3,"usage",(attr>>4)&3));
            }
            if(kind!=null)table.put(obj("offset",p,"length",n,"kind",kind,"configuration",config,"interface",iface,"alt",alt,
                "entity",sub==1&&st!=1?raw[p+3]&255:null,"terminalLink",sub==2&&t==0x24&&st==1&&n>=4?raw[p+3]&255:null));
            p+=n;
        }
        return table;
    }
    public static JSONArray usb(Context ctx){
        JSONArray list=new JSONArray();
        UsbManager m=ctx.getSystemService(UsbManager.class);
        if(m==null)return list;
        for(UsbDevice d:UsbSession.devices(m)){
            JSONArray ifs=new JSONArray(),formats=new JSONArray();
            String cid=AudioJournal.instance.connection(d);
            JSONObject j=obj("connectionId",cid,"vid",d.getVendorId(),"pid",d.getProductId(),"product",AudioJournal.clean(d.getProductName()),"permission",m.hasPermission(d),"interfaces",ifs,"modes",formats);
            list.put(j);
            for(int i=0;i<d.getInterfaceCount();i++){
                UsbInterface f=d.getInterface(i);if(f.getInterfaceClass()!=1)continue;
                JSONArray eps=new JSONArray();
                for(int k=0;k<f.getEndpointCount();k++){
                    UsbEndpoint e=f.getEndpoint(k);
                    eps.put(obj("address",e.getAddress(),"direction",e.getDirection()==128?"IN":"OUT","transfer",e.getType(),"maxPacket",e.getMaxPacketSize()));
                }
                ifs.put(obj("id",f.getId(),"subclass",f.getInterfaceSubclass(),"protocol",f.getInterfaceProtocol(),"alt",f.getAlternateSetting(),"endpoints",eps));
            }
            // Report generation is strictly passive, including during an outstanding Binder open.
            String cached=AudioJournal.instance.descriptor(d,cid);
            if(cached==null||!m.hasPermission(d))continue;
            try{
                byte[] raw=new byte[cached.length()/2];
                for(int i=0;i<raw.length;i++)raw[i]=(byte)Integer.parseInt(cached.substring(i*2,i*2+2),16);
                j.put("descriptorSource","connection_snapshot");
                // Only device/configuration blocks. Never include USB string descriptors or serials.
                StringBuilder hex=new StringBuilder();
                for(int k=0;k+1<raw.length;){
                    int n=raw[k]&255;if(n<2||k+n>raw.length)break;
                    if(raw[k+1]!=3)for(int i=k;i<k+n;i++)hex.append(Integer.toHexString(256+(raw[i]&255)).substring(1));
                    k+=n;
                }
                j.put("descriptorHex",hex.toString()).put("topology",topology(raw));

                for(UacDescriptors.Mode v:UacDescriptors.parse(raw).modes)formats.put(mode(v));
            }catch(Exception e){AudioJournal.put(j,"descriptorError",e.getClass().getSimpleName());SessionStats.event("USB 描述符不可读",e);}
        }
        return list;
    }
    public static JSONObject record(AudioRecord a){
        JSONObject row=obj("audioSessionId",a.getAudioSessionId(),"source",a.getAudioSource(),"state",a.getState(),"recordingState",a.getRecordingState(),"channels",a.getChannelCount(),
            "sampleRate",a.getSampleRate(),"encoding",a.getAudioFormat(),"mask",a.getFormat().getChannelMask(),"index",a.getFormat().getChannelIndexMask());
        try{
            AudioDeviceInfo actual=a.getRoutedDevice();
            if(actual!=null)row.put("routeId",actual.getId()).put("routeType",actual.getType());
            if(Build.VERSION.SDK_INT>=28){
                JSONArray mics=new JSONArray();for(MicrophoneInfo i:a.getActiveMicrophones())mics.put(obj("type",i.getType(),"mapping",String.valueOf(i.getChannelMapping())));
                row.put("activeMics",mics);
            }
            if(Build.VERSION.SDK_INT>=29){
                AudioRecordingConfiguration c=a.getActiveRecordingConfiguration();
                if(c!=null)row.put("silenced",c.isClientSilenced()).put("client",c.getClientFormat().toString()).put("system",c.getFormat().toString());
            }
        }catch(Exception ignored){}
        return row;
    }
    private static JSONObject wavSample(File f,PcmFormat format)throws IOException{
        try(RandomAccessFile src=new RandomAccessFile(f,"r")){
            long frames=format.dataBytes(src)/format.frameBytes;
            // Bounded, identical offsets either side of the actual render, never retain PCM.
            src.seek(44+Math.min(frames/4,format.rate/5)*format.frameBytes);
            int count=(int)Math.min(format.rate/2,(f.length()-src.getFilePointer())/format.frameBytes);
            byte[] b=new byte[count*format.frameBytes];src.readFully(b);
            ChannelStats s=new ChannelStats();
            s.add(b,b.length,format.channels,format.width,format.bits);
            return stats(s);
        }
    }
    static void wavStats(File raw,File mux,PcmFormat format,String take){
        try{
            JSONObject before=wavSample(raw,format);
            JSONObject dsp=obj("processed",!raw.equals(mux),"rate",format.rate,"bits",format.bits,
                    "before",before,"after",raw.equals(mux)?before:wavSample(mux,format));
            AudioJournal.instance.output(take,"dspCheck",dsp);
            SessionStats.put("audio.dspCheck",dsp);
        }catch(Exception ex){SessionStats.event("音效链统计不可用",ex);}
    }
    public static void inspectTracks(File file){
        JSONArray tracks=new JSONArray();
        MediaExtractor e=new MediaExtractor();
        try{
            e.setDataSource(file.getPath());
            for(int i=0;i<e.getTrackCount();i++){
                MediaFormat f=e.getTrackFormat(i);
                String mime=f.getString(MediaFormat.KEY_MIME);
                if(mime==null||!(mime.startsWith("audio/")||mime.startsWith("video/")))continue;
                e.selectTrack(i);e.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                long first=e.getSampleTime(),last=-1;int count=0,reordered=0;
                long[] pts=new long[512];
                while(e.getSampleTime()>=0&&count<512){
                    long t=e.getSampleTime();pts[count]=t;if(t<=last)reordered++;last=t;count++;
                    if(!e.advance())break;
                }
                Arrays.sort(pts,0,count);
                int duplicates=0;
                for(int k=1;k<count;k++)if(pts[k]==pts[k-1])duplicates++;
                tracks.put(obj("repeatedPts",duplicates,"codec",mime,"channels",f.containsKey("channel-count")?f.getInteger("channel-count"):null,
                    "rate",f.containsKey("sample-rate")?f.getInteger("sample-rate"):null,"durationUs",f.containsKey("durationUs")?f.getLong("durationUs"):null,
                    "firstPtsUs",first,"checked",count,"nonIncreasingInDecodeOrder",reordered));
                e.unselectTrack(i);
            }
        }catch(Exception ex){SessionStats.event("成片轨道信息不完整",ex);}
        finally{e.release();}
        SessionStats.put("output.extractor",tracks);
    }
    public static boolean inputInUse(){
        return RecordingAudio.owned()||CameraCatalog.testing.get();
    }
    public static void releaseInspection() { RecordingAudio.releaseTest(); }
    public static boolean acquire(){
        return RecordingAudio.acquireTest();
    }
}
