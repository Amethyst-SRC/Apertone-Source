package com.miuicam.recorder.engine;

import android.graphics.Rect;
import android.hardware.camera2.*;
import android.os.Build;
import android.os.SystemClock;
import org.json.*;
import java.util.*;

/** Touch and submissions use uptime. Sensor/SurfaceTexture/MP4 clocks are each differenced separately. */
public final class StreamTiming {
    private final String metric;
    private volatile long latest;
    private long first;
    private long generation;
    private boolean paused, pauseBoundary;
    public synchronized void pause(boolean value) {
        if (value != paused) {
            paused = value;
            pauseBoundary = true;
            SessionStats.trace("pauseBoundary","stream",metric,"generation",generation,"paused",paused);
        }
    }
    private int count,used;
    private final long[] intervals=new long[160];
    private final boolean reportGaps;
    public StreamTiming(String name){this(name,false);}
    public StreamTiming(String name,boolean report){metric=name;reportGaps=report;}
    public long last(){return latest;}
    public synchronized void frame(long ns){
        if(ns<=0||ns==latest)return;
        if(first==0||ns<latest||ns-latest>1000000000L || pauseBoundary){
            if (latest>0) SessionStats.trace("streamReset","stream",metric,"generation",generation,
                    "previousNs",latest,"currentNs",ns,"intervalNs",ns-latest,
                    "reason",paused||pauseBoundary?"pause":ns<latest?"clockReversed":"interruption");
            first=ns;count=used=0;pauseBoundary=false;
        }
        else if(used<intervals.length)intervals[used++]=ns-latest;
        latest=ns;
        if(ns-first>=1000000000L){
            if(used>0){
                Arrays.sort(intervals,0,used);
                SessionStats.put(metric+".p95Ms",intervals[(used*95-1)/100]/1e6);
                SessionStats.put(metric+".maxMs",intervals[used-1]/1e6);
                if(reportGaps&&intervals[used-1]>intervals[used/2]*1.5){
                    int gaps=0;
                    for(int i=used-1;i>=0&&intervals[i]>intervals[used/2]*1.5;i--)gaps++;
                    double max=intervals[used-1]/1e6;
                    SessionStats.trace("gap","stream",metric,"count",gaps,"maxMs",max);
                    android.util.Log.i("MCAM_ENGINE",metric+" gaps="+gaps+" maxMs="+max);
                }
                used=0;
            }
            SessionStats.put(metric,count*1e9/(ns-first));first=ns;count=0;
        }
        count++;
    }
    public synchronized void reset(){
        generation++;
        first=latest=0;count=used=0;paused=pauseBoundary=false;
    }
    public static Float local(CaptureResult result,boolean ratio,Rect sensor){
        if(result==null)return null;
        if(Build.VERSION.SDK_INT>=30&&ratio)return result.get(CaptureResult.CONTROL_ZOOM_RATIO);
        Rect crop=result.get(CaptureResult.SCALER_CROP_REGION);
        return crop==null||sensor==null||crop.width()<=0||crop.height()<=0?null:
            Math.min(sensor.width()/(float)crop.width(),sensor.height()/(float)crop.height());
    }
    public static final class Zoom {
        private static final class Sample {
            final long touch,target,sent;
            final float z;
            final CaptureRequest q;
            Sample(long t,long v,long s,float z,CaptureRequest q){touch=t;target=v;sent=s;this.z=z;this.q=q;}
        }
        private final ArrayDeque<Sample> waiting=new ArrayDeque<>();
        private final ArrayDeque<JSONObject> history=new ArrayDeque<>();
        public void reset(){waiting.clear();history.clear();}
        public void submitted(long touch,long target,long sent,float z,CaptureRequest q){
            if(waiting.size()>=24)waiting.removeFirst();
            waiting.add(new Sample(touch,target,sent,z,q));
        }
        public void observe(CaptureRequest request,TotalCaptureResult result,Float applied,long glNs){
            if(waiting.isEmpty())return;
            long end=SystemClock.uptimeMillis();
            for(Iterator<Sample> it=waiting.iterator();it.hasNext();){
                Sample s=it.next();
                boolean match=applied!=null&&Math.abs(s.z-applied)<.004f*Math.max(1,s.z);
                if(!match&&end-s.sent<1800)continue;
                it.remove();
                try{
                    JSONObject j=new JSONObject().put("target",s.z).put("targetUptimeMs",s.target)
                        .put("submitUptimeMs",s.sent).put("resultUptimeMs",end).put("actual",applied)
                        .put("matched",match).put("sameRequest",request==s.q)
                        .put("sensorNs",result.get(CaptureResult.SENSOR_TIMESTAMP)).put("lastGlInputNs",glNs)
                        .put("presentNs",JSONObject.NULL).put("touchToVisibleMs",JSONObject.NULL);
                    if(s.touch>0&&s.target>=s.touch&&s.target-s.touch<600)
                        j.put("touchUptimeMs",s.touch).put("touchToSubmitMs",s.sent-s.touch);
                    if(match)j.put("submitToMatchingResultMs",end-s.sent);
                    if(Build.VERSION.SDK_INT>=29)j.put("active",result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID));
                    if(Build.VERSION.SDK_INT>=34)j.put("requested",s.q.get(CaptureRequest.CONTROL_SETTINGS_OVERRIDE))
                        .put("reported",result.get(CaptureResult.CONTROL_SETTINGS_OVERRIDE));
                    if(history.size()>=16)history.removeFirst();history.add(j);
                    SessionStats.put("zoom.recent",new JSONArray(history));
                }catch(JSONException ignored){}
                if(match)break;
            }
        }
    }
}
