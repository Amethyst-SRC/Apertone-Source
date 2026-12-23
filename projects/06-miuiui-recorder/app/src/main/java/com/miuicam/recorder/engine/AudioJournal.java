package com.miuicam.recorder.engine;

import android.app.Application;
import android.content.*;
import android.hardware.usb.*;
import android.media.*;
import android.os.*;
import com.nbrecorder.audio.UsbSession;
import java.util.*;
import org.json.*;
import static com.miuicam.recorder.engine.AudioChecks.obj;

/** Process-local bounded journal. No PCM or USB string/serial descriptors. */
public final class AudioJournal extends Application implements UsbSession.Observer {
    public static AudioJournal instance;
    private final Map<String,JSONObject> connected=new LinkedHashMap<>(),sessions=new LinkedHashMap<>();
    private final Deque<JSONObject> events=new ArrayDeque<>(),past=new ArrayDeque<>(),runs=new ArrayDeque<>(),takes=new ArrayDeque<>();
    private final ThreadLocal<String> lastStarted=new ThreadLocal<>();
    String lastStarted(){return lastStarted.get();}
    void clearStarted(){lastStarted.remove();}
    private final ThreadLocal<String> run=new ThreadLocal<>(),take=new ThreadLocal<>();
    private Handler worker;
    private long topology;
    private final Deque<JSONObject> routeEvents=new ArrayDeque<>();
    public synchronized String descriptor(UsbDevice device,String cid){
        return current(device,cid)?connected.get(key(device)).optString("descriptorHex",null):null;
    }
    private void routeEvent(String event,AudioDeviceInfo[] devices){
        JSONArray ports=new JSONArray();
        for(AudioDeviceInfo d:devices)ports.put(obj("id",d.getId(),"type",d.getType(),"source",d.isSource(),"sink",d.isSink()));
        JSONObject e=obj("event",event,"ns",now(),"utcMs",System.currentTimeMillis(),"screen",screen,"devices",ports);
        synchronized(this){push(routeEvents,e,64);}
        // A port event is not Host removal and never initiates a USB scan/open.
        worker.removeCallbacks(routeSample);worker.postDelayed(routeSample,180);
    }
    private final Runnable routeSample=()->{
        JSONObject snap=obj("event","AVAILABLE","inputs",routes(1),"outputs",routes(2),"ns",now());
        try{put(snap,"mode",getSystemService(AudioManager.class).getMode());}catch(RuntimeException ignored){}
        synchronized(this){push(routeEvents,snap,64);}
    };
    private volatile Runnable topologyListener;
    public void listen(Runnable changed){topologyListener=changed;}
    public void unlisten(Runnable changed){if(topologyListener==changed)topologyListener=null;}
    private String lastGood,lastBad;
    private volatile String screen="background";
    private JSONObject lastFailure;
    private final Deque<JSONObject> monitor=new ArrayDeque<>();
    void monitor(String take,String mid,int intended,AudioDeviceInfo routed,AudioTrack t,String event,boolean accepted,int count){
        JSONObject e=obj("takeId",take,"monitorSessionId",mid,"event",event,"ns",now(),"utcMs",System.currentTimeMillis(),
                "preferredId",intended,"preferenceAccepted",accepted,"routeCount",count,
                "routeId",routed==null?null:routed.getId(),"type",routed==null?null:routed.getType());
        try{
            put(e,"sampleRate",t.getSampleRate());put(e,"channels",t.getChannelCount());put(e,"encoding",t.getAudioFormat());
            put(e,"bufferFrames",t.getBufferSizeInFrames());put(e,"playState",t.getPlayState());
            if(Build.VERSION.SDK_INT>=24)put(e,"underruns",t.getUnderrunCount());
            if(Build.VERSION.SDK_INT>=29){
                put(e,"usage",t.getAudioAttributes().getUsage());put(e,"contentType",t.getAudioAttributes().getContentType());
            }
            AudioManager am=getSystemService(AudioManager.class);
            put(e,"mode",am.getMode());put(e,"streamVolume",am.getStreamVolume(t.getStreamType()));
            put(e,"streamMuted",am.isStreamMute(t.getStreamType()));
        }catch(RuntimeException ignored){}
        synchronized(this){push(monitor,e,32);}
    }
    private static long now(){return SystemClock.elapsedRealtimeNanos();}
    public static String id(){return UUID.randomUUID().toString();}
    static void put(JSONObject o,String k,Object v){try{o.put(k,v==null?JSONObject.NULL:v);}catch(JSONException ignored){}}
    private final Map<String,HistoryCounter> history=new LinkedHashMap<>();
    private final Map<String,JSONObject> waiting=new LinkedHashMap<>();
    private void count(String key,boolean evicted,boolean truncated,boolean late){
        HistoryCounter h=history.get(key);
        if(h==null)history.put(key,h=new HistoryCounter());
        h.record(now(),evicted,truncated,late);
    }
    private void push(Deque<JSONObject> q,JSONObject item,int limit){
        String key=q==events?"attachDetachEvents":q==past?"connectionHistory":q==runs?"diagnosticRuns":
                q==takes?"recordingTakes":q==routeEvents?"routeEvents":"monitor";
        count(key,q.size()>=limit,false,item.optBoolean("late"));
        if(q.size()>=limit)q.removeFirst();
        q.addLast(item);
    }
    private void appendDetail(JSONObject session,String key,JSONObject item,boolean late){
        JSONArray a=session.optJSONArray(key);
        boolean full=a.length()>=64;
        count(key,false,full,late);
        long stamp=item.optLong("ns");
        if(!session.has(key+"FirstElapsedNs"))put(session,key+"FirstElapsedNs",stamp);
        put(session,key+"LastElapsedNs",stamp);
        put(session,key+"Writes",session.optLong(key+"Writes")+1);
        if(late)put(session,key+"Late",session.optLong(key+"Late")+1);
        if(full){
            put(session,key+"Truncated",true);
            put(session,key+"Dropped",session.optLong(key+"Dropped")+1);
        }else a.put(item);
    }
    static String clean(String s){return s==null?"":s.replace("\u0000","").trim();}
    private static String key(UsbDevice d){return d.getDeviceName()+"/"+d.getVendorId()+"/"+d.getProductId();}
    private static String hex(int v){return String.format(Locale.ROOT,"%04X",v);}
    private static String bytes(byte[] data,boolean descriptors){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<data.length;){
            int n=descriptors?(data[i]&255):data.length;
            if(descriptors&&(n<2||i+n>data.length))break;
            if(!descriptors||data[i+1]!=3)for(int j=i;j<i+n;j++){
                out.append(Character.forDigit((data[j]>>4)&15,16)).append(Character.forDigit(data[j]&15,16));
            }
            i+=n;
        }
        return out.toString();
    }
    @Override public void onCreate(){
        super.onCreate();instance=this;UsbSession.observer=this;
        HandlerThread t=new HandlerThread("UsbEvents",android.os.Process.THREAD_PRIORITY_BACKGROUND);t.start();worker=new Handler(t.getLooper());
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks(){
            public void onActivityResumed(android.app.Activity a){screen=a.getClass().getSimpleName();routeEvent("RESUME",new AudioDeviceInfo[0]);}
            public void onActivityPaused(android.app.Activity a){routeEvent("PAUSE",new AudioDeviceInfo[0]);screen="background";}
            public void onActivityCreated(android.app.Activity a,Bundle b){}
            public void onActivityStarted(android.app.Activity a){}
            public void onActivityStopped(android.app.Activity a){}
            public void onActivityDestroyed(android.app.Activity a){}
            public void onActivitySaveInstanceState(android.app.Activity a,Bundle b){}
        });
        IntentFilter filter=new IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        BroadcastReceiver receiver=new BroadcastReceiver(){
            public void onReceive(Context c,Intent i){
                UsbDevice dev=i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if(dev==null)return;
                boolean attach=UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(i.getAction());
                String cid;
                synchronized(AudioJournal.this){
                    cid=connection(dev);
                    if(!attach){com.miuicam.recorder.usb.CameraUsbPermission.detached(dev);disconnect(key(dev),"DETACH");}
                }
                mark(attach?"ATTACH":"DETACH",dev,cid);
                if(attach)for(int ms:new int[]{100,250,500,1000,2000})worker.postDelayed(()->mark("SNAPSHOT_"+ms,dev,cid),ms);
            }
        };
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver,filter);
        try{getSystemService(AudioManager.class).registerAudioDeviceCallback(new AudioDeviceCallback(){
            public void onAudioDevicesAdded(AudioDeviceInfo[] devices){routeEvent("ADDED",devices);}
            public void onAudioDevicesRemoved(AudioDeviceInfo[] devices){routeEvent("REMOVED",devices);}
        },new Handler(Looper.getMainLooper()));}catch(RuntimeException ignored){}
        worker.post(()->mark("PROCESS_START",null,null));
    }
    private void disconnect(String k,String reason){
        JSONObject j=connected.remove(k);
        if(j==null)return;
        topology++;
        put(j,"endedElapsedNs",now());put(j,"observedMs",(now()-j.optLong("firstElapsedNs"))/1000000L);put(j,"end",reason);put(j,"detachCause","unknown");
        push(past,j,16);
        for(JSONObject s:sessions.values())if(j.optString("connectionId").equals(s.optString("connectionId"))&&!s.has("endedElapsedNs")){
            put(s,"disconnected",true);put(s,"status","DISCONNECTED");
        }
    }
    @Override public synchronized String connection(UsbDevice d){
        JSONObject j=connected.get(key(d));
        if(j==null){
            j=obj("connectionId",id(),"name","USB "+hex(d.getVendorId())+":"+hex(d.getProductId()),"vid",d.getVendorId(),"pid",d.getProductId(),
                "vidPid",hex(d.getVendorId())+":"+hex(d.getProductId()),"class",d.getDeviceClass(),"subclass",d.getDeviceSubclass(),
                "protocol",d.getDeviceProtocol(),"configurationCount",d.getConfigurationCount(),"interfaceCount",d.getInterfaceCount(),
                "firstElapsedNs",now(),"permissionRequests",0);
            try{j.put("product",clean(d.getProductName())).put("manufacturer",clean(d.getManufacturerName())).put("version",d.getVersion());}
            catch(Exception ignored){}
            topology++;connected.put(key(d),j);
            push(events,obj("event","DEVICE_DISCOVERED","connectionId",j.optString("connectionId"),"utcMs",System.currentTimeMillis(),"ns",now()),96);
        }
        return j.optString("connectionId");
    }
    public synchronized boolean current(UsbDevice d,String cid){
        JSONObject j=connected.get(key(d));
        return j!=null&&j.optString("connectionId").equals(cid);
    }
    private JSONArray routes(int flag){
        JSONArray a=new JSONArray();
        try{for(AudioDeviceInfo v:getSystemService(AudioManager.class).getDevices(flag)){
            boolean usb=v.getType()==AudioDeviceInfo.TYPE_USB_DEVICE||v.getType()==AudioDeviceInfo.TYPE_USB_ACCESSORY
                    ||(Build.VERSION.SDK_INT>=26&&v.getType()==AudioDeviceInfo.TYPE_USB_HEADSET);
            a.put(obj("id",v.getId(),"type",v.getType(),"usb",usb,"product",usb?clean(String.valueOf(v.getProductName())):null,
                "rates",new JSONArray(v.getSampleRates()),"channels",new JSONArray(v.getChannelCounts()),
                "encodings",new JSONArray(v.getEncodings()),"masks",new JSONArray(v.getChannelMasks()),"indexMasks",new JSONArray(v.getChannelIndexMasks())));
        }}catch(Exception ex){a.put(obj("unavailable",ex.getClass().getSimpleName()));}
        return a;
    }
    private JSONObject scan(boolean full){
        final long previous;
        synchronized(this){previous=topology;}
        JSONArray host=new JSONArray(),candidates=new JSONArray();
        JSONObject r=obj("feature",getPackageManager().hasSystemFeature("android.hardware.usb.host"),"currentDevices",host,
            "recorderCandidates",candidates,"systemAudioInputs",routes(1),"systemAudioOutputs",routes(2),
            "association","Host key + observed connection generation. AudioDeviceInfo IDs are independent. Product name alone cannot establish identity.");
        try{
            UsbManager m=getSystemService(UsbManager.class);
            Set<String> live=new HashSet<>();
            Map<UsbDevice,Boolean> present=new LinkedHashMap<>();
            for(UsbDevice device:m.getDeviceList().values())present.put(device,m.hasPermission(device));
            synchronized(this){
            if(previous!=topology){put(r,"enumeration","generation_changed");return r;}
            for(UsbDevice d:present.keySet()){
                String cid=connection(d);live.add(key(d));
                JSONObject j=connected.get(key(d));
                boolean candidate=UsbSession.candidate(d);
                j.put("lastElapsedNs",now()).put("permission",present.get(d)).put("candidate",candidate)
                    .put("filter",candidate?"AudioStreaming ISO IN data":"未找到支持的 UAC1/2 音频流等时 IN 数据端点");
                if(candidate)candidates.put(cid);
                if(!j.has("interfaces")){
                    JSONArray ifs=new JSONArray();j.put("interfaces",ifs);
                    for(int x=0;x<d.getInterfaceCount();x++){
                        UsbInterface f=d.getInterface(x);JSONArray eps=new JSONArray();
                        ifs.put(obj("id",f.getId(),"class",f.getInterfaceClass(),"subclass",f.getInterfaceSubclass(),"protocol",f.getInterfaceProtocol(),"alt",f.getAlternateSetting(),"endpoints",eps));
                        for(int y=0;y<f.getEndpointCount();y++){
                            UsbEndpoint e=f.getEndpoint(y);int usage=(e.getAttributes()>>4)&3;
                            eps.put(obj("address",e.getAddress(),"attributes",e.getAttributes(),"wMaxPacketSize",e.getMaxPacketSize(),
                                "interval",e.getInterval(),"kind",e.getType()!=1?"other":usage==1?"feedback":usage==2?"implicit data":e.getDirection()==128?"IN data":"OUT data"));
                        }
                    }
                }
                host.put(full?new JSONObject(j.toString()):obj("connectionId",cid,"vidPid",j.optString("vidPid"),"permission",j.optBoolean("permission"),"candidate",candidate));
            }
            for(String k:new ArrayList<>(connected.keySet()))if(!live.contains(k))disconnect(k,"not listed");
            r.put("enumeration","ok");
            }
        }catch(Exception ex){put(r,"enumeration",ex.getClass().getSimpleName());}
        return r;
    }
    public void mark(String label){mark(label,null,null);}
    public void mark(String label,UsbDevice device,String cid){
        JSONObject j=obj("event",label,"connectionId",cid,"utcMs",System.currentTimeMillis(),"ns",now(),"screen",screen,
            "testing",CameraCatalog.testing.get(),"audioOwned",RecordingAudio.owned(),"device",cid);
        synchronized(this){
            if(device!=null&&current(device,cid)&&label.equals("PERMISSION_REQUESTED")){
                JSONObject v=connected.get(key(device));put(v,"permissionRequests",v.optInt("permissionRequests")+1);
            }
            JSONArray owners=new JSONArray();
            for(JSONObject s:sessions.values())if(!s.has("endedElapsedNs"))owners.put(s.optString("sessionId"));
            put(j,"sessionsAtEvent",owners);
            if(!monitor.isEmpty())put(j,"lastMonitorEvent",monitor.peekLast());
            push(events,j,96);
        }
        Runnable listener=topologyListener;
        if(listener!=null&&(label.equals("ATTACH")||label.equals("DETACH")||label.equals("PERMISSION_GRANTED")||label.equals("PERMISSION_DENIED")))listener.run();
        worker.post(()->{JSONObject snap=scan(false);synchronized(this){if(!events.contains(j)){count("snapshot",false,true,true);return;}count("snapshot",false,false,false);put(j,"snapshot",snap);put(j,"snapshotNs",now());}});
    }

    public void bindRun(String value){if(value==null){run.remove();clearStarted();}else run.set(value);}
    public void bindTake(String value){if(value==null)take.remove();else take.set(value);}
    synchronized void monitorWrites(JSONObject totals) {
        put(totals,"event","WRITE_TOTALS");
        put(totals,"ns",now());
        push(monitor,totals,32);
    }
    public synchronized void completed(JSONObject value){push(runs,value,8);}
    public synchronized void finished(JSONObject value){
        JSONObject pending=waiting.remove(value.optString("takeId"));
        if(pending!=null){
            for(Iterator<String> it=pending.keys();it.hasNext();){
                String name=it.next();
                put(value,name,pending.opt(name));
            }
            put(value,"late",true);
        }
        push(takes,value,12);
    }
    public synchronized void output(String tid,String name,JSONObject value){
        for(JSONObject j:takes)if(j.optString("takeId").equals(tid)){put(j,name,value);return;}
        // Stop may time out before the writer publishes its immutable take.
        boolean full=waiting.size()>=12&&!waiting.containsKey(tid);
        count("pendingTakeOutputs",full,false,true);
        if(full)waiting.remove(waiting.keySet().iterator().next());
        if(!waiting.containsKey(tid))waiting.put(tid,obj("takeId",tid));
        put(waiting.get(tid),name,value);
    }
    @Override public synchronized boolean active(String sid,UsbDevice device){
        JSONObject s=sessions.get(sid);
        return s!=null&&!s.has("endedElapsedNs")&&!s.optBoolean("disconnected")&&current(device,s.optString("connectionId"));
    }
    @Override public synchronized String begin(UsbDevice d,String purpose){
        String sid=id(),cid=d==null?null:connection(d);
        JSONObject s=obj("sessionId",sid,"connectionId",cid,"device",cid,"backend",d==null?"AudioRecord":"UAC",
            "purpose",purpose.equals("capture")?(take.get()==null?"preview":"video"):purpose,"runId",run.get(),"takeId",take.get(),
            "startedElapsedNs",now(),"status","OPENING","events",new JSONArray(),"controls",new JSONArray());
        boolean full=sessions.size()>=96;
        if(full){
            for(Iterator<JSONObject> it=sessions.values().iterator();it.hasNext();)if(it.next().has("endedElapsedNs")){it.remove();break;}
        }
        boolean exhausted=sessions.size()>=96;
        count("captureSessions",full&&!exhausted,exhausted,false);
        if(exhausted){clearStarted();return sid;}
        sessions.put(sid,s);
        if(run.get()!=null)lastStarted.set(sid);
        return sid;
    }
    @Override public synchronized void event(String sid,String action,Object... values){
        JSONObject j=sessions.get(sid);
        if(j==null){count("expiredSessionEvent",false,true,true);return;}
        if(action.equals("FRAMEWORK_OPEN_BEGIN")||action.equals("FRAMEWORK_OPEN_END")||
            action.equals("OPEN_DEVICE_REQUESTED")||action.equals("LATE_CONNECTION_CLOSED")||
            (action.equals("FAILED")&&"UAC".equals(j.optString("backend")))){
            String cid=j.optString("connectionId");
            JSONObject snap=obj("event",action,"sessionId",sid,"connectionId",cid,"ns",now(),"utcMs",System.currentTimeMillis());
            if(j.has("endedElapsedNs"))put(snap,"late",true);
            push(events,snap,96);
            if(!action.equals("FRAMEWORK_OPEN_BEGIN"))worker.post(()->{
                JSONObject state=scan(false);
                synchronized(this){if(!events.contains(snap)){count("snapshot",false,true,true);return;}count("snapshot",false,false,false);put(snap,"snapshot",state);put(snap,"snapshotNs",now());}
            });
        }
        if(j.has("endedElapsedNs")){
            if(action.equals("FRAMEWORK_OPEN_END")||action.equals("LATE_CONNECTION_CLOSED")){
                JSONObject late=obj(values);put(late,"event",action);put(late,"ns",now());put(late,"late",true);
                appendDetail(j,"events",late,true);
            }else{
                count("events",false,true,true);
                put(j,"eventsWrites",j.optLong("eventsWrites")+1);
                put(j,"eventsDropped",j.optLong("eventsDropped")+1);
                put(j,"eventsTruncated",true);
                put(j,"eventsLate",j.optLong("eventsLate")+1);
                put(j,"eventsLastElapsedNs",now());
            }
            return;
        }
        if(action.equals("DESCRIPTOR")){
            JSONObject dev=null;
            for(JSONObject candidate:connected.values()){
                if(candidate.optString("connectionId").equals(j.optString("connectionId"))){dev=candidate;break;}
            }
            if(dev!=null&&dev.optString("connectionId").equals(j.optString("connectionId"))&&values[1]!=null)
                put(dev,"descriptorHex",bytes((byte[])values[1],true));
            return;
        }
        for(int i=1;i<values.length;i+=2){
            if(values[i] instanceof byte[])values[i]=bytes((byte[])values[i],false);
            if(values[i] instanceof long[])values[i]=AudioChecks.counters((long[])values[i],(Integer)values[3]);
        }
        JSONObject e=obj(values);put(e,"event",action);put(e,"ns",now());put(e,"utcMs",System.currentTimeMillis());
        put(e,"thread",Thread.currentThread().getName());
        if(action.equals("CONFIGURATION"))put(j,"configuration",e);
        if(action.equals("OPEN_DEVICE_REQUESTED"))put(j,"owner",sid);
        if(action.equals("RELEASE_INTERFACE")){
            if(e.optInt("as")!=0||e.optInt("ac")!=0||e.optInt("altZero")!=0||e.optInt("unreapedAtClose")!=0)put(j,"releaseWarning",e);
            put(j,"kernelReconnectRc",e.optInt("kernelReconnect"));
            if(e.optInt("kernelReconnect")!=0)put(j,"kernelReconnectWarning",true);
        }
        if(action.startsWith("RESTORE_"))put(j,"clockRestore",e);
        if(action.equals("CONTROL")){
            put(e,"sessionId",sid);put(e,"connectionId",j.opt("connectionId"));
            put(e,"audioOwned",RecordingAudio.owned());
            JSONArray a=j.optJSONArray("controls");put(e,"requestId",sid+"-"+a.length());
            appendDetail(j,"controls",e,false);
            return;
        }
        appendDetail(j,"events",e,false);
        switch(action){
            case "FAILED":
                put(j,"failure",e);
                if(!j.optBoolean("disconnected"))put(j,"status","FAILED");lastBad=sid;lastFailure=j;
                break;
            case "PCM":put(j,"pcm",e.optJSONObject("stats"));if(e.has("prefix"))put(j,"rawToJni",e.opt("prefix"));break;
            case "REQUEST":put(j,"request",e);break;
            case "NATIVE_HANDLE_CREATED":put(j,"status","NEGOTIATING");break;
            case "START_TRANSFER":put(j,"actual",e);put(j,"status","STARTING");break;
            case "FIRST_VALID_PCM":
                if(!j.optBoolean("disconnected"))put(j,"status","STREAMING");
                put(j,"firstPcm",e);break;
            case "STOP_TRANSFER":put(j,"transport",e.optJSONObject("counters"));break;
            case "CLOSE_DEVICE":
                put(j,"endedElapsedNs",now());
                if(j.optBoolean("disconnected"))put(j,"status","DISCONNECTED");
                else if(!j.has("failure")){
                    String state=e.optBoolean("cancelled")?"CANCELLED":j.has("firstPcm")?"PCM_RECEIVED":e.optBoolean("streamStarted")?"NO_PCM":"RELEASED";
                    put(j,"status",state);
                    if(state.equals("PCM_RECEIVED")&&!j.has("releaseWarning")&&!j.optBoolean("kernelReconnectWarning"))lastGood=sid;
                    if(state.equals("NO_PCM")){lastBad=sid;lastFailure=j;}
                }
                break;
        }
    }
    public void append(JSONObject root)throws JSONException{
        freeze(root,scan(true));
    }
    private synchronized void freeze(JSONObject root,JSONObject host)throws JSONException{
        host.put("connectionHistory",new JSONArray(past)).put("attachDetachEvents",new JSONArray(events));
        JSONArray active=new JSONArray(),issues=new JSONArray(),unknown=new JSONArray(),next=new JSONArray(),suspect=new JSONArray();
        for(JSONObject j:sessions.values())if(!j.has("endedElapsedNs")&&!j.optBoolean("disconnected"))active.put(j.optString("sessionId"));
        JSONArray current=host.getJSONArray("currentDevices");
        if(!"ok".equals(host.optString("enumeration")))unknown.put("L1 · Host 列表不可读");
        else if(current.length()==0){unknown.put("L1 · 当前 Host 列表为空，无法判断内核枚举与供电");next.put("连接外设后检查 Host 枚举和插拔历史");}
        else if(host.getJSONArray("recorderCandidates").length()==0)next.put("L1 · 已枚举，检查接口及端点筛选原因");
        for(int i=0;i<current.length();i++){
            JSONObject dev=current.getJSONObject(i);
            if(!dev.optBoolean("candidate"))continue;
            if(!dev.optBoolean("permission")){issues.put("L2 · "+dev.optString("vidPid")+" 尚未授权");continue;}
            JSONObject recent=null;
            for(JSONObject j:sessions.values())if(dev.optString("connectionId").equals(j.optString("connectionId"))&&!j.optString("purpose").equals("inspect"))recent=j;
            if(recent!=null&&recent.optBoolean("kernelReconnectWarning"))issues.put("USB 释放后系统重接返回非零，请单独核对系统播放");
            if(recent==null)next.put("L3 · 已授权，请运行直采测试");
            else if(recent.optString("status").equals("CANCELLED"))next.put("检测已取消，可重新开始");
            else if(recent.optString("status").equals("NO_PCM"))issues.put("L6 · 传输已启动，未收到有效 PCM");
            else if(recent.has("failure")){
                JSONObject f=recent.getJSONObject("failure");
                issues.put(dev.optString("vidPid")+" · "+f.optString("stage")+" · "+f.optString("reason",f.optString("error")));
            }else if(recent.has("pcm")){
                JSONObject p=recent.getJSONObject("pcm");
                if(p.optLong("frames")<=0)unknown.put("没有可分析的输入帧");
                else if(p.optInt("channels")==2){
                    if(p.optDouble("rmsL",0)<.0001&&p.optDouble("rmsR",0)<.0001)suspect.put("L8 · 本次连接最近采集信号过低，请检查独立输入电平");
                    else if(p.optLong("unequal")==0){
                        JSONObject prefix=recent.optJSONObject("rawToJni");
                        if(prefix!=null&&prefix.optBoolean("decodeMatches")&&prefix.optJSONObject("raw")!=null&&prefix.optJSONObject("raw").optLong("frames")>0&&prefix.optJSONObject("raw").optLong("unequal")==0)
                            suspect.put("L6 · 首 8192 帧在 USB 有效载荷中已左右相同，解码一致。请核对输入与声卡混音。");
                        else suspect.put("L8 · 本次连接最近采集左右逐样本一致，来源未知");
                    }
                }
            }
        }
        for(JSONObject j:past){
            if(j.optLong("observedMs")<3000 && !j.optBoolean("permission"))
                suspect.put("历史连接 "+j.optString("vidPid")+" 在 "+j.optLong("observedMs")+" ms 后消失，未记录授权成功。原因未知。");
        }
        JSONObject counts=new JSONObject();
        for(Map.Entry<String,HistoryCounter> entry:history.entrySet())
            counts.put(entry.getKey(),new JSONObject(entry.getValue().snapshot()));
        if(lastGood!=null&&!sessions.containsKey(lastGood))unknown.put("lastSuccessfulSessionId 已离开历史窗口");
        if(lastBad!=null&&!sessions.containsKey(lastBad))unknown.put("lastFailedSessionId 已离开历史窗口");
        JSONObject a=obj("history",counts,"pendingTakeOutputs",new JSONArray(waiting.values()),
            "historyScope","进程累计。不同窗口独立淘汰，外部引用可能失效。按 ID 去重，缺失不得推断成功或失败。",
            "currentState",obj("sessionIds",active,"screen",screen,"testing",CameraCatalog.testing.get()),
            "lastSuccessfulSessionId",lastGood,"lastFailedSessionId",lastBad,"lastFailure",lastFailure,
            "captureSessions",new JSONArray(sessions.values()),"diagnosticRuns",new JSONArray(runs),"recordingTakes",new JSONArray(takes),"monitor",new JSONArray(monitor),
            "routeEvents",new JSONArray(routeEvents),"otherAppsPlayback","unknown","systemUsbAutoRouting","unknown","focus","not_requested",
            "scope","设备名称为类别或进程内连接 ID。未连接会话的连接 ID 为空。本进程内的有限历史。PCM_RECEIVED 仅代表有数据。旧 runtime 字段是独立的最近观测，不表示当前路由。");
        JSONObject all=obj("usbHost",host,"audio",a,"summary",obj("confirmedIssues",issues,"suspectedIssues",suspect,"unknowns",unknown,
            "untestedCapabilities",new JSONArray().put("物理输入独立性需分路信号，内容同步需音画标记"),"recommendedTests",next));
        // Freeze this report. A later callback may update its own session, never this export.
        JSONObject snapshot=new JSONObject(all.toString());
        root.put("schema",3).put("report",obj("id",id(),"generatedUtcMs",System.currentTimeMillis(),"generatedElapsedNs",now()));
        for(String k:new String[]{"audio","usbHost","summary"})root.put(k,snapshot.get(k));
    }
}
