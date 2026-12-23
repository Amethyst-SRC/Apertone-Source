package com.nbrecorder.audio;

import android.hardware.usb.*;
import android.os.SystemClock;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Owns the Java connection as long as native code owns a duplicate of its authorized fd. */
public final class UsbSession implements AutoCloseable {
    // Some kernels refuse class GET requests while snd-usb-audio owns the interface.
    // Retain only the last verified clock, never a device connection or native handle.
    /** Optional instrumentation. No callbacks for steady-state PCM reads. */
    public interface Observer {
        String connection(UsbDevice device);
        boolean active(String sessionId,UsbDevice device);
        String begin(UsbDevice device, String purpose);
        void event(String session,String event,Object... properties);
    }
    public static volatile Observer observer;
    public String sessionId;
    private boolean diagnostic,firstPcm,started;
    public boolean cancelled;
    private int restoreRate,restoreClock;
    private boolean rateChanged;
    private String stage="OPEN_DEVICE";
    private void note(String name,Object... values) {
        if(observer!=null && sessionId!=null)try{observer.event(sessionId,name,values);}catch(RuntimeException ignored){}
    }
    private static volatile ClockReading lastCaptureClock;
    private static final class ClockReading {
        final String device;
        final long when = SystemClock.elapsedRealtime();
        final UacDescriptors.Mode mode;
        ClockReading(UsbDevice device, UacDescriptors.Mode mode) {
            this.device = key(device);
            this.mode = mode;
        }
        private static String key(UsbDevice d) {
            return (observer==null?"":observer.connection(d)) + "/" + d.getDeviceName() + "/" + d.getVendorId() + "/" + d.getProductId();
        }
        boolean matches(UsbDevice d, UacDescriptors.Mode m) {
            return key(d).equals(device) && SystemClock.elapsedRealtime() - when < 120_000
                    && mode.config == m.config && mode.controlInterface == m.controlInterface
                    && mode.clockEntity == m.clockEntity;
        }
    }
    private UsbDeviceConnection connection;
    private long startupDeadlineMs;
    public int sampleRate;
    public long handle;
    public UacDescriptors descriptors;
    public UacDescriptors.Mode mode;
    public List<Integer> ownedAudioInterfaces=Collections.emptyList();
    public String sampleRateEvidence="not_started",sampleRateDiagnostics="";
    public static List<UsbDevice> devices(UsbManager manager) {
        List<UsbDevice> list=new ArrayList<>();
        for(UsbDevice d:manager.getDeviceList().values()) if(candidate(d)) list.add(d);
        Collections.sort(list, (left, right) -> left.getDeviceName().compareTo(right.getDeviceName()));
        return list;
    }
    public static boolean candidate(UsbDevice d){
        for(int i=0;i<d.getInterfaceCount();i++) {
            UsbInterface f=d.getInterface(i);
            if(f.getInterfaceClass()!=1||f.getInterfaceSubclass()!=2||(f.getInterfaceProtocol()!=0&&f.getInterfaceProtocol()!=0x20))continue;
            boolean input=false;for(int e=0;e<f.getEndpointCount();e++){UsbEndpoint endpoint=f.getEndpoint(e);if(endpoint.getDirection()==UsbConstants.USB_DIR_IN&&endpoint.getType()==UsbConstants.USB_ENDPOINT_XFER_ISOC&&((endpoint.getAttributes()>>4)&1)==0)input=true;}
            if(input)return true;
        }
        return false;
    }
    public String productName;
    private String readProduct(UsbDevice device,byte[] raw){
        String name;
        try {name=device.getProductName();}catch(RuntimeException unavailable){name=null;}
        if(!UsbProduct.suspect(name) || raw==null || raw.length<18 || (raw[0]&255)<18 || raw[1]!=1
                || raw[15]==0 || startupDeadlineMs-SystemClock.elapsedRealtime()<160)return name;
        try {
            byte[] desc=new byte[255];
            int n=connection.controlTransfer(0x80,6,0x0300,0,desc,desc.length,60);
            if(UsbProduct.length(desc,n)<4)return name;
            int language=(desc[2]&255)|((desc[3]&255)<<8);
            n=connection.controlTransfer(0x80,6,0x0300|(raw[15]&255),language,desc,desc.length,60);
            String decoded=UsbProduct.decode(desc,n);
            if(decoded!=null){
                android.util.Log.i("MCAM_USB","Using validated USB product descriptor");
                return decoded;
            }
        }catch(RuntimeException ignored){ /* Optional metadata only. */ }
        return name;
    }

