package com.miuicam.recorder.watermark;

/** All dimensions are in the same 1080-short-edge space for settings, preview and recording. */
final class StampLayout {
    static final int TECH=1, CUSTOM=2;
    static final int LEFT=0, RIGHT=1, BOTTOM=2, TOP=3;
    static final int EDGE=1080, PAD=3;
    final int position,alpha;
    final float scale,margin,bar,indent,limit;

    // Keep the old technical/custom ids. The former brand mode (0) has no implicit title.
    static int mode(int stored){return stored==CUSTOM?CUSTOM:TECH;}
    static int position(int stored,int type){
        return stored>=LEFT&&stored<=TOP?stored:type==CUSTOM?BOTTOM:LEFT;
    }
    static int clamp(int n,int min,int max){return Math.max(min,Math.min(max,n));}
    static String clean(String s){
        if(s==null)return "";
        String value=s.replace('\n',' ').replace('\r',' ').replace('\t',' ').trim();
        int first=0,last=value.length();
        while(first<last&&Character.isSpaceChar(value.charAt(first)))first++;
        while(first<last&&Character.isSpaceChar(value.charAt(last-1)))last--;
        return value.substring(first,last);
    }
    StampLayout(int pos,int opacity,int size){
        position=pos;
        alpha=Math.round(clamp(opacity,20,100)*2.55f);
        scale=clamp(size,60,140)/100f;
        margin=40*scale;
        bar=pos<BOTTOM?6*scale:0;
        indent=bar>0?bar+16*scale:0;
        limit=EDGE-2*margin-indent-2*PAD;
    }
    float left(float width,float lineWidth){
        if(position==RIGHT)return width-PAD-indent-lineWidth;
        if(position==LEFT)return PAD+indent;
        return (width-lineWidth)*.5f;
    }
    float barX(float width){return position==LEFT?PAD:width-PAD-bar;}
    float x(float width,float bitmapWidth,float unit){
        float inset=(margin-PAD)*unit;
        if(position==LEFT)return inset;
        if(position==RIGHT)return width-inset-bitmapWidth*unit;
        return (width-bitmapWidth*unit)*.5f;
    }
    float y(float height,float bitmapHeight,float unit){
        float inset=(margin-PAD)*unit;
        return position==TOP?inset:height-inset-bitmapHeight*unit;
    }
}
