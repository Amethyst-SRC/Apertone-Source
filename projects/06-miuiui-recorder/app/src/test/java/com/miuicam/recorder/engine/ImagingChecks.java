package com.miuicam.recorder.engine;

import java.util.Arrays;
import java.util.concurrent.*;

public final class ImagingChecks {
    public static void main(String[] args)throws Exception {
        for(int width:new int[]{4096,3072}){
            int height=7168-width;
            int[] full=PhotoWork.crop(width,height,4f/3);
            int[] square=PhotoWork.crop(width,height,1);
            int[] wide=PhotoWork.crop(width,height,16f/9);
            assert full[0]==width && full[1]==height;
            assert Arrays.equals(square,new int[]{3072,3072});
            assert Math.max(wide[0],wide[1])==4096 && Math.min(wide[0],wide[1])==2304;
            for(float aspect:new float[]{1,4f/3,16f/9,2.1f}) {
                int[] crop=PhotoWork.crop(width,height,aspect);
                int left=(width-crop[0])/2, top=(height-crop[1])/2;
                assert Math.abs(2*left+crop[0]-width)<=1 && Math.abs(2*top+crop[1]-height)<=1;
            }
        }
        assert !PhotoWork.belongs(true,0,34);
        assert !PhotoWork.belongs(true,35,34);
        assert PhotoWork.belongs(true,35,35);
        assert PhotoWork.belongs(false,0,35);
        assert PhotoWork.matches(2,2,7,7,35,35L);
        assert !PhotoWork.matches(2,1,7,7,35,35L);
        assert !PhotoWork.matches(2,2,7,8,35,35L);
        assert !PhotoWork.matches(2,2,7,7,34,35L);
        assert !PhotoWork.matches(2,2,7,7,34,null);
        assert PhotoWork.exposure(100,0,1,1)==200 && PhotoWork.exposure(100,0,-1,1)==50;
        assert PhotoWork.exposure(200,1,1,1)==200 && PhotoWork.exposure(200,1,0,1)==100;
        assert PhotoWork.exposure(1,1,-1,1)==1;
        assert PhotoWork.maxBytes(128L<<20)==(16<<20);
        assert PhotoWork.maxBytes(1024L<<20)==(48<<20);
        CountDownLatch wait=new CountDownLatch(1),done=new CountDownLatch(2);
        assert PhotoWork.reserve();
        PhotoWork.submit(()->{try{wait.await();}catch(InterruptedException e){throw new AssertionError(e);}done.countDown();});
        assert PhotoWork.reserve();
        PhotoWork.submit(done::countDown);
        assert !PhotoWork.reserve() && done.getCount()==2;
        wait.countDown(); assert done.await(2,TimeUnit.SECONDS);
        assert PhotoWork.reserve();PhotoWork.cancel();
        System.out.println("PASS crop center 4:3/square/wide/portrait, exposure deltas, metadata identity, admission and drain");
    }
}
