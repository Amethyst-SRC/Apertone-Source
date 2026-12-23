package com.nbrecorder.audio;

/** Decision-directed Wiener suppression with spectral/temporal gain regularisation and a voice gate. */
public final class SpectralDenoiser {
    public static final int SIZE=1024;private static final int HOP=SIZE/2;
    private final float[][] input,output;private final double[][] noise,smoothed,previousPower,tonality;
    private final double[] re=new double[SIZE],im=new double[SIZE],window=new double[SIZE],power=new double[SIZE/2+1],desired=new double[SIZE/2+1];
    private final float[] lastX,lastY,gateDelay=new float[SIZE+1];private final VoiceGate gate;
    private final int channels,mode,rate;private final double strength,highPass;
    private int write,read,samples,blocks,gatePosition;
    public SpectralDenoiser(int channels,int rate,int mode,double strength){this(channels,rate,mode,strength,-54,90,150,24);}
    public SpectralDenoiser(int channels,int rate,int mode,double strength,double gateThreshold,double gateHold,double gateRelease,double gateRange){
        this(channels,rate,mode,strength,gateThreshold,gateHold,gateRelease,gateRange,mode==1);
    }
    public SpectralDenoiser(int channels,int rate,int mode,double strength,double gateThreshold,double gateHold,
                            double gateRelease,double gateRange,boolean enableGate){
        this.channels=channels;this.rate=rate;this.mode=mode;this.strength=strength;highPass=Math.exp(-2*Math.PI*80/rate);gate=enableGate?new VoiceGate(rate,gateThreshold,gateHold,gateRelease,gateRange,strength):null;
        input=new float[channels][SIZE];output=new float[channels][SIZE*2];noise=new double[channels][SIZE/2+1];smoothed=new double[channels][SIZE/2+1];previousPower=new double[channels][SIZE/2+1];tonality=new double[channels][SIZE/2+1];lastX=new float[channels];lastY=new float[channels];java.util.Arrays.fill(gateDelay,1);
        for(int i=0;i<SIZE;i++)window[i]=Math.sin(Math.PI*(i+.5)/SIZE);for(double[] v:smoothed)java.util.Arrays.fill(v,1);
    }
    public void process(float[] frame){
        float gateGain=1;if(gate!=null){gateDelay[gatePosition]=gate.process(frame);gatePosition=(gatePosition+1)%gateDelay.length;gateGain=gateDelay[gatePosition];}
        for(int c=0;c<channels;c++){float x=frame[c];if(mode==1&&strength>0){float y=(float)(highPass*(lastY[c]+x-lastX[c]));lastX[c]=x;lastY[c]=y;x=y;}input[c][write]=x;frame[c]=output[c][read]*gateGain;output[c][read]=0;}
        write=(write+1)%SIZE;samples++;
        if(samples%HOP==0){for(int c=0;c<channels;c++){
            for(int i=0;i<SIZE;i++){re[i]=input[c][(write+i)%SIZE]*window[i];im[i]=0;}fft(re,im,false);for(int k=0;k<=SIZE/2;k++)power[k]=re[k]*re[k]+im[k]*im[k];
            for(int k=0;k<=SIZE/2;k++){
                // Smooth the detector across neighbouring bins without blurring audio phase or harmonics.
                double p=0,weight=0;for(int n=Math.max(0,k-1);n<=Math.min(SIZE/2,k+1);n++){double w=n==k?2:1;p+=power[n]*w;weight+=w;}p/=weight;
                double ambient=0;int neighbours=0;for(int n=Math.max(0,k-8);n<=Math.min(SIZE/2,k+8);n++)if(Math.abs(n-k)>=3){ambient+=power[n];neighbours++;}ambient/=Math.max(1,neighbours);
                double tonal=Math.max(0,Math.min(1,(p/Math.max(1e-20,ambient)-3)/3));tonality[c][k]+=.22*(tonal-tonality[c][k]);
                if(blocks==0)noise[c][k]=p*(tonal>.5?.04:.45);double floor=noise[c][k];double up=tonality[c][k]>.5||p>floor*20?.000005:.0015;noise[c][k]+=(p<floor?.09:up)*(p-floor);
                double posterior=p/Math.max(1e-20,noise[c][k]*(1+strength*1.8));double prior=.94*smoothed[c][k]*smoothed[c][k]*previousPower[c][k]+.06*Math.max(0,posterior-1);previousPower[c][k]=Math.min(1000,posterior);
                double hz=k*rate/(double)SIZE,floorDb=mode==1&&hz>=1500&&hz<=8000?-(8+18*strength)*strength:-(10+26*strength)*strength;
                double min=Math.pow(10,floorDb/20),wiener=Math.pow(prior/(1+prior),.5+.65*strength);double protectedGain=min+(.96-min)*tonality[c][k];desired[k]=strength==0?1:Math.max(protectedGain,wiener);
            }
            for(int k=0;k<=SIZE/2;k++){
                // Correlated gains prevent isolated holes/tones, the main cause of watery residual noise.
                int radius=k<12?1:mode==1?3:2;double sum=0,weights=0;for(int n=Math.max(0,k-radius);n<=Math.min(SIZE/2,k+radius);n++){double w=radius+1-Math.abs(n-k);sum+=desired[n]*w;weights+=w;}double target=sum/weights,old=smoothed[c][k],g=old+(target>old?.55:.18)*(target-old);smoothed[c][k]=g;re[k]*=g;im[k]*=g;if(k>0&&k<SIZE/2){re[SIZE-k]*=g;im[SIZE-k]*=g;}
            }
            fft(re,im,true);for(int i=0;i<SIZE;i++)output[c][(read+1+i)%(SIZE*2)]+=(float)(re[i]*window[i]);
        }blocks++;}read=(read+1)%(SIZE*2);
    }
    public static void fft(double[] re,double[] im,boolean inverse) {
        int n=re.length;
        for(int i=1,j=0;i<n;i++){int bit=n>>1;for(; (j&bit)!=0;bit>>=1)j^=bit;j^=bit;if(i<j){double t=re[i];re[i]=re[j];re[j]=t;t=im[i];im[i]=im[j];im[j]=t;}}
        for(int len=2;len<=n;len<<=1){double angle=(inverse?2:-2)*Math.PI/len,wr0=Math.cos(angle),wi0=Math.sin(angle);
            for(int i=0;i<n;i+=len){double wr=1,wi=0;for(int j=0;j<len/2;j++){int a=i+j,b=a+len/2;double tr=wr*re[b]-wi*im[b],ti=wr*im[b]+wi*re[b];re[b]=re[a]-tr;im[b]=im[a]-ti;re[a]+=tr;im[a]+=ti;double next=wr*wr0-wi*wi0;wi=wr*wi0+wi*wr0;wr=next;}}}
        if(inverse)for(int i=0;i<n;i++){re[i]/=n;im[i]/=n;}
    }
}

