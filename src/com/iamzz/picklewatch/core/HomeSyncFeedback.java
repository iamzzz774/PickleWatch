package com.iamzz.picklewatch.core;

import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.RoundGeometry.Box;

/** Presentation only: no IO, fake completion, percentage or new hit targets. */
public final class HomeSyncFeedback {
    public static final double THRESHOLD_DP = 48;
    public static final long REBOUND_MS = 220;
    public static boolean ready(double distance) { return distance + 1e-6 >= THRESHOLD_DP; }
    public static double fraction(double distance) { return Math.max(0,Math.min(1,distance/THRESHOLD_DP)); }
    public static double rebound(double distance, long elapsed) {
        double remaining = 1-Math.max(0,Math.min(1,elapsed/(double)REBOUND_MS));
        return Math.min(THRESHOLD_DP,Math.max(0,distance))*remaining*remaining;
    }
    public static String label(double distance, boolean syncing) {
        return syncing ? "同步中" : ready(distance) ? "松手同步" : "下拉同步";
    }
    public static double angle(long millis) { return ((millis%1000+1000)%1000)*.36-90; }
    /** Paint inside existing title/GO bounds: never translate a hit target. */
    public static boolean draw(Frame frame, Surface surface, double distance, boolean syncing, long millis) {
        if (!syncing && distance<=0) return false;
        PlacedCell title=null, go=null;
        for (PlacedCell c:frame.cells) {
            if (c.key.equals("home title#0")) title=c;
            if (c.cell.id.equals("go")) go=c;
        }
        if (title==null && go==null) return false;
        if (title!=null) {
            String text=label(distance,syncing);
            Bounds b=surface.measure(text,14,true);
            if (b.width()<=title.box.width()-4 && b.height()<=title.box.height()-2) {
                surface.rectangle(title.box,0xff000000,0);
                double x=(title.box.left+title.box.right-b.left-b.right)/2;
                double y=(title.box.top+title.box.bottom-b.top-b.bottom)/2;
                surface.text(text,x,y,14,true,RoundScreen.WHITE);
            }
        }
        if (go!=null) {
            // Four-dp stroke plus clearance stays entirely within the oval.
            double cx=(go.box.left+go.box.right)/2, cy=(go.box.top+go.box.bottom)/2;
            double radius=Math.min(go.box.width(),go.box.height())/2-5;
            surface.arc(cx,cy,radius,-90,360,0xff89952c);
            surface.arc(cx,cy,radius,syncing?angle(millis):-90,
                    syncing?100:360*fraction(distance),0xff000000);
        }
        return true;
    }
    private HomeSyncFeedback() { }
}
