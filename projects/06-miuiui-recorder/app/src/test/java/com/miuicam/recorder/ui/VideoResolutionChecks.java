package com.miuicam.recorder.ui;

public final class VideoResolutionChecks {
    private static int checks;
    private static void verify(int w, int h, String compact) {
        for (int i = 0; i < 2; i++) {
            if (!compact.equals(VideoResolution.compact(w,h))) throw new AssertionError(w+"x"+h);
            if (!(w+" × "+h).equals(VideoResolution.dimensions(w,h))) throw new AssertionError("picker");
            int swap=w; w=h; h=swap;
            checks+=2;
        }
    }
    public static void main(String[] args) {
        verify(640,360,"360"); verify(480,360,"360");
        verify(640,480,"480"); verify(720,480,"480"); verify(864,480,"480");
        verify(1280,720,"720"); verify(960,720,"720"); verify(1600,720,"720");
        verify(1920,1080,"1080"); verify(1440,1080,"1080"); verify(1080,1080,"1080");
        verify(2400,1080,"1080"); verify(2160,1080,"1080");
        verify(2048,1080,"2K"); verify(2560,1440,"2K"); verify(1920,1440,"2K"); verify(3200,1440,"2K");
        verify(3840,2160,"4K"); verify(4096,2160,"4K"); verify(2160,2160,"4K");
        verify(2880,2160,"4K"); verify(4096,1716,"4K"); verify(3840,2880,"4K");
        verify(5120,2880,"6K"); verify(5760,3240,"6K"); verify(6016,3384,"6K");
        verify(6144,3456,"6K"); verify(4608,3456,"6K");
        verify(7680,4320,"8K"); verify(8192,4320,"8K"); verify(5760,4320,"8K");
        verify(800,600,"720"); verify(352,288,"360"); verify(176,144,"360");
        verify(4080,3060,"4K"); verify(4096,3072,"4K"); verify(3072,3072,"4K");
        verify(4000,2250,"4K"); verify(4080,2296,"4K"); verify(4096,2304,"4K");
        verify(3200,1800,"4K"); verify(3264,1836,"4K"); verify(4000,1800,"4K");
        verify(1088,1920,"1080"); verify(2560,1438,"2K"); verify(854,480,"480");
        verify(6080,3420,"6K"); verify(7680,4318,"8K");
        for(String size:args){
            String[] edges=size.split("x");
            int w=Integer.parseInt(edges[0]),h=Integer.parseInt(edges[1]);
            String label=VideoResolution.compact(w,h);
            if (!java.util.Set.of("360","480","720","1080","2K","4K","6K","8K").contains(label))
                throw new AssertionError(size+" -> "+label);
            verify(w,h,label);
            System.out.println(size+" -> "+label);
        }
        System.out.println("Video resolution checks passed: "+checks);
    }
}
