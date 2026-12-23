package com.miuicam.recorder.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import com.miuicam.recorder.settings.CameraPalette;
import com.miuicam.recorder.settings.CameraSettings;
import com.miuicam.recorder.settings.RecorderControls;

/** In-window sheet. Only the fixed header owns vertical drags, never the editor. */
public class CameraGlassBottomSheet extends FrameLayout {
    private final CameraGlassPanel panel;
    private final ScrollView scroll;
    private final TextView grip;
    private final Runnable dismissed;
    private final DecelerateInterpolator ease=new DecelerateInterpolator(1.7f);
    private final float density;
    protected final int accent;
    private boolean closing,expanded,dragging;
    private int available;
    private static final float HALF=.60f,FULL=.84f;
    private float fraction=HALF,down,initial;
    private ValueAnimator motion;

    public CameraGlassBottomSheet(Activity owner,TextureView preview,CameraSettings settings,
                                  String name,Runnable dismissed) {
        this(owner,preview,settings,name,dismissed,CameraPalette.glassInk(settings));
    }

    protected CameraGlassBottomSheet(Activity owner,TextureView preview,CameraSettings settings,
                                    String name,Runnable dismissed,int accent) {
        super(owner);
        this.dismissed=dismissed;
        density=getResources().getDisplayMetrics().density;
        this.accent=accent;
        setOnClickListener(v->close());
        panel=new CameraGlassPanel(owner,preview,settings,true);
        panel.setClickable(true);
        if(Build.VERSION.SDK_INT>=28)panel.setAccessibilityPaneTitle(name);
        addView(panel,new LayoutParams(-1,-1,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL));
        LinearLayout column=new LinearLayout(owner);
        column.setOrientation(LinearLayout.VERTICAL);
        panel.addView(column,-1,-1);

        FrameLayout head=new FrameLayout(owner);
        column.addView(head,-1,dp(66));
        View handle=new View(owner);
        handle.setBackground(CameraGlassPanel.rounded(owner,0x62ffffff,2));
        LayoutParams pill=new LayoutParams(dp(34),dp(4),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        pill.topMargin=dp(9);
        head.addView(handle,pill);
        grip=new TextView(owner);
        grip.setText(name);
        grip.setTextSize(21);
        grip.setTextColor(Color.WHITE);
        grip.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        grip.setPaddingRelative(dp(RecorderControls.CAMERA_GUTTER)+dp(RecorderControls.CAMERA_ROW),dp(12),0,0);
        grip.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        grip.setContentDescription(name+"，展开面板");
        grip.setOnClickListener(v->settle(!expanded));
        grip.setOnTouchListener(this::drag);
        LayoutParams area=new LayoutParams(-1,-1);
        area.setMarginEnd(dp(84));
        head.addView(grip,area);
        TextView done=new TextView(owner);
        done.setText("完成");
        done.setContentDescription("关闭"+name);
        done.setTextSize(15);
        done.setTextColor(accent);
        done.setGravity(Gravity.CENTER);
        done.setOnClickListener(v->close());
        LayoutParams action=new LayoutParams(dp(68),dp(46),Gravity.END|Gravity.BOTTOM);
        action.setMarginEnd(dp(4));
        action.bottomMargin=dp(4);
        head.addView(done,action);
        scroll=new ScrollView(owner);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setScrollBarStyle(SCROLLBARS_INSIDE_OVERLAY);
        column.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setOnApplyWindowInsetsListener((v,insets)->{requestLayout();return insets;});
    }

    protected final int dp(float value){return Math.round(value*density);}
    public final void content(View view){scroll.addView(view,-1,-2);}

    @Override protected void onMeasure(int w,int h){
        int height=MeasureSpec.getSize(h),width=MeasureSpec.getSize(w);
        int top=0,bottom=0,side=0;
        WindowInsets in=getRootWindowInsets();
        if(in!=null){
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets safe=in.getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                top=safe.top;bottom=safe.bottom;side=Math.max(safe.left,safe.right);
            }else{
                top=in.getStableInsetTop();
                bottom=in.getStableInsetBottom();
                side=Math.max(in.getStableInsetLeft(),in.getStableInsetRight());
            }
        }
        LayoutParams lp=(LayoutParams)panel.getLayoutParams();
        lp.bottomMargin=Math.max(dp(9),bottom);
        available=Math.max(1,height-top-lp.bottomMargin);
        lp.width=Math.max(1,Math.min(dp(580),width-2*side-2*dp(RecorderControls.CAMERA_GUTTER)));
        lp.height=Math.min(available,Math.max(Math.min(available,dp(230)),Math.round(available*fraction)));
        super.onMeasure(w,h);
    }

    public final void show(Activity owner,int recordingFps){
        panel.setRecordingRate(recordingFps);
        ViewGroup root=owner.findViewById(android.R.id.content);
        root.addView(this,new ViewGroup.LayoutParams(-1,-1));
        panel.setTranslationY(dp(115));
        panel.setAlpha(0);
        panel.animate().alpha(1).translationY(0).setDuration(245).setInterpolator(ease).start();
    }
    private boolean drag(View handle,MotionEvent event){
        if(closing)return true;
        float y=event.getRawY();
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(motion!=null)motion.cancel();
                down=y;initial=fraction;dragging=false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if(!dragging && Math.abs(y-down)<dp(6))return true;
                dragging=true;
                float target=initial+(down-y)/Math.max(1,available);
                fraction=Math.max(HALF,Math.min(FULL,target));
                panel.setTranslationY(Math.max(0,(HALF-target)*available));
                requestLayout();
                return true;
            case MotionEvent.ACTION_UP:
                if(!dragging){handle.performClick();return true;}
                if(!expanded && y-down>dp(60)){close();return true;}
                settle(Math.abs(down-y)>dp(26)?down>y:expanded);
                return true;
            case MotionEvent.ACTION_CANCEL:settle(expanded);return true;
            default:return true;
        }
    }
    private void settle(boolean full){
        expanded=full;
        grip.setContentDescription(grip.getText()+(full?"，收起面板":"，展开面板"));
        if(motion!=null)motion.cancel();
        panel.animate().alpha(1).translationY(0).setDuration(205).setInterpolator(ease).start();
        motion=ValueAnimator.ofFloat(fraction,full?FULL:HALF);
        motion.setDuration(265);
        motion.setInterpolator(ease);
        motion.addUpdateListener(a->{fraction=(float)a.getAnimatedValue();requestLayout();});
        motion.start();
    }
    public final void close(){
        if(closing)return;
        closing=true;
        if(motion!=null)motion.cancel();
        panel.animate().alpha(0).translationY(panel.getHeight()+dp(60)).setDuration(220)
                .setInterpolator(ease).withEndAction(this::dismiss).start();
    }
    public final void dismiss(){
        closing=true;
        if(motion!=null)motion.cancel();
        panel.animate().cancel();
        if(getParent()!=null)((ViewGroup)getParent()).removeView(this);
    }
    @Override protected void onDetachedFromWindow(){
        super.onDetachedFromWindow();
        dismissed.run();
    }
}
