package com.iamzz.picklewatch.core;

/** Fixed named status segments, never quantities or transport claims. Android degrees clockwise. */
public final class WorkoutStatusArcs {
    // Approximate photo-observed native tennis palette, not OEM source colors.
    public static final int RECORD=0xff18bb65, ACCEL=0xffd7a43b, GYRO=0xffdf315c, HEART=0xff3455e8;
    public static final int UNAVAILABLE=0xff626873;
    public static int dim(int color) { return 0xff000000 | (((color>>16)&255)*45/100<<16) | (((color>>8)&255)*45/100<<8) | ((color&255)*45/100); }
    public static int hue(int channel) { return new int[]{RECORD,ACCEL,GYRO,HEART}[channel]; }
    public enum Phase { RECORDING, PAUSED, CALIBRATING }
    public static final class Segment {
        public final String name, state; public final int color; public final double start, sweep;
        Segment(String name,String state,int color,double start) {
            this.name=name;this.state=state;this.color=color;this.start=start;this.sweep=68;
        }
        public String description() { return name+"："+state; }
    }
    public static Segment[] create(Phase phase,boolean acc,boolean gyro,boolean heart,
            boolean accLive,boolean gyroLive,boolean heartLive) {
        return new Segment[]{new Segment("记录",phase==Phase.RECORDING?"记录中":phase==Phase.PAUSED?"已暂停":"校准中",
            phase==Phase.RECORDING?RECORD:dim(RECORD),198),
            sensor("加速度",acc,accLive,phase,274),sensor("陀螺仪",gyro,gyroLive,phase,350),
            sensor("心率",heart,heartLive,phase,122)};
    }
    private static Segment sensor(String name,boolean available,boolean live,Phase phase,double start) {
        int color=name.equals("加速度")?ACCEL:name.equals("陀螺仪")?GYRO:HEART;
        if(!available)return new Segment(name,"不可用",UNAVAILABLE,start);
        if(phase==Phase.PAUSED)return new Segment(name,"已暂停",dim(color),start);
        return new Segment(name,live?"信号可用":"等待信号",live?color:dim(color),start);
    }
    public static boolean fresh(long now,long last,long timeout) {
        return last!=Long.MIN_VALUE && now>=last && now-last<=timeout;
    }
    public static String legend(Segment[] segments) {
        if(segments==null)return "";
        StringBuilder b=new StringBuilder("传感器与记录状态（非外圈图例）：");
        for(Segment s:segments)b.append(s.description()).append("；");return b.toString();
    }
    private WorkoutStatusArcs(){}
}
