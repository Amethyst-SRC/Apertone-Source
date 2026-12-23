package com.miuicam.recorder.engine;

import android.content.Context;
import android.graphics.*;
import android.os.*;
import java.io.*;

/** One immutable cache per Activity. Never touches the camera or encoder GL context. */
public final class FilterCards {
    private final Bitmap[] images=new Bitmap[ProFilter.NAMES.length];
    private boolean started;

    // Only an explicit run-as request in the private debug cache enables a one-shot export.
    private static void exportIfRequested(Context app,Bitmap[] batch){
        File dir=new File(app.getCacheDir(),"glass-cards");
        File request=new File(dir,"export");
        if(!request.isFile())return;
        try{
            for(int i=0;i<batch.length;i++){
                try(FileOutputStream out=new FileOutputStream(new File(dir,i+".png"))){
                    if(!batch[i].compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG");
                }
            }
            if(!request.delete())android.util.Log.w("FilterCards","Export flag retained");
        }catch(IOException|RuntimeException e){android.util.Log.w("FilterCards","Debug export failed",e);}
    }
    public Bitmap get(int index){return images[index];}
    public void prepare(Context owner,int size,Runnable ready){
        if(started)return;
        started=true;
        Context app=owner.getApplicationContext();
        Handler main=new Handler(Looper.getMainLooper());
        new Thread(()->{
            try(InputStream in=app.getAssets().open("pro/card.png")){
                BitmapFactory.Options opts=new BitmapFactory.Options();
                if(Build.VERSION.SDK_INT>=26)opts.inPreferredColorSpace=ColorSpace.get(ColorSpace.Named.SRGB);
                opts.inSampleSize=1;
                while(1254/(opts.inSampleSize*2)>=size)opts.inSampleSize*=2;
                Bitmap decoded=BitmapFactory.decodeStream(in,null,opts);
                if(decoded==null)throw new IOException("Missing filter card");
                Bitmap card=Bitmap.createScaledBitmap(decoded,size,size,true);
                if(decoded!=card)decoded.recycle();
                Bitmap[] batch=new Bitmap[images.length];
                batch[0]=card;
                for(int i=1;i<batch.length;i++)batch[i]=ProFilter.renderCube(app,card,i);
                if(com.miuicam.recorder.BuildConfig.DEBUG)exportIfRequested(app,batch);
                main.post(()->{
                    System.arraycopy(batch,0,images,0,batch.length);
                    ready.run();
                });
            }catch(IOException|RuntimeException|OutOfMemoryError|LinkageError e){
                android.util.Log.w("FilterCards","Thumbnail rendering unavailable",e);
                main.post(()->started=false);
            }
        },"ProFilterCards").start();
    }
}
