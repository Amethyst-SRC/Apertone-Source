package com.miuicam.recorder.engine;

import android.hardware.camera2.*;
import android.os.Build;
import android.graphics.Rect;
import android.util.*;
import java.util.*;
import static android.hardware.camera2.CameraCharacteristics.*;

/** Optical ratios are relative to the default back camera, never a camera ID. */
public final class Optics {
    public final String id;
    public final boolean direct,logical,imaging;
    public final double equivalent;
    public final float base,min,max;
    public final Set<String> physical;
    public final Set<String> multi=new LinkedHashSet<>();
    public final CameraCharacteristics info;
    public final boolean back;
    public final double rawMm;
    Optics(String id, CameraCharacteristics c, boolean direct,double main){
        this.id=id;this.direct=direct;info=c;
        back=Integer.valueOf(LENS_FACING_BACK).equals(c.get(LENS_FACING));
        SizeF sensor=c.get(SENSOR_INFO_PHYSICAL_SIZE);
        float[] f=c.get(LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        rawMm=sensor!=null && f!=null && f.length>0 && sensor.getWidth()>0 && sensor.getHeight()>0
                ?Math.hypot(36,24)*f[0]/Math.hypot(sensor.getWidth(),sensor.getHeight()):0;
        if(Build.VERSION.SDK_INT>=31)try{
            android.hardware.camera2.params.MultiResolutionStreamConfigurationMap m=c.get(SCALER_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP);
            if(m!=null)for(int format:m.getOutputFormats())
                for(android.hardware.camera2.params.MultiResolutionStreamInfo i:m.getOutputInfo(format)) multi.add(i.getPhysicalCameraId());
        }catch(RuntimeException e){SessionStats.event("多分辨率成员读取失败",e);}
        physical=Build.VERSION.SDK_INT>=28?c.getPhysicalCameraIds():Collections.emptySet();
        logical=!physical.isEmpty() || contains(c.get(REQUEST_AVAILABLE_CAPABILITIES),REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA);
        android.hardware.camera2.params.StreamConfigurationMap map=c.get(SCALER_STREAM_CONFIGURATION_MAP);
        imaging=map!=null && map.getOutputSizes(android.graphics.SurfaceTexture.class)!=null
            && map.getOutputSizes(android.graphics.ImageFormat.JPEG)!=null
            && contains(c.get(REQUEST_AVAILABLE_CAPABILITIES),REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE);
        equivalent=equivalent(c);
        base=main>0 && equivalent>0?(float)(equivalent/main):0;
        Range<Float> r=Build.VERSION.SDK_INT>=30 && c.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_ZOOM_RATIO)
                ?c.get(CONTROL_ZOOM_RATIO_RANGE):null;
        Float digital=c.get(SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
        min=r==null?1:r.getLower();max=r==null?(digital==null?1:digital):r.getUpper();
    }
    public static boolean contains(int[] list,int n){if(list!=null)for(int i:list)if(i==n)return true;return false;}
    public static double equivalent(CameraCharacteristics c){
        float[] focal=c.get(LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF mm=c.get(SENSOR_INFO_PHYSICAL_SIZE);
        Size px=c.get(SENSOR_INFO_PIXEL_ARRAY_SIZE);
        Rect active=c.get(SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if(mm==null||focal==null||focal.length==0)return 0;
        double w=mm.getWidth(),h=mm.getHeight();
        if(active!=null&&px!=null&&px.getWidth()>0&&px.getHeight()>0){
            w*=active.width()/(double)px.getWidth();h*=active.height()/(double)px.getHeight();
        }
        return w>0&&h>0?Math.hypot(36,24)*focal[0]/Math.hypot(w,h):0;
    }
    public static String size(Size s){
        int h=Math.min(s.getWidth(),s.getHeight()),w=Math.max(s.getWidth(),s.getHeight());
        if(w*9L==h*16L){
            if(h==4320)return "8K"; if(h==2160)return "4K";
            if(h==720||h==1080||h==1440)return h+"P";
        }
        return w+"×"+h;
    }
    public static Size crop(Size s,float aspect){
        // An unstyled 4:3 capture keeps the complete vendor JPEG, including alignment padding.
        if(aspect<=0||Math.abs(aspect-4f/3f)<.01f)return s;
        float a=s.getWidth()>=s.getHeight()?aspect:1/aspect;
        return new Size(Math.min(s.getWidth(),Math.max(1,Math.round(s.getHeight()*a))),
                Math.min(s.getHeight(),Math.max(1,Math.round(s.getWidth()/a))));
    }
    public static String preciseMp(Size s){
        return String.format(Locale.US,"%.2fM",(long)s.getWidth()*s.getHeight()/1e6);
    }
    public static String mp(Size s){
        long n=Math.round((long)s.getWidth()*s.getHeight()/100000.0);
        return (n/10)+(n%10==0?"":"."+n%10)+"M";
    }
}