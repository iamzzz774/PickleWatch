package com.iamzz.picklewatch.core;

import java.util.ArrayList;
import java.util.List;
import com.iamzz.picklewatch.core.RoundScreen.Scene;

/** TEST ONLY. In-memory fixtures, never instantiated by MainActivity or saved. */
public final class RoundPreviewData {
    public static List<Scene> scenes(double diameter, boolean stress) {
        List<Scene> list = new ArrayList<Scene>();
        list.add(WatchRoundPages.home("23:59", true, stress ? 2147483647 : 3, diameter));
        list.add(WatchRoundPages.home("00:00", false, 0, diameter));
        list.add(WatchRoundPages.settings(true, "1.6.6"));
        list.add(WatchRoundPages.settings(false, stress ? "1.6.6-private-long-version" : "1.6.6"));
        list.add(WatchRoundPages.hand(true)); list.add(WatchRoundPages.hand(false));

        for (int i = 3; i >= 1; i--) list.add(WatchRoundPages.countdown(i, i != 2, diameter));
        WatchRoundPages.Live d = new WatchRoundPages.Live();
        d.battery="76%"; d.clock = "23:59"; d.timer = stress ? "暂停 2562047788:59:59" : "00:18:42";
        d.heart = stress ? "240 bpm" : "138 bpm"; d.total = stress ? "999m+" : "128";
        d.swings = d.total; d.cadence = stress ? "999m+" : "27.8";
        d.intensity = stress ? "999m+" : "12.3"; d.speed = stress ? "999m+" : "58";
        d.scoreUs = stress ? "2147483647" : "11"; d.scoreOpponent = stress ? "2147483647" : "9";
        d.details = stress ? "最快 999m+km/h · 回合 999m+" : "最快 123km/h · 回合 9";
        d.classes = stress ? "正 999m+  反 999m+  其他 999m+" : "正 62  反 53  其他 13";
        d.status=WorkoutStatusArcs.create(WorkoutStatusArcs.Phase.RECORDING,true,true,true,true,true,true);
        d.hrRing=HeartRateZoneRing.create(138,1,1,true,WorkoutStatusArcs.Phase.RECORDING);
        list.add(WatchRoundPages.active(d)); d.paused = true;
        d.hrRing=HeartRateZoneRing.create(138,1,1,true,WorkoutStatusArcs.Phase.PAUSED);d.heart=d.hrRing.heartText();
        d.status=WorkoutStatusArcs.create(WorkoutStatusArcs.Phase.PAUSED,true,true,true,false,false,false); list.add(WatchRoundPages.active(d));
        list.add(WatchRoundPages.controls(false)); list.add(WatchRoundPages.controls(true));
        list.add(WatchRoundPages.end("0", "0", true));
        list.add(WatchRoundPages.end(d.scoreUs, d.scoreOpponent, false));
        String[][] stats = {
            {"比分", "我方 " + d.scoreUs + " : " + d.scoreOpponent + " 对方"},
            {"运动时长", d.timer}, {"挥拍", d.total + " 次"}, {"节奏", d.cadence + " 次/分"},
            {"平均强度", d.intensity + " 分"}, {"平均拍速", d.speed + " km/h"},
            {"回合", d.total + " 个"}, {"最长回合", d.total + " 拍"},
            {"正手", d.total}, {"反手", d.total}, {"其他", d.total},
            {"平均心率", "240 bpm"}, {"最高心率", "240 bpm"}, {"估算热量", d.total + " kcal"}
        };
        String[] status = {"本局尚未同步", "正在同步…", "已同步并清理", "已同步 · 清理失败",
                "未同步 · 请检查手机", "蓝牙认证不可用"};
        String[] actions = {"同步手机", "正在同步…", "已同步", "重试清理", "重试同步", "不可用"};
        for (int i = 0; i < status.length; i++) list.add(WatchRoundPages.summary(i != 4,
                stats, status[i], actions[i], i == 0 || i == 3 || i == 4));
        List<WatchRoundPages.HistoryEntry> entries = new ArrayList<WatchRoundPages.HistoryEntry>();
        list.add(WatchRoundPages.history(entries, "暂无未同步记录", "同步全部", false));
        for (int i = 0; i < 4; i++) entries.add(new WatchRoundPages.HistoryEntry("fixture-" + i,
                "12/31  23:59", d.scoreUs + ":" + d.scoreOpponent,
                stress ? "挥拍 2147483647 · 153722867280 min · 心率 240" : "挥拍 128 · 45 min · 心率 140"));
        list.add(WatchRoundPages.history(entries, "4 条待同步\n成功后自动从手表删除", "同步全部（4）", false));
        list.add(WatchRoundPages.history(entries, "正在批量同步 999 / 999 · 重试 3", "正在同步 999 / 999 · 重试 3", true));
        list.add(WatchRoundPages.confirmation("history delete confirmation", "删除这条运动记录？",
                new String[]{"比分 " + d.scoreUs + ":" + d.scoreOpponent, "挥拍 " + d.total,
                        "只删除手表本地记录", "手机中已同步的数据不受影响。"}, "删除", "delete"));
        list.add(WatchRoundPages.toast("运动中不支持右滑退出"));
        list.add(WatchRoundPages.toast("请按住至边框进度完成"));
        list.add(WatchRoundPages.toast("需要附近设备权限才能向手机同步"));
        list.add(WatchRoundPages.toast("已同步 · 清理失败，请检查手机并重试"));
        list.add(WatchRoundPages.message("无法继续写入：心率与热量均为估算；" +
                "请检查手机、附近设备权限与系统蓝牙配对。错误详情 jÁgy A\u0301 中文👋 " +
                "long-path-with-descenders-and-negative-bearings/2562047788:59:59/2147483647，" +
                "历史记录已保留，可以在手机打开后重新同步。"));
        d.paused=false;d.heart="-- bpm";d.hrRing=HeartRateZoneRing.create(0,1,Long.MIN_VALUE,false,WorkoutStatusArcs.Phase.RECORDING);
        d.status=WorkoutStatusArcs.create(WorkoutStatusArcs.Phase.RECORDING,true,false,false,true,false,false);
        list.add(WatchRoundPages.active(d));
        list.add(WatchRoundPages.details(d));
        list.add(WatchRoundPages.historyDetail(stats,"10-15 16:42",false));
        list.add(WatchRoundPages.home("23:59", true, stress ? Integer.MAX_VALUE : 3, diameter, true));
        return list;
    }
    private RoundPreviewData() { }
}
