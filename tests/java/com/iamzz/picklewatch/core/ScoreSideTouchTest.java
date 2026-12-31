package com.iamzz.picklewatch.core;
import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.RoundInteraction.*;
import java.util.*;
public final class ScoreSideTouchTest {
    public static void runAll() {
        int checks=0;
        for(double size:new double[]{180,200,233,260,300})
        for(double font:new double[]{.8,1,1.3,2})
        for(boolean paused:new boolean[]{false,true}) {
            RoundRasterSurface surface=new RoundRasterSurface(size,size,2,font);
            Scene scene=null;
            for(Scene p:RoundPreviewData.scenes(size,false))
                if(p.name.equals(paused?"active paused":"active")){scene=p;break;}
            Plan plan=RoundScreen.prepare(scene,size,size,surface);
            Frame f=plan.frame(surface,Double.NaN);
            if(f.maxScroll==0) {
                PlacedCell us=find(f,"score:us"),other=find(f,"score:opponent"),footer=null;
                for(PlacedCell c:f.cells)if(c.key.equals("clock battery page dots#0"))footer=c;
                check(us!=null && other!=null && footer!=null,"fixed workout targets");
                check(us.touchBox.width()>us.box.width() && us.touchBox.height()>us.box.height(),"both axes physically enlarged");
                check(us.touchBox.right<other.touchBox.left,"unambiguous center dead strip");
                check(us.cell.texts.get(1).size==32,"score font unchanged");
                int oldCount=0,newCount=0;
                for(double y=0;y<size;y+=2)for(double x=0;x<size;x+=2) {
                    PlacedCell hit=f.hit(x,y);checks++;
                    if(us.box.contains(x,y) && f.circle.contains(x,y))oldCount++;
                    if(hit==us)newCount++;
                    if(y<us.touchBox.top || y>us.touchBox.bottom || !f.circle.contains(x,y))
                        check(hit==null,"top, footer and HR ring remain non-scoring");
                    else if(x>us.touchBox.right && x<other.touchBox.left)
                        check(hit==null,"center dead strip never scores");
                    else if(hit!=null)check(hit==(x<f.circle.cx?us:other),"left/right maps to correct side");
                }
                check(newCount>oldCount*1.4,"materially larger measured circle-clipped hit area");
                for(PlacedCell target:new PlacedCell[]{us,other}) {
                    double x=(target.touchBox.left+target.touchBox.right)/2,y=target.box.bottom+15;
                    check(!target.box.contains(x,y),"probe genuinely outside former score rectangle");
                    RoundInteraction g=new RoundInteraction();g.down(f,x,y,0);
                    Result plus=g.up(f,x,y);check(plus.kind==Kind.ACTION && plus.id.equals(target.cell.id),"new area tap plus1");
                    double jx = x + (target == us ? 10 : -10), jy = y - 8;
                    g.down(f,x,y,0);Frame refreshed=plan.frame(surface,Double.NaN);g.move(refreshed,jx,jy,4);
                    check(g.tick(250,500).kind==Kind.NONE && g.progress>=0.49,"long-press jitter <=16dp retains press and advances progress");
                    Result minus=g.tick(500,500);check(minus.kind==Kind.LONG && minus.id.equals(target.cell.id),"new area long minus1 after jitter and refresh");
                    check(g.tick(900,500).kind==Kind.NONE && g.up(refreshed,jx,jy).kind==Kind.NONE,"minus once, never extra plus");
                    g.down(f,x,y,0);g.move(f,jx,jy,4);
                    Result jitterTap=g.up(f,jx,jy);check(jitterTap.kind==Kind.ACTION && jitterTap.id.equals(target.cell.id),"tap jitter <=16dp still scores +1");
                    g.down(f,x,y,0);g.move(f,x+45,y,4);
                    Result swipe=g.up(f,x+45,y);check(swipe.kind==Kind.SWIPE_RIGHT,"swipe not a score");
                    g.down(f,x,y,0);g.move(f,x,y-25,4);check(g.up(f,x,y-25).kind==Kind.NONE,"vertical drag not a score");
                    g.down(f,x,y,0);g.cancel();check(g.up(f,x,y).kind==Kind.NONE,"cancel/multitouch no score");
                }
            } else {
                for(double offset:plan.centers)for(PlacedCell c:plan.frame(surface,offset).cells)
                    check(c.touchBox==c.box,"scrolling/large-font fallback never steals other rows");
            }
            surface.dispose();
        }
        System.out.println("ScoreSideTouchTest PASS "+checks+" point probes; >=40% area increase, correct sides/tap/long/refresh/swipe/cancel/fallback");
    }
    static PlacedCell find(Frame f,String id){for(PlacedCell c:f.cells)if(c.cell.id.equals(id))return c;return null;}
    static void check(boolean v,String s){if(!v)throw new AssertionError(s);}
}
