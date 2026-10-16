package com.iamzz.picklewatch.core;
import com.iamzz.picklewatch.core.WorkoutStatusArcs.Phase;
/** Explicit personal OPPO-reference preset supplied by the wearer; not universal zones.
 * Equal angular segments, finite zones interpolate inclusive endpoints. The open-ended
 * >=169 band stays at its midpoint: no age, max-HR or session-peak assumption. */
public final class HeartRateZoneRing {
    public static final double START=130, SWEEP=52;
    private static final int[] LOW={96,107,131,150,169}, HIGH={106,130,149,168};
    private static final int[] COLORS={0xff218cff,0xff20c9d0,0xff30bd67,0xffe5ae36,0xffe52e56};
    private static final String[] NAMES={"热身","有氧基础","有氧耐力","临界心率","无氧耐力"};
    public final boolean live;
    public final int zone,bpm;
    public final double angle;
    public final String state;
    private HeartRateZoneRing(int bpm,boolean live,String state){
        this.bpm=bpm;this.live=live;this.state=state;
        int z=-1;
        if(live)for(int i=0;i<LOW.length;i++)if(bpm>=LOW[i])z=i;
        zone=z;
        angle=!live?Double.NaN:z<0?START:z==4?start(4)+SWEEP/2:
            start(z)+SWEEP*(bpm-LOW[z])/(HIGH[z]-LOW[z]);
    }
    public static HeartRateZoneRing create(int bpm,long now,long receipt,boolean available,Phase phase){
        String reason=phase==Phase.PAUSED?"已暂停":phase==Phase.CALIBRATING?"校准中":
            !available?"心率不可用":bpm<50||bpm>220?"等待有效心率":
            !WorkoutStatusArcs.fresh(now,receipt,10000)?"等待新鲜心率":"实时心率";
        return new HeartRateZoneRing(bpm,reason.equals("实时心率"),reason);
    }
    public static double start(int zone){return 132+zone*56;}
    public int color(int zone){return live?COLORS[zone]:WorkoutStatusArcs.dim(COLORS[zone]);}
    public String heartText(){return live?bpm+" bpm":"-- bpm";}
    public String description(){return "OPPO参考个人预设（非通用）：热身96–106、有氧基础107–130、有氧耐力131–149、临界心率150–168、无氧耐力≥169 bpm；"+
        (live?"实时心率 "+bpm+" bpm，"+(zone<0?"低于首区间（96）":"当前"+NAMES[zone]):state+"，无实时指针")+"。末区指针固定中点，不表示最大心率。";}
    public void draw(RoundScreen.Surface s,double cx,double cy,double radius){
        for(int i=0;i<5;i++)s.arc(cx,cy,radius,start(i),SWEEP,color(i));
        if(!live)return;
        double a=Math.toRadians(angle),x=Math.cos(a),y=Math.sin(a);
        s.triangle(cx+(radius+1)*x,cy+(radius+1)*y,
            cx+(radius-4)*x-2.5*y,cy+(radius-4)*y+2.5*x,
            cx+(radius-4)*x+2.5*y,cy+(radius-4)*y-2.5*x,RoundScreen.WHITE);
    }
}
