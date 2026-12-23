package com.miuicam.recorder.engine;

import android.os.Build;
import com.miuicam.recorder.BuildConfig;
import java.util.*;

/** Explicit device report from the user. Metadata only, never probe arbitrary numbers.
 * A supplemental logical entry must pass an explicit diagnostic before automatic use. */
final class EndpointHints {
    // m108: route 5 -> 2 caused a crash in the Qualcomm provider at stream setup.
    // Use the verified public parent for binding, keep custom logical devices automatic only.
    static boolean allowBind(Optics o){return o.direct;}
    // m115/m116: this supplemental independent endpoint passed isolated trials but
    // CameraService stalled on disconnect after a live recording. Keep it diagnostic.
    static boolean liveDirect(Optics o){
        return o!=null && !(reportedTele(o)&&Build.VERSION.SDK_INT==36 &&
                "OS3.0.4.0.WNBCNXM".equals(Build.VERSION.INCREMENTAL));
    }
    static boolean reportedTele(Optics o){
        return !o.direct&&!o.logical&&reported().contains(o.id)&&o.back&&o.base>1.3f;
    }
    // Both supplemental logical routes were verified with this topology on shennong.
    // m118: native 2.835x stayed on wide, 3x selected tele for 15 consecutive
    // frames on each logical route. Only seed the shortcut, never force a lens.
    static float measuredStop(Optics parent,Optics child){
        if(parent!=null&&testedLogical(parent)&&("8".equals(parent.id)||"5".equals(parent.id))
                &&parent.physical.containsAll(Arrays.asList("2","3","4"))
                &&"4".equals(child.id)&&Math.abs(child.base-2.835f)<.02f)return 3f;
        return child.base;
    }
    static int videoAdjustment(Optics o){
        // m111 repeatable live recording PTS gaps when crossing between lenses on this firmware.
        return testedLogical(o) && "5".equals(o.id)?-32:0;
    }
    static boolean testedLogical(Optics o){
        return Build.VERSION.SDK_INT==36 && "OS3.0.4.0.WNBCNXM".equals(Build.VERSION.INCREMENTAL) && reported().contains(o.id)&&o.logical&&o.physical.size()==3
            &&o.physical.equals(o.multi)&&CameraCatalog.override(o);
    }
    static List<String> reported(){
        if ("shennong".equals(Build.DEVICE) && "aux".equals(BuildConfig.FLAVOR))
            return Arrays.asList("5","8","4");
        return Collections.emptyList();
    }
}
