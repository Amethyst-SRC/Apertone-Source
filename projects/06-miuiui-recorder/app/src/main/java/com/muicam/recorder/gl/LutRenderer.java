package com.miuicam.recorder.gl;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Locale;

/**
 * GLES2 全屏 LUT 处理管线（预览与验证共用）。
 *
 * <p>刻意用 GLES2 + {@code sampler2D}：3D 纹理（{@code sampler3D}）要 GLES3，
 * 而 thyme 虽然支持 GLES 3.2，但"只用 2D 纹理做三线性插值"能让同一份代码在
 * 更低端设备上直接跑。3D LUT 打包成 {@code (size*size) × size} 的 2D 图，
 * 片元着色器自己做 8 角点插值（见 {@code lut_preview_frag.glsl}）。
 *
 * <p>线程模型：所有 GL 调用必须在持有 EGL 上下文的线程上。
 * 本类不做线程切换，由调用方保证。
 *
 * <p>数学对齐：所有传递函数与矩阵都从 {@code tools/06_lut_reference.py} 导出，
 * 不在 Java 侧重算，避免两处实现漂移。{@link #rec709ToVGamut()} 返回的矩阵
 * 与参考实现同源（见 {@link #MATRIX_REC709_TO_VGAMUT}）。
 */
public final class LutRenderer {

    private static final String TAG = "MCAM_GL";

    /**
     * Rec.709 → V-Gamut 矩阵（**行主序**）。
     *
     * <p>不是手抄的：由 tools/06_lut_reference.py 从公开原色坐标推导后导出，
     * 并与仓库既有实现 leica_video_algo/leica_video_lut.py 做了严格交叉验证：
     * <pre>
     *   ref 709->Vgamut  vs  mine 709->Vgamut : max diff = 0.000e+00
     * </pre>
     * 复现：{@code python tools/06_lut_reference.py --selftest}
     *
     * <p>GLSL 的 mat3 是**列主序**，所以上传时必须转置（见 {@link #uploadMatrix}）。
     */
    private static final float[] MATRIX_REC709_TO_VGAMUT = {
            0.5851961f, 0.3226416f, 0.0921622f,
            0.0785886f, 0.8196271f, 0.1017843f,
            0.0227942f, 0.1142170f, 0.8629887f,
    };

    private int program;
    private int uTexture;
    private int uLut;
    private int uLutSize;
    private int uStrength, uExposureAssist;
    private int uMatrix;
    private int uTexSize;
    /** 源纹理坐标旋转圈数（0/1/2/3 = 0/90/180/270 度）。预览管线用它矫正 sensor 朝向。 */
    private int uTexRotate;
    private float texRotate;
    private int aPosition;
    private int aTexCoord;

    private int lutTexture;
    private int lutSize, uDisplayLut;
    private boolean displayLut;

    private FloatBuffer quad;
    private FloatBuffer texCoord;

    private int srcTexture;
    private int srcWidth;
    private int srcHeight;

    /** 着色器/程序是否就绪。 */
    public boolean ready() {
        return program != 0 && lutTexture != 0;
    }

    public int lutSize() {
        return lutSize;
    }

    /**
     * 初始化：编译着色器、加载 LUT 纹理。
     *
     * @param lutAsset assets 下的 LUT 打包图，如 {@code lut_classic.png}
     * @return 是否成功
     */
    public boolean init(Context ctx, String lutAsset) {
        return init(ctx, lutAsset, null);
    }

    /**
     * @param vsOverride 非空则用它替代 assets 里的顶点着色器。
     *                   预览管线需要在这里插入纹理旋转（sensor 90° 的竖屏矫正）。
     */
    public boolean init(Context ctx, String lutAsset, String vsOverride) {
        return init(ctx,lutAsset,vsOverride,null);
    }