    public interface Stop { boolean requested(); }
    private Stop stop=()->false;
    private static final UsbOpenGate GATE=new UsbOpenGate(new ThreadPoolExecutor(0,2,15,TimeUnit.SECONDS,
        new SynchronousQueue<>(),r->new Thread(r,"RecorderUsbOpen"),new ThreadPoolExecutor.AbortPolicy()));
    public static void afterRelease(UsbDevice device, Runnable callback) {
        GATE.afterRelease(device.getDeviceName(), callback);
    }

    private UsbOpenGate.Lease<UsbDeviceConnection> lease;
    private UsbDevice device;
    private UsbManager manager;
    private UsbConfiguration config;
    private int attempt=1;
    private String inactive(String sid){
        if(observer!=null&&!observer.active(sid,device))return "DETACHED";
        if(stop.requested()||Thread.currentThread().isInterrupted())return "CANCELLED";
        return null;
    }
    private void permission()throws IOException{
        if(!manager.hasPermission(device))throw new IOException("PERMISSION_MISSING");
    }
    private void configuration(){
        if(config!=null)note("CONFIGURATION","state",config.state,"configurationCount",config.values.size(),
            "availableConfigurationValues",new org.json.JSONArray(config.values),
            "activeConfigurationValue",config.active,"activeConfigurationSource",config.active==null?null:"GET_CONFIGURATION",
            "candidateConfigurationValue",config.candidate,"candidateReason",config.candidate==null?null:config.reason,
            "candidateVerification",config.candidate==null?null:config.state,"reason",config.reason,
            "descriptorSource","UsbDeviceConnection.getRawDescriptors","descriptorAge","this_open");
    }
    private void connect(UsbManager manager, UsbDevice device, long deadlineMs,String purpose) throws IOException {
        this.manager=manager;this.device=device;
        startupDeadlineMs=deadlineMs;
        final Observer journal=observer;
        final String sid=sessionId=journal==null?null:journal.begin(device,purpose);
        final long queued=SystemClock.elapsedRealtimeNanos();
        note("OPEN_DEVICE_REQUESTED","owner",sid,"deadlineMs",deadlineMs);
        note("OPEN_QUEUE_ENTER","gate",GATE.state(device.getDeviceName()));
        UsbOpenGate.Lease<UsbDeviceConnection> pending=GATE.submit(device.getDeviceName(),new UsbOpenGate.Op<UsbDeviceConnection>(){
            private void trace(String event,Object... args){
                if(journal!=null)try{journal.event(sid,event,args);}catch(RuntimeException ignored){}
            }
            public String invalid(){return inactive(sid);}
            public long remainingMs(){return deadlineMs-SystemClock.elapsedRealtime();}
            public void dispose(UsbDeviceConnection late){
                late.close();trace("LATE_CONNECTION_CLOSED","owner",sid);
            }
            public UsbDeviceConnection open()throws IOException{
                trace("OPEN_QUEUE_EXIT","queuedNs",SystemClock.elapsedRealtimeNanos()-queued);
                UsbDevice current;
                try{current=manager.getDeviceList().get(device.getDeviceName());}
                catch(RuntimeException e){throw new IOException("HOST_QUERY_FAILED",e);}
                if(current==null||current.getVendorId()!=device.getVendorId()||current.getProductId()!=device.getProductId())
                    throw new IOException("HOST_NOT_VISIBLE");
                boolean granted=manager.hasPermission(device);
                trace("PERMISSION_CHECKED","granted",granted);
                if(!granted)throw new IOException("PERMISSION_MISSING");
                String why=invalid();
                if(why!=null||remainingMs()<=0)throw new IOException(why==null?"OPEN_DEADLINE":why);
                trace("FRAMEWORK_OPEN_BEGIN");
                long start=SystemClock.elapsedRealtimeNanos();
                UsbDeviceConnection c;
                try{c=manager.openDevice(device);}
                catch(RuntimeException e){
                    trace("FRAMEWORK_OPEN_END","result","exception","exception",e.getClass().getSimpleName(),"elapsedNs",SystemClock.elapsedRealtimeNanos()-start);
                    throw new IOException(e instanceof SecurityException?"PERMISSION_MISSING":"OPEN_FRAMEWORK_EXCEPTION",e);
                }
                trace("FRAMEWORK_OPEN_END","result",c==null?"null":"success","elapsedNs",SystemClock.elapsedRealtimeNanos()-start);
                return c;
            }
        });
        try { connection=pending.await(); }
        finally { note("OPEN_GATE","state",GATE.state(device.getDeviceName())); }
        lease=pending;
        note("FD_GET_BEGIN");
        int fd=connection.getFileDescriptor();
        note("FD_GET_END","valid",fd>=0);
        if(fd<0)throw new IOException("FD_INVALID");
        note("OPEN_DEVICE_SUCCESS","fdValid",true,"elapsedNs",SystemClock.elapsedRealtimeNanos()-queued);
        checkDeadline();
        stage="DESCRIPTOR_READ_FAILED";
        byte[] raw=connection.getRawDescriptors();
        if(raw==null||raw.length==0)throw new IOException(stage);
        note("DESCRIPTOR","raw",raw);
        stage="DESCRIPTOR_PARSE_FAILED";
        config=new UsbConfiguration(raw);
        stage="GET_ACTIVE_CONFIGURATION_FAILED";
        int selected;
        try{
            selected=config.resolve(new UsbConfiguration.Query(){
                public void check()throws IOException{checkDeadline();permission();}
                public int read(byte[] value,int index,int timeout){
                    attempt=index;
                    return transfer(0x80,8,0,0,value,1,timeout);
                }
            });
        }finally{attempt=1;configuration();}
        stage="DESCRIPTOR_PARSE_FAILED";
        descriptors=UacDescriptors.parse(raw,selected);
        if(config.candidate!=null&&(descriptors.modes.isEmpty()||device.getConfigurationCount()!=1||
            device.getConfiguration(0).getId()!=selected))
            throw new IOException("CONFIGURATION_CANDIDATE_REJECTED");
        productName=readProduct(device,raw);
        stage="NATIVE_INIT_FAILED";
        note("NATIVE_INIT_BEGIN");
        int ticks=NativeUsb.busTicks(fd);
        note("NATIVE_INIT_END","speedSource","USBDEVFS_GET_SPEED","speed",ticks==8000?"HIGH":ticks==1000?"FULL":null);
        for(UacDescriptors.Mode m:descriptors.modes)m.limitBandwidth(ticks);
        note("DESCRIPTOR_PARSED","captureModes",descriptors.modes.size(),"ticksPerSecond",ticks);
        checkDeadline();
    }

