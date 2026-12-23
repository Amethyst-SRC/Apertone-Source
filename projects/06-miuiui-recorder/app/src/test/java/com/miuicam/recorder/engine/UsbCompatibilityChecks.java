package com.miuicam.recorder.engine;

import com.nbrecorder.audio.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.nio.file.*;

public final class UsbCompatibilityChecks {
    static int assertions;
    static void check(boolean condition){assertions++;if(!condition)throw new AssertionError("check "+assertions);}
    interface Test {void run()throws Exception;}
    static void fails(String expected,Test t)throws Exception{
        try{t.run();throw new AssertionError("expected "+expected);}
        catch(IOException e){check(e.getMessage().contains(expected));}
    }
    static byte[] fixture(String name)throws Exception{
        return HexFormat.of().parseHex(new String(Files.readAllBytes(Path.of(folder,name+".hex")),java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s",""));
    }
    static String folder;
    static class Query implements UsbConfiguration.Query{
        int calls;int[] replies;String invalid;
        Query(int... replies){this.replies=replies;}
        public void check()throws IOException{if(invalid!=null)throw new IOException(invalid);}
        public int read(byte[] value,int attempt,int timeout){
            UsbCompatibilityChecks.check(attempt==calls+1&&timeout==(calls==0?220:500));
            int reply=replies[calls++];value[0]=(byte)reply;
            return reply==-2?0:reply<0?-1:1;
        }
    }
    static class Endpoint implements Uac1SampleRate.Transport{
        int transfers,alt,write=3,read=3,rate=48000;
        public void selectAlt(int a){alt=a;}
        public void settle(int ms){}
        public int controlTransfer(int type,int request,int value,int index,byte[] data){
            check(alt>0&&value==256&&index==130&&data.length==3);
            transfers++;
            if(type==0x22){check(request==1&&HexFormat.of().formatHex(data).equals("80bb00"));return write;}
            check(type==0xa2&&request==0x81);
            for(int i=0;i<3;i++)data[i]=(byte)(rate>>(i*8));
            return read;
        }
    }
    static class Fake implements UsbOpenGate.Op<Object>{
        volatile int generation=1;
        volatile long remaining=1000;
        int result=1,closed;
        Object connection=new Object();
        public Object open(){if(result<0)throw new IllegalStateException();return result==0?null:connection;}
        public void dispose(Object c){check(c==connection);closed++;}
        public long remainingMs(){return remaining;}
        public String invalid(){return generation==1?null:"DETACHED";}
    }
    static void lifecycle()throws Exception{
        ArrayDeque<Runnable> work=new ArrayDeque<>();
        UsbOpenGate gate=new UsbOpenGate(work::add);
        for(int i=-1;i<=0;i++){
            Fake f=new Fake();f.result=i;
            var lease=gate.submit("a",f);work.remove().run();
            fails(i==0?"OPEN_FRAMEWORK_NULL":"OPEN_FRAMEWORK_EXCEPTION",lease::await);
        }
        Fake old=new Fake();var lease=gate.submit("a",old);
        old.generation=2;work.remove().run();fails("DETACHED",lease::await);
        Fake stale=new Fake();lease=gate.submit("a",stale);
        work.remove().run();stale.generation=2;fails("DETACHED",lease::await);check(stale.closed==1);
        CountDownLatch in=new CountDownLatch(1),finish=new CountDownLatch(1);
        Fake blocked=new Fake(){
            public Object open(){in.countDown();try{finish.await();}catch(InterruptedException e){throw new AssertionError(e);}return connection;}
        };
        lease=gate.submit("a",blocked);
        Thread worker=new Thread(work.remove());worker.start();
        try{
            check(in.await(2,TimeUnit.SECONDS));blocked.remaining=0;
            fails("OPEN_DEADLINE",lease::await);
            fails("OPEN_IN_FLIGHT",()->gate.submit("a",new Fake()));
            Fake other=new Fake();
            try(var b=gate.submit("b",other)){work.remove().run();check(b.await()==other.connection);}
        }finally{finish.countDown();worker.join(2000);}
        check(blocked.closed==1);
        Fake next=new Fake();
        try(var newer=gate.submit("a",next)){
            work.remove().run();check(newer.await()==next.connection);
            lease.close();fails("OPEN_IN_FLIGHT",()->gate.submit("a",new Fake()));
            check(next.closed==0);
        }
        check(AudioRoutePolicy.output(false,5,5,1).equals("INACTIVE"));
        check(AudioRoutePolicy.output(true,5,6,1).equals("ROUTE_MISMATCH"));
        check(AudioRoutePolicy.output(true,5,5,2).equals("ROUTE_MISMATCH"));
        check(AudioRoutePolicy.output(true,5,5,1).equals("VERIFIED"));
        check(AudioRoutePolicy.output(true,5,-1,0).equals("UNKNOWN"));
        for(int t:new int[]{8,26,27,30})check(!AudioRoutePolicy.communicationOutput(t));
        check(AudioRoutePolicy.communicationOutput(7));
        check(AudioRoutePolicy.input(22).equals("系统 USB 输入")&&AudioRoutePolicy.input(15).equals("内置麦克风"));
    }
    public static void main(String[] args)throws Exception{
        folder=args[0];byte[] raw=fixture("t3-otg");
        check(raw.length==329);
        for(Query q:new Query[]{new Query(1),new Query(-1,1),new Query(-2,1)}){
            UsbConfiguration c=new UsbConfiguration(raw);
            check(c.resolve(q)==1&&c.active==1&&c.candidate==null&&q.calls==q.replies.length);
        }
        fails("UNCONFIGURED",()->new UsbConfiguration(raw).resolve(new Query(0)));
        fails("CONFIGURATION_CONFLICT",()->new UsbConfiguration(raw).resolve(new Query(2)));
        fails("DESCRIPTOR_PARSE_FAILED",()->new UsbConfiguration(Arrays.copyOf(raw,328)));
        fails("GET_ACTIVE_CONFIGURATION_FAILED",()->new UsbConfiguration(fixture("e2x2")).resolve(new Query(-1,-1)));
        check(new UsbConfiguration(fixture("e2x2")).resolve(new Query(1))==1);
        check(new UsbConfiguration(fixture("vincent")).resolve(new Query(1))==1);
        for(String error:List.of("CANCELLED","PERMISSION_MISSING","DETACHED")){
            Query q=new Query(-1);q.invalid=error;
            fails(error,()->new UsbConfiguration(raw).resolve(q));check(q.calls==0);
        }
        for(String stage:List.of("CLAIM_INTERFACE_FAILED","SET_ALT_FAILED","RATE_NEGOTIATION_FAILED","FIRST_PCM_TIMEOUT","success")){
            UsbConfiguration c=new UsbConfiguration(raw);
            check(c.resolve(new Query(-1,-1))==1&&c.candidate==1&&c.active==null);
            c.received(192,0,4);c.received(191,47,4);check(c.state.equals("CANDIDATE_UNVERIFIED"));
            if(!stage.equals("success"))c.reject(stage);
            c.received(188,47,4);
            check(c.state.equals(stage.equals("success")?"CANDIDATE_STREAM_VERIFIED":"FAILED")&&c.active==null);
        }
        var modes=UacDescriptors.parse(raw,1).modes;
        check(modes.size()==2);
        for(var m:modes){
            check(m.iface==2&&m.alt>=1&&m.alt<=2&&m.endpoint==130&&m.version==1&&m.channels==2);
            check(m.subslot==m.alt+1&&m.bits==m.subslot*8&&m.packetBytes==98*m.subslot&&m.rates.equals(List.of(48000)));
            m.limitBandwidth(1000);check(m.maxTransportRate==49000);
            m.interval=4;m.limitBandwidth(8000);check(m.maxTransportRate==49000);
            Endpoint e=new Endpoint();m.rateControl=false;
            Uac1SampleRate.configure(m,48000,e);check(e.alt==m.alt&&e.transfers==0);
            m.rateControl=true;Uac1SampleRate.configure(m,48000,e);check(e.transfers==2);
            e.rate=44100;fails("冲突",()->Uac1SampleRate.configure(m,48000,e));
            e.read=e.write=-1;fails("未获确认",()->Uac1SampleRate.configure(m,48000,e));
            m.rates.add(44100);Uac1SampleRate.configure(m,48000,new Endpoint());
            m.rates.clear();m.rateMin=44100;m.rateMax=48000;Uac1SampleRate.configure(m,48000,new Endpoint());
        }
        lifecycle();
        System.out.println("USB compatibility PASS "+assertions);
    }
}
