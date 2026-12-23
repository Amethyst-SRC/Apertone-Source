package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 诊断层：长按顶部规格或录像计时弹出，显示所有技术信息。
 *
 * <h3>为什么要有这一层</h3>
 * P1 要求主界面 0 行技术文本。但这些信息（分辨率、帧率、变焦范围、EV 范围、
 * 冷启动耗时、LUT 名、UAC 状态、音画偏移）是排查问题的唯一线索，
 * 删掉就等于瞎了。所以不是删除，是**移走**：
 * 主界面干净，需要时按出来。
 *
 * <p>和"假按钮"不同：这一层只读、不做任何事，所以它不会误导用户。
 * 而且它默认不可见，不会污染相机的观感。
 */
public class DiagnosticsOverlay extends LinearLayout {

    private final TextView body;

    public DiagnosticsOverlay(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setBackgroundColor(0xCC0A0A0A);
        int pad = Math.round(12 * c.getResources().getDisplayMetrics().density);
        setPadding(pad, pad, pad, pad);
        setVisibility(GONE);
        setClickable(true);

        TextView title = new TextView(c);
        title.setText("诊断信息（长按顶部规格或录像计时切换）");
        title.setTextColor(0xFFFFB300);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        addView(title);

        body = new TextView(c);
        body.setTextColor(0xFFB0BEC5);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        body.setTypeface(Typeface.MONOSPACE);
        body.setGravity(Gravity.START);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(6 * c.getResources().getDisplayMetrics().density);
        addView(body, lp);

        setContentDescription("诊断信息层");
    }

    public void setLines(String text) {
        body.setText(text == null ? "" : text);
    }

    /**
     * Adopt an engineering control strip (LUT / ROT) into the diagnostics layer.
     *
     * <p>These used to sit directly in the viewfinder, on top of the flash icon,
     * which made the main screen fail the "no non-design elements" criterion.
     * They are still needed for development, so they live here instead: visible
     * only while the diagnostics layer is open.
     *
     * @param controls the strip to adopt; ignored if null
     */
    public void attachDevControls(android.view.View controls) {
        if (controls == null) {
            return;
        }
        if (controls.getParent() != null) {
            ((android.view.ViewGroup) controls.getParent()).removeView(controls);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(8 * getResources().getDisplayMetrics().density);
        addView(controls, lp);
    }

    public void toggle() {
        setVisibility(getVisibility() == VISIBLE ? GONE : VISIBLE);
    }

    public boolean isShowing() {
        return getVisibility() == VISIBLE;
    }

    @Override
    public void setVisibility(int v) {
        super.setVisibility(v);
        setContentDescription(v == VISIBLE ? "诊断信息层：显示" : "诊断信息层：隐藏");
    }
}
