package com.miuicam.recorder.engine;

public final class PhotoLimitsChecks {
    public static void main(String[] args) {
        long heap=256L<<20;
        assert PhotoLimits.candidate(6016,4512,heap);
        assert PhotoLimits.candidate(4624,3472,heap);
        assert PhotoLimits.candidate(4096,3072,heap);
        assert PhotoLimits.candidate(1440,1080,heap);
        assert PhotoLimits.candidate(2592,1940,heap);
        assert !PhotoLimits.candidate(6016,4512,heap/2);
        assert !PhotoLimits.candidate(4096,2160,heap);
        assert !PhotoLimits.candidate(6000,6000,heap);
        assert !PhotoLimits.candidate(0,0,heap);
        assert !PhotoLimits.candidate(320,240,heap);
        assert !PhotoLimits.candidate(12000,9000,heap);
        assert !PhotoLimits.candidate(Integer.MAX_VALUE,Integer.MAX_VALUE,heap);
        java.util.List<Integer> sizes=java.util.Arrays.asList(1,12,27);
        assert PhotoLimits.preferred(sizes,null)==27;
        assert PhotoLimits.preferred(sizes,12)==12;
        assert PhotoLimits.preferred(sizes,50)==27;
        assert PhotoLimits.preferred(sizes.subList(0,2),27)==12;
        assert PhotoLimits.preferred(java.util.Collections.emptyList(),null)==null;
        assert PhotoLimits.compareArea(4624,3472,4608,3456)>0;
        assert PhotoLimits.compareArea(4032,3000,4016,3024)<0;
        assert PhotoLimits.compareArea(6016,4512,6016,4512)==0;
        System.out.println("PASS 20 JPEG policy assertions");
    }
}
