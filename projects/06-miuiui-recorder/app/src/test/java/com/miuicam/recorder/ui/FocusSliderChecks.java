package com.miuicam.recorder.ui;

/** Exercises the same geometry used by the overlay and its touch handler. */
public final class FocusSliderChecks {
    private static int checks;

    private static void check(boolean condition, String message) {
        ++checks;
        if (!condition) throw new AssertionError(message);
    }

    private static boolean near(float a, float b) { return Math.abs(a-b) < .01f; }

    public static void main(String[] args) {
        FocusSlider slider = new FocusSlider(1);
        slider.layout(180, 350, 360, 40, 660, 56, 0);
        int[][] expected = {{240,350,0,-1}, {180,410,1,0}, {120,350,0,1}, {180,290,-1,0}};
        for (int i=0; i<4; ++i) {
            int[] pos = expected[i];
            slider.begin(i*90);
            slider.update(1);
            check(near(slider.x,pos[0]) && near(slider.y,pos[1]), "wrong side " + i);
            check(near(slider.upward(pos[2]*30,pos[3]*30),30), "positive EV " + i);
            check(near(slider.upward(-pos[2]*30,-pos[3]*30),-30), "negative EV " + i);
            check(near(slider.upward(-pos[3]*30,pos[2]*30),0), "across the track " + i);
            check(slider.hit(pos[0]+pos[2]*56,pos[1]+pos[3]*56), "end of track " + i);
            check(!slider.hit(180,350), "the track must not cover the center");
        }
        slider.begin(0);
        slider.update(.5f);
        check(near(slider.angle,315), "270 to 0 should travel 90 degrees");
        slider.begin(270);
        slider.update(.5f);
        check(near(slider.angle,292.5f), "interrupted turn must continue from the rendered angle");
        for (int x : new int[]{36, 180, 324}) for (int y : new int[]{96, 350, 604}) {
            slider.layout(x,y,360,40,660,56,0);
            for (int target : new int[]{90, 180, 270, 0, 180, 0}) {
                slider.begin(target);
                for (int step=0; step<=16; ++step) {
                    slider.update(step/16f);
                    double r = Math.toRadians(slider.angle);
                    double dx = slider.half * Math.abs(Math.sin(r)), dy = slider.half * Math.abs(Math.cos(r));
                    check(slider.x - dx >= 11.99 && slider.x + dx <= 348.01, "horizontal clip");
                    check(slider.y - dy >= 51.99 && slider.y + dy <= 648.01, "vertical clip");
                }
                check(Math.hypot(slider.x-x,slider.y-y) >= 59.99, "stationary track overlaps the frame");
                check(near(slider.opacity,1) && near(slider.angle,target), "did not settle");
            }
        }
        System.out.println("PASS " + checks + " EV geometry and gesture assertions");
    }
}
