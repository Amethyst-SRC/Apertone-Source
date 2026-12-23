package com.miuicam.recorder.ui;

import android.app.Activity;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.miuicam.recorder.engine.*;
import com.miuicam.recorder.engine.LutLibrary.Item;
import com.miuicam.recorder.settings.CameraSettings;
import com.miuicam.recorder.settings.RecorderControls;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Single bottom sheet. The activity owns capture state, the GL queue and the viewfinder. */
public final class ProLutPanel {
    public static final int PICK=258;
    public interface Host {
        int accent();
        void sheet(int height);
        void close();
        boolean idle();
        int textureLimit();
        void apply(LutEffect effect,Runnable success,Runnable failure);
        void changed(LutEffect effect);
        void compare(boolean pressed);
    }
    private final Activity a;
    private final Host host;
    private final LinearLayout panel;
    private final CameraSettings prefs;
    private final FilterCards cards;
    private final LutLibrary library;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Map<String,Bitmap> thumbs=new HashMap<>();
    private final List<Item> items=new ArrayList<>();
    private final TextView badge;
    private final View compare;
    private final int[] scrollX=new int[2];
    private HorizontalScrollView scroll;
    private LinearLayout strip;
    private SeekBar strength;
    private TextView value;
    private boolean open,working,loading,dead,dragging,loaded;
    private int page,view;
    private volatile int epoch;
    private String restore;
    private LutEffect active;
    private static final int CARDS=0,MANAGE=1,IMPORT=2,EDIT=3,REMOVE=4,BATCH=5,RESULT=6,MULTI=7,CONFIRM_BATCH=8;
    private final Set<String> chosen=new HashSet<>();
    private volatile boolean stopping;
    private TextView batchStatus;

