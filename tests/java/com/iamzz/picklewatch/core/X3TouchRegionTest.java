package com.iamzz.picklewatch.core;

import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.RoundGeometry.Box;
import com.iamzz.picklewatch.core.RoundInteraction.*;

/** Production layout, measured rectangles and actual point gestures (no UI mock). */
public final class X3TouchRegionTest {
    public static void runAll() {
        for(double size:new double[]{180,200,233,260,300})
        for(double font:new double[]{.8,1,1.15,1.3,2}) {
            RoundRasterSurface surface=new RoundRasterSurface(size,size,2,font);
            for(boolean busy:new boolean[]{false,true}) for(int pending:new int[]{0,3,Integer.MAX_VALUE}) {
                Scene scene=WatchRoundPages.home("23:59",true,pending,size,busy);
                Plan plan=RoundScreen.prepare(scene,size,size,surface);
                Frame first=plan.frame(surface,Double.NaN);
                if(size>=233 && font<=1) {
                    check(first.maxScroll==0 && first.concealed.isEmpty(),"home first viewport");
                    check(find(first,"go").box.height()>=72,"GO still primary target");
                    check(Math.abs((find(first,"settings").box.left+find(first,"settings").box.right)/2-size/2)<.001,"settings centered below GO");
                    disjoint(first);
                }
                java.util.Set<String> reached=new java.util.HashSet<String>();
                for(double offset:positions(plan)) {
                    Frame frame=plan.frame(surface,offset);
                    for(String id:new String[]{"go","settings"}) {
                        PlacedCell c=find(frame,id); if(c==null)continue;
                        reached.add(id);
                        check(c.box.width()>=48 && c.box.height()>=48,"home minimum target");
                        Result result=tap(frame,mid(c.box.left,c.box.right),mid(c.box.top,c.box.bottom));
                        boolean enabled=id.equals("settings") || !busy;
                        check(enabled ? result.kind==Kind.ACTION && result.id.equals(id) : result.kind==Kind.NONE,"home busy tap guard "+id);

                    }
                }
                check(reached.size()==2,"two original home actions reachable");
                check(scene.pullToSync==!busy,"only idle home opts into pull sync");
                check(scene.accessibilityStatus.contains(Integer.toString(pending)),"pending count accessible without button");
            }
            if(size>=233 && font==1) {
                for(boolean paused:new boolean[]{false,true}) {
                    WatchRoundPages.Live live=live(paused,"11");
                    Frame frame=RoundScreen.layout(WatchRoundPages.active(live),size,size,surface,Double.NaN);
                    check(frame.maxScroll==0 && frame.concealed.isEmpty() && frame.cells.size()==10,"all live data visible");
                    disjoint(frame);
                    for(String id:new String[]{"score:us","score:opponent"}) {
                        PlacedCell score=find(frame,id); Box b=score.box;
                        // Conservative legacy baseline: old template height 64,
                        // old maximum width 184 split by its real 4dp gap.
                        double oldWidth=(184-RoundScreen.GAP)/2;
                        check(b.width()>=86 && b.height()>=80,"actual score rectangle enlarged both axes");
                        check(score.touchBox.width()*score.touchBox.height()>oldWidth*64*1.25,"actual score touch region stays enlarged");
                        check(score.cell.texts.get(1).size==32,"not merely bigger typography");
                        double cx=mid(b.left,b.right),cy=mid(b.top,b.bottom);
                        for(double[] point:new double[][]{{b.left+.5,cy},{b.right-.5,cy},{cx,b.top+.5},{cx,b.bottom-.5},
                                {b.left+.5,b.top+.5},{b.right-.5,b.bottom-.5}}) {
                            Result action=tap(frame,point[0],point[1]);
                            check(action.kind==Kind.ACTION && action.id.equals(id),"edge/corner tap correct side");
                        }
                        RoundInteraction gesture=new RoundInteraction();
                        gesture.down(frame,cx,cy,1000);
                        Frame refreshed=RoundScreen.layout(WatchRoundPages.active(live(paused,"12")),size,size,surface,Double.NaN);
                        gesture.move(refreshed,cx,cy,4);
                        Result minus=gesture.tick(1500,500);
                        check(minus.kind==Kind.LONG && minus.id.equals(id),"same-scene score refresh retains press");
                        check(gesture.tick(1600,500).kind==Kind.NONE && gesture.up(refreshed,cx,cy).kind==Kind.NONE,"long decrement has no extra +1/repeat");
                    }
                    Box us=find(frame,"score:us").box,other=find(frame,"score:opponent").box;
                    for(double y:new double[]{us.top+.5,mid(us.top,us.bottom),us.bottom-.5})
                        check(tap(frame,mid(us.right,other.left),y).kind==Kind.NONE,"score gap never hits either side");
                    check(tap(frame,mid(us.left,us.right),us.top-1).kind==Kind.NONE,"timer gap not score");
                    check(tap(frame,mid(us.left,us.right),us.bottom+1).kind==Kind.ACTION,"middle body now belongs to expanded score side");
                    if(size==233)System.out.println("X3 score target "+us.width()+"x"+us.height()+"dp; conservative legacy "+((184-RoundScreen.GAP)/2)+"x64dp");
                }
            }
            surface.dispose();
        }
        System.out.println("X3TouchRegionTest PASS production home busy/pending/fallback + enlarged score edges/gaps/refresh/long release; 180-300dp, fonts .8-2");
    }
    private static WatchRoundPages.Live live(boolean paused,String score) {
        WatchRoundPages.Live d=new WatchRoundPages.Live(); d.clock="23:59";d.battery="76%";d.timer="00:18:42";d.heart="138 bpm";
        d.total="128";d.cadence="27.8";d.intensity="12.3";d.speed="58";d.scoreUs=score;d.scoreOpponent="9";d.paused=paused;
        d.hrRing=HeartRateZoneRing.create(138,1,1,true,paused?WorkoutStatusArcs.Phase.PAUSED:WorkoutStatusArcs.Phase.RECORDING);
        return d;
    }
    private static void disjoint(Frame frame) {
        for(int i=0;i<frame.cells.size();i++) {
            PlacedCell a=frame.cells.get(i);check(frame.circle.contains(a.box),"circle-safe target");
            for(int j=i+1;j<frame.cells.size();j++) {
                Box b=frame.cells.get(j).box;
                check(Math.min(a.box.right,b.right)<=Math.max(a.box.left,b.left)+.001 ||
                    Math.min(a.box.bottom,b.bottom)<=Math.max(a.box.top,b.top)+.001,"no overlapping rows/hits");
            }
        }
    }
    private static double[] positions(Plan plan) {
        double[] result=new double[plan.centers.length+2];result[0]=plan.initialScroll;result[1]=plan.maxScroll;
        System.arraycopy(plan.centers,0,result,2,plan.centers.length);return result;
    }
    private static PlacedCell find(Frame frame,String id) {for(PlacedCell c:frame.cells)if(c.cell.id.equals(id))return c;return null;}
    private static Result tap(Frame frame,double x,double y) {RoundInteraction g=new RoundInteraction();g.down(frame,x,y,0);return g.up(frame,x,y);}
    private static double mid(double a,double b){return (a+b)/2;}
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private X3TouchRegionTest() { }
}
