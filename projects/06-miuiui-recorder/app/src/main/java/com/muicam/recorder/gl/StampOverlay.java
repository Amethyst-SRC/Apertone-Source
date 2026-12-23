package com.miuicam.recorder.gl;

import static android.opengl.GLES20.*;
import android.graphics.*;
import android.opengl.GLUtils;
import java.nio.*;
import com.miuicam.recorder.engine.MeterInput;
import com.miuicam.recorder.watermark.VideoStamp;

/** Confined to a single EGL context. GLUtils uploads premultiplied ARGB. */
final class StampOverlay {
    private int program,texture,attribute,w,h;
    private final FloatBuffer vertices=ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private VideoStamp previous;
    private MeterInput previousRoute;
    private int shader(int type,String src){
        int s=glCreateShader(type);glShaderSource(s,src);glCompileShader(s);
        int[] status=new int[1];glGetShaderiv(s,GL_COMPILE_STATUS,status,0);
        if(status[0]==0){glDeleteShader(s);throw new IllegalStateException("stamp shader");}
        return s;
    }
    void init(){
        int vs=shader(GL_VERTEX_SHADER,"attribute vec4 v; varying vec2 uv; void main(){gl_Position=vec4(v.xy,0.,1.);uv=v.zw;}");
        int fs=shader(GL_FRAGMENT_SHADER,"precision mediump float; varying vec2 uv; uniform sampler2D tex; void main(){gl_FragColor=texture2D(tex,uv);}");
        program=glCreateProgram();glAttachShader(program,vs);glAttachShader(program,fs);glLinkProgram(program);
        glDeleteShader(vs);glDeleteShader(fs);
        int[] id=new int[1];glGetProgramiv(program,GL_LINK_STATUS,id,0);
        if(id[0]==0)throw new IllegalStateException("stamp program");
        attribute=glGetAttribLocation(program,"v");
        glGenTextures(1,id,0);texture=id[0];glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        glBindTexture(GL_TEXTURE_2D,0);
    }
    void draw(VideoStamp style,int width,int height){
        MeterInput route=style.input();
        glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture);
        if(previous!=style||route!=previousRoute||width!=w||height!=h){
            Bitmap b=style.render(route,"未知");
            int rot=style.rotation,ow=rot%180==0?width:height,oh=rot%180==0?height:width;
            RectF r=style.place(ow,oh,b.getWidth(),b.getHeight());
            try{GLUtils.texImage2D(GL_TEXTURE_2D,0,b,0);}finally{b.recycle();}
            vertices.clear();
            for(int u=0;u<=1;u++)for(int v=0;v<=1;v++){
                float x=(u==0?r.left:r.right)/ow,y=(v==0?r.top:r.bottom)/oh;
                float dx=rot==90?1-y:rot==180?1-x:rot==270?y:x;
                float dy=rot==90?x:rot==180?1-y:rot==270?1-x:y;
                vertices.put(2*dx-1).put(1-2*dy).put(u).put(v);
            }
            vertices.position(0);previous=style;previousRoute=route;w=width;h=height;
        }
        glUseProgram(program);glBindBuffer(GL_ARRAY_BUFFER,0);
        glEnableVertexAttribArray(attribute);glVertexAttribPointer(attribute,4,GL_FLOAT,false,16,vertices);
        glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
        glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        glDisable(GL_BLEND);glDisableVertexAttribArray(attribute);glBindTexture(GL_TEXTURE_2D,0);glUseProgram(0);
    }
    void release(){glDeleteTextures(1,new int[]{texture},0);glDeleteProgram(program);}
}