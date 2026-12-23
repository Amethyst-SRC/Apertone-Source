package com.miuicam.recorder.ui;

import android.app.Activity;
import com.miuicam.recorder.R;
import com.miuicam.recorder.settings.PresetDialogs;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.hardware.camera2.CameraCharacteristics;
import android.util.Range;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.*;
import com.miuicam.recorder.engine.RecorderEngine;
import java.util.*;
import org.json.*;

public final class ProPanel extends LinearLayout {
    private static final String[] KEYS={"EV","S","ISO","WB","F"};
    private static final String[] NAMES={"曝光补偿","快门时间","感光度","白平衡","对焦"};
    private int accent = 0xffe4002b;
    private final Activity activity;
    private final LinearLayout row,editor;
    private final Runnable changed;
    private final ProParameterCell[] cells=new ProParameterCell[5];
    private final List<List<Integer>> stops=new ArrayList<>();
    private final int[] values={0,0,0,0,-1};
    private RecorderEngine engine;
    private CameraCharacteristics configuredCamera,physical;
    private int videoFps;
    private TextView feedback;
    public void setFeedback(TextView note){feedback=note;}
    private int selected=-1;
    private boolean presets;
    private final PresetDocument transfer = new PresetDocument();
    private static final java.util.concurrent.ThreadPoolExecutor DOCUMENTS =
            new java.util.concurrent.ThreadPoolExecutor(0,1,15,java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(2),r -> new Thread(r,"MCAM_Presets"));
    public void cancelTransfer() { transfer.cancel(); }
    private Ruler ruler;
    private TextView autoButton;
    private final Runnable refresh=new Runnable(){public void run(){
        if(!isShown())return;
        if(!presets)labels();
        if(feedback!=null && engine!=null&&!android.text.TextUtils.equals(feedback.getText(),engine.exposureStatus()))
            feedback.setText(CameraDigits.style(feedback,engine.exposureStatus()));
        postDelayed(this,450);
    }};
    public ProPanel(Activity activity,Runnable changed){
        super(activity);this.activity=activity;this.changed=changed;
        setOrientation(VERTICAL);
        row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);
        editor=new LinearLayout(activity);editor.setGravity(Gravity.CENTER_VERTICAL);
        setClickable(true);
        addView(row,-1,collapsedHeight());addView(editor,-1,dp(54));
        for(int i=0;i<5;i++)stops.add(new ArrayList<>());
        build();
    }
    private String selectedPreset;
    private HorizontalScrollView presetScroll;
    @Override protected void onVisibilityChanged(View v,int visibility){
        super.onVisibilityChanged(v,visibility);
        if(refresh!=null){
            removeCallbacks(refresh);
            if(isShown())post(refresh);
        }
    }
    @Override protected void onDetachedFromWindow(){
        removeCallbacks(refresh);
        super.onDetachedFromWindow();
    }
    public int collapsedHeight(){return (int)(52*getResources().getDisplayMetrics().density);}
    public int contentHeight(){return collapsedHeight()+(editing()?dp(54):0);}
    @Override protected void dispatchDraw(Canvas c){
        super.dispatchDraw(c);
        if(selected>=0 && !presets){
            View cell=cells[selected];
            float x=(cell.getLeft()+cell.getRight())*.5f,y=row.getBottom()-dp(4);
            underline.setColor(accent);
            c.drawRoundRect(x-dp(9),y,x+dp(9),y+dp(2),dp(1),dp(1),underline);
        }
    }
    private final Paint underline=new Paint(Paint.ANTI_ALIAS_FLAG);

    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    public void activate(RecorderEngine e, int frameRate){
        CameraCharacteristics camera = e == null ? null : e.proCapabilities();
        CameraCharacteristics member=e==null?null:e.physicalCapabilities();
        if (e == engine && camera == configuredCamera && frameRate == videoFps && member==physical) return;
        physical=member;
        engine = e;
        configuredCamera = camera;
        videoFps = frameRate;
        if (camera != null) {
            configure();
            for (int i = 0; i < values.length; i++)
                if (!stops.get(i).contains(values[i])) values[i] = i == 4 ? -1 : 0;
            apply();
        }
        build();
    }

    public String snapshot() {
        JSONArray state = new JSONArray();
        for (int value : values) state.put(value);
        return state.toString();
    }

    public void restore(String state) {
        if (state.isEmpty()) return;
        try {
            JSONArray saved = new JSONArray(state);
            if (saved.length() != values.length) return;
            for (int i = 0; i < values.length; i++) values[i] = saved.optInt(i, i == 4 ? -1 : 0);
        } catch (org.json.JSONException ignored) {
            // Invalid saved settings leave the defaults in place.
        }
    }
    public void leave(){
        cancelTransfer();
        if(engine!=null)engine.setProValues(null);
        engine=null;configuredCamera=null;selected=-1;presets=false;removeCallbacks(refresh);build();
    }
    private void configure(){
        for(List<Integer> s:stops)s.clear();
        CameraCharacteristics c=engine.proCapabilities();if(c==null)return;
        int[] er=engine.evIndexRange();for(int i=er[0];i<=er[1];i++)stops.get(0).add(i);
        int[] caps=c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        boolean manual=false,post=false;
        if(caps!=null)for(int n:caps){manual|=n==CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR;
            post|=n==CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING;}
        Range<Long> tr=c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
        Range<Integer> ir=c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        if(physical!=null){
            Range<Long> t=physical.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            Range<Integer> i=physical.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            try{
                if(tr!=null&&t!=null)tr=tr.intersect(t);
                if(ir!=null&&i!=null)ir=ir.intersect(i);
            }catch(IllegalArgumentException incompatible){manual=false;}
        }
        if(manual && tr!=null && ir!=null){
            for(int speed:new int[]{8000,4000,2000,1000,500,250,125,100,60,50,30,15,8,4,2,1})
                if(tr.contains(1000000000L/speed))stops.get(1).add(1000000/speed);
            for(int sec:new int[]{2,4,8,15,30})if(tr.contains(sec*1000000000L))stops.get(1).add(sec*1000000);
            for(int iso:new int[]{50,100,200,400,800,1600,3200,6400,12800,25600})if(ir.contains(iso))stops.get(2).add(iso);
        }
        if(manual && ir!=null && tr!=null){
            List<Integer> iso=stops.get(2),shutter=stops.get(1);
            for(int k:new int[]{ir.getLower(),ir.getUpper()})if(!iso.contains(k))iso.add(k);
            for(double n=ir.getLower();n>0&&n<ir.getUpper();n*=Math.pow(2,1d/3)){
                int k=(int)Math.round(n);
                boolean near=false;for(int old:iso)if(Math.abs(old-k)<.09*k)near=true;
                if(!near)iso.add(k);
            }
            for(long us:new long[]{(tr.getLower()+999)/1000,tr.getUpper()/1000})
                if(us>0&&us<=Integer.MAX_VALUE&&tr.contains(us*1000)&&!shutter.contains((int)us))shutter.add((int)us);
            Collections.sort(iso);Collections.sort(shutter);
        }
        if(post&&c.getAvailableCaptureRequestKeys().contains(android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_GAINS)
                &&c.getAvailableCaptureRequestKeys().contains(android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_MODE)
                &&c.getAvailableCaptureRequestKeys().contains(android.hardware.camera2.CaptureRequest.CONTROL_AWB_MODE)
                &&com.miuicam.recorder.engine.Optics.contains(c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES),0))for(int k=2000;k<=8000;k+=100)stops.get(3).add(k);
        Float diopters=c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        if(physical!=null&&diopters!=null){Float limit=physical.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);if(limit!=null)diopters=Math.min(limit,diopters);}
        if(diopters!=null && diopters>0 && com.miuicam.recorder.engine.Optics.contains(c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES),0))for(int i=0;i<=100;i++)stops.get(4).add(i);
    }
    private TextView button(String text,String desc,Runnable click){
        TextView t=new TextView(activity);t.setGravity(Gravity.CENTER);t.setTextColor(-1);
        t.setTextSize(14);t.setText(CameraDigits.style(t,text));t.setContentDescription(desc);t.setOnClickListener(v->click.run());return t;
    }
    private View control(int res,String label,Runnable click){
        ImageButton v=new ImageButton(activity);
        v.setBackground(null);
        v.setPadding(0,0,0,0);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setImageResource(res);
        v.setContentDescription(label);v.setOnClickListener(t->click.run());return v;
    }
    private void build(){
        ruler=null;
        autoButton=null;
        row.removeAllViews();editor.removeAllViews();
        if(presets)buildPresets();
        else{
            row.addView(control(R.drawable.ic_p2_reset,"重置",()->{reset();build();}),dp(48),-1);
            for(int i=0;i<5;i++){
                final int k=i;
                cells[i]=new ProParameterCell(activity,KEYS[i],NAMES[i]);
                cells[i].setOnClickListener(v->open(selected==k?-1:k));
                if(i==selected)cells[i].setBackground(CameraGlassPanel.rounded(activity,0x18000000|(accent&0xffffff),8));
                row.addView(cells[i],new LayoutParams(0,-1,1));
            }
            row.addView(control(R.drawable.ic_p2_up,"展开预设",()->{presets=true;open(-1);}),dp(48),-1);
            labels();
        }
        editor.setVisibility(selected<0?GONE:VISIBLE);
        if(selected>=0){
            final int k=selected;
            autoButton=button(k==0?"0":"A",k==0?"曝光补偿归零":"恢复自动",()->{
                int resetValue=k==4?-1:0;
                if(values[k]!=resetValue){values[k]=resetValue;apply();}
                labels();
            });
            GradientDrawable circle=new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(0x26ffffff);
            LayerDrawable background=new LayerDrawable(new android.graphics.drawable.Drawable[]{circle});
            background.setLayerSize(0,dp(36),dp(36));
            background.setLayerGravity(0,Gravity.CENTER);
            autoButton.setBackground(background);
            editor.addView(autoButton,dp(66),-1);
            ruler=new Ruler(k);
            editor.addView(ruler,new LayoutParams(0,-1,1));
            labels();
        }
        removeCallbacks(refresh);if(isShown())postDelayed(refresh,450);
    }
    private void open(int k){selected=k;build();changed.run();
        View target=k<0?row:editor;target.setAlpha(.3f);target.setTranslationY(dp(6));
        target.animate().alpha(1).translationY(0).setDuration(180).setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();}
    public void setAccentColor(int color) {
        accent = color;
        if(presets)build();else labels();
        invalidate();
        if (ruler != null) ruler.invalidate();
    }

    public boolean editing(){return selected>=0;}
    public int exposureIndex() { return values[0]; }
    public boolean manualFocus() { return values[4] >= 0; }
    public boolean manualExposure() { return values[1] > 0 && values[2] > 0; }

    public void setExposureIndex(int ev) {
        if (values[0] == ev) return;
        values[0] = ev;
        apply();
        labels();
    }

    private Runnable onParameterChange;
    public void setOnParameterChange(Runnable callback) { onParameterChange = callback; }
    public boolean closeEditor(){if(selected<0&&!presets)return false;cancelTransfer();presets=false;open(-1);return true;}
    private void labels(){
        for(int i=0;i<5;i++){
            if(cells[i]==null)continue;
            String value=format(i,activeValue(i),true);
            boolean automatic=i>0 && values[i]==(i==4?-1:0);
            cells[i].update(value,automatic,i==selected?accent:Color.WHITE);
            cells[i].setEnabled(stops.get(i).size()>1);
            cells[i].setAlpha(cells[i].isEnabled()?1f:.45f);
        }
        if(ruler!=null){
            boolean reset=values[selected]==(selected==4?-1:0);
            autoButton.setSelected(reset);
            autoButton.setTextColor(reset?accent:-1);
            ruler.sync();
        }
    }
    private String format(int k,int v,boolean measured){
        if(k==0)return String.format(Locale.ROOT,"%.1f",v*(engine==null?0:engine.evStep())).replace(".0","");
        if(k==4)return v<0?"AF":String.valueOf(v);
        if(k==3)return v==0?"自动":v+"K";
        if(k==1 && v==0 && measured && engine!=null)v=(int)(engine.measuredTime()/1000);
        if(k==2 && v==0 && measured && engine!=null)v=engine.measuredIso();
        if(v<=0)return "AUTO";
        if(k==2)return String.valueOf(v);
        return v>=1000000?java.math.BigDecimal.valueOf(v,6).stripTrailingZeros().toPlainString()+"s":"1/"+Math.round(1000000f/v);
    }
    private int maxShutterMicros() {
        return videoFps > 0 ? 1_000_000 / videoFps : Integer.MAX_VALUE;
    }
    private int activeValue(int index) {
        return index == 1 ? Math.min(values[index], maxShutterMicros()) : values[index];
    }
    private void apply() {
        if(!presets)selectedPreset=null;
        if (engine == null) return;
        int[] active = values.clone();
        active[1] = activeValue(1);
        engine.setProValues(active);
        if (onParameterChange != null) onParameterChange.run();
    }
    private void reset(){Arrays.fill(values,0);values[4]=-1;apply();}
    private void preset(int ev,int us,int iso,int wb,int focus){
        int[] next={ev,us,iso,wb,focus};
        for(int i=0;i<5;i++)values[i]=stops.get(i).contains(next[i])?next[i]:(i==4?-1:0);
        apply();build();
    }
    private void buildPresets(){
        row.addView(control(R.drawable.ic_p2_down,"收起预设",()->{cancelTransfer();presets=false;open(-1);}),dp(48),-1);
        HorizontalScrollView scroll=new HorizontalScrollView(activity);scroll.setHorizontalScrollBarEnabled(false);
        int offset=presetScroll==null?0:presetScroll.getScrollX();
        presetScroll=scroll;
        LinearLayout cards=new LinearLayout(activity);
        cards.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(cards);row.addView(scroll,new LayoutParams(0,-1,1));
        scroll.post(()->scroll.scrollTo(offset,0));
        int minus=engine!=null&&engine.evStep()>0?Math.round(-.33f/engine.evStep()):0;
        card(cards,"无",()->{reset();build();});
        card(cards,"慢快门",()->preset(minus,250000,0,0,-1));
        card(cards,"抓拍",()->preset(0,1000,0,0,-1));
        card(cards,"人文",()->preset(minus,0,0,0,-1));
        SharedPreferences prefs=activity.getSharedPreferences("pro-presets",0);
        List<String> names=new ArrayList<>(new TreeSet<>(prefs.getAll().keySet()));
        PresetDialogs dialogs=new PresetDialogs(activity,true,accent);
        Runnable manage=()->dialogs.manage(Collections.emptyList(),names,names.indexOf(selectedPreset),
                new PresetDialogs.Actions(){
                    public void apply(int i){loadSaved(prefs,names.get(i));}
                    public void rename(int i,String next)throws JSONException{
                        String old=names.get(i);
                        if(!prefs.contains(old) || prefs.contains(next))throw new JSONException("预设已变化，请重新打开管理");
                        prefs.edit().putString(next,prefs.getString(old,"")).remove(old).apply();
                        if(old.equals(selectedPreset))selectedPreset=next;
                        build();
                    }
                    public void remove(int i){
                        String name=names.get(i);
                        prefs.edit().remove(name).apply();
                        if(name.equals(selectedPreset))selectedPreset=null;
                        build();
                    }
                });
        row.addView(button("保存","保存预设",()->dialogs.save(names.contains(selectedPreset)?selectedPreset:"",names,key->{
            JSONArray a=new JSONArray();
            for(int v:values)a.put(v);
            prefs.edit().putString(key,a.toString()).apply();
            selectedPreset=key;
            build();
        })),dp(48),-1);
        row.addView(button("管理","管理预设",manage),dp(48),-1);
        for(String name:names){
            TextView t=card(cards,name,()->loadSaved(prefs,name));
            t.setOnLongClickListener(v->{manage.run();return true;});
        }
        command(cards,"导入",()->document(false));
        command(cards,"导出",()->document(true));
    }
    private void loadSaved(SharedPreferences prefs,String name){
        try{
            JSONArray a=new JSONArray(prefs.getString(name,"[]"));
            int ev=a.getInt(0),us=a.getInt(1),iso=a.getInt(2),wb=a.getInt(3),focus=a.getInt(4);
            selectedPreset=name;
            preset(ev,us,iso,wb,focus);
        }catch(JSONException invalid){Toast.makeText(activity,"预设不可用",Toast.LENGTH_SHORT).show();}
    }
    private void document(boolean save){
        android.content.Intent intent=new android.content.Intent(save?
                android.content.Intent.ACTION_CREATE_DOCUMENT:android.content.Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType(save?"application/json":"*/*");
        if(save)intent.putExtra(android.content.Intent.EXTRA_TITLE,"camera-pro-presets.json");
        activity.startActivityForResult(intent,save?252:251);
    }
    public void transfer(int request,android.net.Uri uri){
        final int token=transfer.begin();
        final android.content.Context app=activity.getApplicationContext();
        try {
            DOCUMENTS.execute(() -> {
                if(!transfer.current(token))return;
                android.content.SharedPreferences prefs=app.getSharedPreferences("pro-presets",0);
                Map<String,String> values=new LinkedHashMap<>();
                try {
                    if(request==252){
                        JSONObject data=new JSONObject();
                        for(Map.Entry<String,?> entry:prefs.getAll().entrySet())
                            data.put(entry.getKey(),new JSONArray(String.valueOf(entry.getValue())));
                        byte[] bytes=data.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        if(bytes.length>PresetDocument.LIMIT)throw new java.io.IOException("Document too large");
                        if(!transfer.current(token))return;
                        try(java.io.OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){
                            if(out==null)throw new java.io.IOException("No output stream");
                            out.write(bytes);
                        }
                    }else{
                        JSONObject entries;
                        try(java.io.InputStream in=app.getContentResolver().openInputStream(uri)){
                            entries=new JSONObject(transfer.read(in,token));
                        }
                        for(Iterator<String> it=entries.keys();it.hasNext();){
                            String key=it.next();JSONArray item=entries.getJSONArray(key);
                            if(item.length()!=5 || key.trim().isEmpty())throw new JSONException("preset");
                            for(int k=0;k<5;k++){
                                Object n=item.get(k);
                                if(!(n instanceof Number) || item.getDouble(k)!=item.getInt(k))throw new JSONException("integer");
                            }
                            values.put(key,item.toString());
                        }
                    }
                    activity.runOnUiThread(() -> {
                        if(!validTransfer(token))return;
                        if(request==252){
                            Toast.makeText(activity,"预设已导出",Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Runnable save=()->{
                            if(!validTransfer(token))return;
                            SharedPreferences.Editor edit=prefs.edit();
                            for(Map.Entry<String,String> e:values.entrySet())edit.putString(e.getKey(),e.getValue());
                            edit.apply();
                            build();
                            Toast.makeText(activity,"预设已导入",Toast.LENGTH_SHORT).show();
                        };
                        int matches=0;
                        for(String key:values.keySet())if(prefs.contains(key))matches++;
                        if(matches==0)save.run();
                        else new PresetDialogs(activity,true,accent).confirm("覆盖","导入将覆盖 "+matches+" 个同名预设，继续？",save);
                    });
                }catch(Exception failure){
                    activity.runOnUiThread(() -> {
                        if(validTransfer(token))Toast.makeText(activity,"无法读取或保存预设文件",Toast.LENGTH_SHORT).show();
                    });
                }
            });
        }catch(java.util.concurrent.RejectedExecutionException busy){
            Toast.makeText(activity,"文档处理繁忙，请稍后重试",Toast.LENGTH_SHORT).show();
        }
    }
    private boolean validTransfer(int token){
        return transfer.current(token) && !activity.isFinishing() && !activity.isDestroyed() && isAttachedToWindow();
    }
    private void command(LinearLayout cards,String label,Runnable click){
        entry(cards,label,click,false);
    }
    private TextView card(LinearLayout cards,String label,Runnable click){
        return entry(cards,label,click,true);
    }
    private TextView entry(LinearLayout cards,String label,Runnable click,boolean value){
        boolean active=value && label.equals(selectedPreset);
        TextView t=button(label,label,()->{if(value)selectedPreset=label;click.run();});
        t.setSelected(active);
        t.setTextColor(active?accent:0xffededed);
        t.setBackground(CameraGlassPanel.rounded(activity,active?(accent&0xffffff)|0x2b000000:0x19ffffff,11));
        t.setSingleLine();t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(10),0,dp(10),0);t.setMinWidth(dp(69));t.setMaxWidth(dp(136));
        LayoutParams lp=new LayoutParams(-2,dp(39));lp.setMargins(dp(4),dp(6),dp(4),dp(6));cards.addView(t,lp);return t;
    }
    private final class Ruler extends View {
        final int k;final List<Integer> choices;final Paint paint=new Paint(1);
        final int step=dp(23),slop=ViewConfiguration.get(activity).getScaledTouchSlop();
        float down,position;
        int start;
        boolean tracking,dragged;
        Ruler(int k){
            super(activity);
            this.k=k;
            choices=new ArrayList<>(stops.get(k));
            if (k == 1 && videoFps > 0) {
                while (!choices.isEmpty() && choices.get(choices.size()-1) > maxShutterMicros()) {
                    choices.remove(choices.size()-1);
                }
                int limited = activeValue(k);
                if (limited > 0 && !choices.contains(limited)) {
                    choices.add(limited);
                    java.util.Collections.sort(choices);
                }
            }
            paint.setTextAlign(Paint.Align.CENTER);
            setClickable(true);
            setContentDescription(NAMES[k]+"刻度尺");
        }
        private boolean measuredOutside;
        private float center(){
            float preferred=editor.getWidth()/2f-getLeft(),edge=dp(26);
            float length=(choices.size()-1)*step;
            if(length<getWidth()-2*edge)return (getWidth()-length)/2+position*step;
            return Math.max(getWidth()-edge-(choices.size()-1-position)*step,Math.min(preferred,edge+position*step));
        }
        private void sync(){
            if(tracking || choices.isEmpty())return;
            int index=choices.indexOf(activeValue(k));
            measuredOutside=false;
            if(index<0){
                index=0;
                if(engine!=null && (k==1 || k==2)){
                    double measured=k==1?engine.measuredTime()/1000.0:engine.measuredIso();
                    // S and ISO are spaced in stops. Compare at the geometric midpoint.
                    measuredOutside=measured>0&&(measured<choices.get(0)||measured>choices.get(choices.size()-1));
                    while(index+1<choices.size() && measured>Math.sqrt((double)choices.get(index)*choices.get(index+1)))index++;
                }
            }
            position=index;
            invalidate();
        }
        @Override protected void onDraw(Canvas c){
            float mid=center();
            int current=Math.round(position);
            if(measuredOutside&&!tracking){
                paint.setColor(accent);paint.setTextSize(dp(CameraUi.TICK));
                c.drawText("自动值超出手动范围",getWidth()/2f,getHeight()*.95f,paint);
            }
            for(int i=0;i<choices.size();i++){
                float x=mid+(i-position)*step;if(x<0||x>getWidth())continue;
                paint.setColor(i==current && activeValue(k)==choices.get(i)?accent:0xffaaaaaa);paint.setStrokeWidth(dp(1));
                c.drawLine(x,getHeight()*.57f,x,getHeight()*.76f,paint);
                if(i==current || (i%4==0 && Math.abs(i-current)>1)){
                    paint.setTextSize(dp(CameraUi.TICK));
                    String label=format(k,choices.get(i),false);
                    float half=CameraDigits.measure(this,paint,label)/2;
                    if(x>=half && x<=getWidth()-half)CameraDigits.draw(this,c,paint,label,x,getHeight()*.38f);}
            }
        }
        private void choose(int index){
            int next=choices.get(index);
            if(values[k]!=next){values[k]=next;apply();labels();}
        }
        private void move(float x){
            float delta=down-x;
            if(!dragged && Math.abs(delta)<=slop)return;
            dragged=true;
            int previous=Math.round(position);
            position=Math.max(0,Math.min(choices.size()-1,start+delta/step));
            int index=Math.round(position);
            if(index!=previous||!choices.contains(activeValue(k)))choose(index);
            invalidate();
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(choices.isEmpty())return false;
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    tracking=true;dragged=false;down=e.getX();start=Math.round(position);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if(tracking)move(e.getX());
                    return true;
                case MotionEvent.ACTION_UP:
                    if(tracking){
                        move(e.getX());
                        if(!dragged){
                            int index=start+Math.round((down-center())/step);
                            if(index>=0 && index<choices.size())choose(index);
                            performClick();
                        }
                    }
                    // Snap to the committed stop after either a tap or a drag.
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_DOWN:
                    tracking=false;getParent().requestDisallowInterceptTouchEvent(false);sync();return true;
                default:return true;
            }
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
