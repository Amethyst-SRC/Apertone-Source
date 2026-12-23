package com.miuicam.recorder.engine;

import android.content.Context;
import com.miuicam.recorder.watermark.PhotoStamp;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.renderscript.*;
import java.io.*;

/** Render the same display-space cube used by the pro viewfinder into the saved JPEG. */
public final class ProFilter {
    public static final String[] NAMES={"原图","自然","生动","黑金","繁花如梦","写意","季风","贝松","韩胶","松弛","京都","旧巷","反转"};
    public static String asset(int id){return "pro/"+id+".png";}
    static void write(Context ctx,byte[] jpeg,File output,LutEffect filter,int quality,float aspect,PhotoStamp stamp,
                      com.miuicam.recorder.tone.ToneEngine.Frame tone) throws IOException {
        BitmapFactory.Options optsDecode=new BitmapFactory.Options();
        optsDecode.inMutable=true;
        Bitmap img=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length,optsDecode);
        if(img==null)throw new IOException("JPEG decode failed");
        try{
            // Aligned 4:3 camera outputs (e.g. 4624x3472) retain the original pixels.
            if(aspect>0f && Math.abs(aspect-4f/3f)>.01f){
                int[] crop=PhotoWork.crop(img.getWidth(),img.getHeight(),aspect);
                int cw=crop[0], ch=crop[1];
                Bitmap cropped=Bitmap.createBitmap(img,(img.getWidth()-cw)/2,(img.getHeight()-ch)/2,cw,ch);
                if(cropped!=img){img.recycle();img=cropped;}
            }
            if(tone!=null){
                com.miuicam.recorder.tone.TonePhoto.apply(ctx,img,tone);
                android.util.Log.i("MCAM_ATE","still "+img.getWidth()+"x"+img.getHeight()+" ev="+tone.ev);
            }
            // With no filter, draw the watermark on the decoded image. Camera
            // owners may reuse it as the readback target. Filter cards may not.
            if(filter.active())renderCube(ctx,img,filter,img);
            writeJpeg(img,jpeg,output,quality,stamp);
        }finally{img.recycle();}
    }

    /** Shared display-space transform. The caller owns both bitmaps. */
    static Bitmap renderCube(Context ctx,Bitmap img,int filter) throws IOException {
        return renderCube(ctx,img,LutEffect.builtin(filter,100),Bitmap.createBitmap(img.getWidth(),img.getHeight(),Bitmap.Config.ARGB_8888));
    }
    public static Bitmap card(Context ctx,CubeLut lut) throws IOException {
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inSampleSize=8;
        Bitmap original;
        try(InputStream in=ctx.getAssets().open("pro/card.png")){
            original=BitmapFactory.decodeStream(in,null,opts);
        }
        if(original==null)throw new IOException("缺少缩略图底图");
        try {
            return renderCube(ctx,original,LutEffect.custom("preview",lut,100),
                    Bitmap.createBitmap(original.getWidth(),original.getHeight(),Bitmap.Config.ARGB_8888));
        } finally {original.recycle();}
    }
    private static Bitmap renderCube(Context ctx,Bitmap img,LutEffect filter,Bitmap result) throws IOException {
        if(filter.cube!=null)return apply(ctx,img,result,filter.cube.size,filter.cube.photo(filter.percent));
        Bitmap cube;
        try(InputStream in=ctx.getAssets().open(asset(filter.builtIn))){cube=BitmapFactory.decodeStream(in);}
        if(cube==null)throw new IOException("Missing filter "+filter);
        int n=cube.getHeight();
        int[] row=new int[n*n];
        byte[] rgba=new byte[n*n*n*4];
        for(int b=0;b<n;b++){
            cube.getPixels(row,0,n*n,0,b,n*n,1);
            for(int g=0;g<n;g++)for(int r=0;r<n;r++){
                int color=row[r*n+g],offset=((b*n+g)*n+r)*4;
                rgba[offset]=(byte)(color>>16);rgba[offset+1]=(byte)(color>>8);
                rgba[offset+2]=(byte)color;rgba[offset+3]=(byte)255;
            }
        }
        cube.recycle();
        return apply(ctx,img,result,n,CubeLut.mix(rgba,n,filter.percent));
    }
    private static Bitmap apply(Context ctx,Bitmap img,Bitmap result,int n,byte[] rgba){
        RenderScript rs=RenderScript.create(ctx);
        Allocation src=null,dst=null,lookup=null;ScriptIntrinsic3DLUT program=null;
        try{
            Element element=Element.RGBA_8888(rs);
            lookup=Allocation.createTyped(rs,new Type.Builder(rs,element).setX(n).setY(n).setZ(n).create());
            lookup.copyFromUnchecked(rgba);
            src=Allocation.createFromBitmap(rs,img);
            dst=Allocation.createTyped(rs,src.getType());
            program=ScriptIntrinsic3DLUT.create(rs,element);
            program.setLUT(lookup);program.forEach(src,dst);dst.copyTo(result);
            return result;
        }finally{
            if(program!=null)program.destroy();if(lookup!=null)lookup.destroy();
            if(src!=null)src.destroy();if(dst!=null)dst.destroy();rs.destroy();
        }
    }
    private static void writeJpeg(Bitmap result,byte[] jpeg,File output,int quality,PhotoStamp stamp)throws IOException{
            if(stamp!=null){
                android.graphics.Canvas canvas=new android.graphics.Canvas(result);
                int orientation=1;
                if(android.os.Build.VERSION.SDK_INT>=24){
                    android.media.ExifInterface info=new android.media.ExifInterface(new ByteArrayInputStream(jpeg));
                    orientation=info.getAttributeInt("Orientation",1);
                }
                int width=result.getWidth(),height=result.getHeight();
                if(orientation==6){canvas.translate(0,height);canvas.rotate(-90);}
                if(orientation==8){canvas.translate(width,0);canvas.rotate(90);}
                if(orientation==3){canvas.translate(width,height);canvas.rotate(180);}
                boolean rotated=orientation==6||orientation==8;
                stamp.draw(canvas,rotated?height:width,rotated?width:height);
            }
            try(FileOutputStream out=new FileOutputStream(output)){
                // Keep the camera's EXIF block, including sensor exposure and JPEG orientation.
                out.write(jpeg,0,2);
                for(int i=2;i+4<jpeg.length && (jpeg[i]&255)==255;){
                    int marker=jpeg[i+1]&255;
                    if(marker==218 || marker==217)break;
                    int len=((jpeg[i+2]&255)<<8)|(jpeg[i+3]&255);
                    if(len<2 || i+2+len>jpeg.length)break;
                    if(marker==225)out.write(jpeg,i,len+2);
                    i+=len+2;
                }
                // SOI and APP1 were already written. Stream the rest to disk without
                // keeping two further compressed copies of the complete image.
                OutputStream payload=new OutputStream(){
                    private int skip=2;
                    @Override public void write(int b)throws IOException{
                        if(skip>0){skip--;return;}
                        out.write(b);
                    }
                    @Override public void write(byte[] b,int off,int len)throws IOException{
                        int n=Math.min(skip,len);
                        skip-=n;
                        if(len>n)out.write(b,off+n,len-n);
                    }
                };
                if(!result.compress(Bitmap.CompressFormat.JPEG,quality,payload))
                    throw new IOException("JPEG encode failed");
            }
    }
}
