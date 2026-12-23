package com.miuicam.recorder.tone;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.*;
import static android.opengl.GLES20.*;
import static android.opengl.EGL14.*;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Offscreen EGL pass on the camera worker. Android RGBA byte order is preserved on readback. */
public final class TonePhoto {
    private static final String VS="attribute vec4 aPosition;attribute vec2 aTexCoord;varying vec2 vTexCoord;"+
        "void main(){gl_Position=aPosition;vTexCoord=aTexCoord;}";
    private static final String FS="precision highp float;uniform sampler2D uTexture;varying vec2 vTexCoord;"+
        "void main(){vec3 c=texture2D(uTexture,vTexCoord).rgb;gl_FragColor=vec4(c,1.0);}";
    public static void apply(Context app,Bitmap bitmap,ToneEngine.Frame frame) throws IOException{
        if(frame==null || !frame.active())return;
        if(!bitmap.isMutable() || bitmap.getConfig()!=Bitmap.Config.ARGB_8888)
            throw new IOException("Unexpected JPEG bitmap format");
        if(android.os.Build.VERSION.SDK_INT>=26 && bitmap.getColorSpace()!=null && !bitmap.getColorSpace().isSrgb())
            throw new IOException("Unsupported still gamut");
        int w=bitmap.getWidth(),h=bitmap.getHeight();
        EGLDisplay display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        int[] version=new int[2];
        if(display==EGL_NO_DISPLAY||!eglInitialize(display,version,0,version,1))throw new IOException("EGL initialize");
        EGLContext ctx=EGL_NO_CONTEXT;
        EGLSurface surface=EGL_NO_SURFACE;
        ToneGpu gpu=null;
        int[] id={0};
        try{
            int[] attrs={EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,
                EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
            EGLConfig[] configs=new EGLConfig[1];
            if(!eglChooseConfig(display,attrs,0,configs,0,1,version,0)||version[0]!=1)throw new IOException("EGL config");
            ctx=eglCreateContext(display,configs[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},0);
            surface=eglCreatePbufferSurface(display,configs[0],new int[]{EGL_WIDTH,w,EGL_HEIGHT,h,EGL_NONE},0);
            if(ctx==EGL_NO_CONTEXT||surface==EGL_NO_SURFACE||!eglMakeCurrent(display,surface,surface,ctx))
                throw new IOException("EGL pbuffer "+w+"x"+h);
            gpu=new ToneGpu(app,VS,FS);
            glGenTextures(1,id,0);glBindTexture(GL_TEXTURE_2D,id[0]);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GL_TEXTURE_2D,0,bitmap,0);
            gpu.display(true);
            if(frame.local>0)gpu.guide(GL_TEXTURE_2D,id[0],w,h);
            glBindFramebuffer(GL_FRAMEBUFFER,0);glViewport(0,0,w,h);
            gpu.draw(GL_TEXTURE_2D,id[0],new float[16],w,h,0,frame);
            ByteBuffer raw=ByteBuffer.allocateDirect(w*h*4);
            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,raw);
            int error=glGetError();if(error!=GL_NO_ERROR)throw new IOException("still GL "+error);
            raw.rewind();bitmap.copyPixelsFromBuffer(raw);
        }finally{
            if(gpu!=null){gpu.release();glDeleteTextures(1,id,0);}
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
            if(surface!=EGL_NO_SURFACE)eglDestroySurface(display,surface);
            if(ctx!=EGL_NO_CONTEXT)eglDestroyContext(display,ctx);
            eglTerminate(display);
        }
    }
}
