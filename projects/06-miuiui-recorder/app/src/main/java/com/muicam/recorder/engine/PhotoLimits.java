package com.miuicam.recorder.engine;

/** Policy for automatic and manual full-field JPEG sources in the normal sensor mode.
 * The default reader and snapshots taken during video have their own sizing rules. */
public final class PhotoLimits {
    private PhotoLimits(){}
    // Eligible sizes are sorted from smallest to largest by pixel count.
    public static <T> T preferred(java.util.List<T> sizes,T manual){
        if(manual!=null && sizes.contains(manual))return manual;
        return sizes.isEmpty()?null:sizes.get(sizes.size()-1);
    }
    public static int compareArea(int w,int h,int otherW,int otherH){
        return Long.compare((long)w*h,(long)otherW*otherH);
    }
    public static boolean candidate(int w,int h,long heap){
        long pixels=(long)w*h;
        if(w<=0||h<=0||pixels<640L*480)return false;
        // Some advertised 4:3 JPEG streams include alignment padding, e.g. 4624x3472.
        if(Math.abs(3L*w-4L*h)*100L>4L*h)return false;
        // Budget for one mutable RGBA image plus workspace.
        return pixels<=Math.min(64000000L,heap/8);
    }
}
