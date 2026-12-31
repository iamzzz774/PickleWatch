package com.iamzz.picklewatch.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Read-only display of existing summary scalar fields. Missing is not zero.
 * No persistence, migration or dependence on the phone's history model. */
public final class WorkoutSummaryDisplay {
    private WorkoutSummaryDisplay() { }
    private static Double value(String json,String key) {
        Matcher m=Pattern.compile("\\\""+Pattern.quote(key)+"\\\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)(?=\\s*[,}])").matcher(json==null?"":json);
        if(!m.find()) return null;
        try { double v=Double.parseDouble(m.group(1)); return Double.isNaN(v)||Double.isInfinite(v)||v<0?null:v; }
        catch(NumberFormatException bad) { return null; }
    }
    private static String count(String json,String key) {
        Double v=value(json,key);return v==null || v>Integer.MAX_VALUE?"--":WatchUiFormat.compactCount(v.intValue());
    }
    private static String exact(String json,String key) {
        Double v=value(json,key);return v==null || v>Integer.MAX_VALUE?"--":Integer.toString(v.intValue());
    }
    private static String number(String json,String key,boolean speed) {
        Double v=value(json,key);return v==null?"--":speed?WatchUiFormat.speed(v):WatchUiFormat.compactDecimal(v);
    }
    private static String heart(String json,String key) {
        Double v=value(json,key);return v==null || v<=0 || v>Integer.MAX_VALUE?"--":Integer.toString(v.intValue());
    }
    public static String[][] fromJson(String json) {
        Double ms=value(json,"active_ms");
        String duration="--";
        if(ms!=null && ms<Long.MAX_VALUE) {
            long seconds=ms.longValue()/1000;
            duration=String.format(Locale.US,"%02d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60);
        }
        return new String[][] {
            {"比分",exact(json,"score_us")+" : "+exact(json,"score_opponent")},
            {"运动时长",duration},
            {"挥拍",count(json,"swings")+" 次"},
            {"节奏",number(json,"cadence_per_min",false)+" 次/分"},
            {"平均强度",number(json,"intensity_avg",false)+" 分"},
            {"平均球速·估算",number(json,"estimated_speed_avg_kmh",true)+" km/h"},
            {"最快球速·估算",number(json,"estimated_speed_max_kmh",true)+" km/h"},
            {"最高强度",number(json,"intensity_max",false)+" 分"},
            {"回合",count(json,"rally_count")+" 个"},
            {"最长回合",count(json,"longest_rally_swings")+" 拍"},
            {"正手",count(json,"forehand")+" 次"},
            {"反手",count(json,"backhand")+" 次"},
            {"其他",count(json,"other")+" 次"},
            {"平均心率",heart(json,"heart_avg")+" bpm"},
            {"最高心率",heart(json,"heart_max")+" bpm"},
            {"估算热量",number(json,"estimated_calories_kcal",false)+" kcal"}
        };
    }
}