    public static void forgetClock(UsbDevice device) {
        ClockReading cached = lastCaptureClock;
        if (cached != null) lastCaptureClock = null;
    }

    /** Settings probe. No SET requests, alternate setting changes, driver detachment or URBs. */
    public static List<UacDescriptors.Mode> inspect(UsbManager manager, UsbDevice device) throws IOException {
        return inspect(manager,device,null);
    }
    public static List<UacDescriptors.Mode> inspect(UsbManager manager,UsbDevice device,StringBuilder name) throws IOException {
        return inspect(manager,device,name,()->false);
    }
    public static List<UacDescriptors.Mode> inspect(UsbManager manager,UsbDevice device,StringBuilder name,Stop stop) throws IOException {
        try (UsbSession probe = new UsbSession()) {
            probe.stop=stop;
            try{probe.connect(manager, device, SystemClock.elapsedRealtime() + 1500,"inspect");}
            catch(IOException|RuntimeException|LinkageError e){
                if(Thread.currentThread().isInterrupted()||stop.requested())probe.cancelled=true;
                else probe.failed(e);
                throw e;
            }
            if(name!=null && probe.productName!=null)name.append(probe.productName);
            Map<Integer, UacDescriptors.Mode> clocks = new HashMap<>();
            for (UacDescriptors.Mode m : probe.descriptors.modes) {
                if (m.version == 1) continue;
                int id = (m.controlInterface << 8) | m.clockEntity;
                UacDescriptors.Mode source = clocks.get(id);
                if(Thread.currentThread().isInterrupted()){probe.cancelled=true;throw new IOException("USB 查询取消");}
                if (source == null) {
                    clocks.put(id, m);
                    try {
                        probe.populateRates(m);
                        continue;
                    } catch (IOException unavailable) {
                        ClockReading cached = lastCaptureClock;
                        probe.note("CLOCK_UNAVAILABLE","clock",m.clockEntity,"reason",unavailable.getMessage());
                        if (cached == null || !cached.matches(device, m)) continue;
                        source = cached.mode;
                        m.cachedClock = true;
                    }
                }
                m.rates.addAll(source.rates);
                m.ranges.addAll(source.ranges);
                m.currentRateOnly = source.currentRateOnly;
                m.cachedClock |= source.cachedClock;
            }
            probe.checkDeadline();
            return probe.descriptors.modes;
        }
    }

