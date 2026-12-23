package com.miuicam.recorder.gl;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * M3 判据验证器：把 golden vectors 送进真实的 GLSL 管线，读回结果，算 ΔE00。
 *
 * <p>为什么这样做而不是"肉眼看着差不多"：ΔE00 < 3 是硬判据，
 * 需要在设备上证明 **GLSL 实现与 Python 参考实现数值等价**，
 * 而不只是"都能产生某种调色效果"。
 *
 * <p>流程：
 * <ol>
 *   <li>从 assets 读 golden_vectors.json（由 06_lut_reference.py --emit 生成）；</li>
 *   <li>把输入 rgb 当成一张 {@code N×1} 的纹理上传（每个像素 = 一个测试向量）；</li>
 *   <li>用 {@link LutRenderer} 的同一份着色器渲染到离屏 FBO；</li>
 *   <li>{@code glReadPixels} 读回，转 CIELAB，与参考输出算 CIEDE2000；</li>
 *   <li>统计 max / mean / p95，判据是 <b>ΔE00 max < 3</b>。</li>
 * </ol>
 *
 * <p>8-bit 量化本身就是误差源：纹理是 RGBA8、读回也是 RGBA8，
 * 参考实现自检里 8-bit 量化引起的 ΔE00 max 约 0.26，给 ΔE00<3 的判据留了足够余量。
 */
public final class LutVerifier {

    private static final String TAG = "MCAM_LUTVERIFY";

    public static final class Report {
        public boolean ran;
        public String error;
        public int count;
        public double maxDe;
        public double meanDe;
        public double p95De;
        public int lutSize;
        public String lutName;
        /** golden 自述对应的 LUT 文件名，用于"拿错 golden"的显式检查。 */
        public String goldenForLut = "";
        /** 前若干个最差样本，便于定位问题。 */
        public final List<String> worst = new ArrayList<>();

        public boolean pass() {
            return ran && maxDe < 3.0;
        }

        @Override
        public String toString() {
            if (!ran) {
                return "NOT RUN: " + error;
            }
            return String.format(Locale.US,
                    "lut=%s(%d^3) n=%d ΔE00 max=%.3f mean=%.3f p95=%.3f -> %s",
                    lutName, lutSize, count, maxDe, meanDe, p95De,
                    pass() ? "PASS (<3)" : "FAIL");
        }
    }

    private LutVerifier() {
    }

