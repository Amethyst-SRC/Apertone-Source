package com.miuicam.recorder.tone;

import android.content.Context;
import android.graphics.*;
import android.util.Log;
import java.io.*;
import java.nio.ByteBuffer;

/** Run a private test fixture once. No exported component, Android permission or user photo access. */
public final class ToneReplay {
    public static void start(Context app){
        File dir=new File(app.getFilesDir(),"ate-replay");
        File request=new File(dir,"request");
        if(!request.isFile()||!request.delete())return;
        new Thread(()->{
            try{
                Bitmap input=BitmapFactory.decodeFile(new File(dir,"input.png").getPath());
                Bitmap reduced=Bitmap.createScaledBitmap(input,64,36,true);
                ByteBuffer gray=ByteBuffer.allocate(64*36*4);
                for(int y=0;y<36;y++)for(int x=0;x<64;x++){
                    int c=reduced.getPixel(x,y);
                    gray.put(4*(y*64+x),(byte)Math.round(.2126f*Color.red(c)+.7152f*Color.green(c)+.0722f*Color.blue(c)));
                }
                ToneScene scene=new ToneScene();scene.analyze(gray,64,36,0);
                int[] presets={0,1,2,2,2,2,1,2,2}, masks={0,1,1,2,4,8,15,15,1};
                String[] names={"natural","fixed","vignette","mapping","local","highlight","classic","smart","zero"};
                try(PrintWriter log=new PrintWriter(new File(dir,"parameters.csv"))){
                    log.println("name,x,y,ev,radius,confidence,curve,local,shoulder");
                    for(int i=0;i<names.length;i++){
                        ToneEngine.Style style=new ToneEngine.Style(presets[i],masks[i],i==8?0:presets[i]==1?32:22);
                        ToneEngine.Frame f=ToneEngine.resolve(style,scene);
                        log.println(names[i]+","+f.x+","+f.y+","+f.ev+","+f.radius+","+f.confidence+","+f.curve+","+f.local+","+f.shoulder);
                        Bitmap image=input.copy(Bitmap.Config.ARGB_8888,true);
                        TonePhoto.apply(app,image,f);
                        try(FileOutputStream os=new FileOutputStream(new File(dir,names[i]+".png"))){
                            if(!image.compress(Bitmap.CompressFormat.PNG,100,os))throw new IOException("PNG");
                        }
                        image.recycle();
                    }
                }
                input.recycle();reduced.recycle();
                new File(dir,"done").createNewFile();
            }catch(Exception|OutOfMemoryError e){Log.e("MCAM_ATE","replay failed",e);}
        },"ToneReplay").start();
    }
}
