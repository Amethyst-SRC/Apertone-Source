package com.miuicam.recorder.engine;

public final class CaptureChecks {
    public static void main(String[] args) throws Exception {
        for (long sec : new long[]{0,8,15,30}) {
            long deadline = CapturePolicy.deadline(sec*1000000000L,33000000L,500000000L);
            assert deadline>sec*1000+1900 && deadline<=120000;
        }
        assert CapturePolicy.deadline(Long.MAX_VALUE,null,0)==120000;
        for (int i=0;i<8;i++) assert CapturePolicy.directAllowed(
                (i&1)==0?null:"pro/1.png",(i&2)!=0,(i&4)!=0)==(i==0);
        assert CapturePolicy.busy(true,true,false)!=null && CapturePolicy.busy(false,true,false)==null;
        CapturePolicy.MediaClock clock = new CapturePolicy.MediaClock();
        clock.start(1000); clock.pause(true,4000);
        assert clock.elapsed(9000)==3000;
        clock.pause(false,9000); assert clock.elapsed(11000)==5000;
        clock.pause(true,11000); clock.start(13000); clock.pause(true,14000);
        assert clock.elapsed(17000)==1000;
        for(int at : new int[]{2400,4799,4800,7200,9599}) {
            AudioInputMeter meter=new AudioInputMeter();
            byte[] block=new byte[9600*4];
            block[at*4]=(byte)255;
            block[at*4+1]=127;
            meter.accept(block,block.length);
            for(int i=0;i<300 && meter.snapshot()==null;i++)Thread.sleep(10);
            var reading=meter.snapshot();
            assert reading!=null && reading.clipped && Math.abs(reading.truePeakDb)<.001;
            System.out.println(at+" frames "+reading.truePeakDb+" dBTP");
        }
        System.out.println("PASS deadline/direct pipeline/finish gate, 3+pause5+2=5 and reset, true peaks");
    }
}
