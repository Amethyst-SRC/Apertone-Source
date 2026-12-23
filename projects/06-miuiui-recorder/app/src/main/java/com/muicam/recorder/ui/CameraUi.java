package com.miuicam.recorder.ui;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.TypedValue;
import android.view.View;
import com.miuicam.recorder.engine.SessionStats;

/** Sizes in safe window coordinates. Sensor crop and video resolution are independent. */
public final class CameraUi {
    public static final int MODE=14,ZOOM=13,PRO_LABEL=11,PRO_VALUE=13,MENU=12,TICK=10,METER=10;
    public static final float QUICK_LABEL=10.5f;
    public static final int GLASS=0x5908080a, SELECTED=0x74050507;
    public static float radius(float width,float height){return Math.min(width,height)*.5f;}
    public static void pill(Canvas c,Paint p,float l,float t,float r,float b){
        float radius=radius(r-l,b-t);
        c.drawRoundRect(l,t,r,b,radius,radius,p);
    }
    public static float px(Resources r,float sp){
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,sp,r.getDisplayMetrics());
    }
    // Match the 40dp zoom badge, including its font-scale ceiling.
    public static float readoutPx(Resources r){
        return Math.min(px(r,ZOOM),13.8f*r.getDisplayMetrics().density);
    }
    public static float specPx(Resources r,int contentWidth){
        // Oxanium's visible digits occupy ~70% of the em. The reference has
        // 38px-high digits at 1080px width. Keep bounds for narrow and wide windows.
        float sp=contentWidth>0?contentWidth/(20f*r.getDisplayMetrics().density):18f;
        return Math.min(px(r,Math.max(16f,Math.min(sp,21f))),24f*r.getDisplayMetrics().density);
    }
    public static int layout(Resources r,int w,int h){
        float density=r.getDisplayMetrics().density;
        float width=w/density,height=h/density,scale=r.getConfiguration().fontScale;
        int tier=width<360||height<690||scale>1.2f?0:width>=410&&height>=800?2:1;
        SessionStats.put("layout.availableDp",Math.round(width)+"×"+Math.round(height));
        SessionStats.put("layout.density",density);
        SessionStats.put("layout.fontScale",scale);
        SessionStats.put("layout.densityDpi",r.getDisplayMetrics().densityDpi);
        SessionStats.put("layout.tier",new String[]{"compact","standard","spacious"}[tier]);
        return tier;
    }
    public static void inspect(View root, Rect frame, View... items){
        int[] off=new int[2];root.getLocationInWindow(off);
        SessionStats.put("layout.preview",frame.toShortString());
        SessionStats.put("layout.safePx",root.getWidth()+"×"+root.getHeight());
        String[] names={"top","zoom","professional","modes","shutter","filter","meter","spec","menu","flash"};
        Rect[] rect=new Rect[items.length];StringBuilder warnings=new StringBuilder();
        for(int i=0;i<items.length;i++){
            View v=items[i];
            if(v==null||!v.isShown()){SessionStats.put("layout."+names[i],"隐藏");continue;}
            int[] xy=new int[2];v.getLocationInWindow(xy);
            int x=xy[0]-off[0],y=xy[1]-off[1];
            Rect a=rect[i]=new Rect(x,y,x+v.getWidth(),y+v.getHeight());
            SessionStats.put("layout."+names[i],a.toShortString());
            if(x<0||y<0||a.right>root.getWidth()||a.bottom>root.getHeight())warnings.append(names[i]).append(" 越界 ");
            for(int j=0;j<i;j++){
                if((i>=7&&j==0)||rect[j]==null)continue;
                if(Rect.intersects(a,rect[j]))warnings.append(names[j]).append('/').append(names[i]).append(" 相交 ");
            }
        }
        SessionStats.put("layout.warnings",warnings.length()==0?"未发现矩形相交或越界":warnings.toString());
    }
    private CameraUi(){}
}
