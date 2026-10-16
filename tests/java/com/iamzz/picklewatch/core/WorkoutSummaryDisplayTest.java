package com.iamzz.picklewatch.core;
/** Read-only legacy/missing-metric presentation, no schema or history writes. */
public final class WorkoutSummaryDisplayTest {
    public static void runAll() {
        String[][] missing=WorkoutSummaryDisplay.fromJson("{}");
        for(String[] stat:missing) if(!stat[1].contains("--")) throw new AssertionError("missing metric invented: "+stat[0]);
        String json="{\"score_us\":11,\"score_opponent\":9,\"active_ms\":1122000,\"swings\":128,\"heart_avg\":0,\"estimated_speed_max_kmh\":123.4}";
        String[][] data=WorkoutSummaryDisplay.fromJson(json);
        if(!data[0][1].equals("11 : 9") || !data[1][1].equals("00:18:42")) throw new AssertionError("score/duration");
        boolean speed=false,heart=false;
        for(String[] stat:data) {
            if(stat[0].equals("最快拍速·估算")) speed=stat[1].equals("123 km/h");
            if(stat[0].equals("平均心率")) heart=stat[1].equals("-- bpm");
        }
        if(!speed || !heart) throw new AssertionError("estimate/missing HR contract");
        System.out.println("WorkoutSummaryDisplayTest PASS read-only legacy/missing values, exact score/duration, estimated speed/units");
    }
}
