package com.iamzz.picklewatch.core;

import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.RoundGeometry.Box;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

final class HomeSyncFeedbackTest {
    static void runAll() {
        check(!HomeSyncFeedback.ready(47.99) && HomeSyncFeedback.ready(48),"trigger threshold");
        check(HomeSyncFeedback.fraction(-1)==0 && HomeSyncFeedback.fraction(24)==.5
                && HomeSyncFeedback.fraction(90)==1,"bounded finger-driven progress");
        check(HomeSyncFeedback.label(24,false).equals("下拉同步")
                && HomeSyncFeedback.label(48,false).equals("松手同步")
                && HomeSyncFeedback.label(0,true).equals("同步中"),"three real feedback phases");
        check(HomeSyncFeedback.rebound(30,0)==30 && HomeSyncFeedback.rebound(60,0)==48
                && HomeSyncFeedback.rebound(30,110)>0 && HomeSyncFeedback.rebound(30,220)==0,
                "bounded short-pull release rebound finishes");
        check(HomeSyncFeedback.angle(0)!=HomeSyncFeedback.angle(200)
                && HomeSyncFeedback.angle(0)==HomeSyncFeedback.angle(1000),"busy ring actually rotates");
        long states=0;
        for(double size:new double[]{180,200,233,260,300})
        for(double font:new double[]{.8,1,1.3,2}) {
            RoundRasterSurface raster=new RoundRasterSurface(size,size,2,font);
            Scene home=WatchRoundPages.home("20:00",true,5,size,false);
            Plan plan=RoundScreen.prepare(home,size,size,raster);
            for(double pos:new double[]{Double.NaN,0,plan.maxScroll}) {
                Frame f=plan.frame(raster,pos);
                InspectSurface inspector=new InspectSurface(raster,f);
                int count=f.cells.size();
                check(!HomeSyncFeedback.draw(f,inspector,0,false,0),"no persistent extra UI when idle");
                for(double distance:new double[]{12,24,47.99,48,72}) {
                    HomeSyncFeedback.draw(f,inspector,distance,false,0);states++;
                }
                for(long tick:new long[]{0,200,800,1500}) {
                    HomeSyncFeedback.draw(f,inspector,0,true,tick);states++;
                }
                check(count==f.cells.size(),"visual feedback never creates hit targets");
                for(PlacedCell c:f.cells) if(c.cell.id.equals("go")) {
                    check(f.hit((c.box.left+c.box.right)/2,(c.box.top+c.box.bottom)/2)==c,
                            "visual ring never translates GO hit target");
                }
            }
            raster.dispose();
        }
        RoundRasterSurface raster=new RoundRasterSurface(233,233,2,1);
        Frame f=RoundScreen.layout(WatchRoundPages.home("20:00",true,5,233),233,233,raster,0);
        Scene busy=WatchRoundPages.home("20:00",true,5,233,true);
        check(busy.homeSyncing && !busy.pullToSync,"only actual Home busy state enables spinner and blocks duplicate pull");
        Frame busyFrame=RoundScreen.layout(busy,233,233,raster,0);
        for(PlacedCell c:busyFrame.cells)if(c.cell.id.equals("go"))
            check(!c.cell.enabled,"GO remains disabled during actual sync");
        RoundInteraction g=new RoundInteraction();
        g.down(f,116,65,0,true);g.move(f,116,89,4);
        check(g.pullDistance()==24 && !g.pullReady(),"first move already shows progress");
        g.move(f,116,113,4);check(g.pullReady(),"visible ready uses actual trigger");
        g.move(f,116,89,4);check(!g.pullReady(),"retraction clears ready");
        g.move(f,116,113,4);check(g.up(f,116,113).kind==RoundInteraction.Kind.PULL_DOWN
                && g.pullDistance()==0 && !g.pullReady(),"release resets tracking and triggers once");
        g.down(f,116,65,0,true);g.move(f,116,113,4);g.cancel();
        check(g.pullDistance()==0 && !g.pullReady(),"cancel/multitouch/scene clear feedback");
        g.down(f,116,65,0,true);g.move(f,146,90,4);
        check(g.pullDistance()==0,"diagonal never shows ready");
        g.down(f,116,65,0,false);g.move(f,116,113,4);
        check(g.pullDistance()==0,"non-home/busy cannot show new pull");
        raster.dispose();
        try {
            Path root=Paths.get(System.getProperty("picklewatch.root","."));
            String view=new String(Files.readAllBytes(root.resolve("src/com/iamzz/picklewatch/RoundScreenView.java")),StandardCharsets.UTF_8);
            check(view.contains("HomeSyncFeedback.draw(f,this,pull,scene.homeSyncing,now)"),"production renderer invokes tested visual");
            check(view.contains("pullThresholdNotified=true") && view.contains("gesture.pullReady()"),"one ready haptic per gesture");
            check(view.contains("isShown() && hasWindowFocus()") && view.contains("postInvalidateOnAnimation()"),"busy animation only while visible");
            check(view.contains("reboundDistance=0") && view.contains("cancelGesture(false); handler.removeCallbacksAndMessages(null)"),"no stale rebound or detached work");
        } catch(java.io.IOException e) { throw new AssertionError(e); }
        System.out.println("HomeSyncFeedbackTest PASS "+states+" draw states; exact threshold/live first move/retract/rebound/rotation/bbox/hits/lifecycle");
    }
    private static final class InspectSurface implements Surface {
        final RoundRasterSurface surface; final Frame frame;
        InspectSurface(RoundRasterSurface s,Frame f) {surface=s;frame=f;}
        public Bounds measure(String t,double sp,boolean b){return surface.measure(t,sp,b);}
        public void rectangle(Box b,int color,double radius){check(frame.circle.contains(b),"feedback mask inside circle");surface.rectangle(b,color,radius);}
        public void text(String text,double x,double y,double sp,boolean bold,int color){
            Bounds b=measure(text,sp,bold);
            check(frame.circle.contains(new Box(x+b.left,y+b.top,x+b.right,y+b.bottom)),"feedback text bbox inside circle");
            surface.text(text,x,y,sp,bold,color);
        }
        public void arc(double x,double y,double radius,double start,double sweep,int color){
            check(radius>0 && sweep>=0 && sweep<=360,"finite ring geometry");
            check(frame.circle.contains(new Box(x-radius-2,y-radius-2,x+radius+2,y+radius+2)),"complete stroke inside circle");
            surface.arc(x,y,radius,start,sweep,color);
        }
        public void triangle(double a,double b,double c,double d,double e,double f,int color){surface.triangle(a,b,c,d,e,f,color);}
        public void progress(Box b,double p,int color){surface.progress(b,p,color);}
        public void clip(Box b){surface.clip(b);}public void unclip(){surface.unclip();}
    }
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
