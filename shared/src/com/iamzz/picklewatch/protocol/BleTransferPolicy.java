package com.iamzz.picklewatch.protocol;
/** Monotonic deadlines: short stage/no-progress limits, progress-renewed soft overall,
 * explicit five-minute hard transfer cap. Timeout never authorizes pending deletion. */
public final class BleTransferPolicy {
    public static final long DISCOVERY_MS=12000, CONNECT_MS=12000, PAIR_MS=25000;
    public static final long SERVICE_MS=8000, MTU_MS=5000, SUBSCRIBE_MS=5000;
    public static final long RECEIVE_IDLE_MS=10000, STORE_ACK_MS=10000;
    public static final long OVERALL_MS=30000, HARD_MS=300000;
    public static final String MTU_REASON="蓝牙数据通道未就绪（需要 MTU ≥ 35），记录已保留，请手动重试";
    private final long hardMs, softMs, defaultIdleMs;
    private long hardAt, softAt, stageAt, idleMs;
    private String stage="等待连接";
    private boolean connected;
    public BleTransferPolicy(){this(HARD_MS,OVERALL_MS,RECEIVE_IDLE_MS);}
    public BleTransferPolicy(long hardMs,long softMs,long defaultIdleMs){this.hardMs=hardMs;this.softMs=softMs;this.defaultIdleMs=defaultIdleMs;}
    public void start(long now,String reason,long wait){connected=false;hardAt=Long.MAX_VALUE;softAt=Long.MAX_VALUE;stage(now,reason,wait);}
    public void connected(long now){if(!connected){connected=true;hardAt=now+hardMs;softAt=now+softMs;}}
    public void stage(long now,String reason,long wait){stage=reason;idleMs=wait;stageAt=now+wait;}
    public void progress(long now){stageAt=now+(idleMs>0?idleMs:defaultIdleMs);if(connected)softAt=Math.min(hardAt,now+softMs);}
    public String expiredReason(long now){if(now>=hardAt)return "传输超过5分钟上限，记录已保留";if(now>=softAt)return "传输总等待超时，记录已保留";return now>=stageAt?stage:null;}
    public static boolean ackMtuReady(int mtu,boolean success){return success && mtu>=35;}
    public static long rescanDelay(int failures){return failures<=0?1200L:Math.min(30000L,3000L << Math.min(4,failures-1));}
}
