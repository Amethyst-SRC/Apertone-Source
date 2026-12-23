package com.miuicam.recorder.tone;

import android.content.Context;
import static android.opengl.GLES20.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;

/** One instance per EGL context. No resources allocated on the natural path. */
public final class ToneGpu {
    private int program,source,matrix,detail,texel,vignette,tone,aspect;
    private int reduce,reduceStep;
    private int base,spacing,srgb;
    private int baseWidth,baseHeight;
    private boolean displaySrgb;
    private final int[] fbo=new int[2],textureId=new int[2];
    private final ByteBuffer pixels=ByteBuffer.allocateDirect(64*36*4);
    private long nextAnalysis,nextLog,oldCost;
    private int samples;
    private int pressure;
    private static final String VERT="attribute vec4 aPosition;attribute vec2 aTexCoord;varying vec2 v;void main(){gl_Position=aPosition;v=aTexCoord;}";
    private static final String REDUCE="precision highp float;varying vec2 v;uniform sampler2D s;uniform vec2 stepUV;"+
        "void main(){vec2 a=stepUV,b=vec2(a.x,-a.y);vec3 rgb=.25*(texture2D(s,v+a).rgb+texture2D(s,v-a).rgb+texture2D(s,v+b).rgb+texture2D(s,v-b).rgb);"+
        "float y=dot(rgb,vec3(.2126,.7152,.0722));gl_FragColor=vec4(y,y,y,1.0);}";
    private final FloatBuffer positions=buffer(-1,-1,1,-1,-1,1,1,1);
    private final FloatBuffer uv=buffer(0,0,1,0,0,1,1,1);
    private static FloatBuffer buffer(float... a){
        FloatBuffer b=ByteBuffer.allocateDirect(a.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(a).position(0);return b;
    }
    static int shader(int kind,String src){
        int id=glCreateShader(kind);glShaderSource(id,src);glCompileShader(id);
        int[] ok={0};glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0){String why=glGetShaderInfoLog(id);glDeleteShader(id);throw new IllegalStateException(why);}
        return id;
    }
    static int link(String vert,String frag){
        int vs=0,fs=0;
        try{
            vs=shader(GL_VERTEX_SHADER,vert);fs=shader(GL_FRAGMENT_SHADER,frag);
            int id=glCreateProgram();glAttachShader(id,vs);glAttachShader(id,fs);
            glBindAttribLocation(id,0,"aPosition");glBindAttribLocation(id,1,"aTexCoord");
            glLinkProgram(id);int[] ok={0};glGetProgramiv(id,GL_LINK_STATUS,ok,0);
            if(ok[0]==0){String why=glGetProgramInfoLog(id);glDeleteProgram(id);throw new IllegalStateException(why);}
            return id;
        }finally{if(vs!=0)glDeleteShader(vs);if(fs!=0)glDeleteShader(fs);}
    }
    static String source(Context context,String file) throws IOException{
        try(InputStream in=context.getAssets().open("shaders/"+file)){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] buf=new byte[2048];int len;
            while((len=in.read(buf))!=-1)bytes.write(buf,0,len);
            return new String(bytes.toByteArray(), StandardCharsets.US_ASCII);
        }
    }
    public ToneGpu(Context c,String vert,String frag) throws IOException{
        String code=source(c,"ate.glsl");
        program=link(vert,frag.replace("void main()",code+"\nvoid main()")
                .replace("vec4(c,1.0)","vec4(grade(c,vTexCoord),1.0)"));
        source=glGetUniformLocation(program,"uTexture");matrix=glGetUniformLocation(program,"uTexMatrix");
        detail=glGetUniformLocation(program,"uDetail");texel=glGetUniformLocation(program,"uTexel");
        vignette=glGetUniformLocation(program,"uVignette");tone=glGetUniformLocation(program,"uTone");
        aspect=glGetUniformLocation(program,"uAspect");
        base=glGetUniformLocation(program,"uBase");
        spacing=glGetUniformLocation(program,"uStep");
        srgb=glGetUniformLocation(program,"uSrgb");
    }
    void quad(){
        glEnableVertexAttribArray(0);glEnableVertexAttribArray(1);
        glVertexAttribPointer(0,2,GL_FLOAT,false,0,positions);
        glVertexAttribPointer(1,2,GL_FLOAT,false,0,uv);
        glDrawArrays(GL_TRIANGLE_STRIP,0,4);
    }
    public void draw(int type,int texture,float[] transform,int w,int h,int mode,ToneEngine.Frame f) {
        glUseProgram(program);glActiveTexture(GL_TEXTURE0);glBindTexture(type,texture);
        glUniform1i(source,0);glUniformMatrix4fv(matrix,1,false,transform,0);
        glUniform1i(detail,mode);glUniform2f(texel,1f/w,1f/h);
        glUniform4f(vignette,f.x,f.y,f.ev,f.radius);
        glUniform4f(tone,f.curve,f.local,f.shoulder,f.confidence);
        glUniform1f(srgb,displaySrgb?1f:0f);
        glActiveTexture(GL_TEXTURE1);glBindTexture(GL_TEXTURE_2D,textureId[0]);glUniform1i(base,1);
        glUniform2f(spacing,1f/Math.max(1,baseWidth),1f/Math.max(1,baseHeight));
        glActiveTexture(GL_TEXTURE0);
        float ratio=(float)Math.pow((double)w/h,.20);
        glUniform2f(aspect,ratio,1f/ratio);
        quad();
    }
    private void allocateReduction(int type,int index,int w,int h){
        if(reduce==0){
            String src=type==GL_TEXTURE_2D?REDUCE:"#extension GL_OES_EGL_image_external : require\n"+REDUCE.replace("sampler2D","samplerExternalOES");
            reduce=link(VERT,src);reduceStep=glGetUniformLocation(reduce,"stepUV");
        }
        glActiveTexture(GL_TEXTURE0);
        if(textureId[index]==0){
            glGenTextures(1,textureId,index);
            glBindTexture(GL_TEXTURE_2D,textureId[index]);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,null);
            glGenFramebuffers(1,fbo,index);
            glBindFramebuffer(GL_FRAMEBUFFER,fbo[index]);
            glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,textureId[index],0);
            if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)throw new IllegalStateException("tone FBO");
        }
    }
    private void down(int type,int texture,int index,int w,int h){
        allocateReduction(type,index,w,h);
        glBindFramebuffer(GL_FRAMEBUFFER,fbo[index]);
        glViewport(0,0,w,h);glUseProgram(reduce);
        glBindTexture(type,texture);glUniform2f(reduceStep,.25f/w,.25f/h);quad();
    }
    public void display(boolean srgb){displaySrgb=srgb;}
    /** Do not compile programs, allocate the guide or bind a camera frame in the first encoder callback. */
    public void prepareEncoder(int type,int width,int height,boolean local){
        if(!local)return;
        baseWidth=width>height?320:180;
        baseHeight=Math.round((float)baseWidth*height/width);
        try{allocateReduction(type,0,baseWidth,baseHeight);}
        finally{glBindFramebuffer(GL_FRAMEBUFFER,0);}
    }
    void guide(int type,int texture,int width,int height){
        if(baseWidth==0){
            baseWidth=width>height?320:180;
            baseHeight=Math.round((float)baseWidth*height/width);
        }
        down(type,texture,0,baseWidth,baseHeight);
    }
    public ToneEngine.Frame prepare(ToneEngine engine,boolean encoder,int type,int texture,int width,int height,
            int dest,int outWidth,int outHeight){
        long now=System.nanoTime();
        boolean analyze=!encoder && engine.smart() && now>=nextAnalysis;
        boolean local=engine.style().has(ToneEngine.LOCAL);
        if(analyze || local){
            try{
                if(local)guide(type,texture,width,height);
                if(analyze){
                down(type,texture,1,64,36);
                pixels.clear();
                glReadPixels(0,0,64,36,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
                engine.analyze(pixels,now);
                nextAnalysis=now+(engine.constrained()?300_000_000L:width>=3000?200_000_000L:150_000_000L);
                }
            }finally{
                glBindFramebuffer(GL_FRAMEBUFFER,dest);glViewport(0,0,outWidth,outHeight);
            }
        }
        return encoder?engine.frame():engine.advance(now);
    }
    public void cost(ToneEngine engine,boolean encoder,long start){
        long elapsed=System.nanoTime()-start;
        pressure=Math.max(0,pressure+(elapsed>9_000_000L?3:-1));
        if(pressure>24&&!engine.constrained()){
            engine.constrain();
            android.util.Log.w("MCAM_ATE","Slow GL submission, reducing analysis frequency");
        }
        if(!engine.diagnostic)return;
        long now=System.nanoTime();
        oldCost+=now-start;samples++;
        if(now>=nextLog){
            android.util.Log.i("MCAM_ATE",(encoder?"encode ":"preview ")+engine.metrics()+" submitMs="+oldCost/1e6/samples);
            nextLog=now+1_000_000_000L;oldCost=0;samples=0;
        }
    }
    public void release(){
        glDeleteTextures(2,textureId,0);glDeleteFramebuffers(2,fbo,0);
        glDeleteProgram(reduce);glDeleteProgram(program);
    }
}