    public ProLutPanel(Activity activity, FrameLayout root, LinearLayout sheet, CameraSettings settings,
                       FilterCards cache, LutEffect initial, Host callback) {
        a=activity;panel=sheet;prefs=settings;cards=cache;host=callback;active=initial;
        library=new LutLibrary(a.getFilesDir());
        badge=label("",11,null);
        badge.setPadding(dp(10),0,dp(10),0);
        badge.setBackground(CameraGlassPanel.rounded(a,ZoomCapsule.HUD_BACKGROUND,16));
        root.addView(badge,new FrameLayout.LayoutParams(-2,dp(28),Gravity.TOP|Gravity.START));
        compare=new View(a){
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                float x=getWidth()/2f,y=getHeight()/2f;
                paint.setStyle(Paint.Style.FILL);paint.setColor(ZoomCapsule.HUD_BACKGROUND);
                c.drawCircle(x,y,dp(17),paint);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.4f));
                paint.setColor(isPressed()?host.accent():Color.WHITE);
                c.drawLine(x,y-dp(8),x,y+dp(8),paint);
                for(int sign=-1;sign<=1;sign+=2){
                    float edge=x+sign*dp(7);
                    c.drawLine(edge,y-dp(6),edge,y+dp(6),paint);
                    for(int k=-1;k<=1;k+=2)c.drawLine(edge,y+k*dp(6),x+sign*dp(3),y+k*dp(6),paint);
                }
            }
            @Override public boolean onTouchEvent(MotionEvent event){
                switch(event.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        if(!host.idle())return false;
                        setPressed(true);invalidate();host.compare(true);break;
                    case MotionEvent.ACTION_UP:performClick();stopCompare();break;
                    case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_POINTER_DOWN:stopCompare();break;
                }
                return true;
            }
            @Override public boolean performClick(){super.performClick();return true;}
        };
        compare.setContentDescription("按住对比原图");compare.setClickable(true);
        // The camera filter is physically on the right, even in RTL locales.
        int left=a.getResources().getConfiguration().getLayoutDirection()==View.LAYOUT_DIRECTION_RTL
                ?Gravity.END:Gravity.START;
        root.addView(compare,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|left));
        compare.setVisibility(View.GONE);badge.setVisibility(View.GONE);
        if(prefs.enabled("retain.filter",false))restore=prefs.get("last.pro.custom","");
        refreshLibrary();
    }
    private int dp(float n){return Math.round(a.getResources().getDisplayMetrics().density*n);}
    private void message(String text){Toast.makeText(a,text,Toast.LENGTH_LONG).show();}
    private void run(Runnable r){a.runOnUiThread(()->{if(!dead)r.run();});}
    private int percent(String id){return prefs.boundedInt("pro.strength."+id,0,100,100);}
    public boolean busy(){return working||loading;}
    public void destroy(){dead=true;epoch++;io.shutdownNow();}
    public void stopCompare(){
        if(compare.isPressed()){compare.setPressed(false);compare.invalidate();host.compare(false);}
    }
    private Item item(String id){for(Item t:items)if(t.id.equals(id))return t;return null;}
    private void refreshLibrary(){
        io.execute(()->{
            try{
                List<Item> records=library.list();
                Map<String,Bitmap> decoded=new HashMap<>();
                for(Item t:records)decoded.put(t.id,BitmapFactory.decodeFile(library.card(t).getPath()));
                run(()->{
                    items.clear();items.addAll(records);loaded=true;thumbs.putAll(decoded);
                    ready();
                    if(open && view==CARDS && page==1)browse(false);
                });
            }catch(IOException|RuntimeException|OutOfMemoryError e){run(()->{restore=null;message("无法读取 LUT 库");});}
        });
    }
    public void ready(){
        if(!loaded || restore==null || restore.isEmpty() || !host.idle())return;
        Item t=item(restore);
        restore=null;
        if(t!=null)select(t);else message("上次使用的 LUT 已不可用，已恢复原图");
    }
    public void overlay(boolean visible,int left,int top,int right,int width,
                        FrameLayout.LayoutParams filter,int sheetTop){
        boolean show=visible&&active.builtIn!=0;
        if(!show)stopCompare();
        badge.setVisibility(show?View.VISIBLE:View.GONE);
        compare.setVisibility(show?View.VISIBLE:View.GONE);
        if(!show)return;
        int max=Math.max(dp(70),Math.min(dp(182),width-left-right-dp(72)));
        if(badge.getMaxWidth()!=max)badge.setMaxWidth(max);
        FrameLayout.LayoutParams label=(FrameLayout.LayoutParams)badge.getLayoutParams();
        if(label.topMargin!=top+dp(12) || label.getMarginStart()!=left+dp(12)){
            label.topMargin=top+dp(12);label.setMarginStart(left+dp(12));badge.requestLayout();
        }
        placeCompare(filter,sheetTop);
        updateBadge();
    }
    // Mirror the actual right-hand filter slot, including its rounded pixel dimensions.
    // With the drawer open, keep the same horizontal center just above its top edge.
    public void placeCompare(FrameLayout.LayoutParams filter,int sheetTop){
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)compare.getLayoutParams();
        int y=sheetTop<0?filter.topMargin:Math.min(filter.topMargin,sheetTop-filter.height-dp(6));
        y=Math.max(0,y);
        if(lp.width==filter.width && lp.height==filter.height && lp.leftMargin==filter.rightMargin
                && lp.topMargin==y)return;
        lp.width=filter.width;lp.height=filter.height;
        lp.leftMargin=filter.rightMargin;lp.topMargin=y;
        compare.requestLayout();
    }
    public void rotate(float degrees){compare.setRotation(degrees);}
    private void updateBadge(){
        if(active.builtIn==0)return;
        Item t=item(active.id);
        String name=active.builtIn>0?ProFilter.NAMES[active.builtIn]:t==null?"自定义":t.name;
        String end="  "+active.percent+"%";
        float room=Math.max(dp(18),badge.getMaxWidth()-dp(21)-badge.getPaint().measureText("LUT  "+end));
        String text="LUT  "+TextUtils.ellipsize(name,badge.getPaint(),room,TextUtils.TruncateAt.END)+end;
        if(!TextUtils.equals(text,badge.getText())){
            SpannableString s=new SpannableString(CameraDigits.style(badge,text));
            s.setSpan(new android.text.style.ForegroundColorSpan(host.accent()),0,3,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            badge.setText(s);badge.setContentDescription("LUT "+name+end);
        }
    }
    public void open(){open=true;page=active.cube==null?0:1;browse(true);}
    public void closed(){
        if(view==BATCH)stopImport();
        chosen.clear();
        boolean openBeforeClose=open;
        open=false;stopCompare();hideKeyboard();scroll=null;strip=null;strength=null;
        if(dragging)saveStrength();
        if(!working && openBeforeClose && view==IMPORT){epoch++;loading=false;}
        panel.removeAllViews();
    }
    public void back(){
        if(working&&view==BATCH){stopImport();return;}
        if(view==MULTI){manage();return;}
        if(view==CONFIRM_BATCH&&!working){multi();return;}
        if(working){message("正在保存，请稍候");return;}
        View focus=a.getCurrentFocus();
        if(view==EDIT && focus instanceof EditText && focus.hasFocus()){
            focus.clearFocus();hideKeyboard();return;
        }
        if(view==CARDS)host.close();
        else if(view==REMOVE)manage();
        else {epoch++;loading=false;hideKeyboard();browse(false);}
    }
    private void hideKeyboard(){
        ((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(panel.getWindowToken(),0);
    }
    private TextView label(String text,float sp,Runnable action){
        TextView v=new TextView(a);
        v.setTextSize(sp);v.setTextColor(Color.WHITE);v.setGravity(Gravity.CENTER);
        v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);
        v.setText(CameraDigits.style(v,text));v.setIncludeFontPadding(false);
        if(action!=null){v.setFocusable(true);v.setOnClickListener(x->{if(!working)action.run();});}
        return v;
    }
    private LinearLayout row(int height){
        LinearLayout line=new LinearLayout(a);line.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(line,-1,dp(height));return line;
    }
    private void flex(LinearLayout parent,View v){parent.addView(v,new LinearLayout.LayoutParams(0,-1,1));}
    private void begin(int mode,int height){
        if(dragging)saveStrength();
        stopCompare();view=mode;scroll=null;strip=null;strength=null;
        panel.setBackground(CameraGlassPanel.rounded(a,0x6b15161a,20));
        host.sheet(height);
    }
    private void header(String title,String action,Runnable onAction){
        LinearLayout top=row(44);
        boolean confirm=view==REMOVE||view==CONFIRM_BATCH;
        top.addView(label(confirm?"取消":"返回",13,this::back),dp(58),-1);
        flex(top,label(title,15,null));
        TextView right=label(action,13,onAction);right.setTextColor(host.accent());
        top.addView(right,dp(58),-1);
    }
    private View tab(String title,int id){
        FrameLayout tab=new FrameLayout(a);
        TextView text=label(title,14,()->{if(page!=id){page=id;browse(false);}});
        tab.addView(text,-1,-1);
        if(page==id){
            text.setSelected(true);text.setTextColor(host.accent());
            View mark=new View(a);mark.setBackground(CameraGlassPanel.rounded(a,host.accent(),1));
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(14),dp(2),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin=dp(5);tab.addView(mark,lp);
        }
        return tab;
    }
    private ImageView image(Bitmap b){
        ImageView v=new ImageView(a);v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setBackground(CameraGlassPanel.rounded(a,0x26ffffff,10));v.setClipToOutline(true);
        v.setImageBitmap(b);return v;
    }
    private void tile(String id,String name,Bitmap bitmap,Runnable action){
        LinearLayout slot=new LinearLayout(a);slot.setOrientation(LinearLayout.VERTICAL);slot.setGravity(Gravity.CENTER_HORIZONTAL);
        slot.setTag(id);slot.setContentDescription(name);slot.setFocusable(true);
        slot.setOnClickListener(v->{if(!working && host.idle())action.run();});
        View icon;
        if(id==null){
            icon=label("＋",26,null);GradientDrawable outline=CameraGlassPanel.rounded(a,0x0fffffff,10);
            outline.setStroke(dp(1),0x99ffffff,dp(3),dp(2));icon.setBackground(outline);
        }else icon=image(bitmap);
        slot.addView(icon,dp(52),dp(52));
        slot.addView(label(name,11,null),dp(67),dp(25));
        strip.addView(slot,dp(72),-1);
    }
    private void browse(boolean center){
        begin(CARDS,178);
        LinearLayout top=row(44);
        TextView close=label("﹀",15,host::close);
        close.setContentDescription("收起滤镜");top.addView(close,dp(54),-1);
        LinearLayout tabs=new LinearLayout(a);tabs.setGravity(Gravity.CENTER);
        tabs.addView(tab("内置",0),dp(52),-1);tabs.addView(tab("我的 LUT",1),dp(82),-1);flex(top,tabs);
        top.addView(label(page==1?"管理":"",13,page==1?this::manage:null),dp(54),-1);
        HorizontalScrollView scroller=scroll=new HorizontalScrollView(a);
        int shown=page;
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->scrollX[shown]=x);
        scroll.setHorizontalScrollBarEnabled(false);
        strip=new LinearLayout(a);strip.setPadding(dp(3),dp(4),dp(3),0);
        scroll.addView(strip,-2,dp(84));panel.addView(scroll,-1,dp(84));
        if(page==1){
            tile(null,"导入",null,this::intro);
            for(Item t:items)tile(t.id,t.name,thumbs.get(t.id),()->select(t));
            if(items.isEmpty())strip.addView(label("导入 SDR 三维 .cube 文件",12,null),dp(190),dp(64));
        }else for(int i=0;i<ProFilter.NAMES.length;i++){
            int id=i;String key="builtin-"+i;
            tile(key,ProFilter.NAMES[id],cards.get(id),()->select(LutEffect.builtin(id,percent(key))));
        }
        View line=new View(a);line.setBackgroundColor(0x22ffffff);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));
        lp.leftMargin=lp.rightMargin=dp(14);panel.addView(line,lp);
        LinearLayout row=row(49);
        int side=dp(RecorderControls.CAMERA_ROW);
        row.setPaddingRelative(side,0,side,0);
        TextView strengthLabel=label("强度",12,null);
        strengthLabel.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        row.addView(strengthLabel,dp(36),-1);
        strength=new SeekBar(a);strength.setMax(100);strength.setKeyProgressIncrement(1);
        strength.setContentDescription("滤镜强度");
        RecorderControls.slider(strength,host.accent(),true);
        flex(row,strength);value=label("",13,null);value.setTextColor(host.accent());
        value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);row.addView(value,dp(48),-1);
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onStartTrackingTouch(SeekBar bar){dragging=true;}
            @Override public void onStopTrackingTouch(SeekBar bar){saveStrength();}
            @Override public void onProgressChanged(SeekBar bar,int p,boolean user){
                if(!user)return;
                if(!host.idle() || busy() || active.builtIn==0){bar.setProgress(active.percent);return;}
                active=active.strength(p);host.changed(active);updateValue();
                if(!dragging)saveStrength();
            }
        });
        scroller.post(()->{if(scroll==scroller)scroll.scrollTo(scrollX[shown],0);});
        paint(center);
    }
    private void saveStrength(){dragging=false;if(active.builtIn!=0)prefs.set("pro.strength."+active.id,""+active.percent);}
    private void updateValue(){
        if(strength!=null){
            strength.setProgress(active.percent);strength.setEnabled(active.builtIn!=0&&!busy());
            value.setText(CameraDigits.style(value,active.percent+"%"));value.setAlpha(strength.isEnabled()?1f:.45f);
        }
        updateBadge();
    }
    public void paint(boolean center){
        updateValue();
        if(strip==null)return;
        for(int i=0;i<strip.getChildCount();i++){
            if(!(strip.getChildAt(i) instanceof LinearLayout))continue;
            LinearLayout slot=(LinearLayout)strip.getChildAt(i);
            if(slot.getTag()==null)continue;
            boolean selected=active.id.equals(slot.getTag());slot.setSelected(selected);
            ImageView icon=(ImageView)slot.getChildAt(0);
            if(page==0)icon.setImageBitmap(cards.get(i));
            GradientDrawable border=CameraGlassPanel.rounded(a,0,10);
            border.setStroke(dp(selected?2:.5f),selected?host.accent():0x26ffffff);
            icon.setForeground(border);
            ((TextView)slot.getChildAt(1)).setTextColor(selected?host.accent():Color.WHITE);
            if(center&&selected)slot.post(()->{
                if(scroll!=null && slot.getParent()==strip)scroll.scrollTo(Math.max(0,slot.getLeft()+(slot.getWidth()-scroll.getWidth())/2),0);
            });
        }
    }

    private void select(Item t){
        int ticket=++epoch;loading=true;updateValue();
        io.execute(()->{
            if(ticket!=epoch)return;
            try{
                CubeLut cube=library.load(t);
                run(()->{
                    if(ticket!=epoch)return;
                    loading=false;updateValue();
                    if(host.idle())select(LutEffect.custom(t.id,cube,percent(t.id)));
                });
            }catch(IOException|RuntimeException|OutOfMemoryError e){fail(ticket,"LUT 校验失败，请重新导入");}
        });
    }
    private void select(LutEffect target){
        epoch++;loading=false;restore=null;stopCompare();updateValue();
        host.apply(target,()->commit(target),()->paint(false));
    }
    private void commit(LutEffect effect){
        active=effect;prefs.selectedLut(effect);
        host.changed(effect);paint(true);
    }
    private void fail(int ticket,String text){
        run(()->{if(epoch==ticket){working=loading=false;updateValue();message(text);}});
    }
    private void intro(){
        if(busy())return;
        begin(IMPORT,194);header("导入 LUT","",null);
        TextView info=label("可多选 SDR 显示域 RGB 三维 .cube\n16³ / 17³ / 32³ / 33³ / 64³ / 65³ · 单个 ≤ 12 MiB\n仅单位域，不支持 1D、HDR 或自动 Log 转换",12,null);
        info.setSingleLine(false);info.setMaxLines(4);info.setLineSpacing(dp(4),1);
        panel.addView(info,-1,dp(88));
        button("选择文件",()->{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try{a.startActivityForResult(intent,PICK);}
            catch(ActivityNotFoundException e){message("未找到系统文件选择器");}
        });
    }
    private void button(String text,Runnable action){
        TextView v=label(text,14,action);v.setTextColor(host.accent());
        v.setBackground(CameraGlassPanel.rounded(a,0x17ffffff,14));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(43));
        lp.leftMargin=lp.rightMargin=dp(15);panel.addView(v,lp);
    }
    private String sourceName(Uri uri) throws IOException {
        if(!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))throw new IOException("请选择系统文档");
        String name=null;
        try(Cursor c=a.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(c!=null && c.moveToFirst()){
                int n=c.getColumnIndex(OpenableColumns.DISPLAY_NAME),size=c.getColumnIndex(OpenableColumns.SIZE);
                if(n>=0)name=c.getString(n);
                if(size>=0 && !c.isNull(size) && c.getLong(size)>CubeLut.LIMIT)throw new IOException("文件超过 12 MiB");
            }
        }
        return name;
    }
    private CubeLut readCube(Uri uri) throws IOException {
        try(InputStream in=a.getContentResolver().openInputStream(uri)){return CubeLut.parse(in);}
    }
    private Bitmap preview(CubeLut cube) throws IOException {
        try{return ProFilter.card(a.getApplicationContext(),cube);}
        catch(RuntimeException|LinkageError e){throw new IOException("照片后端无法处理此表，请改选 33³ 或 17³");}
    }
    private static byte[] encode(Bitmap thumb) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        if(!thumb.compress(Bitmap.CompressFormat.PNG,100,bytes))throw new IOException("缩略图保存失败");
        return bytes.toByteArray();
    }
    public void picked(Intent data){
        if(!open)return;
        Set<Uri> unique=new LinkedHashSet<>();
        if(data!=null){
            ClipData clip=data.getClipData();
            if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
                Uri file=clip.getItemAt(i).getUri();
                if(file!=null)unique.add(file);
            }
            if(data.getData()!=null)unique.add(data.getData());
        }
        if(unique.isEmpty()){browse(false);return;}
        if(unique.size()>1){batchIntro(new ArrayList<>(unique));return;}
        pickedOne(unique.iterator().next());
    }
    private void pickedOne(Uri uri){
        int ticket=++epoch;
        loading=true;
        begin(IMPORT,178);header("导入 LUT","",null);
        panel.addView(label("正在校验并生成预览…",13,null),-1,dp(90));
        io.execute(()->{
            try{
                String source=sourceName(uri);
                if(source==null || !source.toLowerCase(Locale.ROOT).endsWith(".cube"))throw new IOException("请选择 .cube 文件");
                CubeLut cube=readCube(uri);
                if(ticket!=epoch)return;
                Bitmap thumb=preview(cube);
                run(()->{
                    if(ticket!=epoch)return;
                    loading=false;
                    if(!cube.fits(host.textureLimit())){
                        message("此表需要宽 "+cube.size*cube.size+"，设备上限 "+host.textureLimit()+"，请改选 33³ 或 17³");
                        intro();return;
                    }
                    edit(null,source,cube,thumb);
                });
            }catch(IOException|RuntimeException|OutOfMemoryError e){
                run(()->{if(ticket==epoch){
                    loading=false;intro();message(e instanceof IOException && e.getMessage()!=null?e.getMessage():"文件读取失败，请检查格式和可用内存");
                }});
            }
        });
    }
    private void batchIntro(List<Uri> files){
        int free=Math.max(0,LutLibrary.MAX_CARDS-items.size());
        begin(IMPORT,206);header("批量导入","",null);
        panel.addView(label("已选 "+files.size()+" 个文件  ·  剩余 "+free+" 个位置",14,null),-1,dp(39));
        TextView note=label("同内容跳过，重名自动编号\n保留当前滤镜，最多保存 "+LutLibrary.MAX_CARDS+" 张",12,null);
        note.setSingleLine(false);note.setLineSpacing(dp(3),1);
        panel.addView(note,-1,dp(65));
        button(free==0?"管理 LUT":"开始导入",()->{
            if(free==0){manage();return;}
            if(!host.idle()||host.textureLimit()<=0||busy()){message("请等待相机就绪");return;}
            importAll(files,host.textureLimit());
        });
    }
    private void stopImport(){
        if(!working||view!=BATCH||stopping)return;
        stopping=true;
        String status="正在停止，已导入的 LUT 会保留";
        batchStatus.setText(status);
    }
    private void importAll(List<Uri> files,int limit){
        int ticket=++epoch;working=true;stopping=false;
        begin(BATCH,190);
        panel.addView(label("批量导入",15,null),-1,dp(44));
        batchStatus=label("正在准备…",13,null);panel.addView(batchStatus,-1,dp(40));
        ProgressBar progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(files.size());progress.setProgressTintList(ColorStateList.valueOf(host.accent()));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(24));
        lp.setMargins(dp(20),0,dp(20),dp(15));panel.addView(progress,lp);
        TextView cancel=label("停止导入",14,null);cancel.setTextColor(host.accent());
        cancel.setOnClickListener(v->stopImport());panel.addView(cancel,-1,dp(46));
        io.execute(()->{
            try{
                LutBatch.Report result=LutBatch.add(library,files,new LutBatch.Source<Uri>(){
                    public String name(Uri uri)throws IOException{return sourceName(uri);}
                    public CubeLut read(Uri uri)throws IOException{return readCube(uri);}
                    public byte[] card(CubeLut cube)throws IOException{
                        Bitmap thumb=preview(cube);
                        try{return encode(thumb);}finally{thumb.recycle();}
                    }
                    public boolean stopped(){return stopping||ticket!=epoch||Thread.currentThread().isInterrupted();}
                    public void progress(int i,int total,String name){
                        run(()->{
                            if(view!=BATCH||stopped())return;
                            String text=i+" / "+total+"   "+name;
                            batchStatus.setText(CameraDigits.style(batchStatus,text));
                            progress.setProgress(i-1);
                        });
                    }
                },limit);
                Map<String,Bitmap> decoded=new HashMap<>();
                for(Item added:result.completed){
                    try{decoded.put(added.id,BitmapFactory.decodeFile(library.card(added).getPath()));}
                    catch(RuntimeException|OutOfMemoryError e){break;}
                }
                run(()->{
                    working=false;batchStatus=null;
                    for(Item t:result.completed)items.add(0,t);
                    thumbs.putAll(decoded);page=1;
                    if(!result.completed.isEmpty())scrollX[1]=0;
                    if(open)summary(result,true);
                });
            }catch(IOException|RuntimeException|OutOfMemoryError e){
                run(()->{
                    working=false;batchStatus=null;
                    refreshLibrary();if(open)browse(false);message("请检查 LUT 库和可用空间");
                });
            }
        });
    }
    private void summary(LutBatch.Report result,boolean importing){
        String text=(importing?"已导入 ":"已移除 ")+result.completed.size()+" 张";
        if(result.duplicates>0)text+="  ·  重复 "+result.duplicates;
        if(result.failed>0)text+="  ·  失败 "+result.failed;
        if(result.remaining>0)result.details.add(0,(result.full?"库已满":"已停止")+"，未处理 "+result.remaining+" 个文件");
        boolean details=!result.details.isEmpty();
        begin(RESULT,details?284:178);
        header(importing?"导入结果":"移除结果","完成",()->{if(importing)browse(false);else manage();});
        TextView count=label(text,14,null);count.setTextColor(host.accent());panel.addView(count,-1,dp(48));
        if(!details){button(importing?"查看我的 LUT":"返回管理",()->{if(importing)browse(false);else manage();});return;}
        ScrollView list=new ScrollView(a);panel.addView(list,-1,0);
        ((LinearLayout.LayoutParams)list.getLayoutParams()).weight=1;
        LinearLayout rows=new LinearLayout(a);rows.setOrientation(LinearLayout.VERTICAL);list.addView(rows);
        for(String line:result.details){
            TextView note=label(line,12,null);note.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            note.setPadding(dp(18),dp(6),dp(18),dp(6));note.setSingleLine(false);note.setMaxLines(3);
            note.setContentDescription(line);rows.addView(note,-1,-2);
        }
    }

    private void edit(Item t,String source,CubeLut cube,Bitmap thumb){
        boolean add=t==null;
        begin(EDIT,222);header(add?"导入 LUT":"重命名","",null);
        int side=dp(RecorderControls.CAMERA_ROW);
        LinearLayout preview=row(65);preview.setPaddingRelative(side,0,side,0);
        preview.addView(image(thumb),dp(52),dp(52));
        LinearLayout meta=new LinearLayout(a);meta.setOrientation(LinearLayout.VERTICAL);
        TextView file=label(source,13,null);file.setContentDescription(source);
        meta.addView(file,-1,dp(32));meta.addView(label((add?cube.size:t.size)+"³  ·  SDR RGB",12,null),-1,dp(26));flex(preview,meta);
        EditText name=new EditText(a);name.setSingleLine();name.setTextSize(14);name.setTextColor(Color.WHITE);
        name.setHint("名称");name.setContentDescription("LUT 名称");name.setHintTextColor(0x99ffffff);
        name.setBackgroundTintList(ColorStateList.valueOf(host.accent()));
        name.setText(add?source.substring(0,source.length()-5):source);
        name.setSelectAllOnFocus(true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(48));
        lp.leftMargin=lp.rightMargin=side;lp.bottomMargin=dp(8);panel.addView(name,lp);
        Runnable save=()->{
            hideKeyboard();
            if((add && !host.idle()) || busy()){message("请等待相机就绪");return;}
            String text=name.getText().toString();
            working=true;
            int ticket=++epoch;
            io.execute(()->{
                try{
                    if(add){
                        LutLibrary.Pending p=library.stage(text,cube,encode(thumb));
                        a.runOnUiThread(()->{
                            if(dead || !open || !host.idle()){working=false;p.abort();return;}
                            LutEffect effect=LutEffect.custom(p.item.id,cube,100);
                            host.apply(effect,()->{
                                try{p.commit();}
                                catch(IOException e){p.abort();rollback();return;}
                                items.add(0,p.item);thumbs.put(p.item.id,thumb);
                                working=false;commit(effect);page=1;
                                if(open)browse(true);
                            },()->{working=false;p.abort();});
                        });
                    }else{
                        Item renamed=library.rename(t,text);
                        run(()->{working=false;items.set(items.indexOf(t),renamed);updateBadge();if(open)manage();});
                    }
                }catch(IOException|RuntimeException|OutOfMemoryError e){
                    fail(ticket,e instanceof IOException?e.getMessage():"保存失败，请检查剩余空间");
                }
            });
        };
        name.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        name.setOnEditorActionListener((field,action,event)->{
            if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
            if(!working)save.run();
            return true;
        });
        button(add?"添加并试用":"保存",save);
    }
    private void rollback(){
        message("无法保存变更，正在恢复上次选择");
        host.apply(active,()->{working=false;paint(true);},()->{working=false;message("预览恢复失败，请重新打开相机");});
    }
    private void manage(){
        if(busy()||!loaded)return;
        begin(MANAGE,Math.min(312,Math.max(178,60+items.size()*68)));
        chosen.clear();
        LinearLayout tools=row(44);
        tools.addView(label("返回",13,this::back),dp(54),-1);
        flex(tools,label("管理 LUT",15,null));
        if(!items.isEmpty()){
            TextView multi=label("多选",13,this::multi);multi.setTextColor(host.accent());
            tools.addView(multi,dp(54),-1);
        }
        tools.addView(label("导入",13,this::intro),dp(54),-1);
        ScrollView list=new ScrollView(a);panel.addView(list,-1,-1);
        LinearLayout rows=new LinearLayout(a);rows.setOrientation(LinearLayout.VERTICAL);list.addView(rows);
        if(items.isEmpty())rows.addView(label("还没有自定义 LUT",13,null),-1,dp(90));
        for(Item t:items){
            LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPaddingRelative(dp(RecorderControls.CAMERA_ROW),0,dp(RecorderControls.CAMERA_ROW),0);
            row.addView(image(thumbs.get(t.id)),dp(44),dp(44));
            LinearLayout info=new LinearLayout(a);info.setOrientation(LinearLayout.VERTICAL);flex(row,info);
            boolean used=active.id.equals(t.id);
            TextView name=label(t.name,13,null);name.setContentDescription(t.name);
            info.addView(name,-1,dp(34));
            TextView detail=label(t.size+"³ · "+percent(t.id)+"%"+(used?" · 使用中":""),11,null);
            detail.setTextColor(used?host.accent():0xaaffffff);info.addView(detail,-1,dp(23));
            row.addView(label("重命名",12,()->edit(t,t.name,null,thumbs.get(t.id))),dp(58),-1);
            row.addView(label("移除",12,()->confirm(t)),dp(48),-1);
            row.setOnClickListener(v->{
                if(busy()||!host.idle())return;
                page=1;
                browse(false);
                if(!used)select(t);
            });
            row.setOnLongClickListener(v->{if(!busy()){chosen.add(t.id);multi();}return true;});
            rows.addView(row,-1,dp(68));
        }
    }
    private void multi(){
        if(busy())return;
        begin(MULTI,Math.min(328,Math.max(192,106+items.size()*64)));
        LinearLayout top=row(44);
        top.addView(label("取消",13,this::manage),dp(72),-1);
        TextView count=label("",14,null);flex(top,count);
        TextView all=label("全选",13,null);all.setTextColor(host.accent());top.addView(all,dp(72),-1);
        ScrollView list=new ScrollView(a);
        panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout rows=new LinearLayout(a);rows.setOrientation(LinearLayout.VERTICAL);list.addView(rows);
        TextView remove=label("移除所选",14,this::confirmSelection);
        remove.setBackground(CameraGlassPanel.rounded(a,0x17ffffff,14));remove.setTextColor(host.accent());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(44));
        lp.setMargins(dp(14),dp(4),dp(14),dp(10));panel.addView(remove,lp);
        Runnable render=()->{
            int n=chosen.size();
            count.setText(CameraDigits.style(count,"已选 "+n+" / "+items.size()));
            all.setText(n==items.size()?"取消全选":"全选");
            remove.setEnabled(n>0);remove.setAlpha(n>0?1:.38f);
            for(int i=0;i<rows.getChildCount();i++){
                LinearLayout row=(LinearLayout)rows.getChildAt(i);
                boolean selected=chosen.contains(items.get(i).id);
                row.setSelected(selected);
                TextView check=(TextView)row.getChildAt(2);
                check.setText(selected?"✓":"");
                GradientDrawable circle=CameraGlassPanel.rounded(a,selected?host.accent():0,12);
                if(!selected)circle.setStroke(dp(1.5f),0x99ffffff);
                check.setBackground(circle);
            }
        };
        all.setOnClickListener(v->{
            if(chosen.size()==items.size())chosen.clear();else for(Item t:items)chosen.add(t.id);
            render.run();
        });
        for(Item t:items){
            LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPaddingRelative(dp(RecorderControls.CAMERA_ROW),0,dp(RecorderControls.CAMERA_ROW),0);row.setFocusable(true);
            row.addView(image(thumbs.get(t.id)),dp(44),dp(44));
            boolean current=active.id.equals(t.id);
            LinearLayout info=new LinearLayout(a);info.setOrientation(LinearLayout.VERTICAL);flex(row,info);
            info.addView(label(t.name,13,null),-1,dp(32));
            String detail=t.size+"³ · "+percent(t.id)+"%"+(current?" · 使用中":"");
            TextView desc=label(detail,11,null);desc.setTextColor(current?host.accent():0xaaffffff);
            info.addView(desc,-1,dp(22));
            row.setContentDescription(t.name+"，"+detail);
            TextView check=label("",15,null);check.setTextColor(Color.BLACK);
            row.addView(check,dp(23),dp(23));
            row.setOnClickListener(v->{
                if(!chosen.add(t.id))chosen.remove(t.id);
                render.run();
            });
            rows.addView(row,-1,dp(64));
        }
        render.run();
    }
    private void confirmSelection(){
        if(chosen.isEmpty()||busy())return;
        List<Item> selected=new ArrayList<>();
        for(Item t:items)if(chosen.contains(t.id))selected.add(t);
        boolean used=chosen.contains(active.id);
        begin(CONFIRM_BATCH,194);
        header("移除 "+selected.size()+" 张 LUT？","",null);
        TextView hint=label("仅移除应用内副本，原文件将保留"+(used?"\n正在使用的滤镜会切回原图":""),13,null);
        hint.setSingleLine(false);hint.setLineSpacing(dp(4),1);panel.addView(hint,-1,dp(85));
        button("确认移除",()->{
            if(!host.idle()||busy()){message("请等待相机就绪");return;}
            working=true;
            Runnable start=()->io.execute(()->{
                LutBatch.Report result=LutBatch.remove(library,selected);
                run(()->{
                    boolean activeGone=false;
                    for(Item t:result.completed){
                        activeGone|=active.id.equals(t.id);
                        items.remove(t);thumbs.remove(t.id);prefs.forgetLut(t.id);
                    }
                    chosen.clear();
                    if(activeGone)commit(LutEffect.ORIGINAL);
                    if(used&&!activeGone)rollback();else working=false;
                    if(open){
                        if(result.failed==0){manage();message("已移除 "+result.completed.size()+" 张 LUT");}
                        else summary(result,false);
                    }
                });
            });
            if(used)host.apply(LutEffect.ORIGINAL,start,()->{working=false;message("切换原图失败，未移除");});
            else start.run();
        });
    }

    private void confirm(Item t){
        begin(REMOVE,182);header("移除「"+t.name+"」？","",null);
        panel.addView(label("仅移除应用内副本，原文件将保留",13,null),-1,dp(75));
        button("确认移除",()->{
            if(!host.idle() || busy())return;
            working=true;
            boolean used=t.id.equals(active.id);
            Runnable remove=()->{
                try{io.execute(library.remove(t));}
                catch(IOException e){
                    if(used)rollback();else{working=false;message(e.getMessage());}
                    return;
                }
                items.remove(t);thumbs.remove(t.id);prefs.forgetLut(t.id);
                working=false;
                if(used)commit(LutEffect.ORIGINAL);
                if(open)manage();
            };
            if(used)host.apply(LutEffect.ORIGINAL,remove,()->working=false);else remove.run();
        });
    }
}

