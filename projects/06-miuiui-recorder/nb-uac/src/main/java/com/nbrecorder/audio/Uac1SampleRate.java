package com.nbrecorder.audio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** UAC1 endpoint negotiation. Fixed-rate descriptors do not require a working GET_CUR. */
public final class Uac1SampleRate {
    private Uac1SampleRate() {}

    public interface Transport {
        void selectAlt(int alt) throws IOException;
        int controlTransfer(int type,int request,int value,int index,byte[] data);
        void settle(int millis) throws IOException;
    }

    public static final class Report {
        public int requestedRate,readbackRate=-1,setResult=-1,readResult=-1;
        public boolean fixedDescriptor;
        public String evidence="",note="";
        public final List<String> events=new ArrayList<>();
        @Override public String toString() { return String.join("; ",events)+(note.isEmpty()?"":"; "+note); }
    }

    private static boolean fixedAt(UacDescriptors.Mode mode,int rate) {
        boolean found=false;
        for(int candidate:mode.rates) { if(candidate!=rate)return false;found=true; }
        if(mode.rateMin!=0||mode.rateMax!=0) {
            if(mode.rateMin!=rate||mode.rateMax!=rate)return false;
            found=true;
        }
        return found;
    }

    private static int set(Transport usb,UacDescriptors.Mode mode,int rate,Report report) {
        byte[] data={(byte)rate,(byte)(rate>>8),(byte)(rate>>16)};
        report.setResult=usb.controlTransfer(0x22,0x01,0x0100,mode.endpoint,data);
        report.events.add("SET_CUR ep="+mode.endpoint+" rate="+rate+" rc="+report.setResult);
        return report.setResult;
    }

    private static int read(Transport usb,UacDescriptors.Mode mode,Report report) {
        // Separate zeroed input buffer: never mistake the SET payload or a short read for a reply.
        byte[] data=new byte[3];
        report.readResult=usb.controlTransfer(0xa2,0x81,0x0100,mode.endpoint,data);
        report.readbackRate=report.readResult==3?(data[0]&255)|(data[1]&255)<<8|(data[2]&255)<<16:-1;
        report.events.add("GET_CUR ep="+mode.endpoint+" rc="+report.readResult+" rate="+report.readbackRate);
        return report.readbackRate;
    }

    public static Report configure(UacDescriptors.Mode mode,int rate,Transport usb) throws IOException {
        if(mode.version!=1||rate<=0||!mode.accepts(rate))throw new IOException("UAC1 设备未声明所选采样率："+rate+" Hz");
        Report r=new Report();r.requestedRate=rate;r.fixedDescriptor=fixedAt(mode,rate);
        // The class-specific endpoint exists in the active AudioStreaming alternate setting.
        // Setting/reading frequency at alt 0 stalls or returns a stale value on some devices.
        usb.selectAlt(mode.alt);r.events.add("SELECT_ALT iface="+mode.iface+" alt="+mode.alt);
        if(r.fixedDescriptor) {
            r.evidence="fixed_descriptor";
            if(mode.rateControl) {
                set(usb,mode,rate,r);read(usb,mode,r);
                if(r.readResult==3&&r.readbackRate>0&&r.readbackRate!=rate)
                    throw new IOException("UAC1 固定档位与设备回读冲突："+r);
                if(r.readbackRate==rate)r.evidence="get_cur";
                else if(r.setResult==3)r.evidence="set_cur_ack_fixed";
                else throw new IOException("UAC1 端点频率控制未获确认："+r);
            } else r.note="单一固定采样率，无须端点采样率控制";
            return r;
        }
        if(!mode.rateControl)throw new IOException("UAC1 多采样率档位没有声明频率控制，无法确认目标采样率");

        int lastDifferent=-1;
        for(int attempt=0;attempt<2;attempt++) {
            if(attempt>0)usb.settle(20);
            int written=set(usb,mode,rate,r);
            usb.settle(10);
            for(int poll=0;poll<3;poll++) {
                if(poll>0)usb.settle(20);
                int actual=read(usb,mode,r);
                if(actual==rate) { r.evidence="get_cur";return r; }
                if(actual>0)lastDifferent=actual;
            }
            if(written==3&&lastDifferent<0) {
                // GET_CUR is optional in practice. A successful SET_CUR is the device's acknowledgement.
                r.evidence="set_cur_ack";r.note="SET_CUR 已确认，GET_CUR 不可用或返回零";return r;
            }
        }
        if(lastDifferent>0)throw new IOException("UAC1 采样率未切换：请求 "+rate+" Hz，设备回报 "+lastDifferent+" Hz（已重试）。"+r);
        throw new IOException("UAC1 采样率设置失败：SET_CUR 返回 "+r.setResult+"，且无法回读确认。"+r);
    }
}
