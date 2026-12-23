package com.miuicam.recorder.engine;

import java.util.LinkedHashMap;
import java.util.Map;

/** Caller holds the journal lock. Times refer to observation, including rejected writes. */
final class HistoryCounter {
    private long writes, evicted, truncated, late, first, last;
    void record(long ns, boolean droppedOld, boolean rejected, boolean delayed) {
        if (writes++ == 0) first = ns;
        last = ns;
        if (droppedOld) evicted++;
        if (rejected) truncated++;
        if (delayed) late++;
    }
    Map<String,Long> snapshot() {
        Map<String,Long> out = new LinkedHashMap<>();
        out.put("writes",writes);
        out.put("evicted",evicted);
        out.put("truncated",truncated);
        out.put("late",late);
        out.put("firstElapsedNs",first);
        out.put("lastElapsedNs",last);
        return out;
    }
}
