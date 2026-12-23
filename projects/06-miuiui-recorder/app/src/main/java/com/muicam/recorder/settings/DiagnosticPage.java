package com.miuicam.recorder.settings;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.view.*;
import android.widget.*;
import com.miuicam.recorder.R;
import static com.miuicam.recorder.settings.DiagnosticIcon.Shape.*;
import com.miuicam.recorder.settings.DiagnosticIcon.Shape;

/** Diagnostics is a Settings subpage. Values wrap below labels when there isn't room. */
abstract class DiagnosticPage extends ToolPage {
    private SettingsChrome chrome;
    private TextView compact, large;
    TextView heroTitle;
    private View refresh;
    private static final Typeface MEDIUM=Typeface.create("sans-serif-medium",Typeface.NORMAL);

    abstract void back();
    abstract void refresh();

    @Override void header(LinearLayout head,String initial){
        chrome=new SettingsChrome(this);
        FrameLayout bar=new FrameLayout(this);
        head.addView(bar,-1,dp(52));
        compact=chrome.compactTitle(bar,initial);
        chrome.icon(bar,false,"返回",this::back);
        ImageView glyph=new ImageView(this);
        glyph.setImageResource(R.drawable.ic_p2_reset);
        glyph.setImageTintList(ColorStateList.valueOf(text));
        glyph.setPadding(dp(14),dp(14),dp(14),dp(14));
        glyph.setContentDescription("刷新设备信息");
        glyph.setOnClickListener(v->refresh());
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.END|Gravity.CENTER_VERTICAL);
        lp.setMarginEnd(dp(12));
        bar.addView(glyph,lp);
        refresh=glyph;
    }

    @Override void init(String title){
        super.init(title);
        scroll.removeView(body);
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.setClipToPadding(false);
        scroll.addView(content,-1,-2);
        large=chrome.largeTitle(title);
        content.addView(large,-1,-2);
        body.setPaddingRelative(chrome.sideInset(),dp(8),chrome.sideInset(),dp(24));
        content.addView(body,-1,-2);
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->collapse(y));
        large.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->collapse(scroll.getScrollY()));
        collapse(0);
    }

    private void collapse(int y){
        float t=Math.max(0,Math.min(1,y/(float)Math.max(1,large.getHeight())));
        compact.setAlpha(t);
        compact.setVisibility(t>0?View.VISIBLE:View.INVISIBLE);
        large.setAlpha(1-t);
    }

    void begin(String name,boolean allowRefresh){
        compact.setText(name);
        large.setText(name);
        setTitle(name);
        refresh.setVisibility(allowRefresh?View.VISIBLE:View.INVISIBLE);
        body.animate().cancel();
        body.setAlpha(1);
        body.setTranslationX(0);
        body.removeAllViews();
        scroll.scrollTo(0,0);
        collapse(0);
    }

    void reveal(boolean forward){
        body.setAlpha(.82f);
        body.setTranslationX(dp(forward?8:-8)*(body.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?-1:1));
        body.animate().alpha(1).translationX(0).setDuration(170).start();
        large.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
    }

    private void clickable(View v,Runnable action){
        int pressed=getColor(R.color.settings_pressed);
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},bg(pressed,0));
        states.addState(new int[]{android.R.attr.state_focused},bg(pressed,0));
        states.addState(new int[0],bg(0,0));
        v.setBackground(states);
        v.setOnClickListener(x->action.run());
        v.setFocusable(true);
    }

    TextView medium(String s,int sp,int color){
        TextView t=label(s,sp,color);
        t.setTypeface(MEDIUM);
        return t;
    }

    void heading(String name){chrome.addSection(body,name);}

    LinearLayout group(){
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(bg(surface,16));
        box.setClipToOutline(true);
        body.addView(box,-1,-2);
        return box;
    }

    @Override LinearLayout card(){
        LinearLayout box=group();
        box.setPadding(dp(16),dp(12),dp(16),dp(12));
        return box;
    }

    private void divide(LinearLayout box){
        if(box.getChildCount()==0)return;
        View line=new View(this);
        line.setBackgroundColor(getColor(R.color.settings_divider));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(getResources().getDisplayMetrics().density*.5f)));
        lp.setMarginStart(dp(16));lp.setMarginEnd(dp(16));
        box.addView(line,lp);
    }

    void item(LinearLayout box,String name,String detail,Runnable action){
        entry(box,name,detail,"",action,action==null?null:NEXT,false);
    }

    void value(LinearLayout box,String name,String detail,String value,Runnable action){
        entry(box,name,detail,value,action,action==null?null:NEXT,false);
    }

    void runRow(LinearLayout box,String name,String detail,Runnable action){
        entry(box,name,detail,"开始",action,null,true);
    }

    void choice(LinearLayout box,String name,boolean selected,Runnable action){
        entry(box,name,"","",action,selected?CHECK:null,selected);
        box.getChildAt(box.getChildCount()-1).setSelected(selected);
    }

    private void entry(LinearLayout box,String name,String detail,String value,Runnable action,Shape trailing,boolean highlight){
        divide(box);
        LinearLayout line=row(box);
        line.setMinimumHeight(dp(56));
        line.setPaddingRelative(dp(16),dp(12),dp(16),dp(12));
        LinearLayout copy=new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        if(trailing!=null||!value.isEmpty())lp.setMarginEnd(dp(10));
        line.addView(copy,lp);
        TextView title=label(name,16,trailing==CHECK?accent:text);
        copy.addView(title,-1,-2);
        if(!value.isEmpty()){
            TextView valueView=label(value,14,highlight?accent:muted);
            int available=getResources().getDisplayMetrics().widthPixels-2*chrome.sideInset()-dp(trailing==null?42:60);
            float valueWidth=valueView.getPaint().measureText(value);
            if(valueWidth>dp(136)||valueWidth+title.getPaint().measureText(name)>available){
                detail=detail.isEmpty()?value:value+"  ·  "+detail;
            }else{
                valueView.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
                line.addView(valueView);
            }
        }
        if(!detail.isEmpty()){
            TextView sub=label(detail,13,muted);
            sub.setPaddingRelative(0,dp(3),0,0);
            copy.addView(sub,-1,-2);
        }
        if(trailing==NEXT)chrome.addChevron(line);
        if(trailing==CHECK){
            TextView tick=label("✓",18,accent);
            tick.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(tick);
        }
        if(action!=null)clickable(line,action);
    }

    TextView note(LinearLayout parent,String message){
        TextView v=label(message,13,muted);
        int side=parent==body?10:parent.getPaddingStart()==0?16:0;
        v.setPaddingRelative(dp(side),dp(6),dp(side),dp(6));
        parent.addView(v,-1,-2);
        return v;
    }

    TextView button(LinearLayout parent,String name,Runnable action){
        if(parent==body){
            body.addView(new Space(this),1,dp(12));
            parent=group();
        }
        divide(parent);
        TextView t=label(name,16,accent);
        t.setMinHeight(dp(52));
        t.setPaddingRelative(dp(16),dp(10),dp(16),dp(10));
        t.setGravity(Gravity.CENTER);
        clickable(t,action);
        parent.addView(t,-1,-2);
        return t;
    }

    LinearLayout hero(String name,String caption){
        LinearLayout box=group();
        LinearLayout copy=new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPaddingRelative(dp(16),dp(12),dp(16),dp(12));
        box.addView(copy,-1,-2);
        heroTitle=label(name,16,text);
        copy.addView(heroTitle,-1,-2);
        if(!caption.isEmpty()){
            TextView sub=label(caption,13,muted);
            sub.setPaddingRelative(0,dp(3),0,0);
            copy.addView(sub,-1,-2);
        }
        return box;
    }
}
