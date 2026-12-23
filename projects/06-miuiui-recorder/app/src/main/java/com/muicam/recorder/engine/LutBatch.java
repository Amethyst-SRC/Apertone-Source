package com.miuicam.recorder.engine;

import java.io.*;
import java.util.*;
import com.miuicam.recorder.engine.LutLibrary.Item;

/** Serial, per-record commits. Neither picker references nor full cubes enter the result. */
public final class LutBatch {
    private LutBatch(){}
    public interface Source<T> {
        String name(T source) throws IOException;
        CubeLut read(T source) throws IOException;
        byte[] card(CubeLut cube) throws IOException;
        boolean stopped();
        void progress(int current,int total,String name);
    }
    public static final class Report {
        public final List<Item> completed=new ArrayList<>();
        public final List<String> details=new ArrayList<>();
        public int failed,duplicates,remaining;
        public boolean full;
        private void note(String name,String reason){
            // Bound the display cost for an unusually large selection.
            if(details.size()<100)details.add(name+" · "+reason);
        }
    }
    private static String fit(String name,int length){
        if(name.length()<=length)return name;
        int end=Character.isHighSurrogate(name.charAt(length-1))?length-1:length;
        return name.substring(0,end).trim();
    }
    private static String nextName(String base,Set<String> used){
        String name=fit(base,64);
        for(int index=2;used.contains(name);index++){
            String suffix=" ("+index+")";
            name=fit(base,64-suffix.length())+suffix;
        }
        return name;
    }
    public static <T> Report add(LutLibrary library,List<T> sources,Source<T> reader,int textureLimit) throws IOException {
        Report report=new Report();
        Set<String> names=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Map<String,String> versions=new HashMap<>();
        List<Item> items=library.list();
        for(Item item:items){names.add(item.name);versions.put(item.version,item.name);}
        int total=sources.size();
        for(int i=0;i<total;i++){
            if(reader.stopped())break;
            if(items.size()+report.completed.size()>=LutLibrary.MAX_CARDS){report.full=true;break;}
            String label="文件 "+(i+1);
            try {
                String name=reader.name(sources.get(i));
                if(name!=null)label=fit(name.replaceAll("\\p{Cntrl}"," ").trim(),120);
                if(name==null||!name.toLowerCase(Locale.ROOT).endsWith(".cube"))throw new IOException("仅支持 .cube 文件");
                String base=name.substring(0,name.length()-5).replaceAll("\\p{Cntrl}"," ").trim();
                if(base.isEmpty())base="LUT";
                reader.progress(i+1,total,label);
                CubeLut cube=reader.read(sources.get(i));
                if(reader.stopped())break;
                if(!cube.fits(textureLimit))throw new IOException("设备不支持 "+cube.size+"³");
                String duplicate=versions.get(cube.version);
                if(duplicate!=null){
                    report.duplicates++;report.note(label,"与「"+duplicate+"」重复");continue;
                }
                String actual=nextName(base,names);
                byte[] card=reader.card(cube);
                if(reader.stopped())break;
                LutLibrary.Pending pending=library.stage(actual,cube,card);
                boolean committed=false;
                try{
                    if(reader.stopped())break;
                    pending.commit();committed=true;
                }finally{if(!committed)pending.abort();}
                report.completed.add(pending.item);
                names.add(actual);versions.put(cube.version,actual);
                if(!actual.equals(base))report.note(label,"已命名为「"+actual+"」");
            }catch(IOException|RuntimeException e){
                if(reader.stopped())break;
                report.failed++;
                String message=e instanceof IOException?e.getMessage():null;
                report.note(label,message==null?"无法读取或保存":fit(message,96));
            }catch(OutOfMemoryError e){
                report.failed++;report.note(label,"内存不足，已停止");break;
            }
        }
        report.remaining=total-report.completed.size()-report.duplicates-report.failed;
        return report;
    }
    public static Report remove(LutLibrary library,List<Item> selection){
        Report report=new Report();
        Set<String> seen=new HashSet<>();
        for(Item t:selection){
            if(!seen.add(t.id))continue;
            try {
                Runnable cleanup=library.remove(t);
                report.completed.add(t);
                cleanup.run();
            }catch(IOException e){
                report.failed++;report.note(t.name,"移除失败，已保留");
            }
        }
        return report;
    }
}
