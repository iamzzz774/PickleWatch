package com.iamzz.picklewatch.core;
import static com.iamzz.picklewatch.core.WorkoutStatusArcs.*;
import com.iamzz.picklewatch.core.RoundScreen.*;
public final class WorkoutStatusArcsTest {
    private static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    public static void runAll() {
        check(DeviceBattery.label(0,100,3).equals("0%")&&DeviceBattery.label(100,100,5).equals("100%")&&DeviceBattery.label(-1,100,2).equals("--%")&&DeviceBattery.label(50,100,2).equals("50% ⚡"),"battery boundaries");
        for(int i=0;i<4;i++)for(int j=i+1;j<4;j++)check(hue(i)!=hue(j)&&dim(hue(i))!=dim(hue(j)),"distinct live and dim hues");
        for(Phase phase:Phase.values())for(int available=0;available<8;available++)for(int live=0;live<8;live++) {
            Segment[] a=create(phase,(available&1)!=0,(available&2)!=0,(available&4)!=0,(live&1)!=0,(live&2)!=0,(live&4)!=0);
            check(a.length==4,"four stable segments");
            Segment[] ordered={a[3],a[0],a[1],a[2]};
            for(int i=0;i<3;i++)check(Math.abs(ordered[i+1].start-(ordered[i].start+ordered[i].sweep)-8)<1e-9,"constant small gaps");
            double end=a[2].start+a[2].sweep-360;
            check(Math.abs((end+a[3].start)/2-90)<1e-9,"bottom opening centered at six oclock");
            check(Math.abs(a[3].start-(180-end))<1e-9,"bottom endpoints mirror");
            check(Math.abs(a[0].start-(180-(a[1].start+a[1].sweep-360)))<1e-9,"upper outer endpoints mirror");
            check(Math.abs(a[0].start+a[0].sweep-(180-(a[1].start-360)))<1e-9,"upper inner endpoints mirror");
            check(a[0].color==(phase==Phase.RECORDING?RECORD:dim(RECORD)),"phase transition");
            for(int i=1;i<4;i++) {
                boolean exists=(available&(1<<(i-1)))!=0, signal=(live&(1<<(i-1)))!=0;
                check(a[i].color==(!exists?UNAVAILABLE:phase==Phase.PAUSED?dim(hue(i)):signal?hue(i):dim(hue(i))),"availability and pause priority");
                check(a[i].state.equals(!exists?"不可用":phase==Phase.PAUSED?"已暂停":signal?"信号可用":"等待信号"),"text state");
                check(legend(a).contains(a[i].description()),"accessible actual state");
                check(a[i].sweep==68,"equal arcs");
            }
        }
        check(!fresh(100,Long.MIN_VALUE,2000)&&!fresh(100,101,2000)&&fresh(2100,100,2000)&&!fresh(2101,100,2000),"stale/future/reset boundaries");
        try {
            String source=new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(System.getProperty("picklewatch.root"),"src/com/iamzz/picklewatch/MainActivity.java")),java.nio.charset.StandardCharsets.UTF_8);
            check(source.contains("Intent.ACTION_BATTERY_CHANGED")&&source.contains("BatteryManager.EXTRA_LEVEL")&&source.contains("unregisterReceiver(batteryReceiver)")&&source.contains("System.currentTimeMillis(), TimeZone.getDefault()")&&source.contains("d.battery = actualBattery"),"real production time/battery lifecycle source");
        }catch(java.io.IOException e){throw new AssertionError(e);}
        for(double size:new double[]{180,233,300})
        for(String battery:new String[]{"0%","100%","50% ⚡","--%"}) {
            WatchRoundPages.Live d=new WatchRoundPages.Live();d.clock="23:59";d.battery=battery;d.timer="00:18:42";d.heart="138 bpm";d.scoreUs="11";d.scoreOpponent="9";
            d.total="128";d.cadence="27.8";d.intensity="12.3";d.speed="58";
            d.status=create(Phase.RECORDING,true,true,true,true,true,true);
            d.hrRing=HeartRateZoneRing.create(138,1,1,true,Phase.RECORDING);
            Scene scene=WatchRoundPages.active(d);
            check(scene.rows.size()==4,"no bottom sensor logos");
            check(scene.footer.cells[0].texts.get(0).size==10,"clock and battery one step larger");
            check(scene.footer.cells[0].texts.get(1).size==8,"page dots unchanged");
            for(Row row:scene.rows)for(Cell c:row.cells)for(Text t:c.texts)for(char v:t.value.toCharArray())check(v<'\ue000'||v>'\ue005',"no sensor glyphs");
            RoundRasterSurface raster=new RoundRasterSurface(size,size,2,1);
            Frame f=RoundScreen.layout(scene,size,size,raster,Double.NaN);
            check(f.status==d.status && f.hrRing==d.hrRing,"production frame sensor metadata and HR ring");
            if(size==233) {
                PlacedCell clock=null,dots=null,lastMetric=null,timer=null;
                for(PlacedCell c:f.cells) {
                    if(c.key.equals("clock battery page dots#0"))clock=c;
                    if(c.key.equals("clock battery page dots indicator#0"))dots=c;
                    if(c.key.equals("intensity/speed#0"))lastMetric=c;
                    if(c.key.equals("timer/heart#0"))timer=c;
                }
                check(clock!=null && dots!=null && clock!=dots,"footer lines independently circle-measured");
                check(clock.box.top>=192 && dots.box.top>=208,"clock and indicator move down");
                check(lastMetric!=null && clock.box.top-lastMetric.box.bottom>=6,"breathing room below metrics");
                check(timer!=null && timer.box.top<40,"upper blank space reduced");
                check(clock.box.width()>dots.box.width(),"wide clock does not inherit narrow lower dot chord");
                check(clock.glyphs.get(0).style.size==10 && dots.glyphs.get(0).style.size==8,"clock larger, dots unchanged");
            }
            double radius=size/2-3,inner=radius-1;
            for(PlacedCell c:f.cells)for(double x:new double[]{c.box.left,c.box.right})for(double y:new double[]{c.box.top,c.box.bottom})
                check(Math.hypot(x-f.circle.cx,y-f.circle.cy)<inner-3,"ring clear of glyphs and touch rectangles");
            check(radius+1<size/2,"stroke within clipped edge");
            Segment[] arcs=d.status;
            for(int[] pair:new int[][]{{3,2},{0,1}}) {
                Segment left=arcs[pair[0]],right=arcs[pair[1]];
                check(Math.abs(Math.sin(Math.toRadians(left.start))-Math.sin(Math.toRadians(right.start+right.sweep)))<1e-9,"mirrored outer endpoint heights");
                check(Math.abs(Math.sin(Math.toRadians(left.start+left.sweep))-Math.sin(Math.toRadians(right.start)))<1e-9,"mirrored inner endpoint heights");
            }
            if(size==233)for(PlacedCell cell:f.cells)if(cell.key.startsWith("clock battery page dots"))for(Glyph glyph:cell.glyphs)
                for(double x:new double[]{glyph.ink.left,glyph.ink.right})for(double y:new double[]{glyph.ink.top,glyph.ink.bottom}) {
                    double angle=Math.toDegrees(Math.atan2(y-f.circle.cy,x-f.circle.cx));
                    check(angle>58 && angle<122,"clock/battery/dots ink must align with bottom opening");
                    check(Math.hypot(x-f.circle.cx,y-f.circle.cy)<radius-4,"clock/battery ring clearance");
                }
            RoundScreen.draw(f,raster,"",0);
            check(raster.image.getRGB(0,0)==0xff000000,"no edge bleed");
            if(size==233)check(f.maxScroll==0&&f.concealed.isEmpty(),"normal one-screen dashboard battery="+battery+" maxScroll="+f.maxScroll+" concealed="+f.concealed);
            raster.dispose();
        }
        System.out.println("WorkoutStatusArcsTest PASS 192 combinations + freshness + production geometry/no logos/one-screen");
    }
}
