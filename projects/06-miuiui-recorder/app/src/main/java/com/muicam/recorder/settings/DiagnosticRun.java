package com.miuicam.recorder.settings;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbDevice;
import com.miuicam.recorder.engine.*;
import com.nbrecorder.audio.UsbSession;
import org.json.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** One exclusive run. Each camera route counts as one step, each audio backend as one. */
final class DiagnosticRun {
    enum Kind { ALL, LENSES, SYSTEM, UAC, QUICK, FULL, DEEP, SPLIT }
    interface Progress { void update(int step, int total, String title, String hint); }
    final AtomicBoolean stop = new AtomicBoolean();
    private final Context context;
    private final CameraCatalog catalog;
    private final Map<String,String[]> routes = new LinkedHashMap<>();
    private final boolean system, usb;
    private final int total;
    private final Progress progress;
    private int done, issues;
    final String runId=AudioJournal.id();
    final int depth,split;
    final Kind kind;
    private final JSONArray results=new JSONArray();
    private final List<String> notes = new ArrayList<>();

    DiagnosticRun(Context ctx, CameraCatalog catalog, Kind kind, String single, boolean usbReady, Progress progress) {
        context = ctx.getApplicationContext();
        this.catalog = catalog;
        this.progress = progress;
        if (kind == Kind.ALL || kind == Kind.LENSES) {
            if (catalog != null) routes.putAll(catalog.trials());
            if (single != null) routes.keySet().retainAll(Collections.singleton(single));
            if (routes.isEmpty()) notes.add("无可测镜头");
        }
        this.kind=kind;
        split=kind==Kind.SPLIT?Integer.parseInt(single):-1;
        depth=kind==Kind.DEEP?2:kind==Kind.FULL||kind==Kind.UAC?1:0;
        boolean both=kind==Kind.QUICK||kind==Kind.FULL||kind==Kind.DEEP||kind==Kind.SPLIT;
        system = both||kind == Kind.ALL || kind == Kind.SYSTEM;
        usb = (both||kind == Kind.ALL || kind == Kind.UAC) && usbReady;
        if ((both||kind == Kind.ALL || kind == Kind.UAC) && !usbReady) notes.add("未连接或未授权，跳过 USB 直采");
        total = routes.size() + (system ? 1 : 0) + (usb ? 1 : 0);
    }

    private boolean permitted(String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean authorizedUsb() {
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager == null) return false;
        for (UsbDevice d : UsbSession.devices(manager)) if (manager.hasPermission(d)) return true;
        return false;
    }

    private void audio(boolean direct) throws Exception {
        String name = direct ? "USB 直采" : "系统录音";
        if (direct && !authorizedUsb()) { notes.add("USB 连接或权限已变更，请刷新后重试"); return; }
        if (!permitted(Manifest.permission.RECORD_AUDIO)) { notes.add(name+"缺少录音权限"); return; }
        if (CameraTrial.busy(context) || !AudioChecks.acquire()) {
            notes.add(name+"被占用，稍后重试"); return;
        }
        // AudioMatrix.run owns the acquired audio guard and releases it in its finally block.
        JSONObject last=AudioMatrix.run(context,stop,direct,runId,depth,split,hint->progress.update(done+1,total,name,hint));
        results.put(last);
        if (stop.get()) return;
        done++;
        
        if (needsReview(last, direct)) issues++;
    }

