package com.miuicam.recorder.engine;

import java.io.*;
import java.util.*;

/** Each visible directory is one committed record. No writes to the SAF document. */
public final class LutLibrary {
    public static final int MAX_CARDS=64;
    private static final String ID="[0-9a-f]{32}";
    private final File root;
    public LutLibrary(File privateFiles) { root=new File(privateFiles,"pro-luts"); }

    public static final class Item {
        public final String id,name,version;
        public final long time;
        public final int size;
        private Item(String key,String text,String digest,long added,int edge) {
            id=key;name=text;version=digest;time=added;size=edge;
        }
    }

    public static String clean(String text) throws IOException {
        String name=text.trim();
        if(name.isEmpty() || name.length()>64 || name.matches("(?s).*\\p{Cntrl}.*"))
            throw new IOException("请输入 1–64 个字符的名称，不含控制符");
        return name;
    }

    private File folder(Item item){return new File(root,item.id);}
    public File card(Item item){return new File(folder(item),"card.png");}
    public CubeLut load(Item item) throws IOException {
        return CubeLut.read(new File(folder(item),"data"),item.size,item.version);
    }
    private static int revision(File dir) throws IOException {
        String[] names=dir.list();
        if(names==null)throw new IOException("无法读取索引");
        int latest=0;
        for(String name:names)if(name.matches("index-[0-9]{1,9}"))
            latest=Math.max(latest,Integer.parseInt(name.substring(6)));
        return latest;
    }
    private static File indexFile(File dir,int rev){
        return new File(dir,rev==0?"index":"index-"+rev);
    }
    public List<Item> list() throws IOException {
        if(!root.isDirectory() && !root.mkdirs() && !root.isDirectory())throw new IOException("无法创建私有 LUT 库");
        File[] files=root.listFiles();
        if(files==null)throw new IOException("无法读取私有 LUT 库");
        List<Item> result=new ArrayList<>();
        for(File dir:files) {
            String id=dir.getName();
            if(!id.matches(ID)) continue;
            try(DataInputStream in=new DataInputStream(new FileInputStream(indexFile(dir,revision(dir))))){
                Item item=new Item(id,clean(in.readUTF()),in.readUTF(),in.readLong(),in.readInt());
                if(!item.version.matches("[0-9a-f]{64}") || !CubeLut.supported(item.size))
                    throw new IOException("LUT 索引损坏");
                result.add(item);
            }
        }
        Collections.sort(result,(a,b)->Long.compare(b.time,a.time));
        return result;
    }

    private static void index(File file,Item item) throws IOException {
        try(FileOutputStream stream=new FileOutputStream(file);DataOutputStream out=new DataOutputStream(stream)){
            out.writeUTF(item.name);out.writeUTF(item.version);out.writeLong(item.time);out.writeInt(item.size);
            out.flush();stream.getFD().sync();
        }
    }
    private static void save(File file,byte[] bytes,CubeLut cube) throws IOException {
        try(FileOutputStream out=new FileOutputStream(file)){
            if(cube!=null)cube.write(out);else out.write(bytes);
            out.getFD().sync();
        }
    }
    private static void discard(File dir) {
        File[] old=dir.listFiles((folder,name)->name.matches("index-[0-9]{1,9}"));
        if(old!=null)for(File index:old)if(!index.delete())return;
        for(String name:new String[]{"index","data","card.png","new-index"}) {
            File file=new File(dir,name);
            if(file.exists() && !file.delete())return;
        }
        if(dir.exists() && !dir.delete())return;
    }

    public final class Pending {
        public final Item item;
        private final File temp;
        Pending(Item record){item=record;temp=new File(root,".pending-"+item.id);}
        public void abort(){discard(temp);}
        public void commit() throws IOException {
            if(folder(item).exists() || !temp.renameTo(folder(item)))throw new IOException("无法提交新表");
        }
    }

    public Pending stage(String label,CubeLut cube,byte[] png) throws IOException {
        String name=clean(label);
        List<Item> items=list();
        if(items.size()>=MAX_CARDS)throw new IOException("已达 64 张，请先移除不需要的表");
        for(Item item:items){
            if(item.name.equalsIgnoreCase(name))throw new IOException("名称已使用，请换个名称");
            if(item.version.equals(cube.version))throw new IOException("相同内容已导入为「"+item.name+"」");
        }
        long time=System.currentTimeMillis();
        if(!items.isEmpty())time=Math.max(time,items.get(0).time+1);
        Pending p=new Pending(new Item(UUID.randomUUID().toString().replace("-",""),name,cube.version,time,cube.size));
        if(!p.temp.mkdir())throw new IOException("无法创建临时目录");
        try {
            if(png==null || png.length==0)throw new IOException("无法生成缩略图");
            save(new File(p.temp,"card.png"),png,null);
            save(new File(p.temp,"data"),null,cube);
            index(new File(p.temp,"index"),p.item);
            return p;
        } catch(IOException|RuntimeException|OutOfMemoryError e){p.abort();throw e;}
    }

    public Item rename(Item old,String text) throws IOException {
        String name=clean(text);
        for(Item item:list())if(!item.id.equals(old.id) && item.name.equalsIgnoreCase(name))
            throw new IOException("名称已使用，请换个名称");
        Item updated=new Item(old.id,name,old.version,old.time,old.size);
        File dir=folder(old),tmp=new File(dir,"new-index");
        try {
            int rev=revision(dir);
            index(tmp,updated);
            // A crash on either side of the commit always leaves a readable index.
            if(rev>=999999999 || !tmp.renameTo(indexFile(dir,rev+1)))throw new IOException("重命名失败");
            if(!indexFile(dir,rev).delete())System.err.println("Old LUT index retained");
            return updated;
        } finally {if(tmp.exists() && !tmp.delete())System.err.println("Temporary LUT index retained");}
    }
    public Runnable remove(Item item) throws IOException {
        File removed=new File(root,".removed-"+item.id);
        if(!folder(item).renameTo(removed))throw new IOException("移除失败，已保留原表");
        return ()->discard(removed);
    }
}
