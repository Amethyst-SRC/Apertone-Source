package com.miuicam.recorder.ui;

public final class TopBarGeometryChecks {
    public static void main(String[] args) {
        int cases=0;
        int[][] screens={{207,132,165},{212,135,184},{198,126,178},{181,115,144}};
        for(int[] s:screens){
            int header=s[0],touch=s[1];
            assert TopBarGeometry.band(s[2],header,touch)==s[2];
            for(int preview=-150;preview<750;preview++){
                int band=TopBarGeometry.band(preview,header,touch);
                assert band>=touch && band<=header;
                if(preview>=touch)assert band<=preview;
                for(int h:new int[]{touch,Math.min(band,touch*5/4),touch*11/12}){
                    int margin=TopBarGeometry.margin(band,h);
                    assert margin>=0 && margin+h<=band;
                    assert Math.abs(band-h-2*margin)<=1;
                    cases++;
                }
            }
        }
        // Available window after cutout and system bars. Includes portrait,
        // wide tablet, short foldable and multi-window sizes, in dp.
        for(int width:new int[]{280,320,360,393,411,480,560,600,720,800,1024,1280,1440}){
            for(int height:new int[]{390,512,600,720,800,960,1280,1600}){
                int header=Math.min(75,Math.round(height*.14f));
                int content=Math.min(width,(height-header-Math.min(86,height/6))*3/4);
                int side=TopBarGeometry.sideInset(content,560);
                int panel=content-2*side;
                assert side>=0 && panel<=561 && panel>=3*48;
                for(float aspect:new float[]{1,4f/3,16f/9,2.21f}){
                    int top=Math.max(0,(height-Math.round(content*aspect))/2);
                    int band=TopBarGeometry.band(top,header,48);
                    assert band>=48 && band<=75;
                    if(top>=48)assert band<=top;
                    for(int text:new int[]{10,14,20,27}){
                        int group=19+5+text;
                        int pad=TopBarGeometry.margin(68,group);
                        assert pad>=0 && Math.abs(68-group-2*pad)<=1;
                        cases++;
                    }
                }
            }
        }
        System.out.println("PASS "+cases+" top bar placements");
    }
}
