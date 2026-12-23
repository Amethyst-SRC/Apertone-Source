package com.nbrecorder.audio;

import java.io.IOException;
import java.util.*;

/** Only the current connection may supply descriptors and the readback. Never writes configuration. */
public final class UsbConfiguration {
    public interface Query {
        int read(byte[] value,int attempt,int timeout) throws IOException;
        void check() throws IOException;
    }
    public final List<Integer> values=new ArrayList<>();
    public Integer active,candidate;
    public String state="UNKNOWN", reason="NOT_QUERIED";
    private static int at(byte[] b,int p){return b[p]&255;}
    private static void require(boolean ok)throws IOException{
        if(!ok)throw new IOException("DESCRIPTOR_PARSE_FAILED");
    }

    public UsbConfiguration(byte[] b)throws IOException{
        require(b!=null&&b.length>=18&&at(b,0)==18&&at(b,1)==1&&at(b,17)>0);
        int p=18;
        Map<Integer,byte[]> blocks=new HashMap<>();
        for(int i=0;i<at(b,17);i++){
            require(p+9<=b.length&&at(b,p)==9&&at(b,p+1)==2);
            int end=p+at(b,p+2)+(at(b,p+3)<<8),id=at(b,p+5),count=at(b,p+4);
            require(id!=0&&end>=p+9&&end<=b.length);
            // Some descriptors repeat an identical block. Accept explicit readback only.
            byte[] previous=blocks.put(id,Arrays.copyOfRange(b,p,end));
            require(previous==null||Arrays.equals(previous,blocks.get(id)));
            values.add(id);
            Set<Integer> interfaces=new HashSet<>();
            int endpoints=0;
            for(p+=9;p<end;){
                require(p+2<=end);
                int n=at(b,p),t=at(b,p+1);
                require(n>=2&&p+n<=end&&t!=1&&t!=2);
                if(t==4){
                    require(n>=9&&endpoints==0);
                    interfaces.add(at(b,p+2));endpoints=at(b,p+4);
                }
                if(t==5)require(n>=7&&--endpoints>=0);
                p+=n;
            }
            require(interfaces.size()==count&&endpoints==0);
        }
        require(p==b.length);
    }

    public int resolve(Query q)throws IOException{
        for(int attempt=1;attempt<=2;attempt++){
            q.check();
            byte[] data=new byte[1];
            int n=q.read(data,attempt,attempt==1?220:500);
            q.check();
            if(n==1){
                active=at(data,0);
                if(active==0){state=reason="UNCONFIGURED";throw new IOException(reason);}
                if(!values.contains(active)){state="FAILED";reason="CONFIGURATION_CONFLICT";throw new IOException(reason);}
                state="ACTIVE_CONFIRMED";reason="GET_CONFIGURATION";
                return active;
            }
            reason=n<0?"API_FAILURE_UNKNOWN":"INVALID_RESPONSE_LENGTH";
            if(n>1)throw new IOException("GET_ACTIVE_CONFIGURATION_FAILED");
        }
        if(values.size()!=1)throw new IOException("GET_ACTIVE_CONFIGURATION_FAILED");
        int value=values.get(0);
        candidate=value;state="CANDIDATE_UNVERIFIED";
        return value;
    }

    public void reject(String why){
        if("CANDIDATE_UNVERIFIED".equals(state)){state="FAILED";reason=why;}
    }
    public void received(int bytes,int validFrames,int frameBytes){
        if("CANDIDATE_UNVERIFIED".equals(state)&&validFrames>0&&frameBytes>0&&bytes%frameBytes==0&&validFrames<=bytes/frameBytes)
            state="CANDIDATE_STREAM_VERIFIED";
    }
}
