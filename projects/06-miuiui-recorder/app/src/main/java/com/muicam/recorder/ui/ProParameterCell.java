package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;

/** Keep the two baselines of the shutter cell independent of fallback fonts and value length. */
final class ProParameterCell extends View {
    private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect bounds = new Rect();
    private final String key, autoKey, description;
    private String label, readout = "";
    private float titleY, valueY;

    ProParameterCell(Context context, String key, String description) {
        super(context);
        this.key = key;
        this.autoKey = key + "\u2009Ⓐ";
        this.description = description;
        label = key;
        title.setColor(0xffc5c5c5);
        title.setTextAlign(Paint.Align.CENTER);
        value.setTextAlign(Paint.Align.CENTER);
        value.setFontFeatureSettings("tnum");
        setFocusable(true);
    }

    @Override public CharSequence getAccessibilityClassName() { return Button.class.getName(); }

    void update(String text, boolean automatic, int color) {
        String name = automatic ? autoKey : key;
        if (label.equals(name) && readout.equals(text) && value.getColor()==color) return;
        label = name;
        readout = text;
        value.setColor(color);
        String state = automatic && !"自动".equals(text) ? " 自动 " : " ";
        setContentDescription(description + state + text);
        align();
        invalidate();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width,height,oldWidth,oldHeight);
        align();
    }

    private float sp(int size) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,size,getResources().getDisplayMetrics());
    }

    private void align() {
        int h = getHeight();
        if (h==0 || getWidth()==0) return;
        // S at 11 sp and 1/50 at 13 sp in the original 52 dp strip.
        titleY = Math.round(h * .42f);
        valueY = Math.round(h * .75f);
        title.setTextSize(Math.min(sp(CameraUi.PRO_LABEL),h * .24f));
        value.setTextSize(Math.min(sp(CameraUi.PRO_VALUE),h * .28f));

        // Only compress the line that would overflow. Neither baseline moves on an AE update.
        float available = Math.max(1,getWidth() - 4 * getResources().getDisplayMetrics().density);
        title.setTextScaleX(1);
        value.setTextScaleX(1);
        float labelWidth = title.measureText(label);
        float numberWidth = CameraDigits.measure(this,value,readout);
        if (labelWidth>available) title.setTextScaleX(available/labelWidth);
        if (numberWidth>available) value.setTextScaleX(available/numberWidth);

        // CJK glyphs extend below the Latin baseline. Center their ink on the Oxanium digit band.
        if ("自动".equals(readout)) {
            value.getTextBounds(readout,0,readout.length(),bounds);
            valueY = Math.round(valueY - value.getTextSize() * .35f - bounds.exactCenterY());
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        float x = getWidth() * .5f;
        canvas.drawText(label,x,titleY,title);
        CameraDigits.draw(this,canvas,value,readout,x,valueY);
    }
}
