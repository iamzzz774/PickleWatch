package com.iamzz.picklewatch.core;
import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.RoundInteraction.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
final class HomePullSyncTest {
 static void runAll() {
  for(double size:new double[]{180,200,233,260,300}) {
   RoundRasterSurface surface=new RoundRasterSurface(size,size,2,1);
   Scene home=WatchRoundPages.home("20:00",true,5,size,false);
   Frame f=RoundScreen.layout(home,size,size,surface,0);
   double x=size/2,y=size*.28;
   check(home.pullToSync,"home enables pull");
   for(double distance:new double[]{0,12,40,47.99,48,60}) {
    Result action=drag(f,home,x,y,x+1,y+distance);
    check(distance>=48 ? action.kind==Kind.PULL_DOWN && "sync_all".equals(action.id) : action.kind!=Kind.PULL_DOWN,"threshold and no accidental GO size="+size+" distance="+distance+" result="+action.kind);
    if(distance>12)check(action.kind!=Kind.ACTION,"drag never clicks GO/settings");
   }
   RoundInteraction g=new RoundInteraction();g.down(f,x,y,100,true);g.move(f,x,y+60,4);
   check(g.up(f,x,y+60).kind==Kind.PULL_DOWN && g.up(f,x,y+60).kind==Kind.NONE,"once per release");
   g.down(f,x,y,100,true);g.move(f,x,y+60,4);g.cancel();
   check(g.up(f,x,y+60).kind==Kind.NONE,"cancel or multitouch never syncs");
   g.down(f,x,y,100,true);g.move(f,x,y+60,4);g.move(f,x,y+10,4);
   check(g.up(f,x,y+10).kind==Kind.NONE,"pull then retract does not sync");
   check(drag(f,home,x,y,x,y-45).kind!=Kind.PULL_DOWN,"upward gesture not sync");
   check(drag(f,home,x,y,x+50,y+50).kind!=Kind.PULL_DOWN,"diagonal not sync");
   Scene busy=WatchRoundPages.home("20:00",true,5,size,true);
   Frame bf=RoundScreen.layout(busy,size,size,surface,0);
   check(!busy.pullToSync && drag(bf,busy,x,y,x,y+60).kind!=Kind.PULL_DOWN,"busy cannot duplicate transfer");
   int targets=0; for(Row row:home.rows)for(Cell c:row.cells)if(c.actionable()) { targets++;check(!"sync_all".equals(c.id),"no Home sync button"); }
   check(targets==2,"only GO and settings buttons");
   for(Scene other:new Scene[]{WatchRoundPages.settings(true,"test"),WatchRoundPages.hand(true),WatchRoundPages.countdown(3,true,size),WatchRoundPages.controls(false),WatchRoundPages.end("0","0",true)}) {
    Frame of=RoundScreen.layout(other,size,size,surface,0);
    check(!other.pullToSync && drag(of,other,x,y,x,y+60).kind!=Kind.PULL_DOWN,"other page does not pull sync");
   }
   surface.dispose();
  }
  RoundRasterSurface largeFont=new RoundRasterSurface(233,233,2,2);
  Scene home=WatchRoundPages.home("20:00",true,5,233,false);
  Plan plan=RoundScreen.prepare(home,233,233,largeFont);check(plan.maxScroll>0,"enlarged-font scroll fallback exists");
  Frame scrolled=plan.frame(largeFont,plan.maxScroll);
  check(drag(scrolled,home,116,60,116,130).kind!=Kind.PULL_DOWN,"scroll down toward top is not a sync");largeFont.dispose();
  try {
   Path root=Paths.get(System.getProperty("picklewatch.root","."));
   String view=new String(Files.readAllBytes(root.resolve("src/com/iamzz/picklewatch/RoundScreenView.java")),StandardCharsets.UTF_8);
   check(view.contains("scene.pullToSync && previousScene == null"),"Android wiring restricts Home and excludes transient messages");
   check(view.contains("result.kind == Kind.PULL_DOWN") && view.contains("dispatch(\"sync_all\", false)"),"release dispatches existing all-record action");
  } catch(java.io.IOException e) {throw new AssertionError(e);}
  System.out.println("HomePullSyncTest PASS two buttons + release threshold/retract/cancel/multitouch/scroll/diagonal/busy/non-home guards");
 }
 private static Result drag(Frame f,Scene scene,double x,double y,double toX,double toY) {
  RoundInteraction g=new RoundInteraction();g.down(f,x,y,100,scene.pullToSync);g.move(f,toX,toY,4);return g.up(f,toX,toY);
 }
 private static void check(boolean v,String s){if(!v)throw new AssertionError(s);}
}