    public static UsbSession open(UsbManager manager, UsbDevice device, int requestedRate,
                                  int requestedChannels, int requestedBits, long deadlineMs) throws IOException {
        return open(manager,device,requestedRate,requestedChannels,requestedBits,deadlineMs,null);
    }

    /** Active test only. Retry unknown clocks under the same ownership as recording. */
    public static void probe(UsbManager manager,UsbDevice device,UacDescriptors.Mode wanted) throws IOException {
        probe(manager,device,wanted,()->false);
    }
    public static void probe(UsbManager manager,UsbDevice device,UacDescriptors.Mode wanted,Stop stop)throws IOException{
        try(UsbSession s=new UsbSession()){
            s.stop=stop;
            try{
                s.connect(manager,device,SystemClock.elapsedRealtime()+1800,"clockProbe");
                for(UacDescriptors.Mode m:s.descriptors.modes)if(m.key().equals(wanted.key())){
                    s.mode=m; s.claim(m); s.populateRates(m);
                    wanted.rates.clear(); wanted.ranges.clear(); wanted.cachedClock=false;
                    wanted.rates.addAll(m.rates);wanted.ranges.addAll(m.ranges);wanted.currentRateOnly=m.currentRateOnly;
                    return;
                }
                throw new IOException("设备配置或 Alt 已变更");
            }catch(IOException|RuntimeException|LinkageError e){s.failed(e);throw e;}
        }
    }
    private void claim(UacDescriptors.Mode m)throws IOException{
        checkDeadline();permission();
        stage="CLAIM_INTERFACE_FAILED";
        note("CLAIM_INTERFACE","ac",m.controlInterface,"as",m.iface,"alt",m.alt,"endpoint",m.endpoint,"key",m.key());
        long start=SystemClock.elapsedRealtimeNanos();
        note("NATIVE_WRAP_BEGIN","force",false,"allowSndUsbAudioTakeover",config.candidate==null);
        // Endpoint-only UAC1 does not need a control interface in the candidate path.
        int ac=config.candidate!=null&&m.version==1?-1:m.controlInterface;
        handle=NativeUsb.open(connection.getFileDescriptor(),m.iface,ac,config.candidate==null);
        note("NATIVE_WRAP_END","success",handle!=0,"sndUsbAudioDetached",NativeUsb.detached(handle));
        if(handle==0)throw new IOException("Native USB handle unavailable");
        ownedAudioInterfaces=new ArrayList<>();
        if(ac>=0)ownedAudioInterfaces.add(ac);
        if(!ownedAudioInterfaces.contains(m.iface))ownedAudioInterfaces.add(m.iface);
        note("NATIVE_HANDLE_CREATED","owned",new org.json.JSONArray(ownedAudioInterfaces),"alt",0,"elapsedNs",SystemClock.elapsedRealtimeNanos()-start);
        stage="RATE_NEGOTIATION_FAILED";checkDeadline();
    }
    private boolean reported;
    private void failed(Throwable e){
        if(reported)return;
        reported=true;
        String why=String.valueOf(e.getMessage());
        if(why.equals("CANCELLED")||Thread.currentThread().isInterrupted()){cancelled=true;return;}
        if(why.equals("DETACHED")||why.equals("UNCONFIGURED")||why.equals("CONFIGURATION_CANDIDATE_REJECTED"))stage=why;
        if(why.startsWith("SET_ALT_FAILED"))stage="SET_ALT_FAILED";
        if(why.startsWith("dup fd"))stage="NATIVE_INIT_FAILED";
        if(why.startsWith("CLAIM_INTERFACE")||why.startsWith("dup fd")||why.startsWith("SET_ALT_FAILED zero"))
            note("NATIVE_WRAP_END","success",false,"error",why);
        if(stage.equals("NATIVE_INIT_FAILED")&&!why.startsWith("dup fd"))note("NATIVE_INIT_END","success",false);
        if(config!=null&&config.candidate!=null&&!firstPcm){config.reject(stage);configuration();}
        note("FAILED","stage",stage,"reason",why,"error",e.toString());
    }
    public static UsbSession open(UsbManager manager, UsbDevice device, int requestedRate,
            int requestedChannels, int requestedBits,long deadlineMs,UacDescriptors.Mode exact)throws IOException {
        return open(manager,device,requestedRate,requestedChannels,requestedBits,deadlineMs,exact,()->false);
    }
    public static UsbSession open(UsbManager manager, UsbDevice device,int requestedRate,int requestedChannels,
            int requestedBits,long deadlineMs,UacDescriptors.Mode exact,Stop stop)throws IOException {
        UsbSession session = new UsbSession();
        session.stop=stop;
        try {
            session.diagnostic=exact!=null;
            session.connect(manager, device, deadlineMs,exact==null?"capture":"diagnostic");
            session.stage="FORMAT";
            session.note("REQUEST","rate",requestedRate,"bits",requestedBits,"channels",requestedChannels);
            List<UacDescriptors.Mode> choices = new ArrayList<>();
            for (UacDescriptors.Mode mode : session.descriptors.modes) {
                // UAC2 frequency limits are available after opening its clock interface.
                if ((exact==null||exact.key().equals(mode.key())) && mode.matches(requestedBits, requestedChannels, mode.version == 1 ? requestedRate : 0)
                        && requestedRate <= mode.maxTransportRate) {
                    choices.add(mode);
                }
            }
            UsbSelection.order(choices);
            IOException last = null;
            for (UacDescriptors.Mode choice : choices) {
                session.checkDeadline();
                try {
                    session.mode = choice;
                    session.claim(choice);
                    try {
                        session.populateRates(choice);
                    } catch (IOException unavailable) {
                        // No rate change or transfer yet. Release this candidate before retry.
                        session.release();
                        throw unavailable;
                    }
                    int rate = UsbSelection.rate(choice, requestedRate, 0);
                    session.note("MODE_SELECTED","key",choice.key(),"requested",requestedRate,"selected",rate);
                    if (rate < 8000 || rate > 192000 || !choice.accepts(rate)) {
                        // No URBs exist yet. Release this mode before trying another.
                        session.release();
                        session.handle = 0;
                        continue;
                    }
                    session.start(rate);
                    session.sampleRate = rate;
                    if (choice.version == 2 && (observer==null || observer.active(session.sessionId,device))) lastCaptureClock = new ClockReading(device, choice);
                    return session;
                } catch (IOException rejected) {
                    last = rejected;
                    session.note("MODE_REJECTED","reason",rejected.toString());
                    if (session.handle != 0||session.config.candidate!=null) throw rejected; // Release before touching another interface.
                }
            }
            if(last!=null)throw last;
            throw new IOException("No compatible USB PCM mode");
        } catch (IOException | RuntimeException | LinkageError e) {
            session.failed(e);session.close();
            throw e;
        }
    }

