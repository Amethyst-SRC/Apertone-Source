package com.miuicam.recorder.engine;

import android.hardware.camera2.*;
import android.os.Build;
import android.os.SystemClock;
import android.util.Size;
import org.json.JSONObject;
import java.util.*;

/** Camera thread only. A native stop is an intent. A route is confirmed by stable live results. */
final class LensRouter {
    private String candidate, last;
    private long changed, lastTrace, hold;
    private int samples;
    void reset(){
        candidate=last=null;samples=0;
        hold=SystemClock.uptimeMillis()+1200;
    }
    static boolean eligible(CameraCatalog c,String key,boolean video,Size size,int fps){
        if(!c.ready(key,video))return false;
        JSONObject row=c.evidence(key);
        if(!video)return size==null||size.toString().equals(row.optString("photoSize"));
        return fps==30 && size!=null && size.toString().equals(row.optString("videoSize"))
                && Math.abs(row.optDouble("encodedFps",0)-30)<2;
    }
    static String[] path(CameraCatalog c,String target,boolean video,Size size,int fps){
        if(c==null || target==null)return null;
        String[] direct=null;
        for(Map.Entry<String,String[]> e:c.trials().entrySet()){
            String[] r=e.getValue();
            if(!target.equals(r[1]!=null?r[1]:r[0])||!eligible(c,e.getKey(),video,size,fps))continue;
            if(r[1]!=null)return r;
            if(EndpointHints.liveDirect(c.all.get(target)))direct=r;
        }
        return direct;
    }
    // A diagnosis can suggest a more useful labelled stop but never verifies a live take.
    static float stop(CameraCatalog c,String primary,Optics o){
        if(c==null||primary==null||o.base<=1.3f)return o.base;
        JSONObject trial=c.evidence(primary);
        org.json.JSONArray samples=trial.optJSONArray("zoom");
        if(samples==null||!trial.optBoolean("released")||trial.optBoolean("FAILED"))
            return EndpointHints.measuredStop(c.all.get(primary),o);
        float found=Float.MAX_VALUE;
        boolean missed=false;
        for(int i=0;i<samples.length();i++){
            JSONObject s=samples.optJSONObject(i);
            if(s==null||s.optInt("overrideRequest")!=0)continue;
            float z=(float)s.optDouble("target",0);
            if(s.optInt("stableSamples")<5)continue;
            if(!o.id.equals(s.optString("observed"))){
                if(Math.abs(z-o.base)<.02f)missed=true;
            }else if(z>=o.base-.01f&&z<=o.base*1.25f)found=Math.min(found,z);
        }
        return missed&&found<Float.MAX_VALUE?found:o.base;
    }
    static String actual(CameraCatalog c,String parent,String bind,TotalCaptureResult result){
        if(bind!=null)return CameraCatalog.matches(result,c.all.get(bind),bind)?bind:null;
        Optics main=c.all.get(parent);
        if(main==null)return null;
        if(!main.logical)return CameraCatalog.matches(result,main,null)?parent:null;
        String active=Build.VERSION.SDK_INT>=29?result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID):null;
        Float focal=result.get(CaptureResult.LENS_FOCAL_LENGTH);
        String match=null;int hits=0;
        for(String id:main.physical){
            Optics lens=c.all.get(id);
            if(lens==null||!lens.imaging)continue;
            if(focal==null){if(id.equals(active))return id;continue;}
            float[] fs=lens.info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if(fs!=null)for(float f:fs)if(Math.abs(f-focal)<=Math.max(.03f,.015f*f)){
                if(id.equals(active))return id;
                match=id;hits++;break;
            }
        }
        return active==null && hits==1?match:null;
    }
    // Called at most five times per second, including during recording for diagnostics.
    String decision(CameraCatalog c,String primary,String route,String pinned,String actual,float z,
                    boolean video,Size size,int fps,boolean canReopen,Set<String> failed){
        Optics parent=c.all.get(primary);if(parent==null)return null;
        long now=SystemClock.uptimeMillis();
        String target=null;float longest=0;
        for(Optics o:c.all.values()){
            if(o.logical||!o.back||!o.imaging||o.base<=0||o.base<=longest)continue;
            if(!parent.physical.contains(o.id) && path(c,o.id,video,size,fps)==null)continue;
            float lower=o.id.equals(candidate)?.95f:.995f;
            if(z>=o.base*lower){target=o.id;longest=o.base;}
        }
        if(target==null&&!parent.logical)target=primary;
        if(!Objects.equals(candidate,target)){changed=now;samples=0;candidate=target;}
        boolean fits=target!=null && target.equals(actual);
        if(fits)samples=0;else samples++;
        boolean settled=now>=hold && now-changed>=1100;
        String action=null;
        String reason=fits?"observed":actual==null?"unconfirmed":"logical crop";
        if(pinned!=null && !pinned.equals(target) && canReopen && now-changed>=320){
            action=primary;reason="return logical";
        }else if(pinned==null && !fits && target!=null && settled && samples>=6 && !failed.contains(target)){
            String[] alt=path(c,target,video,size,fps);
            if(alt==null)reason="no matching trial";
            else if(!canReopen)reason="keep current session";
            else if(!target.equals(primary)&&z>=longest && z<=longest*c.all.get(target).max){
                action=target;reason=alt[1]==null?"verified direct candidate":"verified binding candidate";
            }
        }
        String signature=route+"/"+target+"/"+actual+"/"+reason;
        if(!signature.equals(last)||now-lastTrace>5000){
            last=signature;lastTrace=now;
            SessionStats.trace("lens","route",route,"target",target,"observed",actual,"ratio",z,
                    "reason",reason,"size",String.valueOf(size),"fps",fps);
            SessionStats.put("camera.decision",signature);
            android.util.Log.i("REC_ENDPOINT","decision "+signature+" zoom="+z);
        }
        if(action!=null)reset();
        return action;
    }
}
