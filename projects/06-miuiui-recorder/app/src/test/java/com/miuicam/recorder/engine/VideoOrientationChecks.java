package com.miuicam.recorder.engine;

public final class VideoOrientationChecks {
    private static int checks;

    private static void expect(int expected, int actual, String label) {
        checks++;
        if (expected != actual) throw new AssertionError(label + ": " + actual);
    }

    private static void pose(VideoOrientation orientation, float x, float y, float z, long millis) {
        orientation.update(x, y, z, millis * 1_000_000L);
    }

    public static void main(String[] args) {
        VideoOrientation phone = new VideoOrientation(false);
        pose(phone, 0, 1, 0, 0);
        pose(phone, 0, 0, 1, 180);
        pose(phone, .7f, .7f, 0, 250);
        expect(-1, phone.lastLandscape(), "portrait, flat and diagonal are ignored");
        pose(phone, 1, 0, 0, 300);
        pose(phone, 1, 0, 0, 449);
        expect(-1, phone.lastLandscape(), "brief landscape candidate");
        pose(phone, 1, 0, 0, 450);
        int lockedAtStart = phone.lastLandscape();
        expect(270, lockedAtStart, "stable landscape");
        expect(90, VideoOrientation.controlsRotation(phone.pose(), 0), "first preview rotation");
        pose(phone, 0, 1, 0, 520);
        pose(phone, 0, 0, 1, 620);
        expect(270, phone.lastLandscape(), "preserve landscape through ambiguous poses");
        pose(phone, -1, 0, 0, 680);
        pose(phone, -1, 0, 0, 1020);
        expect(270, phone.lastLandscape(), "interrupted candidate must stabilize again");
        pose(phone, -1, 0, 0, 1170);
        expect(90, phone.lastLandscape(), "opposite landscape cascades to next take");
        expect(270, VideoOrientation.controlsRotation(phone.pose(), 0), "reverse preview rotation");
        expect(90, VideoOrientation.controlsRotation(lockedAtStart, 0), "recording controls stay locked");
        expect(0, VideoOrientation.controlsRotation(phone.pose(), 270), "display already rotated");
        phone.clearCandidate();
        expect(90, phone.lastLandscape(), "stopping the listener keeps the confirmed direction");
        expect(0, VideoOrientation.recorderHint(lockedAtStart, 90, false, 90), "rear take stays locked");
        expect(180, VideoOrientation.recorderHint(phone.lastLandscape(), 90, false, 90), "next rear take");
        expect(0, VideoOrientation.recorderHint(lockedAtStart, 270, true, 270), "front take stays locked");
        expect(180, VideoOrientation.recorderHint(phone.lastLandscape(), 270, true, 270), "next front take");
        expect(90, VideoOrientation.recorderHint(-1, 90, false, 90), "fallback before landscape");
        pose(phone, 0, 1, 0, 1220);
        pose(phone, 0, 1, 0, 1370);
        expect(0, VideoOrientation.controlsRotation(phone.pose(), 0), "portrait preview restores rotation");
        pose(phone, 0, -1, 0, 1380);
        pose(phone, 0, -1, 0, 1530);
        expect(180, VideoOrientation.controlsRotation(phone.pose(), 0), "live EV follows upside-down portrait");
        expect(90, VideoOrientation.controlsRotation(lockedAtStart, 0), "live EV does not change the take pose");
        expect(90, phone.lastLandscape(), "portrait pose keeps the most recent video direction");
        expect(0, VideoOrientation.controlsRotation(-1, 0), "preview fallback before a pose");

        // Simulate four shutter presses without rotating the portrait-locked display.
        VideoOrientation stills = new VideoOrientation(false);
        expect(90, VideoOrientation.recorderHint(stills.pose(),90,false,90), "unknown still uses display");
        int[] back={0,90,180,270}, front={0,270,180,90};
        float[][] axes={{1,0},{0,1},{-1,0},{0,-1}};
        for(int i=0;i<axes.length;i++){
            pose(stills,axes[i][0],axes[i][1],0,500L*i);
            pose(stills,axes[i][0],axes[i][1],0,500L*i+160);
            int atShutter=stills.pose();
            pose(stills,0,0,1,500L*i+180);
            expect(back[i],VideoOrientation.recorderHint(atShutter,90,false,90),"rear JPEG "+i);
            expect(front[i],VideoOrientation.recorderHint(atShutter,270,true,270),"front JPEG "+i);
            expect(atShutter,stills.pose(),"flat does not override last stable pose");
        }
        expect(90,stills.lastLandscape(),"stills do not discard last video landscape");
        VideoOrientation tablet = new VideoOrientation(true);
        pose(tablet, 1, 0, 0, 0);
        pose(tablet, 0, 1, 0, 60);
        pose(tablet, 0, 1, 0, 210);
        expect(0, tablet.lastLandscape(), "natural landscape display");
        pose(tablet, 0, -1, 0, 270);
        pose(tablet, 0, -1, 0, 420);
        expect(180, tablet.lastLandscape(), "reverse natural landscape display");
        System.out.println("PASS " + checks + " video orientation assertions");
    }
}
