package com.iamzz.picklewatch.core;

import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.RoundInteraction.*;

public final class RoundInteractionTest {
    public static void runAll() {
        X3TouchRegionTest.runAll();
        try {
            String production = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                    System.getProperty("picklewatch.root"),"src/com/iamzz/picklewatch/MainActivity.java")),java.nio.charset.StandardCharsets.UTF_8);
            check(production.contains("boolean mine = \"score:us\".equals(id);")
                    && production.contains("if (longPress) decrementScore(mine); else incrementScore(mine);"),"actual Activity side/delta dispatcher");
            check(production.contains("metrics.incrementMyScore();")
                    && production.contains("metrics.incrementOpponentScore();")
                    && production.contains("metrics.decrementMyScore();")
                    && production.contains("metrics.decrementOpponentScore();")
                    && production.contains("sessionStore.complete(metrics.snapshot("),
                    "score metrics retained and included in durable session completion");
        } catch (java.io.IOException e) { throw new AssertionError(e); }
        try {
            java.nio.file.Path root=java.nio.file.Paths.get(System.getProperty("picklewatch.root"));
            String adapter=new String(java.nio.file.Files.readAllBytes(root.resolve("src/com/iamzz/picklewatch/RoundScreenView.java")),java.nio.charset.StandardCharsets.UTF_8);
            String square=new String(java.nio.file.Files.readAllBytes(root.resolve("src/com/iamzz/picklewatch/HoldProgressButton.java")),java.nio.charset.StandardCharsets.UTF_8);
            check(adapter.contains("if (!same) { sceneGeneration++; scroll = Double.NaN; cancelGesture(false); }") && adapter.contains("parentIntercept(true)") && adapter.contains("if (!focused) cancelPendingInput();"),"same-scene redraw retain, ancestor capture, lost-focus cancel source contracts");
            check(adapter.contains("case MotionEvent.ACTION_POINTER_DOWN:") && adapter.contains("case MotionEvent.ACTION_CANCEL:"),"round multi-touch and cancellation gates");
            check(square.contains("DEFAULT_HOLD_DURATION_MS = HoldCompletionPolicy.DURATION_MS") && square.contains("HoldCompletionPolicy.TOUCH_SLOP_DP") && square.contains("case MotionEvent.ACTION_POINTER_DOWN:") && square.contains("if (!focused) cancelHold(false);"),"square shares exact threshold/slop, multitouch and background safety");
        } catch(java.io.IOException error) { throw new AssertionError(error); }
        for (double dp : new double[]{180,200,233,260,300}) {
            RoundRasterSurface s = new RoundRasterSurface(dp,dp,2,1);
            // Production active scene, not an isolated score fixture: both sides
            // must paint and hit immediately after calibration without scrolling.
            for (boolean stress : new boolean[]{false,true}) {
                Scene active = RoundPreviewData.scenes(dp,stress).get(10);
                Frame initial = RoundScreen.layout(active,dp,dp,s,Double.NaN);
                for (String id : new String[]{"score:us","score:opponent"}) {
                    PlacedCell target = null;
                    for (PlacedCell c : initial.cells) if (id.equals(c.cell.id)) target=c;
                    check(target!=null,"production initial viewport missing " + id + " @" + dp + " stress="+stress+" cells="+initial.cells.size()+" centers="+initial.centers.length);
                    double sx=(target.box.left+target.box.right)/2;
                    double sy=(target.box.top+target.box.bottom)/2;
                    RoundInteraction scoreGesture=new RoundInteraction();
                    scoreGesture.down(initial,sx,sy,0);
                    Result tap=scoreGesture.up(initial,sx,sy);
                    check(tap.kind==Kind.ACTION && tap.id.equals(id),"production side +1 mapping");
                    scoreGesture.down(initial,sx,sy,0);
                    Result minus=scoreGesture.tick(500,500);
                    check(minus.kind==Kind.LONG && minus.id.equals(id),"production side -1 mapping");
                    check(scoreGesture.up(initial,sx,sy).kind==Kind.NONE,"decrement must not increment on release");
                    String expected=stress ? "2147483647" : (id.endsWith("us") ? "11" : "9");
                    String painted="";
                    for(Glyph glyph:target.glyphs) if(glyph.style.bold) painted+=glyph.value;
                    check(painted.equals(expected),"complete initial score value");
                }
                check(active.rows.stream().anyMatch(r->r.name.equals("total/cadence"))
                        && active.rows.stream().anyMatch(r->r.name.equals("intensity/speed")),"core stats retained");
                if (!stress && dp >= 233) {
                    check(initial.maxScroll == 0 && initial.concealed.isEmpty(), "single screen main data");
                    for (PlacedCell cell : initial.cells) if(cell.cell.id.startsWith("score:")) {
                        check(cell.cell.background==0,"scores are unboxed hidden hit zones");
                        check(cell.cell.longPress,"score decrement retained");
                    }
                    PlacedCell upper=null,lower=null;
                    for(PlacedCell cell:initial.cells) {
                        if(cell.key.equals("total/cadence#0"))upper=cell;
                        if(cell.key.equals("intensity/speed#0"))lower=cell;
                    }
                    check(upper!=null && lower!=null && upper.box.width()>lower.box.width(),"circle narrows lower metrics");
                    check(initial.cells.size() == 10, "all essential cells and dots concurrently visible");
                }
                WatchRoundPages.Live details = new WatchRoundPages.Live();
                details.clock="23:59";details.details="最快 123km/h · 回合 9";details.classes="正 62  反 53  其他 13";
                check(WatchRoundPages.details(details).rows.size()==6,"secondary breakdown retained");
            }
            Scene controls=WatchRoundPages.controls(false);
            Plan p=RoundScreen.prepare(controls,dp,dp,s);
            Frame f=null; PlacedCell end=null;
            for(double pos:p.centers) {
                Frame candidate=p.frame(s,pos);
                for(PlacedCell c:candidate.cells) if(c.cell.id.equals("end")) { f=candidate; end=c; }
            }
            check(end!=null,"end reachable");
            double x=(end.box.left+end.box.right)/2, y=(end.box.top+end.box.bottom)/2;
            RoundInteraction g=new RoundInteraction();
            g.down(f,x,y,1000); g.tick(1849,500);
            check(g.up(f,x,y).kind==Kind.HOLD_CANCEL,"849ms cannot end");
            g.down(f,x,y,1000); g.tick(1840,500);
            check(g.up(f,x,y,1850).kind==Kind.HOLD_COMPLETE,"release clock closes delayed ticker boundary");
            g.down(f,x,y,1000); g.tick(1840,500);
            check(g.up(f,x,y,1849).kind==Kind.HOLD_CANCEL,"release clock still forbids early hold");
            g.down(f,x,y,1000);
            check(g.tick(1850,500).kind==Kind.ARMED,"850ms arms only");
            check(g.up(f,x,y).kind==Kind.HOLD_COMPLETE,"release required");
            // Fresh production objects on every timer/HR/battery refresh must not
            // lose the pressed row identity or permit duplicate release dispatch.
            for (String id : new String[]{"end", "next"}) {
                Plan original = RoundScreen.prepare(WatchRoundPages.controls(false,"16:01"),dp,dp,s);
                for (double position : original.centers) {
                    Frame before = original.frame(s,position);
                    for (PlacedCell target : before.cells) if (target.cell.id.equals(id)) {
                        double hx=(target.box.left+target.box.right)/2, hy=(target.box.top+target.box.bottom)/2;
                        RoundInteraction refreshed=new RoundInteraction();
                        refreshed.down(before,hx,hy,1000);
                        check(refreshed.up(before,hx,hy,1849).kind==Kind.HOLD_CANCEL,"both actions reject 849ms "+id);
                        refreshed.down(before,hx,hy,1000);
                        check(refreshed.tick(1850,500).kind==Kind.ARMED,"both actions arm at 850ms "+id);
                        check(refreshed.tick(1851,500).kind==Kind.NONE,"arm once "+id);
                        check(refreshed.up(before,hx,hy).kind==Kind.HOLD_COMPLETE,"both require release "+id);
                        refreshed.down(before,hx,hy,1000);
                        check(refreshed.up(before,hx,hy,1050).kind==Kind.HOLD_CANCEL,"short tap cannot execute "+id);
                        refreshed.down(before,hx,hy,1000);
                        Frame after=before;
                        for (int elapsed : new int[]{500,1000,1500,1700}) {
                            after=RoundScreen.prepare(WatchRoundPages.controls(elapsed==1000,"16:02"),dp,dp,s).frame(s,position);
                            refreshed.move(after,hx,hy,4);
                            refreshed.tick(1000+elapsed,500);
                        }
                        Result completed=refreshed.up(after,hx,hy);
                        check(completed.kind==Kind.HOLD_COMPLETE && completed.id.equals(id),"production refreshed hold "+id);
                        check(refreshed.up(after,hx,hy).kind==Kind.NONE,"refresh duplicate release");
                    }
                }
            }
            // Captured hold target tolerates hand jitter independent of scroll slop.
            g.down(f,x,y,1000); g.move(f,x+10,y+1,4);
            check(g.up(f,x+10,y+1,1850).kind==Kind.HOLD_COMPLETE,"inside-target jitter must not scroll-cancel");
            g.down(f,x,end.box.bottom-1,1000); g.move(f,x,end.box.bottom+11,4);
            check(g.up(f,x,end.box.bottom+11,1850).kind==Kind.HOLD_COMPLETE,"12dp captured-target slop");
            g.down(f,x,y,1000); g.tick(1850,500); g.cancel();
            check(g.up(f,x,y).kind==Kind.NONE,"CANCEL must not complete");
            g.down(f,x,y,1000); g.tick(1850,500);
            g.move(f,x,end.box.bottom+13,4); g.move(f,x,y,4);
            check(g.up(f,x,y).kind!=Kind.HOLD_COMPLETE,"leaving/reentering cannot complete");
            g.down(f,x,y,1000); g.tick(1850,500);
            Frame shifted=f.maxScroll > 0 ? p.frame(s,0)
                    : RoundScreen.layout(new Scene("target removed"),dp,dp,s,0);
            check(g.up(shifted,x,y).kind!=Kind.HOLD_COMPLETE,"use current scrolled hit regions");
            g.down(f,x,y,1000); g.move(f,x-60,y,4);
            check(g.up(f,x-60,y).kind==Kind.SWIPE_LEFT,"horizontal page swipe");
            check(g.up(f,x-60,y).kind==Kind.NONE,"duplicate UP cannot fire again");
            g.down(f,x,y,1000); g.move(f,x,end.box.top-13,4);
            check(g.scroll>=f.scroll && g.up(f,x,end.box.top-13).kind!=Kind.HOLD_COMPLETE,"scroll cancels hold");
            Cell score=new Cell("score",RoundScreen.DARK,WatchRoundPages.t("11",20,RoundScreen.WHITE,true)).longPress();
            Frame sf=RoundScreen.layout(new Scene("test score").add(WatchRoundPages.row("score",48,score)),dp,dp,s,0);
            PlacedCell sc=sf.cells.get(0); double sy=(sc.box.top+sc.box.bottom)/2;
            g.down(sf,dp/2,sy,0);
            check(g.up(sf,dp/2,sy).kind==Kind.ACTION,"tap score");
            g.down(sf,dp/2,sy,0);
            check(g.tick(500,500).kind==Kind.LONG,"long score");
            check(g.tick(600,500).kind==Kind.NONE && g.up(sf,dp/2,sy).kind==Kind.NONE,"no repeat/decrement+increment");
            score.enabled=false;
            Frame disabled=RoundScreen.layout(new Scene("disabled").add(WatchRoundPages.row("score",48,score)),dp,dp,s,0);
            g.down(disabled,dp/2,sy,0);
            check(g.up(disabled,dp/2,sy).kind==Kind.NONE,"disabled sync/score");
            Cell shared1=new Cell("record:same",RoundScreen.DARK,WatchRoundPages.t("date",12,RoundScreen.WHITE,false));
            Cell shared2=new Cell("record:same",RoundScreen.DARK,WatchRoundPages.t("score",12,RoundScreen.WHITE,false));
            Frame duplicate=RoundScreen.layout(new Scene("duplicate actions")
                    .add(WatchRoundPages.row("date",48,shared1)).add(WatchRoundPages.row("score",48,shared2)),dp,dp,s,0);
            PlacedCell second=duplicate.cells.get(1);
            double yy=(second.box.top+second.box.bottom)/2;
            g.down(duplicate,dp/2,yy,0);
            check(g.up(duplicate,dp/2,yy).kind==Kind.ACTION,"duplicate action IDs must retain distinct viewport hits");
            s.dispose();
        }
        System.out.println("RoundInteractionTest PASS taps/long/850ms-arm/release/cancel/outside/reentry/scroll/swipe/disabled at all 5 sizes");
    }
    private static void check(boolean b,String text){ if(!b)throw new AssertionError(text); }
}