    /** A captured stereo pair with different samples still needs a split signal to verify isolation. */
    private static String warning(JSONObject row, boolean direct) {
        if (row.has("error")) return row.optString("error");
        if(row.has("mapping")&&!row.optString("mapping").startsWith("分路双音通过"))return row.optString("mapping");
        JSONObject pcm = row.optJSONObject("pcm"), actual = row.optJSONObject("actual");
        if (row.optBoolean("silencedDuringRead") || actual != null && actual.optBoolean("silenced")) return "系统已静音";
        if (pcm == null || pcm.optLong("frames") < 64) return "数据不足";
        if (!row.optBoolean(direct ? "formatMatch" : "routeMatch"))
            return direct ? "实际格式不匹配" : "未确认目标输入";
        if (!row.optBoolean("formatMatch",true)||row.optInt("read") < 0 || pcm.optInt("channels") != row.optInt("requestedChannels"))
            return "声道或读取异常";
        double left = pcm.optDouble("rmsL",0), right = pcm.optDouble("rmsR",0);
        if (Math.max(left,right) < .0001) return "接近静音，请发声复测";
        if (pcm.optInt("channels")==2) {
            if (left<.0001 || right<.0001) return "单侧近静音";
            if (pcm.optLong("unequal")==0) return "左右样本相同，请分路复测";
        }
        JSONObject t = row.optJSONObject("transport");
        JSONObject prefix=row.optJSONObject("rawToJni");
        if(prefix!=null&&prefix.optBoolean("comparable")&&!prefix.optBoolean("decodeMatches"))return "原始数据与解码结果不一致";
        if (t != null && (t.optLong("failedPackets") > 0 || t.optLong("concealedFrames") > 0))
            return "传输有丢包或补帧";
        return null;
    }

    static String observation(JSONObject row, boolean direct) {
        if (row.has("status")) return row.optString("status");
        if(row.has("mapping"))return row.optString("mapping");
        String warning=warning(row,direct);
        if (warning!=null) return warning;
        return row.optInt("requestedChannels")==1?"采集到单声道信号":"左右有差异，独立性需分路确认";
    }

    static boolean needsReview(JSONObject last, boolean direct) {
        JSONArray rows = last == null ? null : last.optJSONArray("rows");
        if (rows == null || last.optBoolean("cancelled")) return true;
        boolean sampled = false;
        for (int i=0;i<rows.length();i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) return true;
            if (row.has("status") && "monoFallback".equals(row.optString("reason"))) continue;
            if (warning(row,direct)!=null) return true;
            sampled = true;
        }
        return !sampled;
    }

    private void steps() throws Exception {
        if (!routes.isEmpty() && !permitted(Manifest.permission.CAMERA)) notes.add("缺少相机权限");
        else for (Map.Entry<String,String[]> entry : routes.entrySet()) {
            if (stop.get()) return;
            if (CameraTrial.busy(context)) { notes.add("设备正忙，请稍后重试"); return; }
            progress.update(done+1,total,"镜头 "+entry.getKey(),"正在检查预览、拍照和短视频");
            String[] pair = entry.getValue();
            JSONObject v = new CameraTrial(context,catalog,pair[0],pair[1],stop).run(true);
            if (stop.get()) return;
            done++;
            if (v.optBoolean("FAILED")) issues++;
            if (v.has("error") || !v.optBoolean("released")) {
                notes.add("镜头 "+entry.getKey()+" 调用异常，已停止后续检测"); return;
            }
        }
        if (system && !stop.get()) {
            progress.update(routes.size()+1,total,"系统录音","请对着麦克风说话，或依次从左右两侧发声");
            audio(false);
        }
        if (usb && !stop.get()) {
            progress.update(total,total,"USB 直采","正在逐一采集，请保持连接并持续发声");
            audio(true);
        }
    }

    JSONObject execute() {
        try {
            AudioJournal.instance.bindRun(runId);
            steps();
        } catch (Exception | LinkageError e) {
            SessionStats.event("诊断中断",e);
            notes.add("检测中断，请检查设备连接与权限");
        } finally {
            AudioJournal.instance.bindRun(null);
            CameraCatalog.testing.set(false);
        }
        JSONObject summary=AudioChecks.obj("runId",runId,"kind",kind.name(),"step",split,"time",System.currentTimeMillis(),"completed",done,"total",total,
                "review",issues,"stopped",stop.get(),"notes",new JSONArray(notes));
        AudioJournal.instance.completed(AudioChecks.obj("summary",summary,"results",results));
        return summary;
    }
}
