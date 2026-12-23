package com.miuicam.recorder.engine;

/** Capture-safe snapshot. Never resolves a name, URI or file in the render loop. */
public final class LutEffect {
    public static final LutEffect ORIGINAL = builtin(0, 0);
    public final int builtIn, percent;
    public final CubeLut cube;
    public final String id, version;
    public final String domain = "display-SDR-RGB";

    private LutEffect(String key, int index, CubeLut lut, int strength) {
        id=key;builtIn=index;cube=lut;
        version=lut==null?"assets-v1":lut.version;
        percent=index==0?0:Math.max(0,Math.min(100,strength));
    }

    public static LutEffect builtin(int id,int percent) {
        return new LutEffect("builtin-"+id,id,null,percent);
    }
    public static LutEffect custom(String key,CubeLut lut,int percent) {
        if(lut==null)throw new IllegalArgumentException();
        return new LutEffect(key,-1,lut,percent);
    }
    public LutEffect strength(int value){return new LutEffect(id,builtIn,cube,value);}
    public float fraction(){return percent/100f;}
    public boolean active(){return percent>0;}
    public String asset(){return cube==null?"pro/"+builtIn+".png":"pro/"+id;}
    @Override public String toString(){return id+"@"+version+":"+domain+":"+percent;}
}
