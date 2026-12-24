package com.miuicam.recorder.settings;

import android.content.*;
import android.hardware.camera2.CameraCharacteristics;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;
import com.miuicam.recorder.BuildConfig;
import com.miuicam.recorder.R;
import com.miuicam.recorder.engine.*;
import static com.miuicam.recorder.settings.DiagnosticRun.Kind.*;
import com.miuicam.recorder.settings.DiagnosticRun.Kind;

public final class DiagnosticsActivity extends DiagnosticPage {
    private enum Page {
        HOME("设备兼容性诊断"), PLAN("完整诊断"), CAMERA_TEST("相机与镜头"), LENS("镜头详情"), INPUT("系统录音"),
        DIRECT("USB 直采"), RECENT("最近拍摄"), PERFORMANCE("预览与界面"), DEVICE("设备信息"),
        AUDIO("音频兼容性诊断"), HOST("USB Host"), STEREO("双声道专项测试"), SESSIONS("采集会话"),
        EXPORT("导出报告"), DETAIL("详细记录");
        final String title;
        Page(String title) { this.title=title; }
    }
    private static final String[] SCOPES = {"完整报告","相机","音频","界面布局","拍摄轨迹","USB Host 与历史连接","双声道与信号","采集与时钟","耳返与成片"};
    private static final int TEXT=41, JSON=42, ZIP=43;
    private final Deque<Page> history = new ArrayDeque<>();
    private final EnumMap<Page,Integer> offsets = new EnumMap<>(Page.class);
    private Page page = Page.HOME;
    private CameraCatalog catalog;
    private Map<String,String[]> routes;
    private JSONObject report, runtime, tests;
    private DiagnosticRun active;
    private boolean loading;
    private int scope;
    private String detailTitle, exportText, routeKey;
    private Object detailContent;
    private TextView progressLabel, progressNote, stopButton;
    private ProgressBar progress;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        init(Page.HOME.title);
        exportText=(String)getLastNonConfigurationInstance();
        if (Build.VERSION.SDK_INT>=33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::back);
        if (state!=null) {
            scope=state.getInt("scope",0);
            Page saved=Page.valueOf(state.getString("page","HOME"));
            if (saved!=Page.HOME && saved!=Page.DETAIL) { history.push(Page.HOME); page=saved; }
        }
        refresh();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("scope",scope);
        Page visible=page==Page.DETAIL?history.peek():page;
        state.putString("page",(visible==Page.LENS?Page.CAMERA_TEST:visible).name());
    }

    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean dirty;
    private final Runnable refreshTopology=()->{
        if(!alive()||!dirty||loading||active!=null||page==Page.DETAIL||page==Page.EXPORT)return;
        dirty=false;
        refresh();
    };
    private final Runnable topologyChanged=()->{
        dirty=true;
        main.removeCallbacks(refreshTopology);
        main.postDelayed(refreshTopology,420);
    };
    @Override protected void onStart(){
        super.onStart();
        AudioJournal.instance.listen(topologyChanged);
    }
    @Override protected void onStop(){
        AudioJournal.instance.unlisten(topologyChanged);
        main.removeCallbacks(refreshTopology);
        super.onStop();
    }
    @Override protected void onResume(){
        super.onResume();
        if(report!=null && (page==Page.HOST||page==Page.AUDIO||page==Page.DIRECT||page==Page.STEREO)&&active==null)topologyChanged.run();
    }
    @Override protected void onPause() {
        if (active!=null) cancel();
        super.onPause();
    }

    @Override public void onBackPressed() { back(); }

    @Override void back() {
        if (active!=null) { cancel(); return; }
        if (history.isEmpty()) { finish(); return; }
        page=history.pop();
        detailContent=null;
        if (!loading && report!=null) {
            if(dirty){dirty=false;refresh();}else render(false);
        }
    }

    private void open(Page next) {
        if (loading || active!=null) return;
        if(dirty){refresh();return;}
        offsets.put(page,scroll.getScrollY());
        history.push(page);
        page=next;
        offsets.remove(next);
        render(true);
    }

    private boolean alive() { return !isFinishing() && !isDestroyed(); }

    @Override void refresh() {
        if (loading || active!=null) return;
        loading=true;
        dirty=false;
        begin(page.title,false);
        note(card(),"正在读取设备信息…");
        new Thread(()->{
            try {
                CameraCatalog found=null;
                try { found=new CameraCatalog(getApplicationContext()); }
                catch (Exception e) { SessionStats.event("读取相机列表失败",e); }
                CameraCatalog next=found;
                JSONObject data=DeviceReport.collect(getApplicationContext(),next);
                if (BuildConfig.DEBUG) try (OutputStream out=openFileOutput("device-v1.json",MODE_PRIVATE)) {
                    out.write(data.toString(2).getBytes("UTF-8"));
                } catch (IOException ignored) {}
                runOnUiThread(()->{
                    if (!alive()) return;
                    loading=false;
                    catalog=next;
                    routes=next==null?Collections.emptyMap():next.trials();
                    report=data;
                    runtime=data.optJSONObject("runtime");
                    JSONObject cat=data.optJSONObject("catalog");
                    tests=cat==null?null:cat.optJSONObject("tests");
                    if(dirty){topologyChanged.run();return;}
                    render(true);
                });
            } catch (Exception | LinkageError error) {
                SessionStats.event("读取诊断信息失败",error);
                runOnUiThread(()->{
                    if (!alive()) return;
                    loading=false;
                    begin("设备兼容性诊断",true);
                    button(hero("无法读取设备信息","请结束其他拍摄或录音后重试"),"重新读取",this::refresh);
                });
            }
        },"device-report").start();
    }

    private void render(boolean forward) {
        begin(page==Page.DETAIL?detailTitle:page.title,page!=Page.DETAIL && page!=Page.EXPORT);
        switch (page) {
            case HOME: overview();break;
            case AUDIO: audioHub();break;
            case HOST: hostPage();break;
            case STEREO: stereoPage();break;
            case SESSIONS: sessionPage();break;
            case PLAN: plan();break;
            case CAMERA_TEST: lenses();break;
            case LENS: lens();break;
            case INPUT: case DIRECT: audio(page==Page.DIRECT);break;
            case RECENT: recent();break;
            case PERFORMANCE: performance();break;
            case DEVICE: device();break;
            case EXPORT: exports();break;
            case DETAIL:
                TextView raw=note(card(),describe(detailContent));
                raw.setTextIsSelectable(true);
                raw.setTextColor(text);
                raw.setTextSize(13);
                break;
        }
        int y=forward?0:offsets.containsKey(page)?offsets.get(page):0;
        Page expected=page;
        scroll.post(()->{if (page==expected && active==null && !loading) scroll.scrollTo(0,y);});
        reveal(forward);
    }

    private void start(Kind kind,String single) {
        if (active!=null || loading) return;
        if(dirty){refresh();return;}
        DiagnosticRun run=new DiagnosticRun(this,catalog,kind,single,usbReady(),(step,total,title,hint)->
            runOnUiThread(()->{
                if (!alive() || active==null || active.stop.get()) return;
                heroTitle.setText(title);
                progressLabel.setText("第 "+step+" 项   /   共 "+total+" 项");
                progressNote.setText(hint);
                progress.setIndeterminate(total==1);
                progress.setMax(total);
                progress.setProgress(step-1);
            }));
        if (CameraTrial.busy(this) || !CameraCatalog.testing.compareAndSet(false,true)) {
            toast("请先结束拍摄或录音，再重试"); return;
        }
        active=run;
        begin("正在诊断",false);
        LinearLayout panel=hero("正在准备","保持此页打开，离开会停止检测");
        progressLabel=medium("正在连接设备…",16,text);
        progressLabel.setPaddingRelative(dp(16),dp(4),dp(16),dp(4));
        panel.addView(progressLabel);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(accent));
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        progress.setPadding(dp(16),0,dp(16),0);
        panel.addView(progress,-1,dp(18));
        progressNote=note(panel,"");
        stopButton=button(panel,"停止诊断",this::cancel);
        new Thread(()->{
            JSONObject result=run.execute();
            SessionStats.put("diagnosis.lastRun",result);
            runOnUiThread(()->{
                if (!alive()) return;
                active=null;
                if (page==Page.PLAN) { page=history.pop(); offsets.remove(Page.HOME); }
                else if (result.optBoolean("stopped")) toast("检测已停止");
                else if (result.optJSONArray("notes").length()>0) toast(describe(result.opt("notes")));
                refresh();
            });
        },"diagnostic-run").start();
    }

    private void cancel() {
        active.stop.set(true);
        heroTitle.setText("正在停止");
        progressNote.setText("正在释放设备，请稍候");
        stopButton.setText("正在停止…");
        stopButton.setEnabled(false);
    }

    private String lastRun() {
        JSONObject last=runtime.optJSONObject("diagnosis.lastRun");
        if (last==null) return "";
        String time=android.text.format.DateFormat.format("HH:mm",last.optLong("time")).toString();
        int done=last.optInt("completed"), total=last.optInt("total");
        String label=last.optBoolean("stopped")?"已停止":done==total && total>0?"检测结束":"部分未测";
        String summary=time+"  "+label+"  ·  已测 "+done+" 项";
        if (last.optInt("review")>0) summary+="，"+last.optInt("review")+" 项需复核";
        JSONArray notes=last.optJSONArray("notes");
        if (notes!=null && notes.length()>0) summary+="\n"+describe(notes);
        return summary;
    }

    private boolean usbReady() {
        JSONArray devices=report.optJSONArray("usb");
        if (devices!=null) for (int i=0;i<devices.length();i++) {
            JSONObject device=devices.optJSONObject(i);
            if (device!=null && device.optBoolean("permission")) return true;
        }
        return false;
    }

    private String usbState() {
        JSONArray devices=report.optJSONArray("usb");
        if (devices==null) return "无法读取 USB 状态";
        if (devices.length()==0) return "未发现直采候选";
        if (!usbReady()) return "已连接，等待授权";
        return devices.length()+" 台设备已连接";
    }

    private String audioState(boolean direct) {
        JSONObject last=runtime.optJSONObject(direct?"audio.testUAC":"audio.testSystem");
        if(direct&&last!=null){
            JSONArray rows=last.optJSONArray("rows"),live=host().optJSONArray("recorderCandidates");
            boolean same=false;
            for(int i=0;rows!=null&&i<rows.length();i++)for(int j=0;j<live.length();j++)
                if(live.optString(j).equals(rows.optJSONObject(i).optString("connectionId")))same=true;
            if(!same)return "当前连接尚未测试";
        }
        if (last==null) return direct?usbState():"检查输入设备与左右声道";
        if (last.optBoolean("cancelled")) return "上次检测已停止";
        return DiagnosticRun.needsReview(last,direct)?"上次检测有待复核项":"已采集，查看声道分析";
    }

    private String lensState() {
        if (routes.isEmpty()) return "暂无可检测的镜头";
        int tried=0, failed=0;
        for (String id:routes.keySet()) {
            JSONObject result=tests==null?null:tests.optJSONObject(id);
            if (result!=null) { tried++; if (result.optBoolean("FAILED")) failed++; }
        }
        return tried==0?routes.size()+" 条可测路径  ·  尚未检测":
                "已测 "+tried+" / "+routes.size()+" 条路径"+(failed>0?"  ·  "+failed+" 条失败":"");
    }

    private void overview() {
        String version=("aux".equals(BuildConfig.FLAVOR)?"AUX 版":"标准版")+"  ·  "+BuildConfig.VERSION_NAME;
        String brand=Build.BRAND;
        String model=Build.MODEL.toLowerCase(Locale.ROOT).startsWith(brand.toLowerCase(Locale.ROOT))
                ?Build.MODEL:brand+" "+Build.MODEL;
        LinearLayout panel=hero(model,"Android "+Build.VERSION.RELEASE+"  ·  "+version);
        String status=lastRun();
        if (!status.isEmpty()) {
            TextView last=note(panel,status);
            last.setTextSize(13);
            last.setPaddingRelative(dp(16),0,dp(16),dp(10));
        }
        button(panel,"开始完整诊断",()->open(Page.PLAN));
        heading("专项检测");
        LinearLayout box=group();
        item(box,"相机与镜头",lensState(),()->open(Page.CAMERA_TEST));
        item(box,"音频兼容性诊断","系统录音、USB 直采和双声道测试",()->open(Page.AUDIO));
        value(box,"USB Host","授权与插拔记录",host().optJSONArray("currentDevices").length()+" 台",()->open(Page.HOST));
        heading("记录与报告");
        box=group();
        item(box,"最近拍摄","",()->open(Page.RECENT));
        item(box,"预览与界面","",()->open(Page.PERFORMANCE));
        item(box,"设备信息","",()->open(Page.DEVICE));
        item(box,"导出报告","",()->open(Page.EXPORT));
    }

    private void plan() {
        LinearLayout box=hero("开始前请确认","检测期间请保持此页打开，随时可以停止");
        note(box,"试拍不会存入相册，录音只保留统计信息。");
        heading("按顺序检测");
        box=group();
        item(box,"相机与镜头",routes.isEmpty()?"无可测镜头，将跳过":"逐一试拍 "+routes.size()+" 条路径，检查预览、照片和短视频",null);
        item(box,"系统录音","每组采音约 2.5 秒。请依次从左右两侧发声",null);
        item(box,"USB 直采",usbReady()?"已授权设备将按支持的格式采音":usbState()+"，将跳过此项",null);
        note(body,"实际成片和界面性能取自最近的使用记录。需要分析成片时，请先正常拍摄一段视频。");
        button(body,"确认并开始",()->start(ALL,null));
    }

    private void detail(LinearLayout box,String name,Object content) {
        boolean empty=content==null || content==JSONObject.NULL ||
                (content instanceof JSONObject && ((JSONObject)content).length()==0) ||
                (content instanceof JSONArray && ((JSONArray)content).length()==0);
        if (empty) { value(box,name,"","暂无记录",null); return; }
        item(box,name,"",()->{
            detailTitle=name;
            detailContent=content;
            open(Page.DETAIL);
        });
    }

    private String lensName(String key) {
        String[] pair=routes.get(key);
        Optics lens=catalog.all.get(pair[1]==null?pair[0]:pair[1]);
        Integer facing=lens.info.get(CameraCharacteristics.LENS_FACING);
        String position=lens.back?"后置":Integer.valueOf(CameraCharacteristics.LENS_FACING_FRONT).equals(facing)?"前置":"外接";
        return position+(pair[1]!=null?"物理镜头":lens.logical?"组合镜头":"镜头")+"  ·  "+key;
    }

    private String lensResult(String key) {
        JSONObject v=tests==null?null:tests.optJSONObject(key);
        if (v==null) return "尚未检测";
        if (v.optBoolean("FAILED")) {
            if (v.has("error")) return "调用异常，查看检测记录";
            if (!v.optBoolean("released")) return "设备释放异常";
            List<String> missing=new ArrayList<>();
            if (!v.optBoolean("PREVIEW_VERIFIED")) missing.add("预览");
            if (!v.optBoolean("PHOTO_VERIFIED")) missing.add("拍照");
            if (!v.optBoolean("VIDEO_VERIFIED")) missing.add("录像");
            return android.text.TextUtils.join("、",missing)+"未通过";
        }
        return (v.has("restricted")?"试拍通过，仅供诊断":"试拍通过")+"  "+v.optString("videoSize","");
    }

    private void lenses() {
        LinearLayout box=hero("镜头试拍",lensState());
        note(box,"依次检查预览、拍照和短视频，不录音，不存相册。结果仅对应试拍规格。");
        if (!routes.isEmpty()) {
            button(box,"检测全部镜头",()->start(LENSES,null));
            heading("单独检测与结果");
            box=group();
            for (String key:routes.keySet()) item(box,lensName(key),lensResult(key),()->{
                routeKey=key;
                open(Page.LENS);
            });
            boolean bound=false;
            for (String[] pair:routes.values()) if (pair[1]!=null) bound=true;
            if (bound)
                note(body,"箭头表示通过组合镜头调用指定物理镜头。不同路径可能使用同一颗镜头。");
        }
        heading("详细记录");
        box=group();
        detail(box,"镜头排序与检测记录",report.opt("catalog"));
        detail(box,"镜头与输出规格",report.opt("cameras"));
        detail(box,"专业参数与镜头响应",filter(report,"result.","request.","zoom.","exposure."));
    }

    private void lens() {
        if (!routes.containsKey(routeKey)) {
            note(card(),"该镜头当前不可用，请返回刷新镜头列表。");
            return;
        }
        JSONObject result=tests==null?null:tests.optJSONObject(routeKey);
        LinearLayout header=hero(lensName(routeKey),lensResult(routeKey));
        note(header,"试拍时会短暂占用相机，不录音，不存入相册。");
        button(header,result==null?"开始试拍":"重新试拍",()->start(LENSES,routeKey));
        if (result==null) return;
        heading("上次试拍");
        LinearLayout box=group();
        String unknown="未验证";
        item(box,"预览",result.optBoolean("PREVIEW_VERIFIED")?"已获取预览画面":unknown,null);
        item(box,"照片",result.optBoolean("PHOTO_VERIFIED")?result.optString("photoSize","已验证"):unknown,null);
        double fps=result.optDouble("encodedFps",0);
        String video=result.optString("videoSize","已验证")+(fps>0?String.format(Locale.ROOT,"  ·  %.1f fps",fps):"");
        item(box,"视频",result.optBoolean("VIDEO_VERIFIED")?video:unknown,null);
        item(box,"设备释放",result.optBoolean("released")?"已确认":"未确认",null);
        detail(box,"试拍数据",result);
    }

    private JSONObject host(){return report.optJSONObject("usbHost");}
    private JSONObject journal(){return report.optJSONObject("audio");}
    private String hostStatus(){
        JSONObject h=host();
        if(h==null||!"ok".equals(h.optString("enumeration")))return "设备列表不可读";
        return "系统可见 "+h.optJSONArray("currentDevices").length()+" 台  ·  直采候选 "+h.optJSONArray("recorderCandidates").length()+" 台";
    }
    private void audioHub(){
        JSONObject h=host(),a=journal();
        JSONArray devices=h.optJSONArray("currentDevices"),history=a.optJSONArray("diagnosticRuns");
        JSONObject input=null;
        for(int i=0;i<devices.length();i++){
            JSONObject d=devices.optJSONObject(i);
            if(d.optBoolean("candidate")&&(input==null||d.optBoolean("permission")))input=d;
        }
        int count=h.optJSONArray("recorderCandidates").length();
        String name=input==null?"USB 麦克风":input.optString("product");
        if(name.isEmpty())name=input.optString("vidPid");
        if(count>1)name="USB 音频设备";
        String status=input==null?"未发现":count>1?count+" 台":input.optBoolean("permission")?"已授权":"待授权";
        LinearLayout box=group();
        value(box,name,count>1?hostStatus():"",status,()->open(Page.HOST));
        JSONArray recent=a.optJSONArray("captureSessions");
        for(int i=recent.length()-1;i>=0;i--){
            JSONObject s=recent.optJSONObject(i);
            if(!s.has("firstPcm")||!s.has("pcm")||s.has("failure")||s.optString("status").equals("CANCELLED"))continue;
            if(!s.isNull("connectionId")){
                boolean match=false;
                for(int k=0;k<devices.length();k++)if(s.optString("connectionId").equals(devices.optJSONObject(k).optString("connectionId")))match=true;
                if(!match)continue;
            }
            JSONObject pcm=s.optJSONObject("pcm"),fmt=s.optJSONObject("actual"),request=s.optJSONObject("request");
            String route="UAC".equals(s.optString("backend"))?"UAC 直采":"系统录音";
            JSONObject routed=fmt==null?null:fmt.optJSONObject("route");
            if(routed!=null)route=AudioRoutePolicy.input(routed.optInt("routeType",-1));
            String format=fmt!=null&&fmt.has("rate")?fmt.optInt("rate")+" Hz  ·  "+fmt.optInt("bits")+" bit  ·  ":"";
            String hint=format+pcm.optInt("channels")+" 声道";
            if(request!=null&&request.optBoolean("fallback")){
                String reason=request.optString("reason","");
                hint+="\n"+(reason.contains("No authorized")?"直采不可用，已回退":"已回退，点按查看原因");
            }
            value(box,"上次采集",hint,route,()->{detailTitle="上次采集";detailContent=s;open(Page.DETAIL);});
            break;
        }
        JSONObject summary=report.optJSONObject("summary");
        for(String key:new String[]{"confirmedIssues","suspectedIssues","unknowns","recommendedTests"}){
            JSONArray lines=summary.optJSONArray(key);
            if(lines==null||lines.length()==0)continue;
            String msg=lines.optString(0);
            if(msg.startsWith("L6 · 首"))msg="USB 原始数据的前 8192 帧左右相同，解码结果一致。请检查声卡输入和混音。";
            else if(msg.startsWith("L8 · 本次连接最近采集左右"))msg="上次采集的左右声道样本相同，建议进行分路测试。";
            else if(msg.startsWith("L1 · 当前 Host"))msg="当前未发现 USB 设备，仍可检测系统录音。";
            else if(msg.startsWith("L2 · "))msg="点按设备名称，在 USB Host 中授权访问。";
            else if(msg.startsWith("L3 · 已授权"))msg="已连接，可以开始直采测试。";
            note(body,msg);
            break;
        }
        heading("音频检测");
        box=group();
        runRow(box,"快速诊断","检查系统录音、直采格式和信号",()->start(QUICK,null));
        runRow(box,"完整诊断","对照常用采样率、位深和声道",()->start(FULL,null));
        runRow(box,"深度诊断","逐项检查录音档位与时钟，最多 48 组",()->start(DEEP,null));
        note(body,"请保持连接并持续发声。仅保存统计数据，可随时停止。");
        heading("专项检测");
        box=group();
        value(box,"USB Host","仅观察设备、路由与插拔记录",h.optJSONArray("currentDevices").length()+" 台",()->open(Page.HOST));
        value(box,"UAC 直采","",usbReady()?"可测试":"待连接或授权",()->open(Page.DIRECT));
        item(box,"系统录音","",()->open(Page.INPUT));
        item(box,"双声道测试","检查底噪、左右输入和双音分离",()->open(Page.STEREO));
        heading("记录与报告");
        box=group();
        if(history.length()>0){
            JSONObject last=history.optJSONObject(history.length()-1).optJSONObject("summary");
            String hint=last.optBoolean("stopped")?"上次已停止":"上次完成 "+last.optInt("completed")+" 项，"+last.optInt("review")+" 项待复核";
            value(box,"诊断历史",hint,history.length()+" 次",()->{detailTitle="诊断历史";detailContent=history;open(Page.DETAIL);});
        }else value(box,"诊断历史","","暂无记录",null);
        value(box,"采集会话","接口、时钟、传输与 PCM",recent.length()+" 条",()->open(Page.SESSIONS));
        if(a.optJSONArray("monitor").length()==0)note(box,"本应用暂无可验证的耳返输出记录。");
        else detail(box,"耳返与监听输出",a.opt("monitor"));
        detail(box,"音频路由事件",a.opt("routeEvents"));
        JSONArray takes=a.optJSONArray("recordingTakes");
        if(takes.length()==0)value(box,"成片音轨验证","","暂无录像",null);
        else {
            JSONObject take=takes.optJSONObject(takes.length()-1),check=take.optJSONObject("pcmVerification");
            String saved=take.optInt("rate")+" Hz · "+take.optInt("savedBits")+" bit · "+take.optInt("savedChannels")+" 声道";
            String verdict=check==null||!check.has("byteExactInWindows")?"未验证":check.optBoolean("byteExactInWindows")?"抽样一致":"需复核";
            value(box,"成片音轨验证",saved,verdict,()->{detailTitle="历史成片";detailContent=takes;open(Page.DETAIL);});
        }
        detail(box,"诊断依据",summary);
        item(box,"导出报告","",()->{scope=2;open(Page.EXPORT);});
    }
    private void hostPage(){
        JSONObject h=host();
        LinearLayout panel=hero("仅观察 USB Host",hostStatus());
        note(panel,"本页只观察设备和路由，不打开声卡。插入时请关闭应用选择弹窗。可用输出不代表正在播放。");
        button(panel,"刷新设备列表",this::refresh);
        JSONArray devices=h.optJSONArray("currentDevices");
        for(int i=0;i<devices.length();i++){
            JSONObject d=devices.optJSONObject(i);
            heading(d.optString("product")+"  ·  "+d.optString("vidPid"));
            LinearLayout box=group();
            boolean request=d.optBoolean("candidate")&&!d.optBoolean("permission");
            item(box,d.optBoolean("permission")?"已授权":request?"点按申请授权":"未授权",d.optString("filter"),request?()->{
                android.hardware.usb.UsbManager m=getSystemService(android.hardware.usb.UsbManager.class);
                android.hardware.usb.UsbDevice v=null;
                try{
                    for(android.hardware.usb.UsbDevice item:m.getDeviceList().values())
                        if(AudioJournal.instance.current(item,d.optString("connectionId"))){v=item;break;}
                }catch(RuntimeException e){toast("无法查询 USB 设备");return;}
                if(v==null){toast("连接已变化，请刷新");return;}
                com.miuicam.recorder.usb.CameraUsbPermission.request(this,v,true);
            }:null);
            detail(box,"接口、端点与原始描述符",d);
        }
        heading("标记现场");
        LinearLayout box=group();
        for(String text:new String[]{"已插入","保持不动","主动拔出","蓝牙开始播放","声音中断","声音恢复","USB 自动路由开启","USB 自动路由关闭"})item(box,text,"",()->{
            AudioJournal.instance.mark("USER · "+text);toast("已记录操作时间");refresh();
        });
        heading("枚举记录");
        box=group();
        detail(box,"系统输入",h.opt("systemAudioInputs"));
        detail(box,"系统输出",h.opt("systemAudioOutputs"));
        detail(box,"音频路由事件",journal().opt("routeEvents"));
        JSONArray disconnected=h.optJSONArray("connectionHistory");
        if(disconnected.length()>0){
            heading("已断开的设备");
            box=group();
            for(int i=disconnected.length()-1;i>=0;i--){
                JSONObject dev=disconnected.optJSONObject(i);
                String name=dev.optString("product");
                String label=name.isEmpty()?dev.optString("vidPid"):name;
                String hint=String.format(Locale.ROOT,"可见 %.2f 秒  ·  ",dev.optLong("observedMs")/1000.0)
                    +(dev.has("descriptorHex")?"已保留描述符":"无描述符记录");
                item(box,label,hint,()->{detailTitle=label;detailContent=dev;open(Page.DETAIL);});
            }
        }
        detail(box,"插拔、授权与快照",h.opt("attachDetachEvents"));
    }
    private void sessionPage(){
        JSONArray list=journal().optJSONArray("captureSessions");
        LinearLayout box=hero("共 "+list.length()+" 条会话","按时间从新到旧排列");
        note(body,"传输统计区分有效载荷和补偿帧。电平按交付窗口计算，每声道最多分析 192000 帧。");
        box=group();
        for(int i=list.length()-1;i>=0;i--){
            JSONObject s=list.optJSONObject(i),pcm=s.optJSONObject("pcm"),f=s.optJSONObject("failure");
            String label=s.optString("backend")+"  ·  "+s.optString("sessionId").substring(0,8);
            String state=s.optString("status");
            if(f!=null)state=f.optString("stage")+" · "+f.optString("error");
            else if(pcm!=null)state=pcm.optLong("deliveredFrames")+" 帧 · "+pcm.optString("result");
            else if("inspect".equals(s.optString("purpose")))state="读取设备规格";
            item(box,label,state,()->{detailTitle=label;detailContent=s;open(Page.DETAIL);});
        }
    }
    private void stereoPage(){
        LinearLayout panel=hero("测试前准备","每条路径采集 4 秒，信号准备好后点按对应步骤");
        note(panel,"保持同一设备、接线和增益，关闭耳返。先测系统输入，再测已授权的直采。单麦可能同时收到左右声音。");
        JSONArray runs=journal().optJSONArray("diagnosticRuns");
        String[] steps={"保持安静，测量底噪","仅左侧输入信号","仅右侧输入信号","左 400 Hz，右 1000 Hz"};
        for(int n=0;n<4;n++){
            int index=n;
            heading("第 "+(n+1)+" 步");
            LinearLayout box=group();
            runRow(box,steps[n],"",()->start(SPLIT,String.valueOf(index)));
            for(int r=runs.length()-1;r>=0;r--){
                JSONObject run=runs.optJSONObject(r),meta=run.optJSONObject("summary");
                if(meta.optInt("step",-1)!=n)continue;
                JSONArray tests=run.optJSONArray("results");
                if(meta.optBoolean("stopped")){note(box,"本次已取消");break;}
                for(int i=0;i<tests.length();i++){
                    JSONObject test=tests.optJSONObject(i);
                    JSONArray rows=test.optJSONArray("rows");
                    for(int k=0;k<rows.length();k++){
                        JSONObject row=rows.optJSONObject(k),pcm=row.optJSONObject("pcm");
                        boolean usb="UAC".equals(test.optString("backend"));
                        String title=usb?"UAC 直采":row.optInt("deviceType")==15?"系统内置":"系统 USB";
                        String msg=DiagnosticRun.observation(row,usb);
                        if(pcm!=null&&pcm.optInt("channels")==2){
                            double l=pcm.optDouble("rmsL",0),right=pcm.optDouble("rmsR",0);
                            msg=String.format(Locale.ROOT,"左 %.1f  ·  右 %.1f dBFS\n",20*Math.log10(Math.max(1e-12,l)),20*Math.log10(Math.max(1e-12,right)))+msg;
                        }
                        item(box,title,msg,()->{detailTitle=title;detailContent=row;open(Page.DETAIL);});
                    }
                }
                break;
            }
        }
        note(body,"第 4 步需要分路输入稳定正弦信号。左右不同只能排除逐样本复制。结果按历史步骤展示，各次接线与配置请核对会话编号。");
        button(body,"导出双声道报告",()->{scope=6;open(Page.EXPORT);});
    }

    private void audio(boolean direct) {
        boolean available=!direct || usbReady();
        LinearLayout box=hero(direct?(available?"直采格式检测":"连接与授权"):"双声道检测",direct?usbState():"48 kHz  ·  16 bit  ·  请求双声道");
        if (available) {
            note(box,(direct?"交替测试各个录音档位，每台已授权设备最多 16 组。":"通过系统测试内置和 USB 输入，比较两种声道配置。")
                    +"每组约 2.5 秒，请先后从左右两侧发声。只保留统计信息。");
            button(box,"开始检测",()->start(direct?UAC:SYSTEM,null));
        } else {
            item(box,"USB Host","查看系统可见设备并申请授权",()->open(Page.HOST));
            button(box,"重新识别",this::refresh);
        }
        JSONObject last=runtime.optJSONObject(direct?"audio.testUAC":"audio.testSystem");
        if (last!=null) {
            heading(last.optBoolean("cancelled")?"上次检测已停止，数据可能不完整":"上次检测结果");
            box=group();
            JSONArray rows=last.optJSONArray("rows");
            if (rows==null || rows.length()==0) item(box,"未采集到数据","请确认设备连接和麦克风权限",null);
            else for (int i=0;i<rows.length();i++) {
                JSONObject v=rows.optJSONObject(i);
                if (v==null) continue;
                if (!v.has("backend")) { item(box,DiagnosticRun.observation(v,direct),"",null); continue; }
                String name=direct?v.optInt("rate")+" Hz  ·  "+v.optInt("bits")+" bit  ·  "+v.optInt("requestedChannels")+" 声道":
                        (v.optInt("deviceType")==android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC?"内置麦克风":"USB 输入")
                        +" "+v.optInt("preferredId")+("index".equals(v.optString("maskType"))?"  ·  索引模式":"  ·  位置模式");
                String hint=DiagnosticRun.observation(v,direct);
                if(direct){
                    boolean current=false;
                    JSONArray live=host().optJSONArray("recorderCandidates");
                    for(int k=0;k<live.length();k++)if(live.optString(k).equals(v.optString("connectionId")))current=true;
                    if(!current)hint="历史连接 · "+hint;
                }
                if(!direct)hint=v.optInt("rate")+" Hz · "+v.optInt("bits")+" bit · "+v.optInt("requestedChannels")+" 声道 · 源 "+v.optInt("source")+"\n"+hint;
                else if(v.optJSONObject("actual")!=null){
                    JSONObject format=v.optJSONObject("actual").optJSONObject("format");
                    if(format!=null)hint="Alt "+format.optInt("alt")+" · "+format.optInt("slotBytes")+" 字节容器 · "+hint;
                }
                item(box,name,hint,()->{
                    detailTitle=name;detailContent=v;open(Page.DETAIL);
                });
            }
        }
        heading("详细记录");
        box=group();
        detail(box,"声道检测数据",filter(report,"audio.test"));
        detail(box,direct?"USB 接口与格式":"系统输入设备",report.opt(direct?"usb":"inputs"));
        detail(box,"录音、音效与成片",filter(report,"audio.","output."));
    }

    private void recent() {
        LinearLayout box=group();
        String route=runtime.optString("camera.route","暂无记录");
        item(box,"最近使用的镜头",routes.containsKey(route)?lensName(route):route,null);
        item(box,"录像设置",runtime.optString("video.config","暂无记录"),null);
        item(box,"最近确认的输入",runtime.optString("audio.lastConfirmed","暂无记录"),null);
        item(box,"最近成片的音轨",runtime.optString("output.audio","暂无记录"),null);
        note(body,"每项显示最近一次读到的值，可能来自不同拍摄。试拍不会替代实际成片。");
        heading("详细记录");
        box=group();
        detail(box,"拍摄轨迹与事件",filter(report,"trace","events"));
        detail(box,"拍摄会话与输出文件",filter(report,"camera.","session.","verified.","output."));
    }

    private void performance() {
        double fps=runtime.optDouble("preview.uniqueInputFps",0);
        double hz=runtime.optDouble("display.reportHz",0);
        LinearLayout box=group();
        item(box,"最近预览输入",fps>0?String.format(Locale.ROOT,"%.1f fps",fps):"暂无记录",null);
        item(box,"当前屏幕刷新率",hz>0?String.format(Locale.ROOT,"%.1f Hz",hz):"暂无记录",null);
        item(box,"布局检查",runtime.optString("layout.warnings","暂无记录"),null);
        heading("详细记录");
        box=group();
        detail(box,"GPU、预览与录像",filter(report,"gpu.","preview","video.","glass."));
        detail(box,"编码器声明",report.opt("encoders"));
        detail(box,"布局与触摸边界",filter(report,"layout."));
        detail(box,"刷新率与界面帧耗时",filter(report,"ui.","display."));
    }

    private void device() {
        JSONObject data=report.optJSONObject("device");
        LinearLayout box=group();
        item(box,Build.MODEL,"Android "+Build.VERSION.RELEASE+"  ·  "+data.optString("soc"),null);
        item(box,getString(R.string.app_name)+" "+BuildConfig.VERSION_NAME,BuildConfig.FLAVOR+"  ·  "+BuildConfig.BUILD_TYPE,null);
        heading("说明与参数");
        box=group();
        detail(box,"设备、应用与显示模式",AudioChecks.obj("device",data,"identity",report.opt("identity"),"display",report.opt("displayModes")));
        detail(box,"状态与指标说明",report.opt("status"));
    }

    private void exports() {
        heading("报告范围");
        LinearLayout box=group();
        for (int i=0;i<SCOPES.length;i++) {
            int which=i;
            choice(box,SCOPES[i],scope==i,()->{
                int y=scroll.getScrollY();
                scope=which;
                offsets.put(Page.EXPORT,y);
                render(false);
            });
        }
        heading("保存与分享");
        box=group();
        item(box,"深度诊断包","完整报告与分项索引  ·  ZIP",()->export(ZIP));
        item(box,"保存 JSON","适合分析和排查问题",()->export(JSON));
        item(box,"保存 TXT","方便直接阅读",()->export(TEXT));
        item(box,"复制文本","",()->{
            try {
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name),describe(part(scope))));
                toast("已复制");
            } catch (Exception e) { toast("复制失败，请保存文件"); }
        });
        item(box,"分享文本","",()->{
            try {
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT,describe(part(scope))),"分享报告"));
            } catch (Exception e) { toast("请先保存文件"); }
        });
        note(body,"报告包含设备信息和检测记录，不含照片、视频或录音。分享前请确认接收方。");
    }

    private String describe(Object obj){
        if(obj instanceof JSONArray){
            JSONArray a=(JSONArray)obj;
            StringBuilder list=new StringBuilder();
            for(int i=0;i<a.length();i++){
                if(i>0)list.append(a.opt(i) instanceof JSONObject?"\n":" · ");
                list.append(describe(a.opt(i)));
            }
            return a.length()==0?"[]":list.toString();
        }
        if(!(obj instanceof JSONObject))return obj==null||obj==JSONObject.NULL?"未知":obj.toString();
        JSONObject o=(JSONObject)obj;StringBuilder out=new StringBuilder();
        for(Iterator<String> it=o.keys();it.hasNext();){
            String key=it.next();Object value=o.opt(key);
            out.append(key.replaceFirst("^android\\.","")).append(value instanceof JSONObject?"\n":"   ").append(describe(value)).append('\n');
        }
        return out.toString();
    }
    private JSONObject filter(JSONObject data,String... prefixes){
        JSONObject sub=new JSONObject(),runtime=data.optJSONObject("runtime");
        if(runtime!=null)for(Iterator<String> it=runtime.keys();it.hasNext();){
            String key=it.next();for(String p:prefixes)if(key.startsWith(p))try{sub.put(key,runtime.opt(key));}catch(Exception ignored){}
        }
        return sub;
    }
    private JSONObject part(int index){
        if(index==0)return report;
        JSONObject r=AudioChecks.obj("schema",3,"report",report.opt("report"),"identity",report.opt("identity"),"device",report.opt("device"),"generatedUtcMs",report.opt("generatedUtcMs"));
        try{
            if(index==1)r.put("cameras",report.opt("cameras")).put("catalog",report.opt("catalog")).put("runtime",filter(report,"camera.","video.","zoom.","session.","result.","request.","output."));
            if(index==2)r.put("usbHost",host()).put("audio",journal()).put("summary",report.opt("summary")).put("usb",report.opt("usb")).put("inputs",report.opt("inputs")).put("runtime",filter(report,"audio.","output."));
            if(index==5)r.put("usbHost",host()).put("usb",report.opt("usb"));
            if(index==6)r.put("runs",journal().opt("diagnosticRuns"));
            if(index==7)r.put("sessions",journal().opt("captureSessions"));
            if(index==8)r.put("monitor",journal().opt("monitor")).put("takes",journal().opt("recordingTakes"));
            if(index==3)r.put("runtime",filter(report,"layout.","display.","ui."));
            if(index==4)r.put("trace",report.getJSONObject("runtime").opt("trace"));
        }catch(Exception ignored){}
        return r;
    }
    @Override public Object onRetainNonConfigurationInstance() {
        return exportText;
    }

    private void export(int code) {
        boolean asJson=code==JSON;
        JSONObject data=part(scope);
        exportText=code==ZIP?report.toString():asJson?data.toString():describe(data);
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(code==ZIP?"application/zip":asJson?"application/json":"text/plain")
                    .putExtra(Intent.EXTRA_TITLE,"Apertone-Recorder-"+System.currentTimeMillis()+(code==ZIP?".zip":asJson?".json":".txt")),code);
        } catch (Exception e) { exportText=null; toast("未找到文档保存工具"); }
    }

    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (code!=TEXT && code!=JSON && code!=ZIP) return;
        String content=exportText;
        exportText=null;
        if (result!=RESULT_OK || data==null || data.getData()==null) return;
        if (content==null) { toast("报告已过期，请重新导出"); return; }
        new Thread(()->{
            try (OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")) {
                if (out==null) throw new IOException();
                if(code==ZIP){
                    JSONObject all=new JSONObject(content);
                    try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(out)){
                        ReportParts.write(all,zip);
                    }
                }else out.write(content.getBytes("UTF-8"));
            } catch (Exception e) { runOnUiThread(()->toast("无法保存，请重试")); return; }
            runOnUiThread(()->toast("已导出报告"));
        },"save-report").start();
    }
}
