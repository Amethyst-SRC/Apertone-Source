package com.miuicam.recorder.gl;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;

/**
 * M3 判据验证入口（无界面，adb 一条命令）。
 *
 * <pre>
 *   adb -s &lt;serial&gt; shell am start -W -n \
 *       com.miuicam.recorder/.gl.LutVerifyActivity
 *   adb -s &lt;serial&gt; shell am start -W -n \
 *       com.miuicam.recorder/.gl.LutVerifyActivity --es lut lut_natural.png
 *   adb -s &lt;serial&gt; logcat -s MCAM_LUTVERIFY
 * </pre>
 *
 * 结果同时写 /sdcard/Android/data/com.miuicam.recorder/files/lut_verify_&lt;lut&gt;.txt
 */
public class LutVerifyActivity extends Activity {

    private static final String TAG = "MCAM_LUTVERIFY";
    public static final String EXTRA_LUT = "lut";
    public static final String DEFAULT_LUT = "lut_classic.png";

    /**
     * LUT 打包图 → 与之绑定的 golden 参考输出。
     *
     * <p>必须成对：不同 LUT 的输出差异可达 ΔE00≈7，拿错 golden 会得到假失败
     * （Natural 被 Classic 的 golden 验证时 max ΔE00 = 7.15）。
     */
    private static String goldenFor(String lutAsset) {
        if (lutAsset.startsWith("lut_natural")) {
            return "golden_natural.json";
        }
        return "golden_classic.json";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String lut = getIntent() != null ? getIntent().getStringExtra(EXTRA_LUT) : null;
        if (lut == null || lut.isEmpty()) {
            lut = DEFAULT_LUT;
        }
        final String lutAsset = lut;
        final String golden = goldenFor(lutAsset);

        new Thread(() -> {
            LutVerifier.Report r = LutVerifier.run(this, lutAsset, golden);
            Log.i(TAG, "REPORT " + r);
            for (String s : r.worst) {
                Log.i(TAG, "  " + s);
            }
            writeReport(lutAsset, golden, r);
        }, "MCAM_LutVerify").start();

        finish();
    }

    private void writeReport(String lutAsset, String golden, LutVerifier.Report r) {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) {
                dir = getFilesDir();
            }
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            String name = "lut_verify_" + lutAsset.replace(".png", "") + ".txt";
            File f = new File(dir, name);
            try (FileWriter fw = new FileWriter(f)) {
                fw.write("lutAsset=" + lutAsset + "\n");
                fw.write("golden=" + golden + "\n");
                fw.write(r.toString() + "\n");
                fw.write("pass=" + r.pass() + "\n");
                fw.write("\n-- worst 5 --\n");
                for (String s : r.worst) {
                    fw.write(s + "\n");
                }
            }
            Log.i(TAG, "report written: " + f);
        } catch (Throwable t) {
            Log.w(TAG, "write report failed: " + t);
        }
    }
}
