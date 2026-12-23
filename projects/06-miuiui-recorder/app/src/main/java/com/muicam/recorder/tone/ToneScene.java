package com.miuicam.recorder.tone;

import java.nio.ByteBuffer;
import java.util.Arrays;

/** Statistics use display-referred code values. Sensor coordinates are normalized, top left origin. */
public final class ToneScene {
    private final int[] histogram=new int[64];
    private final float[] values=new float[64*64];
    private final float[] previous=new float[64];
    private long last,pointUntil,hintUntil;
    private float pointX,pointY,hintX,hintY,hintScore;
    private boolean locked,cut,ready;
    public float mid=.45f,black,white,span,noise,subjectY,periphery;
    public float x=.5f,y=.5f,amount=.6f,radius=1,curve=1,local=1,shoulder=1,confidence;
    private float tx=.5f,ty=.5f,ta=.6f,tr=1,tc=1,tl=1,ts=1,tf;
    public void tap(float u,float v,long now,boolean lock){
        pointX=u;pointY=v;pointUntil=now+5_000_000_000L;locked=lock;
    }
    public void clear(){locked=false;pointUntil=hintUntil=0;}
    public void hint(float u,float v,float score,long now){
        hintX=u;hintY=v;hintScore=score;hintUntil=now+600_000_000;
    }
    static float sat(float x){return Math.min(1f,Math.max(0f,x));}
    static float smooth(float a,float b,float x){
        float t=sat((x-a)/(b-a));return t*t*(3-2*t);
    }
    private float percentile(int n){
        for(int i=0;i<64;i++)if((n-=histogram[i])<0)return (i+.5f)/64;
        return 1;
    }
    public void analyze(ByteBuffer pixels,int w,int h,long now){
        Arrays.fill(histogram,0);
        int n=w*h;
        float rim=0,center=0,total=0,dark=0,bright=0;
        int nr=0,nc=0;
        for(int i=0;i<n;i++){
            float v=(pixels.get(i*4)&255)/255f;
            values[i]=v;histogram[Math.min(63,(int)(64*v))]++;
            float r=Math.max(Math.abs(2*(i%w+.5f)/w-1),Math.abs(2*(i/w+.5f)/h-1));
            if(r>.76f){rim+=v;nr++;}else if(r<.44f){center+=v;nc++;}
            total+=v;dark+=1-smooth(.07f,.23f,v);bright+=smooth(.75f,.97f,v);
        }
        float change=0;
        for(int i=0;i<64;i++){
            float p=(float)histogram[i]/n;change+=Math.abs(p-previous[i]);previous[i]=p;
        }
        cut=ready&&change>1.05f&&Math.abs(mid-percentile(n/2))>.14f;
        mid=percentile(n/2);black=dark/n;white=bright/n;
        span=percentile(n*95/100)-percentile(n/20);
        periphery=center/Math.max(1,nc)-rim/Math.max(1,nr);
        float sx=0,sy=0,sw=0,rough=0;int smoothCount=0;
        for(int j=1;j<h-1;j++)for(int i=1;i<w-1;i++){
            int k=i+j*w;float l=values[k],u=(i+.5f)/w,v=(j+.5f)/h;
            float dx=values[k+1]-values[k-1],dy=values[k+w]-values[k-w];
            float grad=Math.abs(dx)+Math.abs(dy);
            if(grad<.065f){rough+=Math.min(.04f,Math.abs(l-.25f*(values[k-1]+values[k+1]+values[k-w]+values[k+w])));smoothCount++;}
            float score=smooth(.045f,.26f,grad)*smooth(.06f,.23f,l)*(1-smooth(.72f,.94f,l))
                    *(1-.9f*((u-.5f)*(u-.5f)+(v-.5f)*(v-.5f)));
            sx+=u*score;sy+=v*score;sw+=score;
        }
        noise=rough/Math.max(1,smoothCount);
        float cx=.5f,cy=.5f;
        tf=0;
        if(locked||now<pointUntil){cx=pointX;cy=pointY;tf=1;}
        else if(now<hintUntil){cx=hintX;cy=hintY;tf=hintScore;}
        else if(sw>0){cx=sx/sw;cy=sy/sw;tf=.52f*smooth(.015f,.12f,sw/n);}
        tx=.5f+Math.max(-.19f,Math.min(.19f,(cx-.5f)*tf*.67f));
        ty=.5f+Math.max(-.19f,Math.min(.19f,(cy-.5f)*tf*.67f));
        float sum=0;int count=0;
        for(int k=0;k<n;k++){
            float dx=(k%w+.5f)/w-cx,dy=(k/w+.5f)/h-cy;
            if(dx*dx+dy*dy<.0225f){sum+=values[k];count++;}
        }
        subjectY=sum/Math.max(1,count);
        float darkRoom=smooth(.04f,.45f,mid)*(1-.8f*black);
        float subject=smooth(-.18f,.16f,subjectY-total/n);
        ta=sat((.16f+.84f*darkRoom)*(.85f+.15f*subject)*(1-.6f*smooth(.07f,.34f,periphery))
            *(1-.28f*smooth(.55f,.92f,span))*(1-.18f*white));
        tr=1.05f+.15f*black-.09f*subject;
        tc=(.46f+.54f*darkRoom)*(1-.62f*smooth(.44f,.9f,span));
        tl=(.46f+.54f*darkRoom)*(1-.5f*smooth(.006f,.023f,noise))*(1-.3f*white);
        ts=.52f+.48f*smooth(.015f,.22f,white);
        if(!ready){
            x=tx;y=ty;radius=tr;amount=ta;curve=tc;local=tl;shoulder=ts;confidence=tf;last=now;
            ready=true;
        }
    }
    static float follow(float value,float target,float dt,float time,float rate,float dead){
        float d=target-value;
        if(Math.abs(d)<=dead)return value;
        float step=(float)((1-Math.exp(-dt/time))*d);
        return value+Math.max(-dt*rate,Math.min(dt*rate,step));
    }
    public void advance(long now){
        if(!ready)return;
        float dt=Math.min(.066f,Math.max(0,(now-last)*1e-9f));last=now;
        float tau=cut?.22f:.74f, move=tf>.95f?.19f:tau;
        x=follow(x,tx,dt,move,.34f,.004f);y=follow(y,ty,dt,move,.34f,.004f);
        confidence=follow(confidence,tf,dt,move,1.6f,.01f);
        radius=follow(radius,tr,dt,tau,.28f,.005f);
        amount=follow(amount,ta,dt,tau,.55f,.012f);
        curve=follow(curve,tc,dt,tau,.6f,.009f);
        local=follow(local,tl,dt,tau,.6f,.012f);
        shoulder=follow(shoulder,ts,dt,tau,.6f,.012f);
    }
}
