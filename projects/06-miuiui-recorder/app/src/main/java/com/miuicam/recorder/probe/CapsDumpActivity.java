package com.miuicam.recorder.probe;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

/**
 * M2 能力探测的无界面入口。
 *
 * <p>用 adb 一条命令即可在任何一台机器上出数据（不需要点界面）：
 * <pre>
 *   adb -s &lt;serial&gt; shell am start -W -n \
 *       com.miuicam.recorder/.probe.CapsDumpActivity
 *   adb -s &lt;serial&gt; shell run-as com.miuicam.recorder cat \
 *       /sdcard/Android/data/com.miuicam.recorder/files/caps.json
 * </pre>
 * 或者直接 {@code adb pull} 那个路径。
 *
 * <p>写在 {@code getExternalFilesDir()} 下 —— 应用专属外部目录，adb 可直接读，
 * 不需要任何存储权限，也不需要 root。
 */
public class CapsDumpActivity extends Activity {

    private static final String TAG = "MCAM_CAPDUMP";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        new Thread(() -> {
            String json = CapsDump.dump(this);
            if(com.miuicam.recorder.BuildConfig.DEBUG)try(java.io.FileOutputStream out=openFileOutput("catalog.json",MODE_PRIVATE)){
                out.write(new com.miuicam.recorder.engine.CameraCatalog(this).summary().toString(2).getBytes("UTF-8"));
            }catch(Exception e){Log.w(TAG,"catalog",e);}
            Log.i(TAG, "done, " + json.length() + " chars");
        }, "MCAM_CapsDump").start();
        // 不等待：探测是纯读取，几毫秒级；finish 后线程仍能跑完
        finish();
    }
}
