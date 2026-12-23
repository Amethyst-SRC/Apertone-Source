package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.PowerManager;
import android.view.*;
import android.widget.FrameLayout;
import com.miuicam.recorder.BuildConfig;
import com.miuicam.recorder.settings.CameraSettings;

/** A viewfinder-only backdrop. Children never enter the background display list. */
public final class CameraGlassPanel extends FrameLayout {
    public static final int CARD=0x14ffffff, CONTROL=0x19ffffff, DIVIDER=0x16ffffff,
            MUTED=0xaaffffff, PLOT=0x45000000, TRACK=0xff646469, CARD_RADIUS=16;
    private static final int MASK=0xac18181a, FALLBACK=0xe51c1c20, EDGE=0x18ffffff;
    private static final float BLUR_DP=24, SATURATION=1.12f;
    private final CameraSettings settings;
    private final TextureView preview;
    private final View layer;
    private final int[] src=new int[2], dst=new int[2];
    private BlurNode node;
    private int level, late, frames, strikes, draws;
    private boolean active,highRate;

    public void setRecordingRate(int fps){highRate=fps>=50;}
    private long window, previous, next;
    private final PowerManager power;

    public static GradientDrawable rounded(Context c,int color,float dp) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(c.getResources().getDisplayMetrics().density*dp);
        return bg;
    }

    public CameraGlassPanel(Context c,TextureView preview,CameraSettings settings,boolean sheet) {
        super(c);
        this.settings=settings;
        this.preview=preview;
        power=c.getSystemService(PowerManager.class);
        int radius=sheet?25:19;
        GradientDrawable outline=rounded(c,Color.TRANSPARENT,radius);
        outline.setStroke(Math.max(1,Math.round(.55f*getResources().getDisplayMetrics().density)),EDGE);
        setForeground(outline);
        setOutlineProvider(new ViewOutlineProvider(){
            @Override public void getOutline(View v,Outline out) {
                out.setRoundRect(0,0,v.getWidth(),v.getHeight(),radius*getResources().getDisplayMetrics().density);
            }
        });
        setClipToOutline(true);
        layer=new View(c){
            @Override protected void onDraw(Canvas canvas){drawBackdrop(canvas);}
        };
        layer.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(layer,new LayoutParams(-1,-1));
    }

    @Override protected void onVisibilityChanged(View changed,int visibility) {
        super.onVisibilityChanged(changed,visibility);
        if(layer!=null)sync();
    }
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if(layer!=null)sync();
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();sync();}
    @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}

    public void setPanelRadius(float dp){
        float radius=dp*getResources().getDisplayMetrics().density;
        ((GradientDrawable)getForeground()).setCornerRadius(radius);
        setOutlineProvider(new ViewOutlineProvider(){
            @Override public void getOutline(View v,Outline out){
                out.setRoundRect(0,0,v.getWidth(),v.getHeight(),radius);
            }
        });
    }
    private boolean capsule, parameterStrip;
    /** The professional exposure strip and the expanded filter library share this panel. */
    public void setParameterStrip(boolean value) {
        if (parameterStrip == value) return;
        parameterStrip = value;
        layer.invalidate();
    }
    public void asCapsule(){
        capsule=true;setForeground(null);
        setOutlineProvider(new ViewOutlineProvider(){
            @Override public void getOutline(View v,Outline out){
                out.setRoundRect(0,0,v.getWidth(),v.getHeight(),CameraUi.radius(v.getWidth(),v.getHeight()));
            }
        });
    }
    private void sync(){
        if(!isShown() || getWindowVisibility()!=VISIBLE || !isAttachedToWindow()){stop();return;}
        if(active)return;
        active=true;
        String mode=settings.get("camera.glass","自动");
        level=Build.VERSION.SDK_INT<31 || "关闭".equals(mode)?4:
                ("自动".equals(mode)&&power!=null&&power.isPowerSaveMode()?2:0);
        if(highRate && "自动".equals(mode))level=Math.max(level,1);
        if(capsule)level=Math.max(2,level);
        previous=window=next=0;
        strikes=frames=late=draws=0;
        evaluateThermal();
        layer.invalidate();
        com.miuicam.recorder.engine.SessionStats.put("glass.level",level);
        if(level<4)postOnAnimation(tick);
    }
    private void releaseNode(){
        if(node!=null){node.discard();node=null;}
    }
    private void stop(){
        if(!active)return;
        active=false;
        removeCallbacks(tick);
        releaseNode();
        if(BuildConfig.DEBUG)android.util.Log.d("CameraGlass","closed draws="+draws+" level="+level);
    }
    private void evaluateThermal(){
        if(level<4 && Build.VERSION.SDK_INT>=29 && power!=null) {
            try{
                int heat=power.getCurrentThermalStatus();
                if(heat>=PowerManager.THERMAL_STATUS_SEVERE)level=4;
                else if(heat>=PowerManager.THERMAL_STATUS_MODERATE)level=Math.max(level,2);
            }catch(RuntimeException ignored){level=4;}
        }
    }
    // Require consecutive overloaded windows. Keep the lower budget until the next open.
    private final Runnable tick=new Runnable(){
        public void run(){
            if(!active || level>=4)return;
            long now=android.os.SystemClock.uptimeMillis();
            if(window==0)window=now;
            if(previous!=0 && now-previous>26)late++;
            previous=now;
            frames++;
            if(now-window>=1250){
                strikes=late*6>frames?strikes+1:0;
                if(strikes>=2){level++;strikes=0;com.miuicam.recorder.engine.SessionStats.put("glass.level",level);}
                evaluateThermal();
                late=frames=0;
                window=now;
                if(level>=4){releaseNode();layer.invalidate();return;}
            }
            if(now>=next){
                layer.invalidate();
                next=now+(level==0?48:level==1?70:level==2?100:160);
            }
            postOnAnimation(this);
        }
    };

    private void drawBackdrop(Canvas c){
        boolean drawn=false;
        if(active && level<4 && Build.VERSION.SDK_INT>=31 && c.isHardwareAccelerated()
                && preview.isAvailable() && preview.isShown() && preview.getWidth()>0 && preview.getHeight()>0){
            try{
                if(node==null || node.level!=level){
                    releaseNode();
                    node=new BlurNode(level,getResources().getDisplayMetrics().density);
                }
                preview.getLocationInWindow(src);
                layer.getLocationInWindow(dst);
                node.draw(c,preview,src[0]-dst[0],src[1]-dst[1],getWidth(),getHeight());
                drawn=true;
                draws++;
            }catch(RuntimeException | LinkageError | OutOfMemoryError failure){
                level=4;
                releaseNode();
                if(BuildConfig.DEBUG)android.util.Log.w("CameraGlass","Using translucent fallback",failure);
            }
        }
        int tint = parameterStrip ? (drawn ? 0x7818181a : 0xb21c1c20) : (drawn ? MASK : FALLBACK);
        c.drawColor(capsule ? CameraUi.GLASS : tint);
    }

    @android.annotation.TargetApi(31)
    private static final class BlurNode {
        final RenderNode node=new RenderNode("CameraGlassPreview");
        final int step,level,pad;
        BlurNode(int level,float density){
            this.level=level;
            step=level==0?6:level<3?10:16;
            float blur=BLUR_DP*density/step;
            pad=(int)Math.ceil(3*blur);
            RenderEffect effect=RenderEffect.createBlurEffect(blur,blur,Shader.TileMode.CLAMP);
            if(level<3){
                ColorMatrix sat=new ColorMatrix();
                sat.setSaturation(SATURATION);
                effect=RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(sat),effect);
            }
            node.setRenderEffect(effect);
        }
        void draw(Canvas out,TextureView source,int x,int y,int w,int h){
            int width=(w+step-1)/step+pad*2,height=(h+step-1)/step+pad*2;
            node.setPosition(0,0,width,height);
            RecordingCanvas bg=node.beginRecording(width,height);
            try{
                bg.drawColor(Color.BLACK);
                bg.translate(pad,pad);
                bg.scale(1f/step,1f/step);
                bg.translate(x,y);
                source.draw(bg);
            }finally{node.endRecording();}
            int save=out.save();
            try{
                out.scale(step,step);
                out.translate(-pad,-pad);
                out.drawRenderNode(node);
            }finally{out.restoreToCount(save);}
        }
        void discard(){node.discardDisplayList();}
    }
}
