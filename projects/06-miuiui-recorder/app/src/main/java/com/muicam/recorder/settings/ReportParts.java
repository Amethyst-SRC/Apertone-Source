package com.miuicam.recorder.settings;

import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONException;
import org.json.JSONObject;

/** Split a detached snapshot. Never mix events from separate exports. */
final class ReportParts {
    static void write(JSONObject all, ZipOutputStream zip) throws IOException, JSONException {
        JSONObject report=all.getJSONObject("report");
        if(report.optString("id","").isEmpty())throw new IOException("Missing report id");
        JSONObject audio=all.getJSONObject("audio");
        for(String key:new String[]{"usbHost","captureSessions","diagnosticRuns","monitor","recordingTakes","report"}){
            JSONObject part=all;
            if(!key.equals("report")){
                Object value=(key.equals("usbHost")?all:audio).remove(key);
                if(value==null)throw new IOException("Incomplete diagnostic snapshot");
                part=new JSONObject().put("schema",all.get("schema")).put("report",report).put(key,value);
            }
            zip.putNextEntry(new ZipEntry(key+".json"));
            zip.write(part.toString().getBytes("UTF-8"));
            zip.closeEntry();
        }
    }
}
