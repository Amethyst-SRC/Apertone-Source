package com.miuicam.recorder.engine;

/** Short, diagnostic-only FFT. Never runs on the recording or playback workers. */
final class StereoProbe {
    static final int N=8192;
    final double[][] data=new double[2][N];
    final int rate;
    int n;
    StereoProbe(int hz){rate=hz;}
    void add(byte[] dataIn,int bytes,int slot,int bits){
        double scale=Math.scalb(1d,1-bits);
        for(int i=0;n<N&&i+slot*2<=bytes;i+=slot*2,n++){
            data[0][n]=ChannelStats.integer(dataIn,i,slot,bits)*scale;
            data[1][n]=ChannelStats.integer(dataIn,i+slot,slot,bits)*scale;
        }
    }
    static double db(double x){return 20*Math.log10(Math.max(1e-12,x));}
    // peak frequency, peak amplitude, amplitudes at both test frequencies (dBFS)
    double[] fft(int ch){
        double[] a=new double[N],b=new double[N];
        double[] out=new double[]{0,-240,-240,-240};
        for(int i=0,j=0;i<N;i++){
            double sample=ch==2?data[0][i]-data[1][i]:data[ch][i];
            a[j]=sample*(.5-.5*Math.cos(2*Math.PI*i/N));
            int k=N/2;while(k>0&&(j&k)!=0){j^=k;k>>=1;}j^=k;
        }
        for(int m=2;m<=N;m*=2)for(int k=0;k<m/2;k++){
            double c=Math.cos(-2*Math.PI*k/m),s=Math.sin(-2*Math.PI*k/m);
            for(int i=k;i<N;i+=m){
                int j=i+m/2;double x=a[j]*c-b[j]*s,y=a[j]*s+b[j]*c;
                a[j]=a[i]-x;b[j]=b[i]-y;a[i]+=x;b[i]+=y;
            }
        }
        for(int k=2;k<N/2;k++){
            double f=k*(double)rate/N,level=db(4*Math.hypot(a[k],b[k])/N);
            if(level>out[1]){out[0]=f;out[1]=level;}
            if(Math.abs(f-400)<=rate*1.5/N)out[2]=Math.max(level,out[2]);
            if(Math.abs(f-1000)<=rate*1.5/N)out[3]=Math.max(level,out[3]);
        }
        return out;
    }
    static String mapping(double[] left,double[] right){
        if(Math.min(left[2],right[3])>-55&&left[2]-right[2]>=18&&right[3]-left[3]>=18
            &&left[2]>=left[1]-3&&right[3]>=right[1]-3)return "分路双音通过，左右可独立区分";
        if(Math.min(left[3],right[2])>-55&&right[2]-left[2]>=18&&left[3]-right[3]>=18
            &&left[3]>=left[1]-3&&right[2]>=right[1]-3)return "双音反向，请检查接线或声道交换";
        return "双音分离证据不足，请核对信号、增益和内部混音";
    }
}
