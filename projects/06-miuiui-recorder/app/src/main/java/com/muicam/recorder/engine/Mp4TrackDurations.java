package com.miuicam.recorder.engine;

import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Reads per-track durations straight out of an MP4's box tree.
 *
 * <h3>Why not MediaExtractor</h3>
 * On the files this engine writes, {@code MediaExtractor.getTrackFormat()} does
 * not reliably expose {@code KEY_DURATION} on the audio track: it reported
 * {@code audioTrackUs=0} while the very same file, parsed as boxes, has
 * {@code mdhd} duration 612046 / timescale 48000. Relying on a key that may be
 * absent makes the A/V check silently vacuous, which is worse than not having
 * the check.
 *
 * <p>So this walks {@code moov > trak > mdia > mdhd} + {@code hdlr} directly,
 * which is the same information {@code ffprobe -show_entries stream=duration}
 * reports, and it cannot come back "absent" for a file the platform just wrote.
 *
 * <p>Container-only: nothing is decoded, only a few hundred bytes are read from
 * the {@code moov} box.
 */
final class Mp4TrackDurations {

    private static final String TAG = "MCAM_MP4";

    private Mp4TrackDurations() {
    }

    /**
     * @return {@code [videoUs, audioUs]}; either entry is 0 when that track is
     *         absent, or null when the file could not be parsed
     */
    static long[] read(File file) {
        if (file == null || !file.isFile() || file.length() < 128) {
            return null;
        }
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long videoUs = 0;
            long audioUs = 0;

            for (long[] trak : findBoxes(raf, 0, raf.length(), "trak")) {
                long timescale = 0;
                long duration = 0;
                String handler = "?";

                for (long[] box : findBoxes(raf, trak[0], trak[1], "mdhd")) {
                    raf.seek(box[0]);
                    int version = raf.readUnsignedByte();
                    raf.skipBytes(3);
                    if (version == 1) {
                        raf.skipBytes(16);
                        timescale = raf.readInt() & 0xFFFFFFFFL;
                        duration = raf.readLong();
                    } else {
                        raf.skipBytes(8);
                        timescale = raf.readInt() & 0xFFFFFFFFL;
                        duration = raf.readInt() & 0xFFFFFFFFL;
                    }
                }
                for (long[] box : findBoxes(raf, trak[0], trak[1], "hdlr")) {
                    raf.seek(box[0]);
                    raf.skipBytes(8);
                    byte[] h = new byte[4];
                    raf.readFully(h);
                    handler = new String(h, "ISO-8859-1").trim();
                }

                if (timescale <= 0) {
                    continue;
                }
                long us = duration * 1_000_000L / timescale;
                Log.i(TAG, "trak handler=" + handler + " timescale=" + timescale
                        + " duration=" + duration + " -> " + us + "us");
                if ("vide".equals(handler)) {
                    videoUs = us;
                } else if ("soun".equals(handler)) {
                    audioUs = us;
                }
            }

            if (videoUs == 0 && audioUs == 0) {
                return null;
            }
            return new long[]{videoUs, audioUs};
        } catch (Exception e) {
            Log.w(TAG, "read failed for " + file.getName(), e);
            return null;
        }
    }

    /**
     * Find all boxes of a given type within [start, end).
     *
     * @return array of {payloadStart, payloadEnd} pairs
     */
    // Android MediaExtractor skips ipcm on some devices. Read the actual sample entry,
    // not the configured WAV values. Supports Recorder's sowt and ipcm tracks only.
    static String inspectPcm(File file,long[] durations,PcmFormat wanted){
        SessionStats.put("output.pcmEntry",null);
        try(RandomAccessFile f=new RandomAccessFile(file,"r")){
            for(long[] track:findBoxes(f,0,f.length(),"trak")){
                for(long[] box:findBoxes(f,track[0],track[1],"stsd")){
                    long p=box[0];
                    if(box[1]-p<44)continue;
                    f.seek(p+12);
                    int tag=f.readInt();
                    if(tag!=0x736f7774 && tag!=0x6970636d)continue;
                    f.seek(p+32);
                    int ch=f.readUnsignedShort(),bits=f.readUnsignedShort();
                    f.seek(p+40);int rate=f.readUnsignedShort();
                    for(long[] s:findBoxes(f,p+44,box[1],"srat"))if(s[1]-s[0]>=8){f.seek(s[0]+4);rate=f.readInt();}
                    boolean monotonic=false;
                    for(long[] table:findBoxes(f,track[0],track[1],"stts")){
                        f.seek(table[0]+4);
                        int n=f.readInt();
                        monotonic=n>0&&n<=4096&&n*8L<=table[1]-table[0]-8;
                        for(int i=0;i<n&&monotonic;i++)monotonic=f.readInt()!=0&&f.readInt()>0;
                    }
                    Long startUs=0L;
                    for(long[] edit:findBoxes(f,track[0],track[1],"elst")){
                        startUs=null;
                        if(edit[1]-edit[0]<20)continue;
                        f.seek(edit[0]);
                        if(f.readUnsignedByte()!=0)continue;
                        f.seek(edit[0]+8);long delay=f.readInt()&0xffffffffL;
                        if(f.readInt()!=-1)continue;
                        for(long[] mv:findBoxes(f,0,f.length(),"mvhd")){
                            f.seek(mv[0]);int version=f.readUnsignedByte();
                            f.seek(mv[0]+(version==1?20:12));long scale=f.readInt()&0xffffffffL;
                            if(scale>0)startUs=delay*1000000L/scale;
                        }
                    }
                    SessionStats.put("output.pcmEntry",AudioChecks.obj("codec",tag==0x736f7774?"sowt":"ipcm",
                            "channels",ch,"bits",bits,"rate",rate,"positiveSampleDeltas",monotonic,
                            "audioStartUs",startUs,"durationUs",durations==null?null:durations[1],
                            "audioMinusVideoDurationUs",durations==null?null:durations[1]-durations[0],
                            "matchesMuxInput",wanted==null?null:ch==wanted.channels&&bits==wanted.bits&&rate==wanted.rate));
                    return wanted==null?"UNKNOWN":ch==wanted.channels&&bits==wanted.bits&&rate==wanted.rate?"PASS":"FAIL";
                }
            }
        }catch(Exception e){SessionStats.event("PCM 轨道描述读取失败",e);}
        return "UNKNOWN";
    }

    /** Both Recorder writers emit one contiguous PCM chunk. Reject any other layout. */
    static String verifySamples(File mp4,File wav,PcmFormat format,long offsetUs,String take){
        String outcome="UNKNOWN";
        org.json.JSONObject result=AudioChecks.obj("takeId",take,"scope","head/middle/tail · up to 4096 frames each","offsetUs",offsetUs);
        try(RandomAccessFile f=new RandomAccessFile(mp4,"r");RandomAccessFile input=new RandomAccessFile(wav,"r")){
            long trim=offsetUs>=0?0:(format.bits==16&&format.rate<=65535?
                (-offsetUs*format.rate/1000000):Math.round(-offsetUs*(format.rate/1e6)));
            long expected=format.dataBytes(input)/format.frameBytes-trim;
            for(long[] track:findBoxes(f,0,f.length(),"trak")){
                java.util.List<long[]> ds=findBoxes(f,track[0],track[1],"stsd");
                if(ds.size()!=1)continue;
                f.seek(ds.get(0)[0]+12);int tag=f.readInt();
                if(tag!=0x736f7774&&tag!=0x6970636d)continue;
                long pos=one(f,track,"stsz");f.seek(pos+4);
                int stride=f.readInt();long frames=f.readInt()&0xffffffffL;
                f.seek(one(f,track,"stsc")+4);
                if(f.readInt()!=1||f.readInt()!=1||(f.readInt()&0xffffffffL)!=frames||f.readInt()!=1)
                    throw new IOException("unsupported sample-to-chunk table");
                boolean wide=!findBoxes(f,track[0],track[1],"co64").isEmpty();
                f.seek(one(f,track,wide?"co64":"stco")+4);
                if(f.readInt()!=1||stride!=format.frameBytes||frames!=expected||frames<=0)
                    { outcome="FAIL"; throw new IOException("PCM layout/length mismatch"); }
                long start=wide?f.readLong():f.readInt()&0xffffffffL;
                boolean valid=false;
                for(long[] m:findBoxes(f,0,f.length(),"mdat"))if(start>=m[0]&&start<=m[1]-frames*stride)valid=true;
                if(!valid)throw new IOException("PCM outside mdat");
                int count=(int)Math.min(frames,4096);
                byte[] in=new byte[count*stride],out=new byte[in.length];
                org.json.JSONArray windows=new org.json.JSONArray();
                boolean equal=true;long prior=-count;
                for(long frame:new long[]{0,(frames-count)/2,frames-count}){
                    if(frame-prior<count)continue;
                    prior=frame;
                    input.seek(44+(trim+frame)*stride);input.readFully(in);
                    f.seek(start+frame*stride);f.readFully(out);
                    ChannelStats a=new ChannelStats(),b=new ChannelStats();
                    a.add(in,in.length,format.channels,format.width,format.bits);b.add(out,out.length,format.channels,format.width,format.bits);
                    boolean match=java.util.Arrays.equals(in,out);equal&=match;
                    windows.put(AudioChecks.obj("wavFrame",trim+frame,"outputFrame",frame,"byteExact",match,
                        "muxInput",AudioChecks.stats(a),"mp4",AudioChecks.stats(b)));
                }
                result.put("windows",windows).put("byteExactInWindows",equal).put("frames",frames).put("pcmBytes",stride*frames)
                    .put("sampleEntry",wide&&tag==0x6970636d?"ipcm":tag==0x736f7774?"sowt":"ipcm");
                outcome=equal?"PASS":"FAIL";
                break;
            }
            if("UNKNOWN".equals(outcome))result.put("unavailable","no Recorder PCM entry");
        }catch(Exception ex){AudioJournal.put(result,"unavailable",ex.getClass().getSimpleName());}
        finally{
            AudioJournal.put(result,"status",outcome);
            AudioJournal.instance.output(take,"pcmVerification",result);
            SessionStats.put("output.pcmVerification",result);
        }
        return outcome;
    }
    private static long one(RandomAccessFile f,long[] track,String name)throws IOException{
        java.util.List<long[]> entries=findBoxes(f,track[0],track[1],name);
        if(entries.size()!=1)throw new IOException("missing sample table");
        return entries.get(0)[0];
    }
    private static java.util.List<long[]> findBoxes(RandomAccessFile raf, long start, long end,
                                                    String type) throws IOException {
        java.util.List<long[]> out = new java.util.ArrayList<>();
        byte[] want = type.getBytes("ISO-8859-1");
        long pos = start;
        while (pos + 8 <= end) {
            raf.seek(pos);
            long size = raf.readInt() & 0xFFFFFFFFL;
            byte[] btype = new byte[4];
            raf.readFully(btype);
            long headLen = 8;
            if (size == 1) {
                size = raf.readLong();
                headLen = 16;
            } else if (size == 0) {
                size = end - pos;
            }
            if (size < headLen || pos + size > end) {
                break;
            }
            boolean match = true;
            for (int i = 0; i < 4; i++) {
                if (btype[i] != want[i]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                out.add(new long[]{pos + headLen, pos + size});
            }
            // Recurse into container boxes so a trak's mdhd is reachable.
            String t = new String(btype, "ISO-8859-1");
            if ("moov".equals(t) || "trak".equals(t) || "mdia".equals(t)
                    || "minf".equals(t) || "stbl".equals(t) || "edts".equals(t)) {
                out.addAll(findBoxes(raf, pos + headLen, pos + size, type));
            }
            pos += size;
        }
        return out;
    }
}
