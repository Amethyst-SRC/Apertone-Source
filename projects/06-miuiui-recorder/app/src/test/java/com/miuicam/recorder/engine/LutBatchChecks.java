package com.miuicam.recorder.engine;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class LutBatchChecks {
    static final class Source implements LutBatch.Source<Integer>{
        int current,cards,stop=999;
        boolean mix=true;
        public String name(Integer i){
            if(mix&&i==4)return "text.txt";
            if(mix&&i==8)return "A".repeat(63)+"😀.cube";
            return (i%2==0?"TEST":"test")+".CuBe";
        }
        public CubeLut read(Integer i)throws IOException{
            if(mix&&i==5)throw new SecurityException();
            if(mix&&i==6)throw new IOException("test");
            if(mix&&i==3)i=1;
            String body="LUT_3D_SIZE 17\n"+((i/255d)+" 0.5 1\n").repeat(4913);
            return CubeLut.parse(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
        }
        public byte[] card(CubeLut cube)throws IOException{
            cards++;
            if(mix&&current==7)throw new IOException("test preview");
            return new byte[]{1,2,3};
        }
        public boolean stopped(){return current>=stop;}
        public void progress(int i,int total,String file){current=i;}
    }
    public static void main(String[] args)throws Exception{
        if(!LutBatchChecks.class.desiredAssertionStatus())throw new AssertionError();
        LutLibrary lib=new LutLibrary(Files.createTempDirectory("batch-test").toFile());
        Source source=new Source();
        LutBatch.Report r=LutBatch.add(lib,Arrays.asList(1,2,3,4,5,6,7,8),source,4096);
        assert r.completed.size()==3&&r.duplicates==1&&r.failed==4&&r.remaining==0;
        assert r.completed.get(1).name.equals("TEST (2)")&&r.completed.get(2).name.length()==63;
        for(LutLibrary.Item t:r.completed)assert lib.load(t).version.equals(t.version);
        assert LutBatch.add(lib,Arrays.asList(1,2),source,4096).duplicates==2;
        assert LutBatch.add(lib,Arrays.asList(9),source,256).failed==1;
        source.mix=false;source.stop=2;source.current=0;
        LutBatch.Report stop=LutBatch.add(lib,Arrays.asList(9,10,11),source,4096);
        assert stop.completed.size()==1&&stop.remaining==2&&lib.list().size()==4;
        source.stop=999;
        List<Integer> more=new ArrayList<>();
        for(int i=10;i<80;i++)more.add(i);
        LutBatch.Report many=LutBatch.add(lib,more,source,4096);
        assert many.completed.size()==60&&many.remaining==10&&many.full;
        List<LutLibrary.Item> all=lib.list();
        assert all.size()==64;
        Set<String> names=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for(LutLibrary.Item t:all)assert names.add(t.name);
        assert LutBatch.remove(lib,Arrays.asList(all.get(1),all.get(1),all.get(3))).completed.size()==2;
        assert lib.list().size()==62;
        LutBatch.Report removed=LutBatch.remove(lib,all);
        assert removed.completed.size()==62&&removed.failed==2&&lib.list().isEmpty();
        System.out.println("PASS 64 entries, distinct names, duplicate content, bad extension, I/O, provider, unsupported size, stop, subset and failures");
    }
}

