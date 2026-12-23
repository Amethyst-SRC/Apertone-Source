package com.miuicam.recorder.engine;

/** LE integer PCM, valid bits left aligned in the USB subslot. Window cap is per channel. */
final class ChannelStats {
    static final int LIMIT=192000;
    long frames,total,unequal,incomplete,zeroL,zeroR,clipL,clipR,oddL,oddR,invalid;
    double l,r,ll,rr,lr,peakL,peakR,minL,minR,maxL,maxR;
    int count;
    void reset(){frames=total=unequal=incomplete=zeroL=zeroR=clipL=clipR=oddL=oddR=invalid=0;
        minL=minR=maxL=maxR=l=r=ll=rr=lr=peakL=peakR=0;count=0;}
    static int integer(byte[] b,int at,int slot,int bits){
        return PcmFormat.signed(b,at,slot)>>(slot*8-bits);
    }
    void add(byte[] b,int bytes,int ch,int slot,int bits){
        if(b==null||ch<1||ch>8||slot<2||slot>4||bits<16||bits>8*slot||bytes<0||bytes>b.length){invalid++;return;}
        if(count!=0&&count!=ch){invalid++;return;}
        count=ch;
        int stride=ch*slot;
        incomplete+=bytes%stride;total+=bytes/stride;
        if(frames>=LIMIT)return;
        double scale=Math.scalb(1d,1-bits);
        for(int i=0;i+stride<=bytes&&frames<LIMIT;i+=stride){
            int x=integer(b,i,slot,bits),y=ch<2?0:integer(b,i+slot,slot,bits);
            double a=x*scale,z=y*scale;
            if(x==0)zeroL++; if(x==-1/scale||x==1/scale-1)clipL++;oddL+=x&1;
            if(ch>=2){
                if(y==0)zeroR++;if(y==-1/scale||y==1/scale-1)clipR++;oddR+=y&1;
                if(x!=y)unequal++;
            }
            if(frames==0){minL=maxL=a;minR=maxR=z;}
            minL=Math.min(a,minL);maxL=Math.max(a,maxL);minR=Math.min(z,minR);maxR=Math.max(z,maxR);
            l+=a;r+=z;ll+=a*a;rr+=z*z;lr+=a*z;
            peakL=Math.max(peakL,Math.abs(a));peakR=Math.max(peakR,Math.abs(z));frames++;
        }
    }
    double rms(boolean right){return Math.sqrt((right?rr:ll)/Math.max(1,frames));}
    double diff(){return Math.sqrt(Math.max(0,(ll+rr-2*lr)/Math.max(1,frames)));}
    double correlation(){
        double a=frames*ll-l*l,b=frames*rr-r*r;
        return frames<64||a<=0||b<=0||Math.min(rms(false),rms(true))<.0001?Double.NaN:
            Math.max(-1,Math.min(1,(frames*lr-l*r)/Math.sqrt(a*b)));
    }
    String verdict(){
        if(frames<64)return "数据不足";
        if(count==1)return "单声道";
        if(Math.max(rms(false),rms(true))<.0001)return "双侧近静音，独立性未知";
        if(unequal==0)return "左右逐样本相同，复制或混音位置未知";
        if(Math.min(rms(false),rms(true))<.0001)return "单侧近静音";
        return "左右存在差异，独立性需分路信号确认";
    }
}
