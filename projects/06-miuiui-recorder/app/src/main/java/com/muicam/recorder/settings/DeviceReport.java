package com.miuicam.recorder.settings;

import android.content.*;
import android.os.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.graphics.*;
import android.util.*;
import android.view.*;
import java.util.*;
import org.json.*;
import com.miuicam.recorder.BuildConfig;
import com.miuicam.recorder.engine.*;
import static android.hardware.camera2.CameraCharacteristics.*;

final class DeviceReport {
    private static JSONArray array(Object a)throws JSONException{
        JSONArray result=new JSONArray();
        if(a!=null)for(int i=0;i<java.lang.reflect.Array.getLength(a);i++){
            Object o=java.lang.reflect.Array.get(a,i);
            result.put(o instanceof Number?o:String.valueOf(o));
        }
        return result;
    }
    static JSONObject collect(Context context, CameraCatalog catalog)throws Exception{
        JSONObject root=new JSONObject().put("schema",2).put("generatedUtcMs",System.currentTimeMillis()).put("app",BuildConfig.VERSION_NAME);
        root.put("device",new JSONObject().put("model",Build.MODEL).put("android",Build.VERSION.RELEASE)
            .put("sdk",Build.VERSION.SDK_INT).put("build",Build.DISPLAY).put("soc",Build.VERSION.SDK_INT>=31?Build.SOC_MODEL:Build.HARDWARE));
        root.put("status",new JSONObject().put("declared","设备声明支持，尚未验证组合").put("verified","实际验证支持，仅限记录的会话或成片")
            .put("failed","实际验证失败").put("unsupported","不支持").put("unknown","未知或无法读取")
            .put("latency","触摸、目标和提交使用 uptime ms。匹配回调指同倍率首个结果，可能提前。传感器、GL 和成片独立计时，实际显示时刻未知")
            .put("metrics","最近一次相机运行记录。UI 按交互期 FrameMetrics 去重 VSYNC 计数，预览由 GL 计数，video.config 为目标帧率。GPU 补帧关闭"));
        CameraManager cm=context.getSystemService(CameraManager.class);
        JSONObject cameras=new JSONObject();root.put("cameras",cameras);
        try{
            if(catalog==null)throw new IllegalStateException("Camera catalog unavailable");
            String main=catalog.reference;
            root.put("identity",new JSONObject().put("package",context.getPackageName()).put("label",context.getApplicationInfo().loadLabel(context.getPackageManager()))
                .put("flavor",BuildConfig.FLAVOR).put("buildType",BuildConfig.BUILD_TYPE).put("versionCode",BuildConfig.VERSION_CODE).put("device",Build.DEVICE).put("firmware",Build.VERSION.INCREMENTAL));
            root.put("catalog",catalog.summary());
            root.put("reference",main);
            for(Optics lens:catalog.all.values()){
                JSONObject j=new JSONObject();cameras.put(lens.id,j);
                try{
                    CameraCharacteristics c=lens.info;
                    JSONArray parents=new JSONArray();
                    for(Optics parent:catalog.all.values())if(parent.physical.contains(lens.id))parents.put(parent.id);
                    JSONArray state=new JSONArray().put("DISCOVERED").put("CHARACTERISTICS_READABLE");
                    if(lens.direct||catalog.supplemental(lens))state.put("DIRECT_OPEN_CANDIDATE");
                    for(String[] pair:catalog.trials().values())if(lens.id.equals(pair[1])){state.put("PHYSICAL_BIND_CANDIDATE");break;}
                    j.put("state",state).put("parents",parents).put("multiIds",new JSONArray(lens.multi))
                     .put("rawEquivalentMm",lens.rawMm).put("nativeEstimate",lens.base).put("switchRatio",JSONObject.NULL)
                     .put("zoomOverride",CameraCatalog.override(lens));
                    j.put("status","declared").put("physicalIds",new JSONArray(lens.physical)).put("logical",lens.logical)
                     .put("access",lens.direct?"public ID":catalog.supplemental(lens)?"设备报告 · 非公开候选":"非公开 ID")
                     .put("lock",lens.imaging&&!lens.logical&&lens.base>0?((lens.direct||catalog.supplemental(lens))?"独立候选":parents.length()>0?"绑定候选":"未知"):"自动")
                     .put("imaging",lens.imaging).put("equivMm",lens.equivalent>0?lens.equivalent:JSONObject.NULL)
                     .put("relative",lens.base>0?lens.base:JSONObject.NULL).put("minZoom",lens.min).put("maxZoom",lens.max);
                    JSONObject meta=new JSONObject();j.put("characteristics",meta);
                    List<CameraCharacteristics.Key<?>> keys=new ArrayList<>(Arrays.asList(INFO_SUPPORTED_HARDWARE_LEVEL,REQUEST_AVAILABLE_CAPABILITIES,
                            LENS_FACING,SENSOR_ORIENTATION,SENSOR_INFO_SENSITIVITY_RANGE,SENSOR_INFO_EXPOSURE_TIME_RANGE,
                            CONTROL_AE_COMPENSATION_RANGE,CONTROL_AE_COMPENSATION_STEP,CONTROL_AF_AVAILABLE_MODES,CONTROL_AWB_AVAILABLE_MODES,
                            LENS_INFO_MINIMUM_FOCUS_DISTANCE,LENS_INFO_AVAILABLE_APERTURES,LENS_INTRINSIC_CALIBRATION,LENS_POSE_TRANSLATION,CONTROL_MAX_REGIONS_AE,CONTROL_MAX_REGIONS_AF,CONTROL_MAX_REGIONS_AWB,
                            FLASH_INFO_AVAILABLE,LENS_INFO_AVAILABLE_FOCAL_LENGTHS,SENSOR_INFO_PHYSICAL_SIZE,SENSOR_INFO_ACTIVE_ARRAY_SIZE,
                            SENSOR_INFO_PIXEL_ARRAY_SIZE,CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES,SCALER_AVAILABLE_MAX_DIGITAL_ZOOM,
                            CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES,LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION,REQUEST_MAX_NUM_OUTPUT_PROC,
                            REQUEST_MAX_NUM_OUTPUT_PROC_STALLING,CONTROL_AE_AVAILABLE_MODES));
                    if(Build.VERSION.SDK_INT>=30)keys.add(CONTROL_ZOOM_RATIO_RANGE);
                    if(Build.VERSION.SDK_INT>=34)keys.add(CONTROL_AVAILABLE_SETTINGS_OVERRIDES);
                    if(Build.VERSION.SDK_INT>=36)keys.add(CONTROL_AE_AVAILABLE_PRIORITY_MODES);
                    for(CameraCharacteristics.Key<?> k:keys)try{
                        Object value=c.get(k);
                        meta.put(k.getName(),value==null?JSONObject.NULL:value.getClass().isArray()?array(value):String.valueOf(value));
                    }catch(RuntimeException e){meta.put(k.getName(),JSONObject.NULL);}
                    if(Build.VERSION.SDK_INT>=28&&lens.logical){
                        JSONArray physicalKeys=new JSONArray();
                        List<CaptureRequest.Key<?>> available=c.getAvailablePhysicalCameraRequestKeys();
                        if(available!=null)for(CaptureRequest.Key<?> key:available)if(key.getName().startsWith("android."))physicalKeys.put(key.getName());
                        j.put("physicalRequestKeys",physicalKeys);
                        j.put("physicalControl",physicalKeys.length()==0?"未声明独立物理请求键，保留自动切换":"独立输出组合尚未验证，保留自动切换");
                    }
                    int[] caps=c.get(REQUEST_AVAILABLE_CAPABILITIES);
                    j.put("manualSensor",Optics.contains(caps,REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR))
                     .put("raw",Optics.contains(caps,REQUEST_AVAILABLE_CAPABILITIES_RAW))
                     .put("manualFocus",c.get(LENS_INFO_MINIMUM_FOCUS_DISTANCE)!=null&&c.get(LENS_INFO_MINIMUM_FOCUS_DISTANCE)>0&&Optics.contains(c.get(CONTROL_AF_AVAILABLE_MODES),0));
                    JSONArray req=new JSONArray(),res=new JSONArray();
                    for(CaptureRequest.Key<?> k:c.getAvailableCaptureRequestKeys())if(k.getName().startsWith("android."))req.put(k.getName());
                    for(CaptureResult.Key<?> k:c.getAvailableCaptureResultKeys())if(k.getName().startsWith("android."))res.put(k.getName());
                    j.put("request",req).put("result",res);
                    StreamConfigurationMap m=c.get(SCALER_STREAM_CONFIGURATION_MAP);
                    if(m==null)continue;
                    j.put("jpeg",array(m.getOutputSizes(ImageFormat.JPEG))).put("yuv",array(m.getOutputSizes(ImageFormat.YUV_420_888)))
                     .put("rawSizes",array(m.getOutputSizes(ImageFormat.RAW_SENSOR))).put("preview",array(m.getOutputSizes(SurfaceTexture.class)))
                     .put("recorder",array(m.getOutputSizes(MediaRecorder.class))).put("longStallJPEG",array(m.getHighResolutionOutputSizes(ImageFormat.JPEG)));
                    long heap=Runtime.getRuntime().maxMemory();
                    Set<Size> manual=new LinkedHashSet<>();
                    for(Size[] list:new Size[][]{m.getOutputSizes(ImageFormat.JPEG),m.getHighResolutionOutputSizes(ImageFormat.JPEG)}){
                        if(list!=null)for(Size s:list)if(s!=null&&PhotoLimits.candidate(s.getWidth(),s.getHeight(),heap))manual.add(s);
                    }
                    j.put("manualJpegCandidates",array(manual.toArray())).put("heapLimitBytes",heap);
                    j.put("jpegPolicy","常规与高分辨率单拍合并去重，4:3 容差 1%，受内存限制。候选需实际拍照验证，录像抓拍独立选取。");
                    if(Build.VERSION.SDK_INT>=31){
                        try{
                            StreamConfigurationMap high=c.get(SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION);
                            j.put("maximumMapReported",high!=null);
                            if(high!=null)j.put("maximumJPEG",array(high.getOutputSizes(ImageFormat.JPEG)))
                                .put("maximumLongStallJPEG",array(high.getHighResolutionOutputSizes(ImageFormat.JPEG)));
                        }catch(RuntimeException unavailable){j.put("maximumMapStatus","未知 · "+unavailable.getClass().getSimpleName());}
                    }
                    JSONObject durations=new JSONObject();j.put("normalRecorderMinFrameNs",durations);
                    Size[] record=m.getOutputSizes(MediaRecorder.class);
                    if(record!=null)for(Size s:record)try{durations.put(s.toString(),m.getOutputMinFrameDuration(MediaRecorder.class,s));}catch(Exception ignored){}
                    JSONObject highSpeed=new JSONObject();j.put("highSpeed",highSpeed);
                    for(Size s:m.getHighSpeedVideoSizes())highSpeed.put(s.toString(),array(m.getHighSpeedVideoFpsRangesFor(s)));
                }catch(Exception e){j.put("partial","unknown · "+e.getClass().getSimpleName());}
            }
        }catch(Exception unavailable){root.put("cameraStatus","unknown");}
        JSONArray enc=new JSONArray();root.put("encoders",enc);
        try{
            for(MediaCodecInfo info:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos())if(info.isEncoder())
                for(String mime:info.getSupportedTypes())if(mime.equals("video/avc")||mime.equals("video/hevc"))try{
                    MediaCodecInfo.VideoCapabilities v=info.getCapabilitiesForType(mime).getVideoCapabilities();
                    JSONObject rates=new JSONObject();
                    for(int h:new int[]{720,1080,1440,2160,4320})if(v.isSizeSupported(h*16/9,h))rates.put(h*16/9+"x"+h,v.getSupportedFrameRatesFor(h*16/9,h).toString());
                    enc.put(new JSONObject().put("name",info.getName()).put("mime",mime).put("widths",v.getSupportedWidths().toString())
                        .put("heights",v.getSupportedHeights().toString()).put("ratesBySize",rates));
                }catch(Exception ignored){}
        }catch(Exception e){root.put("codecStatus","unknown");}
        JSONArray audio=new JSONArray();root.put("inputs",audio);
        try{for(AudioDeviceInfo dev:context.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_INPUTS)){
            int type=dev.getType();
            audio.put(new JSONObject().put("type",type).put("builtin",type==AudioDeviceInfo.TYPE_BUILTIN_MIC)
                .put("usb",type==AudioDeviceInfo.TYPE_USB_DEVICE||type==AudioDeviceInfo.TYPE_USB_HEADSET)
                .put("id",dev.getId()).put("positionMasks",array(dev.getChannelMasks())).put("indexMasks",array(dev.getChannelIndexMasks())).put("encodings",array(dev.getEncodings())).put("rates",array(dev.getSampleRates())).put("channels",array(dev.getChannelCounts())));
        }}catch(Exception e){root.put("inputStatus","unknown");}
        try{root.put("usb",AudioChecks.usb(context));}catch(Exception|LinkageError e){root.put("usbStatus","unknown");}
        JSONObject runtime=SessionStats.snapshot();
        root.put("runtime",runtime);
        try{
            Display screen=context.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            runtime.put("display.reportHz",screen.getRefreshRate());
            JSONArray modes=new JSONArray();
            for(Display.Mode mode:screen.getSupportedModes())modes.put(new JSONObject()
                .put("width",mode.getPhysicalWidth()).put("height",mode.getPhysicalHeight()).put("hz",mode.getRefreshRate()));
            root.put("displayModes",modes);
        }catch(RuntimeException e){root.put("displayStatus","unknown");}
        JSONObject validation=new JSONObject();root.put("validation",validation);
        for(Iterator<String> it=runtime.keys();it.hasNext();){
            String key=it.next();
            if(key.startsWith("verified."))validation.put(key,"verified");
            if(key.startsWith("session."))validation.put(key,runtime.optString(key).contains("失败")?"failed":"sessionCreated");
        }
        root.getJSONObject("status").put("sessionCreated","仅会话建立，成片另行验证")
            .put("display","display.observedHz 来自交互结束时，display.reportHz 为生成报告时的系统值")
            .put("capture","request 与 result 为最近一次请求和回读。video.record 开头为最近录制尝试，output 为最近读取的文件")
            .put("audio","按 audio.captureSessions 与 recordingTakes 关联。runtime 为独立历史，output.audio 只代表 MediaExtractor 结果，ipcm 以 sampleEntry 和 pcmVerification 为准")
            .put("counts","receivedFrames 为原始有效整帧，deliveredFrames 为该窗口输入，analyzedFrames 每声道上限 192000。补偿帧单列，时间单位 ns 使用 BOOTTIME。")
            .put("video","GL 耗时包括提交与等待。video.candidates 是能力筛选结果，非成片证明")
            .put("glass","0–2 为不同降采样等级，3 为轻量模式，4 为静态底色");
        com.miuicam.recorder.engine.AudioJournal.instance.append(root);
        return root;
    }
}