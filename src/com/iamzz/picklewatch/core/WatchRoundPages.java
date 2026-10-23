package com.iamzz.picklewatch.core;

import java.util.List;
import com.iamzz.picklewatch.core.RoundScreen.*;
import static com.iamzz.picklewatch.core.RoundScreen.*;

/** Actual watch page templates, also used by the test-only preview. No IO or
 * synthetic workouts. The activity supplies only current state and labels. */
public final class WatchRoundPages {
    public static Text t(String value, double sp, int color, boolean bold) {
        return new Text(value, sp, color, bold);
    }
    public static Cell label(String value, double sp, int color) {
        return new Cell("", 0, t(value, sp, color, false));
    }
    public static Cell action(String id, String value, boolean primary) {
        return new Cell(id, primary ? ACCENT : DARK,
                t(value, 17, primary ? 0xff000000 : WHITE, true)).describe(value);
    }
    public static Row row(String name, double h, Cell... cells) {
        return new Row(name, h, Double.MAX_VALUE, cells);
    }
    private static Row title(String value) {
        return row("title", 28, new Cell("", 0, t(value, 19, WHITE, true)));
    }
    private static Row nav(int selected) {
        return new Row("page dots", 18, 70,
                new Cell("", 0, t(selected == 0 ? "● ○" : "○ ●", 12, ACCENT, true))
                        .describe("页码指示；左滑进入控制页"));
    }
    public static Scene home(String clock, boolean right, int pending, double diameter) {
        return home(clock, right, pending, diameter, false);
    }
    public static Scene home(String clock, boolean right, int pending, double diameter, boolean syncing) {
        Scene s = new Scene("home"); s.radialLayout = true;
        s.add(row("home clock", 20, label(clock, 11, WHITE)));
        s.add(row("home title", 26, new Cell("", 0, t(syncing ? "同步中" : "匹克球", 19, WHITE, true))));
        double go = Math.min(106, Math.max(72, diameter * .40));
        s.add(new Row("GO", go, go,
                new Cell("go", ACCENT, t("GO", 28, 0xff000000, true),
                        t(right ? "右手" : "左手", 12, 0xff000000, false)).oval()
                        .enabled(!syncing).describe("开始三秒校准并记录，当前持拍手" + (right ? "右手" : "左手"))));
        s.add(new Row("center gear", 48, 48,
                new Cell("settings", DARK, t("⚙", 24, WHITE, false)).oval()
                        .describe("设置左右手、系统蓝牙配对和运动记录")));
        s.pullToSync = !syncing;
        s.homeSyncing = syncing;
        s.accessibilityStatus = (syncing ? "同步中" : "首页，下拉松手同步全部运动记录")
                + "，待同步 " + Math.max(0, pending) + " 条";
        s.focus = 2;
        return s;
    }
    public static Scene countdown(int number, boolean right, double diameter) {
        double numeral = Math.min(64, Math.max(36, diameter * .20));
        Scene s = new Scene("countdown"); s.radialLayout = true;
        return s
                .add(row("calibration instruction", 48, new Cell("", 0,
                        t("校准中", 16, ACCENT, true),
                        t((right ? "右手" : "左手") + "自然下垂\n保持静止，准备挥拍", 12, WHITE, false))))
                .add(row("countdown number", 48, new Cell("", 0, t(Integer.toString(number), numeral, WHITE, true))));
    }
    public static final class Live {
        public String battery="--%", clock, timer, heart, total, cadence, intensity, speed, swings;
        public String scoreUs, scoreOpponent, details, classes;
        public boolean acceleration, gyroscope, heartConnected;
        public boolean paused;
        public WorkoutStatusArcs.Segment[] status;
        public HeartRateZoneRing hrRing;
    }
    public static Scene active(Live d) {
        Scene s = new Scene(d.paused ? "active paused" : "active");
        s.dashboard = true;
        s.focusId = "score:us";
        s.add(new Row("timer/heart", 20, 152, label(d.timer, 14, WHITE), label(d.heart, 11, LIME)));
        s.add(new Row("score buttons", 80, 204,
                new Cell("score:us", 0, t("我方", 10, LIME, false), t(d.scoreUs, d.scoreUs.length() > 5 ? 14 : 32, LIME, true)).longPress()
                    .describe("我方比分 " + d.scoreUs + "，轻点加一，长按减一"),
                new Cell("score:opponent", 0, t("对方", 10, ACCENT, false), t(d.scoreOpponent, d.scoreOpponent.length() > 5 ? 14 : 32, ACCENT, true)).longPress()
                    .describe("对方比分 " + d.scoreOpponent + "，轻点加一，长按减一")));
        s.add(new Row("total/cadence", 36, 204, compactMetric("挥拍", d.total, "次", WHITE), compactMetric("节奏", d.cadence, "次/分", WHITE)));
        s.add(new Row("intensity/speed", 36, 168, compactMetric("均强", d.intensity, "分", WHITE), compactMetric("拍速", d.speed, "km/h", LIME)));
        s.status = d.status; s.hrRing=d.hrRing;
        s.accessibilityStatus=(d.hrRing==null?"":d.hrRing.description())+WorkoutStatusArcs.legend(d.status);
        s.deviceClock=d.clock;s.battery=d.battery;
        s.footer = d.clock==null?nav(0):new Row("clock battery page dots",32,90,
            new Cell("",0,t(d.clock+"  ▱ "+d.battery,8,WHITE,false),t("● ○",8,MUTED,false))
                .describe("本地时间 "+d.clock+"，电池 "+d.battery+"；页码指示"));
        return s;
    }
    private static Cell compactMetric(String label, String value, String unit, int color) {
        return new Cell("", 0, t(label + " ", 8.5, MUTED, false), t(value, 16, color, true),
                t(" " + unit, 8.5, MUTED, false));
    }
    public static Scene details(Live d) {
        Scene s = new Scene("workout details").coherent().add(title("本局详情"));
        s.accessibilityStatus = (d.hrRing==null?"":d.hrRing.description())+WorkoutStatusArcs.legend(d.status);
        s.add(row("score duration", 48, new Cell("", DARK,
                t("比分 " + d.scoreUs + " : " + d.scoreOpponent, 16, WHITE, true),
                t("时长 " + d.timer, 12, MUTED, false))));
        s.add(row("swings heart", 48, new Cell("", DARK,
                t("挥拍 " + d.total + " 次", 15, WHITE, true),
                t("心率 " + d.heart, 12, MUTED, false))));
        if(d.paused) s.add(row("paused state", 24, label("已暂停",12,MUTED)));
        if(d.status != null) for(WorkoutStatusArcs.Segment status : d.status)
            if(!status.name.equals("记录") && (status.state.equals("不可用") || status.state.equals("等待信号"))) {
                s.add(row("sensor exception",24,label(status.description(),12,MUTED)));
                break; // One concrete exception, no persistent diagnostic manual.
            }
        s.add(row("rallies/max speed", 32, label(d.details, 13, WHITE)));
        s.add(row("classification", 32, label(d.classes, 13, WHITE)));
        s.add(row("detail return", 48, action("data", "返回数据", true)));
        return s;
    }
    private static Cell metric(String name, String value, String unit, int color) {
        return new Cell("", 0, t(name, 11, MUTED, false), t(value, 16, color, true), t(unit, 9, MUTED, false));
    }
    public static Scene controls(boolean paused) { return controls(paused, ""); }
    public static Scene controls(boolean paused, String clock) {
        Scene s = new Scene("controls");
        s.controlGrid = true;
        s.add(row("control clock", 18, label(clock, 11, WHITE)));
        s.add(title("匹克球"));
        s.add(row("control upper", 64,
                control("end", "×", "结束", 0xffff2674, 0xff000000).hold(),
                control("pause", paused ? "▶" : "Ⅱ", paused ? "继续" : "暂停", 0xff00e6a0, 0xff000000)));
        s.add(row("control lower", 64,
                control("details", "≡", "详情", WHITE, 0xff000000).describe("查看本局详情，不退出运动"),
                control("next", "↻", "下一局", 0xff3455b4, WHITE).hold()));
        s.footer = nav(1);
        return s;
    }
    private static Cell control(String id, String icon, String label, int background, int ink) {
        Cell c = new Cell(id, background, t(icon, 26, ink, true), t(label, 11, WHITE, false));
        c.control = true;
        return c.describe(label + (("end".equals(id) || "next".equals(id))
                ? "，按住850毫秒至边框完成后原位松开" : ""));
    }
    public static Scene settings(boolean right, String version) {
        return new Scene("settings").coherent().add(title("设置"))
                .add(row("hand setting", 64, new Cell("hand", DARK, t("持拍手设置", 17, WHITE, true),
                        t(right ? "右手" : "左手", 12, MUTED, false)).describe("持拍手设置")))
                .add(row("system Bluetooth", 64, new Cell("system_bluetooth", DARK, t("系统蓝牙配对", 17, WHITE, true),
                        t("系统配对", 12, MUTED, false)).describe("沿用系统蓝牙配对，无需应用内绑定")))
                .add(row("history entry", 64, action("history", "查看运动记录", false)))
                .add(row("version", 24, label("版本 v" + version, 11, MUTED)))
                .add(row("close settings", 64, action("close", "关闭", true)));
    }
    public static Scene hand(boolean right) {
        return new Scene("hand editor").coherent().add(title("持拍手设置"))
                .add(row("left hand", 48, action("left", "左手", !right)))
                .add(row("right hand", 48, action("right", "右手", right)))
                .add(row("hand actions", 48, action("cancel", "取消", false), action("save_hand", "保存", true)));
    }
    public static Scene confirmation(String name, String title, String[] messages, String positive, String positiveId) {
        Scene s = new Scene(name).coherent().add(title(title));
        for (int i = 0; i < messages.length; i++) s.add(row("explanation " + i, 24, label(messages[i], 13, MUTED)));
        return s.add(row("confirmation actions", 48, action("cancel", "取消", false), action(positiveId, positive, true)));
    }
    public static Scene end(String us, String opponent, boolean zero) {
        Scene s = new Scene("end save modal").coherent().add(title("结束本局？"));
        if (!zero) s.add(row("final score", 24, label(us + " : " + opponent, 16, WHITE)));
        // No default save. Continue returns to the still-active workout.
        s.add(row("cancel end", 48, action("cancel", "继续运动", false)));
        s.add(row("discard/save", 48, action("discard", "不保存", false), action("save", "保存", true)));
        return s;
    }
    private static Scene workoutSummary(String name, String heading, String[][] stats) {
        Scene s = new Scene(name).coherent().add(title(heading));
        for (int i=0;i<stats.length;i++) {
            String label=stats[i][0];
            String group=label.equals("挥拍")?"运动表现":label.equals("回合")?"回合与分类":label.equals("平均心率")?"心率与热量":null;
            if(group!=null) s.add(row("group "+group,24,label(group,12,MUTED)));
            boolean hero=i<2;
            s.add(row("summary stat " + i, hero?54:48, new Cell("", DARK,
                t(label,11,MUTED,false),t(stats[i][1],hero?20:16,hero?ACCENT:WHITE,true))));
        }
        s.accessibilityStatus="拍速为腕部模型估算的拍头速度，不是球速或雷达测速。腕部分类、回合与热量均为估算。";
        return s;
    }
    public static Scene summary(boolean saved, String[][] stats, String syncStatus, String syncLabel, boolean enabled) {
        Scene s = workoutSummary("summary", saved ? "本局已保存" : "本局总结", stats);
        // Put every operation immediately after the heading, ahead of the statistics.
        s.rows.add(1, row("summary final actions", 48, action("home", "主页", false), action("again", "新一局", true)));
        s.rows.add(2, row("sync action", 48, action("sync", syncLabel, false).enabled(enabled)));
        s.rows.add(3, row("BLE status", 32, label(syncStatus, 12, MUTED)));
        return s;
    }
    public static Scene historyDetail(String[][] stats, String date, boolean syncing) {
        Scene s=workoutSummary("history detail", "运动详情",stats);
        s.add(row("record date",32,label(date,12,MUTED)));
        s.add(row("record sync",48,action("sync_record","同步手机",true).enabled(!syncing)));
        s.add(row("record return",48,action("close","返回记录",false)));
        return s;
    }
    public static final class HistoryEntry {
        public final String id, date, score, performance;
        public HistoryEntry(String id, String date, String score, String performance) {
            this.id = id; this.date = date; this.score = score; this.performance = performance;
        }
    }
    public static Scene history(List<HistoryEntry> records, String status, String batchLabel, boolean syncing) {
        Scene s = new Scene("history").coherent().add(row("history back", 48, action("back", "‹  未同步记录", false)));
        s.add(row("history status", 32, label(status, 11, ACCENT)));
        if (!records.isEmpty()) s.add(row("batch sync", 48, action("sync_all", batchLabel, true).enabled(!syncing)));
        for (HistoryEntry r : records) {
            s.add(row("record " + r.id, 64, new Cell("record:" + r.id, DARK,
                    t(r.date, 12, WHITE, true),
                    t("点按详情 · 长按删除", 11, MUTED, false)).enabled(!syncing).longPress()
                    .describe("未同步记录 " + r.date + " 比分 " + r.score + "，点按详情，长按删除")));
            s.add(row("record score " + r.id, 48, new Cell("record:" + r.id, DARK,
                    t("比分 " + r.score, 14, WHITE, true)).enabled(!syncing).longPress()
                    .describe("比分 " + r.score + "，点按详情，长按删除")));
            s.add(row("record stats " + r.id, 32, label(r.performance, 12, MUTED)));
        }
        return s;
    }
    public static Scene toast(String message) {
        return new Scene("toast").add(row("toast message", 32, new Cell("", DARK, t(message, 14, WHITE, false))));
    }
    public static Scene message(String value) {
        Scene message = new Scene("toast long");
        for (String paragraph : value.split("\n", -1)) {
            if (paragraph.isEmpty()) message.add(row("message blank " + message.rows.size(), 24, label("", 14, WHITE)));
            for (int offset = 0; offset < paragraph.length();) {
                int end = Math.min(paragraph.length(), offset + 32);
                if (end < paragraph.length() && Character.isHighSurrogate(paragraph.charAt(end - 1))) end--;
                message.add(row("message " + message.rows.size(), 32, label(paragraph.substring(offset, end), 14, WHITE)));
                offset = end;
            }
        }
        message.add(row("message close", 48, action("toast_close", "关闭", false)));
        return message;
    }
    private WatchRoundPages() { }
}