    private void checkDeadline() throws IOException {
        String why=inactive(sessionId);
        if(why!=null)throw new IOException(why);
        if(SystemClock.elapsedRealtime()>=startupDeadlineMs)throw new IOException("START_DEADLINE");
    }

    private int transfer(int type, int request, int value, int index, byte[] data, int length, int ignored) {
        long left = startupDeadlineMs - SystemClock.elapsedRealtime();
        if (left <= 0 || inactive(sessionId)!=null){
            if(Thread.currentThread().isInterrupted()&&!started)cancelled=true;
            note("CONTROL_SKIPPED","requestType",type,"request",request,"reason",left<=0?"deadline":"cancelled");
            return -1;
        }
        int timeout=(int)Math.min(left,type==0x80&&request==8?ignored:220);
        long t=SystemClock.elapsedRealtimeNanos();
        int rc=connection.controlTransfer(type,request,value,index,data,length,timeout);
        if (diagnostic && restoreRate > 0 && (type==0x21 || type==0x22) && request==1
                && value==0x0100 && rc==length && (length==3 || length==4)) {
            int sent=(data[0]&255)|((data[1]&255)<<8)|((data[2]&255)<<16);
            rateChanged = sent != restoreRate;
        }
        note("CONTROL","bmRequestType",type,"bRequest",request,"wValue",value,"wIndex",index,"wLength",length,
             "timeoutMs",timeout,"rc",rc,"attemptIndex",attempt,"stage",stage,"source","UsbSession","api","UsbDeviceConnection.controlTransfer",
             "errorDomain","AndroidJava","errorCode",rc<0?rc:null,"errorConfidence",rc<0?"API_FAILURE_UNKNOWN":rc==length?"OK":"LENGTH_MISMATCH","elapsedNs",SystemClock.elapsedRealtimeNanos()-t,
             (type&128)==0?"sent":"response",Arrays.copyOf(data,(type&128)==0?length:Math.max(0,rc)));
        return rc;
    }

