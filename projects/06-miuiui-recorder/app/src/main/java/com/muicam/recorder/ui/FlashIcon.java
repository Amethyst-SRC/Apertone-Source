package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import com.miuicam.recorder.R;
import android.view.View;

import com.miuicam.recorder.engine.FlashMode;

/** The flash glyph and its camera mode markers for the top bar and the chooser. */
public final class FlashIcon extends View {
    private Drawable glyph;
    private FlashMode mode = FlashMode.OFF;
    private int glyphColor = Color.WHITE;

    private int artwork;
    public FlashIcon(Context context) {
        super(context);
        artwork=getResources().getDimensionPixelSize(R.dimen.flash_glyph);
        loadGlyph();
        updateDescription();
    }

    private void loadGlyph() {
        int id;
        switch(mode){
            case AUTO: id=R.drawable.flash_auto;break;
            case ON: id=R.drawable.flash_on;break;
            case TORCH: id=R.drawable.flash_torch;break;
            default: id=R.drawable.flash_off;
        }
        glyph=getContext().getDrawable(id).mutate();
        glyph.setTint(glyphColor);
        placeGlyph(getWidth(),getHeight());
    }

    /** V2 has 13.35 units of ink in a 24-unit viewport. Keep bounds even
     * for symmetric rasterization (64 px viewport at 1080 px, 36 px visible). */
    public void setBarWidth(int barWidth){
        if(barWidth<=0)return;
        float density=getResources().getDisplayMetrics().density;
        float target=Math.max(20*density,Math.min(28*density,barWidth*(64f/1080f)));
        int size=2*Math.round(target*.5f);
        if(artwork==size)return;
        artwork=size;
        placeGlyph(getWidth(),getHeight());
        invalidate();
    }

    private void placeGlyph(int width,int height){
        // The sun occupies more of its viewport than the bolt. Match visible
        // heights without stretching either vector or changing the tap target.
        int box=mode==FlashMode.TORCH?Math.round(artwork*.90f):artwork;
        int size=Math.min(box,Math.min(width,height));
        int left=(width-size)/2,top=(height-size)/2;
        glyph.setBounds(left,top,left+size,top+size);
    }

    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        placeGlyph(w,h);
    }

    public static String label(FlashMode mode) {
        switch (mode) {
            case AUTO: return "自动";
            case ON: return "开启";
            case TORCH: return "常亮";
            default: return "关闭";
        }
    }

    public FlashMode mode() { return mode; }

    public void setMode(FlashMode mode) {
        if (this.mode != mode) {
            this.mode = mode;
            loadGlyph();
            updateDescription();
            invalidate();
        }
    }

    public void setAvailable(boolean available) {
        setEnabled(available);
        setAlpha(available ? 1f : .37f);
        updateDescription();
    }

    public void setGlyphColor(int color) {
        if(color==glyphColor)return;
        glyphColor = color;
        glyph.setTint(color);
        invalidate();
    }

    private void updateDescription() {
        setContentDescription(isEnabled() ? "闪光灯，" + label(mode) + "状态" : "当前镜头无闪光灯");
    }

    @Override protected void onDraw(Canvas c){
        glyph.draw(c);
    }
}
