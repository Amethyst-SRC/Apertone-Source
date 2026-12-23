package com.miuicam.recorder.tone;

import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.*;
import android.graphics.Rect;

/** Consume only existing public metadata. Do not enable extra capture controls. */
public final class SubjectHint {
    public static void read(ToneEngine engine,CaptureResult r){
        try{
            Rect frame=r.get(CaptureResult.SCALER_CROP_REGION);
            if(frame==null||frame.isEmpty())return;
            Face[] faces=r.get(CaptureResult.STATISTICS_FACES);
            Face best=null;
            if(faces!=null)for(Face f:faces)if(f.getScore()>=60 && (best==null||f.getBounds().width()>best.getBounds().width()))best=f;
            if(best!=null){send(engine,frame,best.getBounds(),.92f);return;}
            if(!region(engine,frame,r.get(CaptureResult.CONTROL_AF_REGIONS),.78f))
                region(engine,frame,r.get(CaptureResult.CONTROL_AE_REGIONS),.6f);
        }catch(RuntimeException ignored){/* Optional metadata. */}
    }
    private static boolean region(ToneEngine e,Rect frame,MeteringRectangle[] regions,float score){
        if(regions!=null)for(MeteringRectangle r:regions)
            if(r.getMeteringWeight()>0 && r.getWidth()<frame.width()*.6f && r.getHeight()<frame.height()*.6f)
                return send(e,frame,r.getRect(),score);
        return false;
    }
    private static boolean send(ToneEngine e,Rect frame,Rect r,float score){
        if(!frame.contains(r.centerX(),r.centerY()) || r.isEmpty())return false;
        e.hint((r.exactCenterX()-frame.left)/frame.width(),(r.exactCenterY()-frame.top)/frame.height(),score);
        return true;
    }
}
