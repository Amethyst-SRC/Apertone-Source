package com.nbrecorder.audio;

import java.util.Collections;
import java.util.List;
import com.nbrecorder.audio.UacDescriptors.Mode;

/** Stable order retains descriptor order for equivalent candidates. */
public final class UsbSelection {
    public static void order(List<Mode> modes) {
        Collections.sort(modes, (a,b) -> Integer.compare(a.channels==2?0:a.channels, b.channels==2?0:b.channels));
    }

    public static int rate(Mode mode, int requested, int readOnlyCurrent) {
        if (readOnlyCurrent != 0) {
            if (requested != 0 && requested != readOnlyCurrent) return 0;
            return mode.accepts(readOnlyCurrent) ? readOnlyCurrent : 0;
        }
        if (requested != 0) return mode.accepts(requested) ? requested : 0;
        for (int hz : new int[]{48000,44100,96000,32000,24000,16000,8000,192000})
            if (mode.accepts(hz)) return hz;
        for (int hz : mode.selectableRates()) if (hz>=8000 && hz<=192000) return hz;
        return 0;
    }

    static boolean restore(boolean diagnostic, boolean changed, boolean same, boolean permitted, int original, Mode mode) {
        return diagnostic && changed && same && permitted && original >= 8000 && original <= 192000
                && mode.accepts(original);
    }
}
