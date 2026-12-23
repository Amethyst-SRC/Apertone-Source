package com.miuicam.recorder.tone;

import android.content.Context;
import android.content.SharedPreferences;

/** Per-camera state. Only the preview estimates parameters. All consumers share an immutable snapshot. */
public final class ToneEngine {
    public static final int NATURAL=0, CLASSIC=1, SMART=2;
    public static final int VIGNETTE=1, MAPPING=2, LOCAL=4, SHOULDER=8;
    public static final class Style {
        public final int preset, flags, strength;
        public Style(int preset,int flags,int strength) {
            this.preset=Math.max(0,Math.min(2,preset));
            this.strength=Math.max(0,Math.min(100,strength));
            this.flags=this.preset==0?0:flags&15;
        }
        public boolean has(int flag){return (flags&flag)!=0;}
        public boolean enabled(){return (flags&~VIGNETTE)!=0 || (has(VIGNETTE)&&strength>0);}
    }
    public static final class Frame {
        public final float x,y,ev,radius,curve,local,shoulder,confidence;
        public Frame(float x,float y,float ev,float radius,float curve,float local,float shoulder,float confidence){
            this.x=x;this.y=y;this.ev=ev;this.radius=radius;
            this.curve=curve;this.local=local;this.shoulder=shoulder;this.confidence=confidence;
        }
        public boolean active(){return ev>0 || curve>0 || local>0 || shoulder>0;}
    }
    private final SharedPreferences prefs;
    private volatile Style style;
    private volatile Frame frame;
    private volatile boolean unsupported;
    private volatile Runnable onFailure;
    public void onFailure(Runnable listener){onFailure=listener;}
    private volatile boolean constrained;
    public boolean constrained(){return constrained;}
    public void constrain(){constrained=true;}
    private final ToneScene scene=new ToneScene();
    public final boolean diagnostic;
    public ToneEngine(Context app){
        diagnostic=com.miuicam.recorder.BuildConfig.DEBUG && new java.io.File(app.getFilesDir(),"camera-benchmark").isFile();
        prefs=app.getSharedPreferences("adaptive_tone",Context.MODE_PRIVATE);
        apply(load(prefs.getInt("style",0)),false);
    }
    public Style load(int p){
        return new Style(p,prefs.getInt("flags"+p,15),prefs.getInt("amount"+p,p==SMART?22:32));
    }
    public Style style(){return style;}
    public void select(int preset){apply(load(preset),true);}
    public void edit(int flags,int amount){apply(new Style(style.preset,flags,amount),true);}
    private synchronized void apply(Style s,boolean save){
        style=s;
        frame=resolve(s,scene);
        if(save)prefs.edit().putInt("style",s.preset).putInt("flags"+s.preset,s.flags)
             .putInt("amount"+s.preset,s.strength).apply();
    }
    public boolean active(){return style.enabled() && !unsupported;}
    public Frame frame(){return active()?frame:null;}
    public synchronized void fail(){
        if(unsupported)return;
        unsupported=true;
        Runnable listener=onFailure;
        if(listener!=null)listener.run();
    }
    public boolean unavailable(){return unsupported;}
    public boolean smart(){return active() && style.preset==SMART;}
    public synchronized void tap(float x,float y,boolean locked){scene.tap(x,y,System.nanoTime(),locked);}
    public synchronized void clear(){scene.clear();}
    public synchronized void hint(float x,float y,float conf){scene.hint(x,y,conf,System.nanoTime());}
    public synchronized void analyze(java.nio.ByteBuffer pixels,long now){scene.analyze(pixels,64,36,now);}
    public synchronized Frame advance(long now){
        if(smart()){scene.advance(now);frame=resolve(style,scene);}
        return frame();
    }
    public static Frame resolve(Style s,ToneScene state){
        boolean smart=s.preset==SMART;
        float ev=s.has(VIGNETTE)?s.strength*.009f:0;
        return new Frame(smart?state.x:.5f,smart?state.y:.5f,smart?ev*state.amount:ev,
            smart?state.radius:1,
            s.has(MAPPING)?(smart?.29f*state.curve:.17f):0,
            s.has(LOCAL)?(smart?.39f*state.local:.22f):0,
            s.has(SHOULDER)?(smart?.044f*state.shoulder:.028f):0,
            smart?state.confidence:0);
    }
    public synchronized String metrics(){
        Frame p=frame;
        return "preset="+style.preset+" flags="+style.flags+" mid="+scene.mid+" shadow="+scene.black+
            " highlight="+scene.white+" span="+scene.span+" noise="+scene.noise+" x="+p.x+" y="+p.y+
            " conf="+p.confidence+" ev="+p.ev+" radius="+p.radius+" curve="+p.curve+" local="+p.local+" shoulder="+p.shoulder;
    }
}
