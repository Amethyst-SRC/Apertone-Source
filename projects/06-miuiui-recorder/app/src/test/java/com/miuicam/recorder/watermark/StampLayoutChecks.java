package com.miuicam.recorder.watermark;

import static com.miuicam.recorder.watermark.StampLayout.*;

/** Host regression with assertions enabled. No Android runtime or camera required. */
public final class StampLayoutChecks {
    private static void close(float a,float b){assert Math.abs(a-b)<.002f:a+" vs "+b;}
    public static void main(String[] args){
        assert StampLayoutChecks.class.desiredAssertionStatus();
        assert mode(0)==TECH&&mode(1)==TECH&&mode(2)==CUSTOM&&mode(99)==TECH;
        assert position(-1,TECH)==LEFT&&position(-1,CUSTOM)==BOTTOM&&position(4,CUSTOM)==BOTTOM;
        assert clean(null).isEmpty()&&clean(" \n　\u00a0").isEmpty();
        assert clean("\t TEST　测试 \r").equals("TEST　测试");
        close(new StampLayout(0,0,0).scale,.6f);
        close(new StampLayout(0,200,200).scale,1.4f);
        int cases=0;
        int[][] frames={{1920,1080},{1080,1920},{1440,1080},{1080,1440},{720,1280},
                {1280,720},{1080,1080},{3840,2160},{2160,3840},{996,560},{640,480},{480,640}};
        for(int[] f:frames)for(int pos=0;pos<4;pos++)for(int s=60;s<=140;s++){
            StampLayout a=new StampLayout(pos,s-40,s);
            assert a.alpha==Math.round((s-40)*255/100f);
            float unit=Math.min(f[0],f[1])/1080f;
            float margin=40*s*.01f*unit;
            float width=(float)Math.ceil(a.limit+a.indent)+2*PAD,height=123*a.scale+2*PAD;
            float x=a.x(f[0],width,unit),y=a.y(f[1],height,unit);
            assert x>=0&&y>=0&&x+width*unit<=f[0]&&y+height*unit<=f[1];
            close(pos==TOP?y+PAD*unit:f[1]-y-(height-PAD)*unit,margin);
            if(pos<2){
                float bar=x+a.barX(width)*unit;
                close(a.bar,6*s/100f);
                close(pos==LEFT?bar:f[0]-bar-a.bar*unit,margin);
                for(float w:new float[]{12,177,a.limit}){
                    float start=a.left(width,w);
                    close(pos==LEFT?start-a.barX(width)-a.bar:a.barX(width)-start-w,16*s/100f);
                }
            }else{
                assert a.bar==0&&a.indent==0;
                for(float w:new float[]{12,177,a.limit})close(x+(a.left(width,w)+w/2)*unit,f[0]/2f);
            }
            cases++;
        }
        System.out.println("PASS "+cases+" position/size/frame combinations, bounds, alpha, legacy ids and blank titles");
    }
}
