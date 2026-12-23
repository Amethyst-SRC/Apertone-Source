package com.miuicam.recorder.engine;

import java.util.*;
import org.json.*;

/** Last observed values only. Never stores raw exceptions, URIs, user text or media. */
public final class SessionStats {
    private static final LinkedHashMap<String,Object> values=new LinkedHashMap<>();
    private static final ArrayDeque<String> errors=new ArrayDeque<>();
    private static final HistoryCounter updates=new HistoryCounter(), messages=new HistoryCounter(), traces=new HistoryCounter();
    private static long now(){return android.os.SystemClock.elapsedRealtimeNanos();}
    public static synchronized void put(String key,Object value){
        boolean full=values.size()>=180&&!values.containsKey(key);
        updates.record(now(),full,false,false);
        if(full)values.remove(values.keySet().iterator().next());
        values.put(key,value==null?"未知":value);
    }
    private static final ArrayDeque<JSONObject> trace=new ArrayDeque<>();
    public static synchronized void trace(String type,Object... fields){
        try{
            JSONObject j=new JSONObject().put("elapsedMs",android.os.SystemClock.elapsedRealtime()).put("event",type);
            for(int i=0;i+1<fields.length;i+=2)j.put((String)fields[i],fields[i+1]==null?JSONObject.NULL:fields[i+1]);
            traces.record(now(),trace.size()>=96,false,"late".equals(type));
            if(trace.size()>=96)trace.removeFirst();
            trace.addLast(j);
        }catch(JSONException ignored){traces.record(now(),false,true,false);}
    }
    public static synchronized void event(String category,Throwable t){
        trace("event","reason",category,"error",t==null?null:t.getClass().getSimpleName());
        messages.record(now(),errors.size()>=40,false,false);
        if(errors.size()>=40)errors.removeFirst();
        errors.addLast(android.os.SystemClock.elapsedRealtime()+" ms · "+category+(t==null?"":" / "+t.getClass().getSimpleName()));
    }
    public static synchronized JSONObject snapshot()throws JSONException{
        JSONObject counts=new JSONObject().put("values",new JSONObject(updates.snapshot()))
                .put("trace",new JSONObject(traces.snapshot())).put("events",new JSONObject(messages.snapshot()))
                .put("scope","进程累计，values 包含同键更新。仅显式 late 事件计迟返。历史缺项不代表未发生。");
        return new JSONObject(values).put("history",counts).put("trace",new JSONArray(trace)).put("events",new JSONArray(errors));
    }
}