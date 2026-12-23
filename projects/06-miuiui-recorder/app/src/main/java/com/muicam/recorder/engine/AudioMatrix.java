package com.miuicam.recorder.engine;

import android.content.Context;
import android.hardware.usb.*;
import android.media.*;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;
import com.nbrecorder.audio.*;
import static com.miuicam.recorder.engine.AudioChecks.*;

/** One backend at a time. Test depth 0/1/2, or one confirmed split-signal step. */
public final class AudioMatrix {
    public interface Progress {void show(String hint);}
    private final AudioJournal journal=AudioJournal.instance;
    private final AtomicBoolean stop;
    private final Progress progress;
    private final int depth,step;
    private final String runId;
    private final JSONArray rows=new JSONArray();
    private final long until;
    private AudioMatrix(AtomicBoolean stop,String id,int depth,int step,Progress progress){
        this.stop=stop;this.depth=depth;this.step=step;runId=id;this.progress=progress;
        until=SystemClock.elapsedRealtime()+(depth==2?180000:90000);
    }
    private boolean done(){return stop.get()||SystemClock.elapsedRealtime()>=until;}
    public static JSONObject run(Context ctx,AtomicBoolean stop,boolean direct,String runId,int depth,int step,Progress progress){
        try{
            AudioMatrix test=new AudioMatrix(stop,runId,depth,step,progress);
            try{
                if(direct)test.usb(ctx.getSystemService(UsbManager.class));else test.system(ctx.getSystemService(AudioManager.class));
            }catch(Exception|LinkageError e){test.rows.put(obj("error",e.toString()));}
            if(test.rows.length()==0)test.rows.put(obj("status",direct?"未连接 UAC，未测试":"无可用的系统输入"));
            JSONObject result=obj("runId",runId,"step",step,"depth",depth,"backend",direct?"UAC":"AudioRecord",
                "cancelled",stop.get(),"deadlineReached",test.done()&&!stop.get(),"rows",test.rows);
            SessionStats.put(direct?"audio.testUAC":"audio.testSystem",result);
            return result;
        }finally{RecordingAudio.releaseTest();}
    }
    private final class Window {
        final ChannelStats all=new ChannelStats(),first=new ChannelStats(),second=new ChannelStats(),meter=new ChannelStats();
        final StereoProbe probe;
        String spectrum;
        final int channels,slot,bits;
        final ChannelStats prefix=new ChannelStats();
        int digest=0x811c9dc5;
        void prefix(byte[] b,int n){
            if(prefix.total>=8192)return;
            n=Math.min(n,(8192-(int)prefix.total)*channels*slot);
            for(int i=0;i<n;i++)digest=(digest^(b[i]&255))*16777619;
            prefix.add(b,n,channels,slot,bits);
        }
        JSONObject compare(UsbSession s,long[] counters){
            double[] v=s.rawPrefix();
            if(v==null||prefix.total!=8192||firstIndex!=0||counters[1]!=0||counters[2]!=0)
                return obj("comparable",false,"reason","partial window or loss");
            boolean bytesMatch=(digest&0xffffffffL)==(long)v[4];
            return obj("comparable",true,"firstFrame",0,"frames",8192,"rawToJniChecksumMatch",bytesMatch,
                "raw",obj("unequal",channels==2?(long)v[1]:null,"rmsL",Math.sqrt(v[2]),"rmsR",channels==2?Math.sqrt(v[3]):null),
                "decoded",stats(prefix),"decodeMatches",bytesMatch&&(long)v[1]==prefix.unequal&&
                Math.abs(Math.sqrt(v[2])-prefix.rms(false))<1e-10&&Math.abs(Math.sqrt(v[3])-prefix.rms(true))<1e-10);
        }
        long last,firstIndex=-1,lastIndex=-1,blocks;
        Window(int rate,int channels,int slot,int bits){
            this.channels=channels;this.slot=slot;this.bits=bits;
            probe=channels==2&&(depth==2||step>=0)?new StereoProbe(rate):null;
        }
        void add(byte[] b,int n,long ms,long index){
            if(firstIndex<0)firstIndex=index;
            lastIndex=index;blocks++;all.add(b,n,channels,slot,bits);
            if(ms>=200&&ms<1100)first.add(b,n,channels,slot,bits);
            if(ms>=1400&&ms<2300)second.add(b,n,channels,slot,bits);
            if(ms>=350&&probe!=null)probe.add(b,n,slot,bits);
            if(step>=0){
                meter.add(b,n,channels,slot,bits);
                if(ms-last>=350){
                    String levels=String.format(Locale.ROOT,"左 %.1f    右 %.1f dBFS  ·  %.1f 秒",StereoProbe.db(meter.rms(false)),StereoProbe.db(meter.rms(true)),ms/1000.);
                    if(probe!=null&&probe.n==StereoProbe.N){
                        if(spectrum==null)spectrum=String.format(Locale.ROOT,"\n首个稳定窗口峰频  %.0f / %.0f Hz",probe.fft(0)[0],probe.fft(1)[0]);
                        levels+=spectrum;
                    }
                    progress.show(levels);
                    last=ms;meter.reset();
                }
            }
        }
        void finish(JSONObject row,long ms,boolean valid)throws JSONException{
            row.put("elapsedMs",ms).put("firstBlockFrame",firstIndex).put("lastBlockFrame",lastIndex).put("blocks",blocks)
               .put("pcm",stats(all)).put("firstWindow",stats(first)).put("secondWindow",stats(second));
            if(probe!=null&&probe.n==StereoProbe.N){
                double[] l=probe.fft(0),r=probe.fft(1);
                row.put("spectrum",obj("window","Hann","length",probe.n,"rate",probe.rate,"columns","peakHz,peakDbFS,400dBFS,1000dBFS",
                    "left",new JSONArray(l),"right",new JSONArray(r),"difference",new JSONArray(probe.fft(2)),
                    "separation400dB",l[2]-r[2],"separation1000dB",r[3]-l[3]));
                if(step==3&&valid&&!stop.get()&&all.unequal>0)row.put("mapping",StereoProbe.mapping(l,r));
            }
        }
    }
    private int duration(){return step>=0?4000:depth==2?1800:2500;}
    private void usb(UsbManager manager)throws Exception{
        for(UsbDevice d:UsbSession.devices(manager)){
            if(done())break;
            String cid=journal.connection(d);
            if(!manager.hasPermission(d)){rows.put(obj("connectionId",cid,"status","USB 尚未授权，请在 USB Host 页授权"));continue;}
            List<UacDescriptors.Mode> modes;
            journal.clearStarted();
            try{modes=UsbSession.inspect(manager,d,null,()->done()||!journal.current(d,cid));}catch(Exception|LinkageError e){
                rows.put(obj("connectionId",cid,"sessionId",journal.lastStarted(),"error",e.toString()));continue;
            }
            List<UacDescriptors.Mode> tests=new ArrayList<>();
            List<List<Integer>> options=new ArrayList<>();
            int combinations=0;
            com.nbrecorder.audio.UsbSelection.order(modes);
            for(UacDescriptors.Mode m:modes){
                if(done()||!journal.current(d,cid))return;
                if(m.channels>2||step>=0&&m.channels!=2){
                    rows.put(obj("status",m.channels>2?"记录多声道声明，跳过采集":"未声明双声道，跳过分路测试","key",m.key(),"connectionId",cid));
                    continue;
                }
                if(m.version==2&&(m.cachedClock||m.selectableRates().isEmpty())){
                    try{UsbSession.probe(manager,d,m,()->done()||!journal.current(d,cid));}catch(Exception|LinkageError e){
                        rows.put(obj("connectionId",cid,"key",m.key(),"error",e.toString()));continue;
                    }
                }
                List<Integer> rates=new ArrayList<>();
                for(int hz:new int[]{48000,44100,96000})if(m.accepts(hz))rates.add(hz);
                for(int hz:m.selectableRates())if(hz>=8000&&hz<=192000&&!rates.contains(hz))rates.add(hz);
                if(rates.isEmpty()){rows.put(obj("connectionId",cid,"key",m.key(),"status","未取得可验证的时钟与带宽组合"));continue;}
                int preferred=com.nbrecorder.audio.UsbSelection.rate(m,0,0);
                if (rates.remove(Integer.valueOf(preferred))) rates.add(0,preferred);
                if(step>=0||depth==0)rates=rates.subList(0,1);
                tests.add(m);options.add(rates);combinations+=rates.size();
            }
            int limit=Math.min(combinations,step>=0?1:depth==2?48:depth==1?16:4),count=0;
            if(modes.isEmpty())rows.put(obj("connectionId",cid,"status","当前配置无可解析的 Type I PCM 录音 Alt"));
            for(int r=0;count<limit;r++)for(int i=0;i<tests.size()&&count<limit;i++){
                if(options.get(i).size()<=r)continue;
                if(done()||!journal.current(d,cid)||!manager.getDeviceList().containsKey(d.getDeviceName()))return;
                UacDescriptors.Mode m=tests.get(i);
                int hz=options.get(i).get(r);
                progress.show("直采 "+(++count)+" / "+limit+"  ·  Alt "+m.alt+"  ·  "+hz+" Hz  ·  "+m.bits+" bit");
                JSONObject row=obj("backend","UAC","connectionId",cid,"requestedKey",m.key(),"rate",hz,"bits",m.bits,
                    "vid",d.getVendorId(),"pid",d.getProductId(),"requestedChannels",m.channels,"combinationCount",combinations,"planned",limit);
                rows.put(row);journal.clearStarted();
                try(UsbSession s=UsbSession.open(manager,d,hz,m.channels,m.bits,SystemClock.elapsedRealtime()+2200,m,()->stop.get()||!journal.current(d,cid))){
                    boolean match=hz==s.sampleRate&&m.key().equals(s.mode.key());
                    row.put("sessionId",s.sessionId).put("actual",session(s)).put("formatMatch",match);
                    Window w=new Window(hz,m.channels,m.subslot,m.bits);
                    byte[] b=new byte[m.packetBytes*16];long[] stamp=new long[3];
                    long start=SystemClock.elapsedRealtime(),lastFrame=0,lastNs=0,firstFrame=0,firstNs=0;
                    try{
                        while(!done()&&SystemClock.elapsedRealtime()-start<duration()){
                            int n=s.read(b,stamp);
                            if(n<=0||stamp[2]<=0)continue;
                            w.prefix(b,n);
                            w.add(b,n,SystemClock.elapsedRealtime()-start,stamp[0]);
                            lastFrame=stamp[0]+n/(m.channels*m.subslot);lastNs=stamp[1];
                            if(firstNs==0){firstFrame=lastFrame;firstNs=lastNs;}
                        }
                    }finally{
                        s.cancelled=stop.get();
                        long[] c=s.stats();
                        row.put("rawToJni",w.compare(s,c)).put("transport",counters(c,m.channels*m.subslot)).put("window","JNI blocks with valid frames, may include concealment");
                        if(lastNs-firstNs>=1000000000L)row.put("shortTermArrivalHz",(lastFrame-firstFrame)*1e9/(lastNs-firstNs));
                        w.finish(row,SystemClock.elapsedRealtime()-start,match&&c[1]==0);
                        journal.event(s.sessionId,"PCM","stats",row.optJSONObject("pcm"),"prefix",row.optJSONObject("rawToJni"));
                    }
                }catch(Exception|LinkageError e){row.put("sessionId",journal.lastStarted()).put("error",e.toString());}
            }
        }
    }
    private void system(AudioManager am)throws Exception{
        List<AudioDeviceInfo> targets=new ArrayList<>();
        for(AudioDeviceInfo d:am.getDevices(AudioManager.GET_DEVICES_INPUTS)){
            int t=d.getType();
            if(t==11||t==12||t==22)targets.add(0,d);
            else if(t==15)targets.add(d);
        }
        boolean unprocessed=Build.VERSION.SDK_INT>=24&&"true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        for(AudioDeviceInfo d:targets){
            if(done())return;
            if(step>=0&&d.getType()==AudioDeviceInfo.TYPE_BUILTIN_MIC&&journal.getSystemService(UsbManager.class)!=null&&!UsbSession.devices(journal.getSystemService(UsbManager.class)).isEmpty()){
                rows.put(obj("status","系统未枚举 USB 输入，跳过系统分路对照"));return;
            }
            // Compare one variable at a time, with identical defaults as control.
            int[][] profiles={{0,48000,2,2,0},{0,48000,2,2,1},{0,48000,1,2,0},{0,44100,2,2,0},
                {0,48000,2,4,0},{1,48000,2,2,0},{5,48000,2,2,0},{6,48000,2,2,0},{9,48000,2,2,0}};
            int max=step>=0?1:depth==0?2:depth==1?5:unprocessed?9:8;
            for(int i=0;i<max&&!done();i++){
                int[] v=profiles[i];
                String sid=journal.begin(null,"diagnostic");
                JSONObject row=obj("backend","AudioRecord","sessionId",sid,"deviceType",d.getType(),"preferredId",d.getId(),
                    "requestedChannels",v[2],"source",v[0],"rate",v[1],"bits",v[3]*8,"maskType",v[4]==1?"index":"position",
                    "unprocessedProperty",unprocessed,"agcAecNs","unknown · no effects instantiated");
                rows.put(row);
                progress.show((d.getType()==AudioDeviceInfo.TYPE_BUILTIN_MIC?"内置":"USB")+"  ·  "+(i+1)+" / "+max+"  ·  "+v[1]+" Hz  ·  "+v[2]+" 声道");
                try{capture(d,row,v,sid);}
                catch(Exception e){row.put("error",e.toString());journal.event(sid,"FAILED","stage","AudioRecord","error",e.toString());}
                finally{journal.event(sid,"CLOSE_DEVICE","streamStarted",row.has("actual"),"cancelled",stop.get());}
            }
            if(step>=0)return;
        }
    }
    private void capture(AudioDeviceInfo d,JSONObject row,int[] v,String sid)throws Exception{
        int rate=v[1],channels=v[2],slot=v[3],encoding=slot==4?AudioFormat.ENCODING_PCM_FLOAT:AudioFormat.ENCODING_PCM_16BIT;
        AudioFormat.Builder f=new AudioFormat.Builder().setSampleRate(rate).setEncoding(encoding);
        if(v[4]==1)f.setChannelIndexMask(3);else f.setChannelMask(channels==2?AudioFormat.CHANNEL_IN_STEREO:AudioFormat.CHANNEL_IN_MONO);
        if(journal.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            throw new SecurityException("未授权麦克风");
        AudioRecord a=new AudioRecord.Builder().setAudioSource(v[0]).setAudioFormat(f.build()).setBufferSizeInBytes(rate*slot*channels/4).build();
        try{
            row.put("initialized",a.getState()==AudioRecord.STATE_INITIALIZED).put("preferenceAccepted",a.setPreferredDevice(d));
            a.startRecording();
            if(a.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("AudioRecord 未启动");
            if(!InputRecovery.compatible(rate,channels,encoding,a.getSampleRate(),a.getChannelCount(),a.getAudioFormat())){
                row.put("actual",record(a)).put("formatMatch",false);
                throw new IOException("AudioRecord 客户端格式不匹配");
            }
            Window w=new Window(rate,channels,slot,slot*8);
            byte[] b=new byte[rate/50*channels*slot];float[] floats=slot==4?new float[b.length/4]:null;
            long start=SystemClock.elapsedRealtime(),check=0;
            boolean silenced=false;
            int n=0,reads=0,bad=0,prev=-2,nonfinite=0;boolean mismatch=false;
            JSONArray changes=new JSONArray();
            while(!done()&&SystemClock.elapsedRealtime()-start<duration()){
                long t=SystemClock.elapsedRealtime()-start;
                if(t>=check){
                    check=t+60;
                    AudioDeviceInfo actual=a.getRoutedDevice();int route=actual==null?-1:actual.getId();
                    if(route!=prev){changes.put(obj("ms",t,"id",route));prev=route;}
                    if(Build.VERSION.SDK_INT>=29){
                        AudioRecordingConfiguration config=a.getActiveRecordingConfiguration();
                        if(config!=null&&config.isClientSilenced())silenced=true;
                    }
                    if(route!=d.getId()&&(reads>0||route>=0))mismatch=true;
                }
                if(slot==2)n=a.read(b,0,b.length,AudioRecord.READ_NON_BLOCKING);
                else{
                    n=a.read(floats,0,floats.length,AudioRecord.READ_NON_BLOCKING);
                    if(n>0){
                        for(int i=0;i<n;i++)if(Float.isNaN(floats[i])||Float.isInfinite(floats[i]))nonfinite++;
                        n=PcmFormat.floatsToPcm32(floats,n,b);
                    }
                }
                if(n<0)break;
                if(n==0){SystemClock.sleep(5);continue;}
                if(prev!=d.getId()){bad+=n;continue;}
                if(reads++==0){
                    journal.event(sid,"START_TRANSFER","route",obj("routeId",prev,"routeType",d.getType()),"rate",a.getSampleRate(),"bits",slot*8);
                    journal.event(sid,"FIRST_VALID_PCM","routeId",prev);
                }
                w.add(b,n,t,w.all.total);
            }
            JSONObject actual=record(a);
            boolean route=!mismatch&&actual.optInt("routeId",-1)==d.getId();
            boolean match=a.getSampleRate()==rate&&a.getChannelCount()==channels&&a.getAudioFormat()==encoding;
            row.put("read",n).put("reads",reads).put("actual",actual).put("routeMatch",route).put("formatMatch",match)
                .put("silencedDuringRead",silenced).put("excludedBytes",bad).put("nonfinite",nonfinite).put("routeChanges",changes);
            w.finish(row,SystemClock.elapsedRealtime()-start,route&&match&&!silenced&&n>=0&&!actual.optBoolean("silenced"));
            journal.event(sid,"PCM","stats",row.optJSONObject("pcm"),"routeMatch",route,"actual",actual,"changes",changes);
            if(!route||n<0||!match||silenced)journal.event(sid,"FAILED","stage","route / read / format","error","未持续确认请求的系统录音路径");
        }finally{try{journal.event(sid,"AUDIO_RECORD_STOP_BEGIN");if(a.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING)a.stop();journal.event(sid,"AUDIO_RECORD_STOP_END");}
            finally{journal.event(sid,"AUDIO_RECORD_RELEASE_BEGIN");a.release();journal.event(sid,"AUDIO_RECORD_RELEASE_END");}}
    }
}