    /**
     * 跑一次完整验证。必须在**没有其他 EGL 上下文的线程**上调用（本方法自建离屏上下文）。
     *
     * @param lutAsset assets 里的 LUT 打包图
     * @param goldenAsset assets 里的 golden_vectors.json
     */
    public static Report run(Context ctx, String lutAsset, String goldenAsset) {
        Report rep = new Report();
        rep.lutName = lutAsset;
        EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
        EGLContext gl = EGL14.EGL_NO_CONTEXT;
        EGLSurface surf = EGL14.EGL_NO_SURFACE;
        LutRenderer renderer = new LutRenderer();
        int fbo = 0;
        int fboTex = 0;
        int srcTex = 0;
        try {
            // ---------------- 1. 离屏 EGL（Pbuffer，1x1 即可，渲染目标是 FBO）
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] ver = new int[2];
            if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) {
                rep.error = "eglInitialize failed";
                return rep;
            }
            int[] cfgAttr = {
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_NONE,
            };
            EGLConfig[] cfgs = new EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(dpy, cfgAttr, 0, cfgs, 0, 1, n, 0) || n[0] == 0) {
                rep.error = "no EGL config";
                return rep;
            }
            int[] ctxAttr = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
            gl = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, ctxAttr, 0);
            if (gl == EGL14.EGL_NO_CONTEXT) {
                rep.error = "eglCreateContext failed";
                return rep;
            }
            int[] pbAttr = {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE};
            surf = EGL14.eglCreatePbufferSurface(dpy, cfgs[0], pbAttr, 0);
            if (surf == EGL14.EGL_NO_SURFACE) {
                rep.error = "eglCreatePbufferSurface failed";
                return rep;
            }
            if (!EGL14.eglMakeCurrent(dpy, surf, surf, gl)) {
                rep.error = "eglMakeCurrent failed";
                return rep;
            }

            // ---------------- 2. 读 golden vectors
            Golden g = loadGolden(ctx, goldenAsset);
            if (g == null) {
                rep.error = "golden vectors unreadable: " + goldenAsset;
                return rep;
            }
            rep.goldenForLut = g.forLut;

            // ---------------- 3. 初始化渲染器
            if (!renderer.init(ctx, lutAsset)) {
                rep.error = "LutRenderer init failed";
                return rep;
            }
            rep.lutSize = renderer.lutSize();
            // golden 与 LUT 的绑定关系必须自证：Classic 的 golden 里写着
            // "lut": "L-Log_to_Classic_VLog.cube"，若当前验的是 natural 就说明配对错了。
            if (!g.forLut.isEmpty()) {
                boolean match = (lutAsset.contains("classic") && g.forLut.contains("Classic"))
                        || (lutAsset.contains("natural") && g.forLut.contains("Natural"));
                if (!match) {
                    rep.error = "golden/LUT mismatch: lut=" + lutAsset
                            + " golden.forLut=" + g.forLut;
                    return rep;
                }
            }

            int total = g.count;
            // GLES2 保证的 GL_MAX_TEXTURE_SIZE 下界只有 2048，很多设备实测 4096。
            // 4927 个 golden vector 不能排成一行，改成接近方形的网格。
            int cols = 1;
            while (cols * cols < total) {
                cols++;
            }
            int w = cols;
            int h = (total + cols - 1) / cols;

            // ---------------- 4. 源纹理：输入 rgb × uStrength=1 → 只走 LUT 分支
            srcTex = uploadRgb8(g.inputs, total, w, h);

            // ---------------- 5. 离屏 FBO
            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            fboTex = tex[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTex);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                    GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER,
                    GLES20.GL_NEAREST);
            int[] fb = new int[1];
            GLES20.glGenFramebuffers(1, fb, 0);
            fbo = fb[0];
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER,
                    GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, fboTex, 0);
            int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                rep.error = "FBO incomplete: 0x" + Integer.toHexString(status);
                return rep;
            }
            GLES20.glViewport(0, 0, w, h);

            // ---------------- 6. 渲染
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            renderer.setSourceTexture(srcTex, w, h);
            // strength=1 -> output comes entirely from the LUT, so the comparison is
            // pure maths. There is no vignette argument any more (see LutRenderer).
            renderer.draw(1.0f);

            // ---------------- 7. 读回
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocateDirect(w * h * 4);
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf);
            int glErr = GLES20.glGetError();
            if (glErr != GLES20.GL_NO_ERROR) {
                rep.error = "glReadPixels err 0x" + Integer.toHexString(glErr);
                return rep;
            }
            byte[] got = new byte[w * h * 3];
            for (int i = 0; i < w * h; i++) {
                got[i * 3] = buf.get(i * 4);
                got[i * 3 + 1] = buf.get(i * 4 + 1);
                got[i * 3 + 2] = buf.get(i * 4 + 2);
            }

            // ---------------- 8. 算 ΔE00（只比对前 total 个，尾部填充像素忽略）
            double[] de = new double[total];
            for (int i = 0; i < total; i++) {
                int o = i * 3;
                double r1 = (got[o] & 0xFF) / 255.0;
                double g1 = (got[o + 1] & 0xFF) / 255.0;
                double b1 = (got[o + 2] & 0xFF) / 255.0;
                double r2 = clamp01(g.outputs[i * 3]);
                double g2 = clamp01(g.outputs[i * 3 + 1]);
                double b2 = clamp01(g.outputs[i * 3 + 2]);
                de[i] = deltaE00(rgbToLab(r1, g1, b1), rgbToLab(r2, g2, b2));
            }
            double sum = 0;
            double max = -1;
            for (int i = 0; i < de.length; i++) {
                sum += de[i];
                if (de[i] > max) {
                    max = de[i];
                }
            }
            double[] sorted = de.clone();
            java.util.Arrays.sort(sorted);
            rep.ran = true;
            rep.count = total;
            rep.maxDe = max;
            rep.meanDe = sum / de.length;
            rep.p95De = sorted[(int) Math.min(sorted.length - 1, Math.round(sorted.length * 0.95))];

            // 最差 5 个样本
            Integer[] idx = new Integer[de.length];
            for (int i = 0; i < idx.length; i++) {
                idx[i] = i;
            }
            final double[] deRef = de;
            java.util.Arrays.sort(idx, (a, b) -> Double.compare(deRef[b], deRef[a]));
            for (int i = 0; i < Math.min(5, idx.length); i++) {
                int k = idx[i];
                String name = (k < g.patchNames.length) ? g.patchNames[k] : ("grid#" + (k - g.patchNames.length));
                rep.worst.add(String.format(Locale.US,
                        "%s in=(%.3f,%.3f,%.3f) ref=(%.3f,%.3f,%.3f) gl=(%.3f,%.3f,%.3f) ΔE=%.3f",
                        name,
                        g.inputs[k * 3], g.inputs[k * 3 + 1], g.inputs[k * 3 + 2],
                        g.outputs[k * 3], g.outputs[k * 3 + 1], g.outputs[k * 3 + 2],
                        (got[k * 3] & 0xFF) / 255.0, (got[k * 3 + 1] & 0xFF) / 255.0,
                        (got[k * 3 + 2] & 0xFF) / 255.0,
                        de[k]));
            }
            Log.i(TAG, "verify: " + rep);
            for (String s : rep.worst) {
                Log.i(TAG, "  worst: " + s);
            }
            return rep;
        } catch (Throwable t) {
            Log.e(TAG, "verify crashed", t);
            rep.error = String.valueOf(t);
            return rep;
        } finally {
            // 清理 GL 资源（顺序重要：先解绑再删）
            try {
                if (renderer != null) {
                    renderer.release();
                }
                if (fbo != 0) {
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
                    GLES20.glDeleteFramebuffers(1, new int[]{fbo}, 0);
                }
                if (fboTex != 0) {
                    GLES20.glDeleteTextures(1, new int[]{fboTex}, 0);
                }
                if (srcTex != 0) {
                    GLES20.glDeleteTextures(1, new int[]{srcTex}, 0);
                }
            } catch (Throwable ignored) {
            }
            if (dpy != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT);
                if (surf != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(dpy, surf);
                }
                if (gl != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(dpy, gl);
                }
                EGL14.eglTerminate(dpy);
            }
        }
    }

    // ------------------------------------------------------------ golden vectors

    private static final class Golden {
        int count;
        float[] inputs;
        double[] outputs;
        String[] patchNames = new String[0];
        /** golden 自述对应的 LUT 文件名（用于防止拿错 golden）。 */
        String forLut = "";
    }

    /**
     * 极简 JSON 解析：只为读自己生成的固定结构，不引入第三方库。
     * 结构固定为 {"patchNames":[...], "inputs":[[r,g,b],...], "outputs":[[r,g,b],...]}
     */
    private static Golden loadGolden(Context ctx, String asset) {
        String text;
        try {
            text = readFully(ctx, asset);
        } catch (Throwable t) {
            Log.e(TAG, "read golden failed", t);
            return null;
        }
        Golden g = new Golden();
        g.patchNames = parseStringArray(text, "patchNames");
        // golden 与它对应的 LUT 必须绑定：不同 LUT 的输出差异可达 ΔE00≈7，
        // 拿错文件会得到"假失败"。这里读出 golden 自述的 lut 名，由调用方比对。
        g.forLut = parseString(text, "lut");
        double[] in = parseTriples(text, "inputs");
        double[] out = parseTriples(text, "outputs");
        if (in == null || out == null || in.length != out.length || in.length % 3 != 0) {
            Log.e(TAG, "golden malformed: chars=" + text.length()
                    + " in=" + (in == null ? -1 : in.length)
                    + " out=" + (out == null ? -1 : out.length));
            return null;
        }
        g.count = in.length / 3;
        g.inputs = new float[in.length];
        for (int i = 0; i < in.length; i++) {
            g.inputs[i] = (float) in[i];
        }
        g.outputs = out;
        Log.i(TAG, "golden loaded: chars=" + text.length() + " vectors=" + g.count);
        return g;
    }

    /**
     * 读 asset 全文。
     *
     * <p>【踩坑】绝不能用 {@code is.available()} 决定缓冲区大小：
     * APK 内的 asset 默认是压缩存储，{@code available()} 只返回"当前可无阻塞读取的字节数"，
     * 对这个 496 KB 的 JSON 只报约 1/6，结果只解析出 71 条向量而不是 4927 条 ——
     * 判据样本不足，验证形同虚设。改成流式累加。
     */
    private static String readFully(Context ctx, String asset) throws java.io.IOException {
        InputStream is = ctx.getAssets().open(asset);
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(1 << 19);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            is.close();
        }
    }

    private static String[] parseStringArray(String json, String key) {
        int k = json.indexOf('"' + key + '"');
        if (k < 0) {
            return new String[0];
        }
        int start = json.indexOf('[', k);
        int end = json.indexOf(']', start);
        if (start < 0 || end < 0) {
            return new String[0];
        }
        String body = json.substring(start + 1, end);
        List<String> out = new ArrayList<>();
        int i = 0;
        while (true) {
            int q1 = body.indexOf('"', i);
            if (q1 < 0) {
                break;
            }
            int q2 = body.indexOf('"', q1 + 1);
            if (q2 < 0) {
                break;
            }
            out.add(body.substring(q1 + 1, q2));
            i = q2 + 1;
        }
        return out.toArray(new String[0]);
    }

    /** 读一个顶层字符串字段，如 {@code "lut": "L-Log_to_Classic_VLog.cube"}。 */
    private static String parseString(String json, String key) {
        int k = json.indexOf('"' + key + '"');
        if (k < 0) {
            return "";
        }
        int colon = json.indexOf(':', k);
        if (colon < 0) {
            return "";
        }
        int q1 = json.indexOf('"', colon);
        if (q1 < 0) {
            return "";
        }
        int q2 = json.indexOf('"', q1 + 1);
        if (q2 < 0) {
            return "";
        }
        return json.substring(q1 + 1, q2);
    }

    /**
     * 解析形如 [[a,b,c],[d,e,f],...] 的嵌套数组。
     *
     * <p>【踩坑】早先用深度计数找配对 ']' 时，把 JSON 里的 "^]" 之类文本
     * 或者数字科学计数法里的字符误当成括号，导致只解析出 71 个（应该是 4927）。
     * 这里改成"只统计方括号深度、且严格在字符串外"的扫描，并且先定位到
     * 该 key 之后**第一个** '['（即数组本身），再走到深度归零。
     */
    private static double[] parseTriples(String json, String key) {
        int k = json.indexOf('"' + key + '"');
        if (k < 0) {
            return null;
        }
        int arrStart = json.indexOf('[', k);
        if (arrStart < 0) {
            return null;
        }
        int depth = 0;
        int arrEnd = -1;
        boolean inStr = false;
        for (int i = arrStart; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (inStr) {
                if (ch == '\\') {
                    i++;                      // 跳过转义字符
                } else if (ch == '"') {
                    inStr = false;
                }
                continue;
            }
            if (ch == '"') {
                inStr = true;
            } else if (ch == '[') {
                depth++;
            } else if (ch == ']') {
                depth--;
                if (depth == 0) {
                    arrEnd = i;
                    break;
                }
            }
        }
        if (arrEnd < 0) {
            Log.e(TAG, "parseTriples(" + key + "): unbalanced brackets");
            return null;
        }
        String body = json.substring(arrStart, arrEnd + 1);

        // 用正则一次性抓所有数字，避免手写状态机在 '-'/'e'/'.' 上的边界错
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")
                .matcher(body);
        List<Double> nums = new ArrayList<>(8192);
        while (m.find()) {
            try {
                nums.add(Double.parseDouble(m.group()));
            } catch (NumberFormatException ignored) {
            }
        }
        double[] out = new double[nums.size()];
        for (int j = 0; j < out.length; j++) {
            out[j] = nums.get(j);
        }
        return out;
    }

    // ------------------------------------------------------------ 纹理上传

    private static int uploadRgb8(float[] rgb, int count, int w, int h) {
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocateDirect(w * h * 4);
        // 未填满的尾部像素给 0 —— 读回后只比对前 count 个，尾部忽略
        for (int i = 0; i < count; i++) {
            bb.put(i * 4, (byte) Math.round(clamp01(rgb[i * 3]) * 255f));
            bb.put(i * 4 + 1, (byte) Math.round(clamp01(rgb[i * 3 + 1]) * 255f));
            bb.put(i * 4 + 2, (byte) Math.round(clamp01(rgb[i * 3 + 2]) * 255f));
            bb.put(i * 4 + 3, (byte) 255);
        }
        for (int i = count; i < w * h; i++) {
            bb.put(i * 4 + 3, (byte) 255);
        }
        bb.position(0);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bb);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER,
                GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S,
                GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T,
                GLES20.GL_CLAMP_TO_EDGE);
        return tex[0];
    }

    // ------------------------------------------------------------ 色彩数学（与 Python 同源）

    private static double clamp01(double v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }

    /** sRGB 显示域 → CIELAB(D65)。与 06_lut_reference.py 的 srgb_to_lab 一致。 */
    private static double[] rgbToLab(double r, double g, double b) {
        double lr = srgbDecode(r);
        double lg = srgbDecode(g);
        double lb = srgbDecode(b);
        // Rec.709 → XYZ（与参考实现同一矩阵）
        double x = 0.4123908 * lr + 0.3575843 * lg + 0.1804808 * lb;
        double y = 0.2126390 * lr + 0.7151687 * lg + 0.0721923 * lb;
        double z = 0.0193308 * lr + 0.1191948 * lg + 0.9505322 * lb;
        // D65 白点归一化（= 矩阵列和）
        double wx = 0.9504559;
        double wy = 1.0;
        double wz = 1.0890578;
        double nx = x / wx;
        double ny = y / wy;
        double nz = z / wz;
        double eps = 216.0 / 24389.0;
        double kappa = 24389.0 / 27.0;
        double fx = nx > eps ? Math.cbrt(nx) : (kappa * nx + 16.0) / 116.0;
        double fy = ny > eps ? Math.cbrt(ny) : (kappa * ny + 16.0) / 116.0;
        double fz = nz > eps ? Math.cbrt(nz) : (kappa * nz + 16.0) / 116.0;
        double L = 116.0 * fy - 16.0;
        double a = 500.0 * (fx - fy);
        double bb = 200.0 * (fy - fz);
        return new double[]{L, a, bb};
    }

    private static double srgbDecode(double v) {
        v = clamp01(v);
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** CIEDE2000，逐式复刻 06_lut_reference.py 的 ciede2000。 */
    private static double deltaE00(double[] lab1, double[] lab2) {
        double L1 = lab1[0], a1 = lab1[1], b1 = lab1[2];
        double L2 = lab2[0], a2 = lab2[1], b2 = lab2[2];

        double C1 = Math.hypot(a1, b1);
        double C2 = Math.hypot(a2, b2);
        double Cbar = (C1 + C2) / 2.0;

        double G = 0.5 * (1.0 - Math.sqrt(Math.pow(Cbar, 7) / (Math.pow(Cbar, 7) + Math.pow(25.0, 7))));
        double a1p = (1.0 + G) * a1;
        double a2p = (1.0 + G) * a2;
        double C1p = Math.hypot(a1p, b1);
        double C2p = Math.hypot(a2p, b2);

        double h1p = Math.toDegrees(Math.atan2(b1, a1p));
        if (h1p < 0) {
            h1p += 360.0;
        }
        double h2p = Math.toDegrees(Math.atan2(b2, a2p));
        if (h2p < 0) {
            h2p += 360.0;
        }

        double dLp = L2 - L1;
        double dCp = C2p - C1p;

        double dhp = h2p - h1p;
        if (dhp > 180.0) {
            dhp -= 360.0;
        } else if (dhp < -180.0) {
            dhp += 360.0;
        }
        if (C1p * C2p == 0.0) {
            dhp = 0.0;
        }
        double dHp = 2.0 * Math.sqrt(C1p * C2p) * Math.sin(Math.toRadians(dhp / 2.0));

        double Lbarp = (L1 + L2) / 2.0;
        double Cbarp = (C1p + C2p) / 2.0;
        double hsum = h1p + h2p;
        double hbarp;
        if (Math.abs(h1p - h2p) <= 180.0) {
            hbarp = hsum / 2.0;
        } else {
            hbarp = (hsum + 360.0) / 2.0;
        }
        if (hsum < 360.0) {
            // 保持
        } else {
            hbarp -= 180.0;
        }
        if (C1p * C2p == 0.0) {
            hbarp = hsum;
        }

        double T = 1.0
                - 0.17 * Math.cos(Math.toRadians(hbarp - 30.0))
                + 0.24 * Math.cos(Math.toRadians(2.0 * hbarp))
                + 0.32 * Math.cos(Math.toRadians(3.0 * hbarp + 6.0))
                - 0.20 * Math.cos(Math.toRadians(4.0 * hbarp - 63.0));

        double dTheta = 30.0 * Math.exp(-Math.pow((hbarp - 275.0) / 25.0, 2));
        double Rc = 2.0 * Math.sqrt(Math.pow(Cbarp, 7) / (Math.pow(Cbarp, 7) + Math.pow(25.0, 7)));
        double Sl = 1.0 + (0.015 * Math.pow(Lbarp - 50.0, 2)) / Math.sqrt(20.0 + Math.pow(Lbarp - 50.0, 2));
        double Sc = 1.0 + 0.045 * Cbarp;
        double Sh = 1.0 + 0.015 * Cbarp * T;
        double Rt = -Math.sin(Math.toRadians(2.0 * dTheta)) * Rc;

        return Math.sqrt(
                Math.pow(dLp / Sl, 2)
                        + Math.pow(dCp / Sc, 2)
                        + Math.pow(dHp / Sh, 2)
                        + Rt * (dCp / Sc) * (dHp / Sh));
    }
}
