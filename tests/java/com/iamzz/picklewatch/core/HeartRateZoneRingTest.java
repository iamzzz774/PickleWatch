package com.iamzz.picklewatch.core;
import com.iamzz.picklewatch.core.WorkoutStatusArcs.Phase;
public final class HeartRateZoneRingTest {
    private static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    private static final class DrawProbe implements RoundScreen.Surface {
        int arcs,triangles;
        public RoundScreen.Bounds measure(String s,double sp,boolean bold){return new RoundScreen.Bounds(0,0,1,1);}
        public void rectangle(RoundGeometry.Box b,int color,double radius){}
        public void text(String s,double x,double y,double sp,boolean bold,int color){}
        public void progress(RoundGeometry.Box b,double fraction,int color){}
        public void arc(double cx,double cy,double r,double start,double sweep,int color){
            check(start==HeartRateZoneRing.start(arcs)&&sweep==HeartRateZoneRing.SWEEP,"clockwise equal bands");arcs++;
        }
        public void triangle(double x1,double y1,double x2,double y2,double x3,double y3,int color){
            check(color==RoundScreen.WHITE,"white triangle");
            check(Math.abs((x2-x1)*(y3-y1)-(x3-x1)*(y2-y1))>1,"nondegenerate triangle");triangles++;
        }
    }
    public static void runAll(){
        int[] bpm={95,96,106,107,130,131,149,150,168,169,220};
        int[] zones={-1,0,0,1,1,2,2,3,3,4,4};
        double previous=Double.NEGATIVE_INFINITY;
        for(int i=0;i<bpm.length;i++){
            HeartRateZoneRing r=HeartRateZoneRing.create(bpm[i],1000,1000,true,Phase.RECORDING);
            check(r.live&&r.zone==zones[i],"exact boundary "+bpm[i]);
            check(r.angle>=previous&&r.angle>=HeartRateZoneRing.START&&r.angle<=HeartRateZoneRing.start(4)+HeartRateZoneRing.SWEEP,"bounded monotonic pointer");
            previous=r.angle;
            check(r.description().contains("OPPO")&&r.description().contains("个人"),"personal preset provenance");
        }
        check(!HeartRateZoneRing.create(95,1,1,true,Phase.RECORDING).description().contains("当前热身"),"below first not warmup");
        check(HeartRateZoneRing.create(169,1,1,true,Phase.RECORDING).angle==HeartRateZoneRing.create(220,1,1,true,Phase.RECORDING).angle,"open-ended last zone no invented maxHR");
        for(int v:new int[]{0,-1,49,221})check(!HeartRateZoneRing.create(v,1,1,true,Phase.RECORDING).live,"invalid "+v);
        check(HeartRateZoneRing.create(130,10001,1,true,Phase.RECORDING).live,"10s inclusive");
        check(!HeartRateZoneRing.create(130,10002,1,true,Phase.RECORDING).live,"stale");
        check(!HeartRateZoneRing.create(130,1,2,true,Phase.RECORDING).live,"future");
        check(!HeartRateZoneRing.create(130,1,Long.MIN_VALUE,true,Phase.RECORDING).live,"missing timestamp");
        check(!HeartRateZoneRing.create(130,1,1,false,Phase.RECORDING).live,"unavailable");
        for(Phase p:new Phase[]{Phase.PAUSED,Phase.CALIBRATING})check(!HeartRateZoneRing.create(130,1,1,true,p).live,"inactive no live pointer");
        check(HeartRateZoneRing.create(130,10002,1,true,Phase.RECORDING).heartText().equals("-- bpm"),"stale text hidden");
        for(int z=0;z<4;z++) {
            int[] lo={96,107,131,150},hi={106,130,149,168};
            check(HeartRateZoneRing.create(lo[z],1,1,true,Phase.RECORDING).angle==HeartRateZoneRing.start(z),"finite lower endpoint");
            check(HeartRateZoneRing.create(hi[z],1,1,true,Phase.RECORDING).angle==HeartRateZoneRing.start(z)+HeartRateZoneRing.SWEEP,"finite upper endpoint");
        }
        check((HeartRateZoneRing.start(0)+HeartRateZoneRing.start(4)+HeartRateZoneRing.SWEEP-360)/2==90,"bottom gap centered at six oclock");
        check(HeartRateZoneRing.start(2)+HeartRateZoneRing.SWEEP/2==270,"green band centered at twelve oclock");
        for(boolean live:new boolean[]{false,true}) {
            DrawProbe probe=new DrawProbe();
            HeartRateZoneRing r=HeartRateZoneRing.create(138,1,1,live,Phase.RECORDING);
            r.draw(probe,116.5,116.5,112.5);
            check(probe.arcs==5 && probe.triangles==(live?1:0),"five segments, only live triangle");
        }
        for(double size:new double[]{180,233,300})for(double font:new double[]{1,2}) {
            WatchRoundPages.Live d=new WatchRoundPages.Live();d.clock="23:59";d.battery="76%";
            d.timer="00:18:42";d.heart="138 bpm";d.total="128";d.cadence="27.8";
            d.intensity="12.3";d.speed="58";d.scoreUs="11";d.scoreOpponent="9";
            d.hrRing=HeartRateZoneRing.create(138,1,1,true,Phase.RECORDING);
            RoundRasterSurface raster=new RoundRasterSurface(size,size,2,font);
            RoundScreen.Scene scene=WatchRoundPages.active(d);
            RoundScreen.Frame frame=RoundScreen.layout(scene,size,size,raster,Double.NaN);
            check(frame.hrRing==d.hrRing,"ring survives readable fallback without legacy status");
            check(frame.circle.radius==size/2-9,"independent HR ring safe inset");
            for(RoundScreen.PlacedCell c:frame.cells)for(double x:new double[]{c.box.left,c.box.right})for(double y:new double[]{c.box.top,c.box.bottom})
                check(Math.hypot(x-frame.circle.cx,y-frame.circle.cy)<=size/2-9+.001,"content excludes pointer lane");
            if(size==233&&font==1)check(frame.maxScroll==0 && frame.concealed.isEmpty(),"normal dashboard one screen");
            RoundScreen.draw(frame,raster,"",0);raster.dispose();
            check(scene.accessibilityStatus.contains("OPPO") && !scene.accessibilityStatus.contains("左上绿"),"accessible HR legend replaces sensor legend");
        }
        System.out.println("HeartRateZoneRingTest PASS exact boundaries + freshness/inactive + personal geometry + triangle/render/fallback");
    }
}
