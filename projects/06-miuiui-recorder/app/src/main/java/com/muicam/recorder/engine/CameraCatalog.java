package com.miuicam.recorder.engine;

import android.content.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.MediaRecorder;
import android.os.*;
import android.util.*;
import com.miuicam.recorder.BuildConfig;
import java.util.*;
import org.json.*;
import static android.hardware.camera2.CameraCharacteristics.*;

/** Immutable snapshot of advertised capabilities. Evidence is scoped to this build and topology. */
public final class CameraCatalog {
    public final Map<String,Optics> all=new LinkedHashMap<>();
    public final Set<String> listed=new LinkedHashSet<>();
    public final Map<String,String> unreadable=new LinkedHashMap<>();
    public final String reference;
    private final SharedPreferences store;
    private final String fingerprint;
    public static volatile boolean cameraBusy;
    public static final java.util.concurrent.atomic.AtomicBoolean testing=new java.util.concurrent.atomic.AtomicBoolean();
    public CameraCatalog(Context context)throws Exception{
        CameraManager cm=context.getSystemService(CameraManager.class);
        Collections.addAll(listed,cm.getCameraIdList());
        LinkedHashSet<String> seen=new LinkedHashSet<>(listed);
        seen.addAll(EndpointHints.reported());
        ArrayList<String> todo=new ArrayList<>(seen);
        Map<String,CameraCharacteristics> data=new LinkedHashMap<>();
        String main=null;
        for(int i=0;i<todo.size();i++){
            String id=todo.get(i);
            try{
                CameraCharacteristics c=cm.getCameraCharacteristics(id);
                Optics o=new Optics(id,c,listed.contains(id),0);
                data.put(id,c);
                if(o.direct && o.imaging && o.back && (main==null||(!all.get(main).logical && o.logical)))main=id;
                all.put(id,o);
                if(o.logical){
                    for(String child:o.physical)if(seen.add(child))todo.add(child);
                    for(String child:o.multi)if(seen.add(child))todo.add(child);
                }
            }catch(Exception e){unreadable.put(id,e.getClass().getSimpleName());}
        }
        reference=main;
        double mm=main==null?0:all.get(main).equivalent;
        StringBuilder sig=new StringBuilder(Build.FINGERPRINT).append(context.getPackageName())
            .append(BuildConfig.VERSION_CODE).append(BuildConfig.BUILD_TYPE).append(listed);
        for(Optics o:all.values()){
            if(o.back)all.put(o.id,new Optics(o.id,o.info,o.direct,mm));
            sig.append(o.id).append(o.physical).append(o.multi).append(o.equivalent).append(o.min).append(o.max)
                .append(o.info.get(SCALER_STREAM_CONFIGURATION_MAP)).append(Arrays.toString(o.info.get(CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)))
                .append(Arrays.toString(o.info.get(REQUEST_AVAILABLE_CAPABILITIES))).append(override(o));
        }
        fingerprint=Integer.toHexString(sig.toString().hashCode());
        store=context.getSharedPreferences("endpoint-checks",0);
        if(!fingerprint.equals(store.getString("scope","")))store.edit().clear().putString("scope",fingerprint).apply();
    }
    public static boolean override(Optics o){
        return Build.VERSION.SDK_INT>=34 && o.info.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_SETTINGS_OVERRIDE)
            && o.info.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_ZOOM_RATIO)
            && Optics.contains(o.info.get(CONTROL_AVAILABLE_SETTINGS_OVERRIDES),CameraMetadata.CONTROL_SETTINGS_OVERRIDE_ZOOM);
    }
    public static String key(String id,String physical){return physical==null?id:id+" → "+physical;}
    public JSONObject evidence(String route){
        try{return new JSONObject(store.getString(route,"{}"));}catch(Exception e){return new JSONObject();}
    }
    void remember(String route,JSONObject result){
        if(fingerprint.equals(store.getString("scope","")))store.edit().putString(route,result.toString()).apply();
    }
    void invalidate(String route,String reason){
        try{
            JSONObject record=evidence(route);
            record.put("FAILED",true).put("error",reason);
            remember(route,record);
        }catch(JSONException ignored){}
    }
    void saveRun(String key,boolean match,double rate,int frames){
        if(!fingerprint.equals(store.getString("scope","")))return;
        String report="run:"+key;
        SharedPreferences.Editor writer=store.edit();
        int count=0;
        for(String k:store.getAll().keySet())if(k.startsWith("run:")&&!k.equals(report)&&++count>=48)writer.remove(k);
        writer.putString(report,(match?"尺寸及抽样帧率匹配":"尺寸或帧率不符")+" · "+frames+" frames · "+Math.round(rate*100)/100.0+" fps").apply();
    }
    public boolean supplemental(Optics o){
        return !o.direct && ((o.logical && !o.physical.isEmpty() && EndpointHints.reported().contains(o.id))||EndpointHints.reportedTele(o));
    }
    public Map<String,String[]> trials(){
        Map<String,String[]> paths=new LinkedHashMap<>();
        for(Optics o:all.values())if(o.direct||supplemental(o)){
            paths.put(o.id,new String[]{o.id,null});
            if(o.logical&&EndpointHints.allowBind(o))for(String id:o.physical)if(all.containsKey(id))paths.put(key(o.id,id),new String[]{o.id,id});
        }
        return paths;
    }
    private static boolean cap(Optics o,int c){return Optics.contains(o.info.get(REQUEST_AVAILABLE_CAPABILITIES),c);}
    public boolean ready(String route,boolean video){
        JSONObject j=evidence(route);
        return !j.has("error") && j.optBoolean("PREVIEW_VERIFIED") && j.optBoolean("released") && j.optBoolean(video?"VIDEO_VERIFIED":"PHOTO_VERIFIED");
    }
    private int score(Optics o,boolean video,boolean pro,Size size,int fps){
        JSONObject t=evidence(o.id);
        int s=o.id.equals(reference)?10:0;
        if(video)s+=EndpointHints.videoAdjustment(o);
        if(o.logical)s+=16;
        if(t.has("encodedFps")&&video&&Math.abs(t.optDouble("encodedFps")-30)>2)s-=20;
        boolean wide=false,tele=false,normal=false;
        for(String id:o.physical){
            Optics child=all.get(id);
            if(child==null||child.base<=0||!child.imaging)continue;
            wide|=child.base<.85f;tele|=child.base>1.3f;normal|=Math.abs(child.base-1)<.1f;
        }
        s+=(wide?10:0)+(normal?15:0)+(tele?16:0)+(override(o)?5:0);
        if(cap(o,REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR))s+=pro?26:2;
        if(!video && cap(o,REQUEST_AVAILABLE_CAPABILITIES_RAW))s+=3;
        if(Build.VERSION.SDK_INT>=33&&cap(o,REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT))s+=2;
        if(video){
            if(Optics.contains(o.info.get(CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES),1))s+=4;
            StreamConfigurationMap m=o.info.get(SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes=m.getOutputSizes(MediaRecorder.class);
            if(sizes==null||sizes.length==0)return -999;
            if(size!=null&&!Arrays.asList(sizes).contains(size))s-=90;
            Range<Integer>[] rates=o.info.get(CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            if(rates!=null)for(Range<Integer> r:rates)if(r.contains(fps)){s+=10;break;}
        }
        if(ready(o.id,video))s+=14;
        if(t.optBoolean("autoSwitch"))s+=5;
        if(t.optBoolean("OPEN_VERIFIED"))s+=2;
        if(t.optBoolean("FAILED")&&!ready(o.id,video))s-=120;
        if(t.has("firstMs"))s-=Math.min(8,t.optInt("firstMs")/200);
        if(t.has("released")&&!t.optBoolean("released"))s-=60;
        if(t.optDouble("sensorFps",30)<18)s-=10;
        return s;
    }
    public List<String> ranked(boolean video,boolean pro,Size size,int fps){
        List<String> ids=new ArrayList<>();
        Map<String,Integer> scores=new HashMap<>();
        for(Optics o:all.values())if(o.back&&o.imaging&&(o.direct||(supplemental(o)&&o.logical&&(ready(o.id,video)||EndpointHints.testedLogical(o)&&!evidence(o.id).optBoolean("FAILED"))))){
            if(!o.logical && reference!=null&&!o.id.equals(reference)&&all.get(reference).logical)continue;
            int n=score(o,video,pro,size,fps);
            if(n>-999){ids.add(o.id);scores.put(o.id,n);}
        }
        Collections.sort(ids,(a,b)->Integer.compare(scores.get(b),scores.get(a)));
        return ids;
    }
    public JSONObject summary()throws Exception{
        JSONObject out=new JSONObject().put("public",new JSONArray(listed)).put("unreadable",new JSONObject(unreadable))
             .put("scope",fingerprint).put("reference",reference);
        JSONObject modes=new JSONObject(),routes=new JSONObject(),coverage=new JSONObject();
        for(boolean video:new boolean[]{false,true})for(boolean pro:new boolean[]{false,true}){
            JSONArray order=new JSONArray();
            Size sz=new Size(1920,1080);
            for(String id:ranked(video,pro,sz,30))order.put(new JSONObject().put("id",id).put("score",score(all.get(id),video,pro,sz,30)));
            modes.put((pro?"pro":"auto")+(video?"Video1080p30":"Photo"),order);
        }
        for(Optics o:all.values())if(o.logical){
            JSONObject lenses=new JSONObject();
            for(String id:o.physical){
                Optics c=all.get(id);
                lenses.put(id,c==null||c.base<=0?"UNKNOWN":c.base<.85?"wide":c.base>1.3?"tele":"main-range");
            }
            coverage.put(o.id,new JSONObject().put("physical",lenses).put("multiResolution",new JSONArray(o.multi))
                .put("videoAdjustment",EndpointHints.videoAdjustment(o)).put("bindAllowed",EndpointHints.allowBind(o)).put("allowLiveDirect",EndpointHints.liveDirect(o))
                .put("override",override(o)).put("manual",cap(o,REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR))
                .put("highSpeed",cap(o,REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO)));
        }
        for(String route:trials().keySet()){
            JSONObject t=evidence(route);
            if(t.length()>0&&all.containsKey(route)&&!EndpointHints.liveDirect(all.get(route)))t.put("restricted","实录后释放耗时异常，仅供诊断");routes.put(route,t.length()==0?"UNKNOWN":t);
        }
        JSONObject actual=new JSONObject();
        for(Map.Entry<String,?> item:store.getAll().entrySet())
            if(item.getKey().startsWith("run:"))actual.put(item.getKey().substring(4),item.getValue());
        out.put("recorded",actual);
        return out.put("selection","可用输出、物理覆盖、手动与防抖、变焦、首帧、实测出片与释放。录像排序示例采用 1080p30。特殊入口只在匹配固件或实测后自动使用。")
             .put("ranking",modes).put("logical",coverage).put("tests",routes);
    }
    public static void session(CameraDevice device,List<android.view.Surface> surfaces,String bind,
                               CameraCaptureSession.StateCallback callback,Handler h)throws CameraAccessException{
        if(bind==null){device.createCaptureSession(surfaces,callback,h);return;}
        if(Build.VERSION.SDK_INT<28)throw new IllegalArgumentException("physical outputs require API 28");
        List<OutputConfiguration> outputs=new ArrayList<>();
        for(android.view.Surface s:surfaces){
            OutputConfiguration out=new OutputConfiguration(s);out.setPhysicalCameraId(bind);outputs.add(out);
        }
        device.createCaptureSessionByOutputConfigurations(outputs,callback,h);
    }
    public static CaptureResult actual(TotalCaptureResult r,String bind){
        if(bind==null)return r;
        if(Build.VERSION.SDK_INT>=31)return r.getPhysicalCameraTotalResults().get(bind);
        if(Build.VERSION.SDK_INT>=28)return r.getPhysicalCameraResults().get(bind);
        return null;
    }
    public static boolean matches(TotalCaptureResult r,Optics target,String bind){
        if(target==null)return false;
        CaptureResult info=actual(r,bind);
        String active=Build.VERSION.SDK_INT>=29?r.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID):null;
        if(bind==null && ((!target.direct&&!EndpointHints.reportedTele(target))||target.logical||active!=null&&!active.equals(target.id)))return false;
        if(info==null && target.id.equals(active))info=r;
        Float focal=info==null?null:info.get(CaptureResult.LENS_FOCAL_LENGTH);
        float[] f=target.info.get(LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        if(f!=null&&focal!=null)for(float x:f)if(Math.abs(x-focal)<=Math.max(.03f,.015f*x))return true;
        return false;
    }
}
