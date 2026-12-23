package com.miuicam.recorder.ui;
import android.graphics.Rect;
import android.graphics.Matrix;

/** Coordinates in safe camera content, including the full-bleed display insets. */
public final class PreviewGeometry {
    public final Rect frame=new Rect(),safe=new Rect();
    public final Matrix normalizedToView=new Matrix();
    public int sensor,orientation;
    public boolean front;
    public float outputAspect;
    public Rect fit(int w,int h,int top,float portraitAspect,boolean center){
        int room=Math.max(1,h-top);
        int width=Math.max(1,Math.min(w,Math.round(room/portraitAspect)));
        int height=Math.min(room,Math.round(width*portraitAspect));
        int x=(w-width)/2,y=top+(center?(room-height)/2:0);
        return new Rect(x,y,x+width,y+height);
    }
    public void update(Rect r,int w,int h,int sensor,boolean front,int degrees){
        frame.set(r);safe.set(0,0,w,h);
        this.sensor=sensor;this.front=front;orientation=degrees;
        outputAspect=r.height()/(float)Math.max(1,r.width());
        normalizedToView.setScale(r.width(),r.height());
        normalizedToView.postTranslate(r.left,r.top);
    }
    public float x(float x){return (x-frame.left)/frame.width();}
    public float y(float y){return (y-frame.top)/frame.height();}
}