package com.miuicam.recorder.engine;

/** Android port availability is never proof of capture, output routing or a USB Host detach. */
public final class AudioRoutePolicy {
    private AudioRoutePolicy(){}
    public static boolean communicationOutput(int type){return type==7;} // SCO only. BLE media stays media.
    public static String output(boolean playing,int preferred,int actual,int count){
        if(!playing)return "INACTIVE";
        if(count==0)return "UNKNOWN";
        return count==1&&actual==preferred?"VERIFIED":"ROUTE_MISMATCH";
    }
    public static String input(int type){
        switch(type){
            case 15:return "内置麦克风";
            case 11:case 12:case 22:return "系统 USB 输入";
            case 7:case 26:return "蓝牙麦克风";
            default:return type<0?"未知输入":"系统录音";
        }
    }
}
