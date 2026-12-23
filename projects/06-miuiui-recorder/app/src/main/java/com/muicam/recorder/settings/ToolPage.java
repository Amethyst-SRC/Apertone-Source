package com.miuicam.recorder.settings;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.widget.*;
import android.view.*;
import com.miuicam.recorder.R;

/** Small subpages within the ordinary settings theme. */
abstract class ToolPage extends Activity {
    private com.miuicam.recorder.ui.InteractionRate rate;
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(rate==null)rate=new com.miuicam.recorder.ui.InteractionRate(this);
        rate.pulse();return super.dispatchTouchEvent(e);
    }
    @Override protected void onPause(){if(rate!=null)rate.stop();super.onPause();}
    LinearLayout body;
    ScrollView scroll;
    CameraSettings prefs;
    int text,muted,accent,surface;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView label(String s,int sp,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);return t;
    }
    LinearLayout row(LinearLayout parent){
        LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(l,-1,-2);return l;
    }
    GradientDrawable bg(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    LinearLayout card(){
        LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(dp(14),dp(6),dp(14),dp(6));group.setBackground(bg(surface,18));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);
        body.addView(group,lp);return group;
    }
    TextView action(LinearLayout l,String title,Runnable click){
        TextView t=label(title,14,accent);t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));t.setOnClickListener(v->click.run());
        l.addView(t,new LinearLayout.LayoutParams(0,-2,1));return t;
    }
    void init(String title){
        prefs=new CameraSettings(this);
        getTheme().applyStyle(CameraPalette.overlay(CameraPalette.settingsColor(prefs)),true);
        accent=CameraPalette.textColor(this,CameraPalette.settingsColor(prefs));
        surface=getColor(R.color.settings_surface);text=getColor(R.color.settings_text);muted=getColor(R.color.settings_muted);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setFitsSystemWindows(true);
        root.setBackgroundColor(getColor(R.color.settings_background));
        header(row(root),title);
        scroll=new ScrollView(this);root.addView(scroll,-1,0);((LinearLayout.LayoutParams)scroll.getLayoutParams()).weight=1;
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(16),dp(8),dp(16),dp(24));
        scroll.addView(body,-1,-2);setContentView(root);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets in=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(in.left,in.top,in.right,in.bottom);return i;
        });
    }
    void header(LinearLayout head,String title){
        TextView back=label("‹",32,text);back.setGravity(Gravity.CENTER);back.setContentDescription("返回");
        head.addView(back,dp(54),dp(60));back.setOnClickListener(v->finish());
        head.addView(label(title,21,text),-2,-2);
    }
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
}