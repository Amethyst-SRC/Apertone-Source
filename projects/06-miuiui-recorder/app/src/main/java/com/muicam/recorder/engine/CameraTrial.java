package com.miuicam.recorder.engine;

import android.content.*;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.*;
import android.util.*;
import android.view.Surface;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import static android.hardware.camera2.CameraCharacteristics.*;

/** Isolated bounded hardware check. Never requests an audio source or publishes test files. */
public final class CameraTrial {
    private final CameraCatalog catalog;
    private final Context ctx;
    private final String id,bind,path;
    private final Optics sensor,parent;
    private final HandlerThread thread=new HandlerThread("camera-check-callbacks");
    private Handler h;
    private final AtomicReference<CameraDevice> opened=new AtomicReference<>();
    private final CountDownLatch open=new CountDownLatch(1),closed=new CountDownLatch(1);
    private final JSONObject log=new JSONObject();
    private final BlockingQueue<TotalCaptureResult> frames=new ArrayBlockingQueue<>(64);
    private final AtomicInteger images=new AtomicInteger();
    private volatile boolean done;
    private volatile String error;
    private ImageReader preview,jpeg;
    private CameraCaptureSession session;
    private final AtomicBoolean cancel;
    private long start;
    private volatile long firstImage;
    private boolean identified;
    public CameraTrial(Context ctx,CameraCatalog catalog,String id,String bind,AtomicBoolean cancel){
        this.ctx=ctx.getApplicationContext();this.catalog=catalog;this.id=id;this.bind=bind;this.cancel=cancel;
        parent=catalog.all.get(id);sensor=bind==null?parent:catalog.all.get(bind);
        path=CameraCatalog.key(id,bind);
        if(!catalog.trials().containsKey(path))throw new IllegalArgumentException("not a candidate");
    }
    public static boolean busy(Context c){
        if(CameraCatalog.cameraBusy||RecordingAudio.owned())return true;
        try{return Build.VERSION.SDK_INT>=24&&!c.getSystemService(AudioManager.class).getActiveRecordingConfigurations().isEmpty();}
        catch(RuntimeException e){return true;}
    }
    private void check()throws IOException{
        if(cancel.get()||error!=null)throw new IOException(error==null?"cancel":error);
    }
    private void put(String key,Object value){try{log.put(key,value);}catch(JSONException ignored){}}
    private long now(){return SystemClock.elapsedRealtime();}
    private void waitFor(CountDownLatch latch,int ms,String stage)throws Exception{
        long end=now()+ms;
        while(!latch.await(50,TimeUnit.MILLISECONDS)){
            check();if(now()>end)throw new IOException(stage+" timeout");
        }
        check();
    }
    private static String reason(Exception e){
        return e.getClass()==IOException.class?e.getMessage():e.getClass().getSimpleName()+
            (e instanceof CameraAccessException?" "+((CameraAccessException)e).getReason():"");
    }
    private Size choose(Size[] sizes,int w,int height)throws IOException{
        if(sizes==null||sizes.length==0)throw new IOException("no sizes");
        Size choice=null;long min=Long.MAX_VALUE;
        for(Size s:sizes){
            long d=Math.abs(s.getWidth()-w)+Math.abs(s.getHeight()-height);
            if(d<min){min=d;choice=s;}
        }
        return choice;
    }
    private void stop(){
        if(session!=null){try{session.close();}catch(Exception ignored){}session=null;}
    }
    private void configure(Surface other)throws Exception{
        stop();check();
        List<Surface> list=new ArrayList<>();list.add(preview.getSurface());if(other!=null)list.add(other);
        CountDownLatch ready=new CountDownLatch(1);
        AtomicReference<CameraCaptureSession> result=new AtomicReference<>();
        CameraCatalog.session(opened.get(),list,bind,new CameraCaptureSession.StateCallback(){
            public void onConfigured(CameraCaptureSession s){if(done)s.close();else result.set(s);ready.countDown();}
            public void onConfigureFailed(CameraCaptureSession s){s.close();ready.countDown();}
        },h);
        waitFor(ready,3500,"configure");session=result.get();
        if(session==null)throw new IOException("configure failed");
    }
    private final CameraCaptureSession.CaptureCallback reader=new CameraCaptureSession.CaptureCallback(){
        @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult r){
            frames.offer(r);
        }
    };
    private CaptureRequest.Builder request(int type,Surface target)throws Exception{
        CaptureRequest.Builder q=opened.get().createCaptureRequest(type);
        if(type!=CameraDevice.TEMPLATE_STILL_CAPTURE)q.addTarget(preview.getSurface());
        if(target!=null)q.addTarget(target);
        if(type!=CameraDevice.TEMPLATE_STILL_CAPTURE){
            Range<Integer>[] rates=parent.info.get(CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            if(rates!=null)for(Range<Integer> r:rates)if(r.getLower()==30&&r.getUpper()==30){q.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,r);break;}
        }
        return q;
    }
    private TotalCaptureResult runFrames(CaptureRequest.Builder b,int count,JSONObject sample)throws Exception{
        CaptureRequest q=b.build();
        frames.clear();long sent=now();
        session.setRepeatingRequest(q,reader,h);
        int n=0,match=0,consecutive=0;long first=0,last=0;
        String identity=null;
        TotalCaptureResult r=null;
        long limit=sent+3500;
        while(n<count){
            check();if(now()>limit)throw new IOException("result timeout");
            TotalCaptureResult f=frames.poll(80,TimeUnit.MILLISECONDS);
            if(f==null)continue;
            Float ratio=Build.VERSION.SDK_INT>=30?f.get(CaptureResult.CONTROL_ZOOM_RATIO):null;
            if(ratio!=null && sample!=null && !sample.has("appliedMs") && Math.abs(sample.optDouble("target",-100)-ratio)<.01){
                sample.put("appliedMs",now()-sent).put("earlierRequest",f.getRequest()!=q);
            }
            if(f.getRequest()!=q)continue;
            r=f;
            Long ts=r.get(CaptureResult.SENSOR_TIMESTAMP);
            if(ts!=null){if(n==0)first=ts;last=ts;}
            if(CameraCatalog.matches(r,sensor,bind))match++;
            String actual=LensRouter.actual(catalog,id,bind,r);
            consecutive=actual==null?0:actual.equals(identity)?consecutive+1:1;
            identity=actual;
            if(n==0&&sample!=null)sample.put("responseMs",now()-sent);
            n++;
        }
        if(sample!=null){
            CaptureResult real=CameraCatalog.actual(r,bind);
            if(real==null)real=r;
            sample.put("focal",real.get(CaptureResult.LENS_FOCAL_LENGTH)).put("matched",match)
                .put("crop",String.valueOf(real.get(CaptureResult.SCALER_CROP_REGION)))
                .put("iso",real.get(CaptureResult.SENSOR_SENSITIVITY)).put("exposure",real.get(CaptureResult.SENSOR_EXPOSURE_TIME))
                .put("awbMode",real.get(CaptureResult.CONTROL_AWB_MODE)).put("awbState",real.get(CaptureResult.CONTROL_AWB_STATE));
            if(Build.VERSION.SDK_INT>=29)sample.put("active",r.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID));
            sample.put("observed",identity).put("stableSamples",consecutive);
            if(Build.VERSION.SDK_INT>=30)sample.put("ratio",r.get(CaptureResult.CONTROL_ZOOM_RATIO));
            if(Build.VERSION.SDK_INT>=34)sample.put("overrideResult",r.get(CaptureResult.CONTROL_SETTINGS_OVERRIDE));
            if(first>0&&last>first)sample.put("sensorFps",1e9*(count-1)/(last-first));
        }
        identified=parent.logical&&bind==null||match>=Math.min(6,count);
        return r;
    }
    private void zoom()throws Exception{
        if(bind!=null||Build.VERSION.SDK_INT<30||!parent.logical||!parent.info.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_ZOOM_RATIO))return;
        JSONArray steps=new JSONArray();put("zoom",steps);
        Set<String> active=new HashSet<>();
        float high=Math.min(5f,parent.max),low=parent.min;
        TreeSet<Float> targets=new TreeSet<>();
        targets.add(low);targets.add(1f);targets.add(high);
        for(String child:parent.physical){
            Optics o=catalog.all.get(child);
            if(o!=null&&o.imaging&&o.base>1.3f&&o.base<parent.max){
                targets.add(o.base);
                // Some HALs switch above the optical estimate. Sample nearby labelled stops,
                // never silently multiply the user's requested zoom in normal shooting.
                for(float step:new float[]{1.055f,1.13f,1.22f}){
                    float x=Math.round(o.base*step*10)/10f;
                    if(x>o.base && x<=parent.max)targets.add(x);
                }
            }
        }
        ArrayList<Float> sequence=new ArrayList<>(targets);
        sequence.add(1f);
        for(int pass=0;pass<(CameraCatalog.override(parent)?2:1);pass++){
            for(float z:sequence){
                CaptureRequest.Builder q=request(CameraDevice.TEMPLATE_PREVIEW,null);
                q.set(CaptureRequest.CONTROL_ZOOM_RATIO,z);
                if(Build.VERSION.SDK_INT>=34 && CameraCatalog.override(parent))q.set(CaptureRequest.CONTROL_SETTINGS_OVERRIDE,pass);
                JSONObject step=new JSONObject().put("target",z).put("overrideRequest",pass);
                steps.put(step);
                runFrames(q,18,step);
                if(step.has("observed")&&step.optInt("stableSamples")>=5)active.add(step.optString("observed"));
            }
        }
        put("autoSwitch",active.size()>1);
        put("observedIds",new JSONArray(active));
    }
    private void manual(TotalCaptureResult initial)throws Exception{
        if(!parent.logical||bind!=null)return;
        CaptureRequest.Builder q=request(CameraDevice.TEMPLATE_PREVIEW,null);
        JSONObject m=new JSONObject();put("manual",m);
        Long ns=initial.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer iso=initial.get(CaptureResult.SENSOR_SENSITIVITY);
        Range<Long> range=parent.info.get(SENSOR_INFO_EXPOSURE_TIME_RANGE);
        if(Optics.contains(parent.info.get(REQUEST_AVAILABLE_CAPABILITIES),REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)&&ns!=null&&iso!=null&&range!=null){
            long target=range.clamp(Math.min(20000000L,ns/2));
            q.set(CaptureRequest.CONTROL_AE_MODE,0);q.set(CaptureRequest.SENSOR_EXPOSURE_TIME,target);
            q.set(CaptureRequest.SENSOR_SENSITIVITY,iso);
            m.put("requestedNs",target).put("requestedISO",iso);
        }
        if(Optics.contains(parent.info.get(CONTROL_AWB_AVAILABLE_MODES),CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT)){
            q.set(CaptureRequest.CONTROL_AWB_MODE,CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT);
            m.put("requestedAWB",CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT);
        }
        if(m.length()>0)runFrames(q,10,m);
    }
    private void photo()throws Exception{
        if(jpeg==null)throw new IOException("JPEG unavailable");
        CountDownLatch got=new CountDownLatch(1);
        AtomicInteger bytes=new AtomicInteger();
        jpeg.setOnImageAvailableListener(src->{
            try(Image image=src.acquireLatestImage()){
                if(image==null)return;
                ByteBuffer data=image.getPlanes()[0].getBuffer();
                BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
                byte[] b=new byte[data.remaining()];data.get(b);
                BitmapFactory.decodeByteArray(b,0,b.length,opts);
                if(opts.outWidth>0&&opts.outHeight>0)bytes.set(b.length);
            }catch(Exception ignored){}finally{got.countDown();}
        },h);
        CountDownLatch metadata=new CountDownLatch(1);
        AtomicBoolean identity=new AtomicBoolean();
        session.capture(request(CameraDevice.TEMPLATE_STILL_CAPTURE,jpeg.getSurface()).build(),new CameraCaptureSession.CaptureCallback(){
            @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult r){
                identity.set(bind==null&&parent.logical||CameraCatalog.matches(r,sensor,bind));metadata.countDown();
            }
        },h);
        waitFor(got,3500,"JPEG");waitFor(metadata,1800,"JPEG metadata");
        put("photoBytes",bytes.get());put("photoIdentity",identity.get());
        put("PHOTO_VERIFIED",bytes.get()>0&&identity.get());
    }
    private void video(StreamConfigurationMap map)throws Exception{
        Size size=choose(map.getOutputSizes(MediaRecorder.class),1920,1080);
        put("videoSize",size.toString());
        stop();
        File temp=File.createTempFile("camera-check-",".mp4",ctx.getCacheDir());
        MediaRecorder recorder=new MediaRecorder();
        try{
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.setVideoSize(size.getWidth(),size.getHeight());recorder.setVideoFrameRate(30);
            recorder.setVideoEncodingBitRate(8000000);recorder.setOutputFile(temp.getAbsolutePath());recorder.prepare();
            Surface out=recorder.getSurface();
            configure(out);
            JSONObject detail=new JSONObject();put("record",detail);
            recorder.start();
            runFrames(request(CameraDevice.TEMPLATE_RECORD,out),38,detail);
            session.stopRepeating();
            recorder.stop();stop();
            MediaExtractor ex=new MediaExtractor();
            try{
                ex.setDataSource(temp.getAbsolutePath());ex.selectTrack(0);
                MediaFormat f=ex.getTrackFormat(0);
                long first=ex.getSampleTime(),last=first;int samples=0;
                while(ex.getSampleTime()>=0){samples++;last=Math.max(last,ex.getSampleTime());if(!ex.advance())break;}
                put("videoSamples",samples);put("videoIdentity",identified);
                if(last>first)put("encodedFps",1e6*(samples-1)/(last-first));
                put("VIDEO_VERIFIED",identified&&samples>=20&&last>first&&Math.abs(1e6*(samples-1)/(last-first)-30)<2&&size.getWidth()==f.getInteger(MediaFormat.KEY_WIDTH)
                    &&size.getHeight()==f.getInteger(MediaFormat.KEY_HEIGHT));
            }finally{ex.release();}
        }finally{
            stop();try{recorder.release();}finally{if(!temp.delete())put("tempCleanup",false);}
        }
    }
    public JSONObject run(boolean full){
        thread.start();h=new Handler(thread.getLooper());
        start=now();
        try{
            check();
            CameraManager manager=ctx.getSystemService(CameraManager.class);
            if(ctx.checkSelfPermission(android.Manifest.permission.CAMERA)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                throw new SecurityException("未授权相机");
            manager.openCamera(id,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice d){opened.set(d);if(done)d.close();open.countDown();}
                public void onDisconnected(CameraDevice d){error="disconnected";d.close();open.countDown();}
                public void onError(CameraDevice d,int n){error="device "+n;d.close();open.countDown();}
                public void onClosed(CameraDevice d){closed.countDown();}
            },h);
            waitFor(open,4000,"open");
            put("OPEN_VERIFIED",true);put("openMs",now()-start);
            StreamConfigurationMap map=sensor.info.get(SCALER_STREAM_CONFIGURATION_MAP);
            Size y=choose(map.getOutputSizes(ImageFormat.YUV_420_888),640,480);
            put("previewSize",y.toString());
            preview=ImageReader.newInstance(y.getWidth(),y.getHeight(),ImageFormat.YUV_420_888,3);
            preview.setOnImageAvailableListener(src->{
                try(Image image=src.acquireLatestImage()){
                    if(image!=null && image.getPlanes()[0].getBuffer().remaining()>0 && images.incrementAndGet()==1)firstImage=now();
                }catch(Exception ignored){}
            },h);
            try{
                Size j=choose(map.getOutputSizes(ImageFormat.JPEG),1440,1080);
                put("photoSize",j.toString());
                jpeg=ImageReader.newInstance(j.getWidth(),j.getHeight(),ImageFormat.JPEG,2);
                configure(jpeg.getSurface());
            }catch(Exception unavailable){
                put("photoConfigError",reason(unavailable));if(jpeg!=null)jpeg.close();jpeg=null;configure(null);
            }
            JSONObject previewStats=new JSONObject();put("preview",previewStats);
            TotalCaptureResult initial=runFrames(request(CameraDevice.TEMPLATE_PREVIEW,null),18,previewStats);
            put("sensorFps",previewStats.opt("sensorFps"));put("images",images.get());
            if(firstImage>0)put("firstMs",firstImage-start);
            put("PREVIEW_VERIFIED",images.get()>=6&&identified);
            if(full)try{manual(initial);zoom();}catch(Exception e){put("controlError",reason(e));}
            try{
                if(full)runFrames(request(CameraDevice.TEMPLATE_PREVIEW,null),8,null);
                photo();
            }catch(Exception e){put("photoError",reason(e));}
            try{check();video(map);}catch(Exception e){put("videoError",reason(e));}
        }catch(Exception e){put("error",reason(e));}
        finally{
            done=true;
            stop();long before=now();
            CameraDevice device=opened.getAndSet(null);
            if(device!=null){
                try{device.close();put("released",closed.await(1500,TimeUnit.MILLISECONDS));}catch(Exception e){put("released",false);}
                put("closeMs",now()-before);
            }
            if(preview!=null)preview.close();if(jpeg!=null)jpeg.close();
            if(device==null&&open.getCount()!=0)h.postDelayed(thread::quitSafely,5000);
            else thread.quitSafely();
        }
        if(error!=null)put("error",error);
        put("FAILED",log.has("error")||!log.optBoolean("PREVIEW_VERIFIED")||!log.optBoolean("PHOTO_VERIFIED")
                ||!log.optBoolean("VIDEO_VERIFIED")||!log.optBoolean("released"));
        if(!cancel.get())catalog.remember(path,log);
        Log.i("REC_ENDPOINT",path+" "+log);
        return log;
    }
}
