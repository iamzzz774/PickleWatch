package com.iamzz.picklewatch.core;
/** BatteryManager status constants: charging=2, full=5. Unknown stays unknown. */
public final class DeviceBattery {
    public static String label(int level,int scale,int status) {
        if(level<0||scale<=0||level>scale)return "--%";
        int percent=(int)(100L*level/scale);
        return percent+"%"+(status==2?" ⚡":"");
    }
    private DeviceBattery(){}
}