    /** Prefix hash is compared in memory only. No audio is exported. */
    public double[] rawPrefix(){return diagnostic&&handle!=0?NativeUsb.prefix(handle):null;}

    public int read(byte[] data, long[] timing) throws IOException {
        try{
            int n=NativeUsb.read(handle,data,timing);
            if(!firstPcm&&n>0&&timing[2]>0){
                String why=inactive(sessionId);
                if(why!=null)throw new IOException(why);
                int frame=mode.channels*mode.subslot;
                if(n%frame!=0||timing[2]>n/frame)throw new IOException("INVALID_PCM");
                firstPcm=true;
                if(config.candidate!=null){config.received(n,(int)timing[2],frame);configuration();}
                note("FIRST_VALID_PCM","frame",timing[0],"arrivalNs",timing[1],"validFrames",timing[2]);
            }
            return n;
        }catch(IOException ex){failed(ex);throw ex;}
    }

    private int control(int type,int request,int selector,int entity,byte[] b) {
        return transfer(type,request,selector<<8,(entity<<8)|mode.controlInterface,b,b.length,1000);
    }
    private int clock(UacDescriptors.Mode m,int id,Set<Integer> seen) throws IOException {
        if(id==0 || !seen.add(id)) throw new IOException("UAC2 时钟拓扑无效");
        UacDescriptors.Entity e=descriptors.entity(m.controlInterface,id);
        if(e==null) throw new IOException("缺少 UAC2 时钟实体 "+id);
        note("CLOCK","id",id,"kind",e.kind,"controls",e.controls);
        if(e.kind==0x0a) return id;
        if(e.kind==0x0b) {
            byte[] pin=new byte[1]; int n=transfer(0xa1,1,0x0100,(id<<8)|m.controlInterface,pin,1,1000);
            int selected=pin[0]&255;
            if(n!=1 || selected<1 || selected>e.sources.length) throw new IOException("无法确认设备当前的 UAC2 时钟选择");
            return clock(m,e.sources[selected-1],seen);
        }
        throw new IOException("此设备使用时钟倍频器，当前版本未支持该时钟拓扑");
    }
    private static int le32(byte[] b,int p) { return (b[p]&255)|(b[p+1]&255)<<8|(b[p+2]&255)<<16|(b[p+3]&255)<<24; }
    private static void put32(byte[] b,int value) { for(int i=0;i<b.length;i++) b[i]=(byte)(value>>(8*i)); }
    public void populateRates(UacDescriptors.Mode m) throws IOException {
        if(m.version==1) {
            if(m.rates.isEmpty() && m.rateMin==0) throw new IOException("UAC1 未提供采样率信息");
            return;
        }
        int clock=clock(m,m.clockEntity,new HashSet<>());
        byte[] count=new byte[2];
        int idx=(clock<<8)|m.controlInterface;
        int n=transfer(0xa1,2,0x0100,idx,count,2,1000);
        m.rates.clear();
        m.ranges.clear();
        m.currentRateOnly = false;
        if(n==2) {
            int ranges=(count[0]&255)|(count[1]&255)<<8;
            if(ranges<1||ranges>64) ranges=0;
            byte[] data=new byte[2+12*ranges];
            n=ranges==0?-1:transfer(0xa1,2,0x0100,idx,data,data.length,1000);
            if(n==data.length) for(int i=0;i<ranges;i++) {
                int lo=le32(data,2+i*12), hi=le32(data,6+i*12), step=le32(data,10+i*12);
                if(lo<=0||hi<lo||step<0) continue;
                if(lo==hi) {
                    if(!m.rates.contains(lo)) m.rates.add(lo);
                } else m.ranges.add(new UacDescriptors.RateRange(lo,hi,step));
            }
        }
        if(m.rates.isEmpty() && m.ranges.isEmpty()) {
            byte[] current=new byte[4];
            if(transfer(0xa1,1,0x0100,idx,current,4,1000)!=4||le32(current,0)<=0) throw new IOException("无法查询 UAC2 采样率");
            m.rates.add(le32(current,0));
            m.currentRateOnly=true;
        }
        UacDescriptors.Entity source = descriptors.entity(m.controlInterface, clock);
        if ((source.controls & 3) == 1 && !m.currentRateOnly) {
            byte[] cur = new byte[4];
            int hz = transfer(0xa1,1,0x0100,idx,cur,4,220)==4 ? le32(cur,0) : -1;
            int actual = UsbSelection.rate(m,0,hz);
            if (hz <= 0 || actual == 0) {
                m.rates.clear();
                m.ranges.clear();
                throw new IOException("只读时钟当前频率不可核实或超出带宽");
            }
            m.rates.clear(); m.ranges.clear(); m.rates.add(actual);
            m.currentRateOnly = true;
            note("CLOCK_CURRENT","rate",actual,"key",m.key());
        }
        Collections.sort(m.rates);
    }
    private void start(int rate) throws IOException {
        checkDeadline();
        if(!mode.accepts(rate)) throw new IOException("设备不支持所选采样率，请重新选择档位");
        stage="RATE_NEGOTIATION_FAILED";
        if(mode.version==1) {
            try {
                Uac1SampleRate.Report report=Uac1SampleRate.configure(mode,rate,new Uac1SampleRate.Transport() {
                    public void selectAlt(int alt) throws IOException {
                        stage="SET_ALT_FAILED";checkDeadline();NativeUsb.selectAlt(handle,alt);
                        stage="RATE_NEGOTIATION_FAILED";
                        note("SET_ALTERNATE_SETTING","alt",alt);
                        if(diagnostic&&mode.rateControl){
                            byte[] cur=new byte[3];
                            if(transfer(0xa2,0x81,0x0100,mode.endpoint,cur,3,1000)==3)restoreRate=(cur[0]&255)|((cur[1]&255)<<8)|((cur[2]&255)<<16);
                        } }
                    public int controlTransfer(int type,int request,int value,int index,byte[] data) {
                        return transfer(type,request,value,index,data,data.length,1000);
                    }
                    public void settle(int millis) throws IOException {
                        try { Thread.sleep(millis); } catch(InterruptedException e) { Thread.currentThread().interrupt();throw new IOException("USB 采样率协商已中断",e); }
                    }
                });
                sampleRateEvidence=report.evidence;sampleRateDiagnostics=report.toString();
            } catch(IOException e) { sampleRateEvidence="failed";sampleRateDiagnostics=e.getMessage();throw e; }
        } else {
            int clock=clock(mode,mode.clockEntity,new HashSet<>());
            UacDescriptors.Entity e=descriptors.entity(mode.controlInterface,clock);
            byte[] data=new byte[4];
            if(diagnostic&&(e.controls&3)==3 && control(0xa1,1,1,clock,data)==4){restoreRate=le32(data,0);restoreClock=clock;}
            put32(data,rate);
            if((e.controls&3)==3 && control(0x21,1,1,clock,data)!=4) throw new IOException("UAC2 采样率设置失败");
            if(control(0xa1,1,1,clock,data)!=4||le32(data,0)!=rate) throw new IOException("UAC2 采样率回读不一致，设备可能使用固定时钟");
            if(diagnostic&&(e.controls&4)!=0){
                byte[] valid=new byte[1];
                if(control(0xa1,1,2,clock,valid)==1)note("CLOCK_VALIDITY","valid",valid[0]!=0);
            }
            sampleRateEvidence="get_cur";sampleRateDiagnostics="UAC2 clock="+clock+" rate="+rate;
        }
        checkDeadline();
        stage="ISO_SUBMIT_FAILED";
        if(diagnostic)NativeUsb.watchPrefix(handle,mode.channels,mode.subslot,mode.bits);
        NativeUsb.start(handle,mode.alt,mode.endpoint,mode.packetBytes,mode.interval,rate,mode.channels*mode.subslot);
        started=true;stage="STREAMING";
        note("START_TRANSFER","alt",mode.alt,"rate",rate,"channels",mode.channels,"bits",mode.bits,
            "frameBytes",mode.channels*mode.subslot,"evidence",sampleRateEvidence,"clock",sampleRateDiagnostics);
    }
    /** Read counters while the calling capture worker still owns this session. */
    public long[] stats() { return NativeUsb.stats(handle); }