    boolean init(Context ctx,String lutAsset,String vsOverride,com.miuicam.recorder.engine.CubeLut cube) {
        release();
        String vs = vsOverride != null ? vsOverride
                : readAsset(ctx, "shaders/lut_preview_vert.glsl");
        String fs = readAsset(ctx, "shaders/lut_preview_frag.glsl");
        if (vs == null || fs == null) {
            Log.e(TAG, "shader sources missing");
            return false;
        }
        int v = compile(GLES20.GL_VERTEX_SHADER, vs, "vert");
        int f = compile(GLES20.GL_FRAGMENT_SHADER, fs, "frag");
        if (v == 0 || f == 0) {
            if (v!=0) GLES20.glDeleteShader(v);
            if (f!=0) GLES20.glDeleteShader(f);
            return false;
        }
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, v);
        GLES20.glAttachShader(program, f);
        GLES20.glLinkProgram(program);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] != GLES20.GL_TRUE) {
            Log.e(TAG, "link failed: " + GLES20.glGetProgramInfoLog(program));
            GLES20.glDeleteShader(v);
            GLES20.glDeleteShader(f);
            GLES20.glDeleteProgram(program);
            program = 0;
            return false;
        }
        GLES20.glDeleteShader(v);
        GLES20.glDeleteShader(f);

        uTexture = GLES20.glGetUniformLocation(program, "uTexture");
        uLut = GLES20.glGetUniformLocation(program, "uLut");
        uLutSize = GLES20.glGetUniformLocation(program, "uLutSize");
        displayLut=lutAsset.startsWith("pro/");
        uDisplayLut=GLES20.glGetUniformLocation(program,"uDisplayLut");
        uStrength = GLES20.glGetUniformLocation(program, "uStrength");
        uExposureAssist = GLES20.glGetUniformLocation(program, "uExposureAssist");
        uMatrix = GLES20.glGetUniformLocation(program, "uRec709ToVGamut");
        uTexSize = GLES20.glGetUniformLocation(program, "uTexSize");
        uTexRotate = GLES20.glGetUniformLocation(program, "uTexRotate");
        aPosition = GLES20.glGetAttribLocation(program, "aPosition");
        aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord");

        // 全屏四边形（clip space 直接给，不需要相机矩阵）
        quad = floatBuffer(new float[]{
                -1f, -1f,
                1f, -1f,
                -1f, 1f,
                1f, 1f,
        });
        texCoord = floatBuffer(new float[]{
                0f, 0f,
                1f, 0f,
                0f, 1f,
                1f, 1f,
        });

        if (!(cube==null ? loadLut(ctx,lutAsset) : loadCustom(cube))) {
            return false;
        }
        Log.i(TAG, "LutRenderer ready: lut=" + lutAsset + " size=" + lutSize);
        return true;
    }

    private boolean loadLut(Context ctx, String asset) {
        android.graphics.Bitmap bmp;
        try {
            InputStream is = ctx.getAssets().open(asset);
            bmp = android.graphics.BitmapFactory.decodeStream(is);
            is.close();
        } catch (Throwable t) {
            Log.e(TAG, "load lut asset failed: " + asset, t);
            return false;
        }
        if (bmp == null) {
            Log.e(TAG, "decode lut failed: " + asset);
            return false;
        }
        // 打包布局固定为 (size*size) × size，所以高就是 size
        lutSize = bmp.getHeight();
        int expectW = lutSize * lutSize;
        int[] max = new int[1];
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE,max,0);
        int expectedEdge = asset.startsWith("pro/") ? 64 : 33;
        if (lutSize != expectedEdge || bmp.getWidth() != expectW || expectW > max[0]) {
            Log.e(TAG, "lut texture size mismatch: " + bmp.getWidth() + "x"
                    + bmp.getHeight() + ", expected " + expectW + "x" + lutSize);
            bmp.recycle();
            return false;
        }
        try {
            bindAtlas();
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
            return lutTexture!=0 && GLES20.glGetError()==GLES20.GL_NO_ERROR;
        } finally { bmp.recycle(); }
    }

    private boolean loadCustom(com.miuicam.recorder.engine.CubeLut cube) {
        int[] max=new int[1];
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE,max,0);
        if(!cube.fits(max[0]))return false;
        lutSize=cube.size;
        bindAtlas();
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D,0,GLES20.GL_RGBA,lutSize*lutSize,lutSize,
                0,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,cube.atlas());
        return lutTexture!=0 && GLES20.glGetError()==GLES20.GL_NO_ERROR;
    }

    private void bindAtlas() {
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        lutTexture = tex[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexture);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER,
                GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S,
                GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T,
                GLES20.GL_CLAMP_TO_EDGE);
    }

    /**
     * 设置源纹理坐标旋转圈数。
     * @param quarterTurns 0..3，对应 0/90/180/270 度
     */
    public void setTexRotation(int quarterTurns) {
        texRotate = ((quarterTurns % 4) + 4) % 4;
    }

    /** 设置源纹理（预览：来自 Camera2 的 SurfaceTexture；验证：golden vector 图）。 */
    public void setSourceTexture(int texId, int w, int h) {
        srcTexture = texId;
        srcWidth = w;
        srcHeight = h;
    }

    /** 渲染到当前绑定的 framebuffer。 */
    /**
     * Render to the currently bound framebuffer.
     *
     * <p>There is no vignette parameter. Darkening the corners is not part of
     * this camera's look, and the preview and the recorded file must match, so
     * the whole path was removed rather than defaulted to zero: a parameter that
     * still exists can be set again by a future caller.
     */
    public void draw(float strength) {
        draw(strength, false);
    }

    void draw(float strength, boolean exposureAssist) {
        if (!ready()) {
            return;
        }
        GLES20.glUseProgram(program);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, srcTexture);
        GLES20.glUniform1i(uTexture, 0);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexture);
        GLES20.glUniform1i(uLut, 1);

        GLES20.glUniform1f(uLutSize, (float) lutSize);
        GLES20.glUniform1f(uStrength, strength);
        GLES20.glUniform1i(uExposureAssist, exposureAssist ? 1 : 0);
        GLES20.glUniform1f(uDisplayLut,displayLut?1f:0f);
        GLES20.glUniform2f(uTexSize, (float) Math.max(srcWidth, 1),
                (float) Math.max(srcHeight, 1));
        if (uTexRotate >= 0) {
            GLES20.glUniform1f(uTexRotate, texRotate);
        }
        uploadMatrix(uMatrix, MATRIX_REC709_TO_VGAMUT);

        GLES20.glEnableVertexAttribArray(aPosition);
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glEnableVertexAttribArray(aTexCoord);
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 0, texCoord);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glDisableVertexAttribArray(aPosition);
        GLES20.glDisableVertexAttribArray(aTexCoord);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    /** 行主序 3x3 → GLSL 列主序。 */
    private static void uploadMatrix(int loc, float[] m) {
        if (loc < 0) {
            return;
        }
        // m 是行主序 9 元；GLSL mat3 按列消费，所以传转置
        float[] col = new float[9];
        col[0] = m[0];
        col[1] = m[3];
        col[2] = m[6];
        col[3] = m[1];
        col[4] = m[4];
        col[5] = m[7];
        col[6] = m[2];
        col[7] = m[5];
        col[8] = m[8];
        GLES20.glUniformMatrix3fv(loc, 1, false, col, 0);
    }

    /** 参考实现使用的矩阵（行主序），供验证脚本比对。 */
    public static float[] rec709ToVGamut() {
        return MATRIX_REC709_TO_VGAMUT.clone();
    }

    public void release() {
        if (program != 0) {
            GLES20.glDeleteProgram(program);
            program = 0;
        }
        if (lutTexture != 0) {
            GLES20.glDeleteTextures(1, new int[]{lutTexture}, 0);
            lutTexture = 0;
        }
    }

    // ------------------------------------------------------------ 工具

    private static FloatBuffer floatBuffer(float[] arr) {
        ByteBuffer bb = ByteBuffer.allocateDirect(arr.length * 4);
        bb.order(ByteOrder.nativeOrder());
        FloatBuffer fb = bb.asFloatBuffer();
        fb.put(arr);
        fb.position(0);
        return fb;
    }

    private static int compile(int type, String src, String tag) {
        int s = GLES20.glCreateShader(type);
        if (s == 0) {
            Log.e(TAG, "glCreateShader(" + tag + ") returned 0");
            return 0;
        }
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] != GLES20.GL_TRUE) {
            // 有的驱动（Adreno 上遇到过）InfoLog 是空串，所以把源码也打出来，
            // 否则只知道"失败了"却不知道为什么。只打前 800 字符 + 长度。
            String log = GLES20.glGetShaderInfoLog(s);
            Log.e(TAG, "shader compile failed [" + tag + "] logLen="
                    + (log != null ? log.length() : -1) + " srcLen=" + src.length()
                    + "\n--- log ---\n" + log + "\n--- src head ---\n"
                    + src.substring(0, Math.min(800, src.length())));
            GLES20.glDeleteShader(s);
            return 0;
        }
        return s;
    }

    private static String readAsset(Context ctx, String name) {
        try {
            InputStream is = ctx.getAssets().open(name);
            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            br.close();
            return sb.toString();
        } catch (Throwable t) {
            Log.e(TAG, "read asset failed: " + name, t);
            return null;
        }
    }

    /** 诊断串：便于在 logcat 里确认 LUT 尺寸与矩阵。 */
    public String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "ready=%s lutSize=%d src=%dx%d",
                ready(), lutSize, srcWidth, srcHeight));
        return sb.toString();
    }
}
