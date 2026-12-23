package com.miuicam.recorder.engine;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Run with assertions, as for the other Recorder host checks. */
public final class CubeChecks {
    static final String HEADER="\ufeff # test\r\nTITLE \"SDR # demo\"\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 1 1e0 1\n";
    static CubeLut parse(String text)throws IOException{
        return CubeLut.parse(new ByteArrayInputStream(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    interface Attempt {void run()throws IOException;}
    static int negatives;
    static void reject(Attempt op)throws IOException{
        try{op.run();throw new AssertionError("unexpected success");}
        catch(IOException expected){negatives++;}
    }
    static double fn(int mode,int c,double r,double g,double b){
        switch(mode){
            case 0:return c==0?r:c==1?g:b;
            case 1:return c==0?g:c==1?b:r;
            case 2:return .25*r+.5*g+.25*b;
            default:return c==0?1-b:c==1?1-r:g;
        }
    }
    static CubeLut table(int mode,int n)throws IOException{
        StringBuilder text=new StringBuilder(HEADER).append("LUT_3D_SIZE ").append(n).append("\n\n");
        for(int b=0;b<n;b++)for(int g=0;g<n;g++)for(int r=0;r<n;r++){
            for(int c=0;c<3;c++){
                double value=fn(mode,c,r/(n-1.),g/(n-1.),b/(n-1.));
                // Keep the non-terminating 64-grid fractions within the production file budget.
                text.append(n==64?Math.rint(value*1e8)/1e8:value).append('\t');
            }
            text.append("#\n");
        }
        return parse(text.toString());
    }
    static double trilinear(int n,double[] rgb,int c,ByteBuffer gl,byte[] rs){
        double v=0;
        for(int corner=0;corner<8;corner++){
            double weight=1;
            int[] pos=new int[3];
            for(int i=0;i<3;i++){
                double coord=rgb[i]*(n-1);int lo=(int)coord;
                boolean hi=(corner&(1<<i))!=0;
                pos[i]=Math.min(n-1,lo+(hi?1:0));weight*=hi?coord-lo:1-(coord-lo);
            }
            int row=pos[2]*n*n;
            int sample=gl!=null?gl.get(4*(row+pos[0]*n+pos[1])+c):rs[4*(row+pos[1]*n+pos[0])+c];
            v+=weight*(sample&255);
        }
        return v;
    }
    public static void main(String[] args)throws Exception{
        assert CubeChecks.class.desiredAssertionStatus();
        double[] gpu=new double[5],photo=new double[5],delta=new double[5];
        for(int n:new int[]{16,17,32,33,64,65})for(int mode=0;mode<4;mode++){
            CubeLut lut=table(mode,n);
            ByteBuffer gl=lut.atlas();assert gl.isDirect() && gl.isReadOnly();
            assert lut.fits(n*n)&&!lut.fits(n*n-1);
            assert lut.fits(4096)==(n!=65);
            for(int pct=0;pct<=100;pct+=25){
                byte[] photoTable=lut.photo(pct);
                Random random=new Random(158);
                for(int i=0;i<1032;i++){
                    double[] rgb=new double[3];
                    for(int c=0;c<3;c++)rgb[c]=i<8?(i>>c)&1:random.nextDouble();
                    for(int c=0;c<3;c++){
                        int k=pct/25;
                        double orig=255*rgb[c]*(1-pct*.01);
                        double ref=orig+255*fn(mode,c,rgb[0],rgb[1],rgb[2])*pct*.01;
                        double a=orig+trilinear(n,rgb,c,gl,null)*pct*.01;
                        double b=pct==0?255*rgb[c]:trilinear(n,rgb,c,null,photoTable);
                        gpu[k]=Math.max(gpu[k],Math.abs(a-ref));photo[k]=Math.max(photo[k],Math.abs(b-ref));
                        delta[k]=Math.max(delta[k],Math.abs(a-b));
                        assert gpu[k]<.50001 && photo[k]<1.00001 && delta[k]<.50001;
                    }
                }
            }
        }
        System.out.println("max absolute errors RGB8 0/25/50/75/100 atlas="+Arrays.toString(gpu));
        System.out.println("photo="+Arrays.toString(photo)+" vs atlas="+Arrays.toString(delta));
        String header="LUT_3D_SIZE 17\n",point=".0 1. 2.5e-1\n",body=point.repeat(4913);
        parse(header+body);
        byte[] legacy=("TITLE \"X\"\n"+header+body).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        legacy[7]=(byte)0xff;
        assert CubeLut.parse(new ByteArrayInputStream(legacy)).version.equals(parse(header+body).version);
        legacy[legacy.length-3]=(byte)0xff;
        reject(()->CubeLut.parse(new ByteArrayInputStream(legacy)));
        for(String bad:new String[]{"",header,header+header+body,header+body+point,
                "LUT_1D_SIZE 17\n"+header+body,"LUT_3D_SIZE 64\n"+body,"LUT_3D_SIZE 18\n"+body,"DOMAIN_MIN 0 0 0\n"+header+body,
                "DOMAIN_MAX .9 1 1\nDOMAIN_MIN 0 0 0\n"+header+body,header+"0 NaN 1\n",header+"0 1 1e999\n",
                header+"-1 1 0\n",header+"1 1 1 1\n",header+"0 0\n",header+"1.0001 0 0\n",header+"Infinity 1 1\n",
                header+body+"#"+" ".repeat(CubeLut.LIMIT)})reject(()->parse(bad));
        reject(()->CubeLut.parse(new ByteArrayInputStream(new byte[]{(byte)255})));
        CubeLut lut=table(1,17);
        LutEffect selected=LutEffect.custom("frozen",lut,75), preview=selected.strength(0);
        assert selected.active() && !preview.active() && selected.percent==75 && preview.version.equals(lut.version);
        assert !LutEffect.builtin(0,100).active();
        File dir=Files.createTempDirectory("lut-checks").toFile();
        LutLibrary lib=new LutLibrary(dir);
        byte[] card={1,2,3};
        assert lib.list().isEmpty();
        LutLibrary.Pending p=lib.stage("first",lut,card);assert lib.list().isEmpty();p.abort();
        assert lib.list().isEmpty();
        reject(()->lib.stage("  ",lut,card));reject(()->lib.stage("failed",lut,null));
        p=lib.stage("first",lut,card);p.commit();
        LutLibrary.Item first=p.item;
        reject(()->lib.stage("duplicate",lut,card));reject(()->lib.stage("First",table(0,17),card));
        LutLibrary.Item renamed=lib.rename(first,"renamed");
        assert lib.list().get(0).name.equals("renamed");
        assert renamed.id.equals(first.id) && new LutLibrary(dir).load(renamed).version.equals(lut.version);
        LutLibrary.Pending next=lib.stage("next",table(0,17),card);next.commit();
        assert lib.list().get(0).id.equals(next.item.id);reject(()->lib.rename(renamed,"NEXT"));
        try(RandomAccessFile file=new RandomAccessFile(new File(lib.card(renamed).getParentFile(),"data"),"rw")){file.write(123);}
        reject(()->lib.load(renamed));
        lib.remove(renamed).run();lib.remove(next.item).run();
        assert lib.list().isEmpty() && selected.cube==lut;
        Files.delete(new File(dir,"pro-luts").toPath());Files.delete(dir.toPath());
        System.out.println("PASS 6 grids x 4 functions x 5 strengths x 1032 samples x RGB, library and negatives="+negatives);
    }
}
