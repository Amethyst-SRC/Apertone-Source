package com.miuicam.recorder.settings;

public final class FxMotionChecks {
    public static void main(String[] args){
        if(!FxMotionChecks.class.desiredAssertionStatus())throw new AssertionError();
        for(int hz:new int[]{60,90,120,144,165}){
            FxMotion m=new FxMotion(96);
            m.update(-35,0,true);m.update(-5,100,true);
            float previous=-35;
            for(int i=1;i<=hz;i++){
                long t=100+Math.round(i*1000f/hz);
                float next=m.at(t);
                assert next>=previous&&next<=-5;
                previous=next;
            }
            assert previous==-5;
            m.update(-24,1100,true);
            float before=m.at(1136);
            m.update(-2,1136,true);
            assert before==m.at(1136);
            m.update(0,1160,false);assert m.at(1160)==0;
        }
        for(int i=0;i<750;i++)assert FxMotion.historyShift(i,i+4500,750,16)==6;
        assert FxMotion.historyShift(14000,0,750,16)==0;
        assert FxMotion.historyShift(0,17000,750,16)==0;
        assert FxMotion.historyShift(0,750,0,16)==0;
        System.out.println("PASS 60/90/120/144/165 Hz display-time interpolation, retarget, reset, 750 history offsets and guard bounds");
    }
}

