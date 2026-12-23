package com.miuicam.recorder.engine;

import java.util.Map;

public final class HistoryChecks {
    public static void main(String[] args){
        for(int cap:new int[]{8,12,16,32,40,64,96,180}) {
            for(boolean rolling:new boolean[]{true,false}){
                HistoryCounter counter=new HistoryCounter();
                for(int i=0;i<1000;i++)counter.record(10+i,rolling&&i>=cap,!rolling&&i>=cap,i%10==0);
                Map<String,Long> m=counter.snapshot();
                assert m.get("writes")==1000 && m.get("late")==100;
                assert m.get("evicted")== (rolling?1000-cap:0);
                assert m.get("truncated")== (rolling?0:1000-cap);
                assert m.get("firstElapsedNs")==10 && m.get("lastElapsedNs")==1009;
            }
        }
        System.out.println("PASS 8 limits x 2 retention policies x 1000 observations");
    }
}
