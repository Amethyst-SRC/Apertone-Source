package com.miuicam.recorder.ui;
import android.app.Activity;
import android.view.*;
import android.os.*;
import com.miuicam.recorder.engine.SessionStats;

/** Short display-rate leases. Never modifies camera or encoder rates. */
public final class InteractionRate {
    private final Activity owner;
    private final Handler main=new Handler(Looper.getMainLooper());
    private long end,start,last,count,late,total,lastCheck;
    private float refresh;
    private boolean active;
    private final Runnable release=()->stop();
    public InteractionRate(Activity a){owner=a;}
    public void pulse(){
        long now=SystemClock.uptimeMillis();
        if(active&&now<end-650)return;
        if(!active||now-lastCheck>=3000){
            lastCheck=now;
            Display d=owner.getWindowManager().getDefaultDisplay();
            refresh=d.getRefreshRate();
            float peak=refresh;
            Display.Mode current=d.getMode();
            StringBuilder supported=new StringBuilder();
            for(Display.Mode m:d.getSupportedModes())if(m.getPhysicalWidth()==current.getPhysicalWidth()&&m.getPhysicalHeight()==current.getPhysicalHeight()){
                peak=Math.max(peak,m.getRefreshRate());supported.append(m.getRefreshRate()).append(" ");
            }
            PowerManager pm=owner.getSystemService(PowerManager.class);
            if(pm!=null&&(pm.isPowerSaveMode()||Build.VERSION.SDK_INT>=29&&pm.getCurrentThermalStatus()>=2))peak=0;
            SessionStats.put("display.availableHz",supported.toString());
            SessionStats.put("display.requestHz",peak);
            apply(peak);
            if(!active){
                active=true;start=last=count=late=total=0;
                if(Build.VERSION.SDK_INT>=24)Metrics.add(this);
            }
        }
        end=now+1100;
        main.removeCallbacks(release);main.postDelayed(release,1100);
    }
    private void apply(float rate){
        Window w=owner.getWindow();WindowManager.LayoutParams p=w.getAttributes();
        if(p.preferredRefreshRate!=rate){p.preferredRefreshRate=rate;w.setAttributes(p);}
    }
    public void stop(){
        if(!active)return;
        active=false;main.removeCallbacks(release);
        if(Build.VERSION.SDK_INT>=24)Metrics.remove(this);
        apply(0);
    }
    private Object listener;
    @android.annotation.TargetApi(24)
    private static final class Metrics {
        static void add(InteractionRate x){
            Window.OnFrameMetricsAvailableListener listener=(w,f,skipped)->{
                long vsync=f.getMetric(FrameMetrics.VSYNC_TIMESTAMP),ns=f.getMetric(FrameMetrics.TOTAL_DURATION);
                // Multiple renderer callbacks may share one display vsync.
                if(!x.active||ns<=0||vsync<=x.last)return;
                if(x.start==0)x.start=vsync;
                x.last=vsync;x.total+=ns;x.count++;
                if(ns>1e9/x.refresh)x.late++;
            };
            x.listener=listener;x.owner.getWindow().addOnFrameMetricsAvailableListener(listener,x.main);
        }
        static void remove(InteractionRate x){
            x.owner.getWindow().removeOnFrameMetricsAvailableListener((Window.OnFrameMetricsAvailableListener)x.listener);
            x.listener=null;
            SessionStats.put("display.observedHz",x.owner.getWindowManager().getDefaultDisplay().getRefreshRate());
            if(x.count>=3&&x.last>x.start){
                SessionStats.put("ui.uniqueVsyncs",x.count);
                SessionStats.put("ui.drawnFps",(x.count-1)*1e9/(x.last-x.start));
                SessionStats.put("ui.meanFrameMs",x.total/1e6/x.count);
                SessionStats.put("ui.lateVsInitialHz",x.late+"/"+x.count);
            }
        }
    }
}