    private void release(){
        int[] rc=NativeUsb.release(handle);
        handle=0;
        ownedAudioInterfaces=Collections.emptyList();
        if(rc!=null)note("RELEASE_INTERFACE","altZero",rc[0],"as",rc[1],"ac",rc[2],"kernelReconnect",rc[3],
                "cancelRequested",rc[4],"unreapedAtClose",rc[5]);
    }
    private boolean sameConnection() {
        if (observer == null || !observer.active(sessionId,device)) return false;
        UsbDevice now = manager.getDeviceList().get(device.getDeviceName());
        return now != null && now.getDeviceId()==device.getDeviceId()
                && now.getVendorId()==device.getVendorId() && now.getProductId()==device.getProductId();
    }

    private void restoreDiagnosticClock() {
        try {
            if (!rateChanged || !UsbSelection.restore(diagnostic,rateChanged,sameConnection(),
                    manager.hasPermission(device),restoreRate,mode)) {
                note("RESTORE_RATE","result","skipped","changed",rateChanged);
                return;
            }
            // Cancellation ends acquisition. Only the original FD is eligible for one bounded cleanup.
            boolean v1 = mode.version == 1;
            byte[] data = new byte[v1?3:4];
            int index = v1 ? mode.endpoint : (restoreClock<<8)|mode.controlInterface;
            int readType = v1 ? 0xa2 : 0xa1, readRequest = v1 ? 0x81 : 1;
            put32(data,restoreRate);
            if (!observer.active(sessionId,device)) { note("RESTORE_RATE","result","detached"); return; }
            int rc=connection.controlTransfer(v1?0x22:0x21,1,0x0100,index,data,data.length,180);
            boolean verified=false;
            if (rc==data.length && sameConnection() && manager.hasPermission(device)) {
                Arrays.fill(data,(byte)0);
                int count=connection.controlTransfer(readType,readRequest,0x0100,index,data,data.length,120);
                verified=count==data.length && (v1 ? (data[0]&255)|((data[1]&255)<<8)|((data[2]&255)<<16)
                        : le32(data,0))==restoreRate;
            }
            note("RESTORE_RATE","rate",restoreRate,"ack",rc==data.length,"result",verified?"verified":"unconfirmed");
        } catch (RuntimeException ex) { note("RESTORE_FAILED","error",ex.getClass().getSimpleName()); }
    }

    @Override public void close() {
        try {
            if (started && !firstPcm && !cancelled && !reported) {
                stage = "FIRST_PCM_TIMEOUT";
                failed(new IOException(stage));
            }
            if (handle != 0 && (started || restoreRate > 0)) {
                NativeUsb.stop(handle);
                note("STOP_TRANSFER","counters",stats(),"frameBytes",mode.channels*mode.subslot);
                if (diagnostic) restoreDiagnosticClock();
            } else if (diagnostic) note("RESTORE_RATE","result","skipped");
        } finally {
            try {
                try {
                    if (connection != null) connection.close();
                } finally {
                    connection = null;
                    if (handle != 0) release();
                }
            } finally {
                note("CLOSE_DEVICE","cancelled",cancelled,"streamStarted",started,"validPcm",firstPcm);
                if (lease != null) { lease.close(); lease = null; }
                sessionId = null;
            }
        }
    }
}
