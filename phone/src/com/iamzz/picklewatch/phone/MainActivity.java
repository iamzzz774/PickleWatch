package com.iamzz.picklewatch.phone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.iamzz.picklewatch.phone.core.PhoneCalorieEstimator;
import com.iamzz.picklewatch.phone.core.PhoneFormatter;
import com.iamzz.picklewatch.phone.core.PostMatchAnalysis;
import com.iamzz.picklewatch.phone.core.SessionDayGroup;
import com.iamzz.picklewatch.phone.core.SessionRepository;
import com.iamzz.picklewatch.phone.core.SessionSummary;
import com.iamzz.picklewatch.phone.core.SwingEvent;

import java.util.ArrayList;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/** Phone companion UI: receiver controls, chronological history and full session detail. */
public final class MainActivity extends Activity {
    public static final String EXTRA_SESSION_ID = "session_id";
    public static final String EXTRA_DETAIL_ONLY = "detail_only";
    private static final int REQUEST_RECEIVER_PERMISSIONS = 51;
    private static final int COLOR_BACKGROUND = PhoneUi.COLOR_BACKGROUND;
    private static final int COLOR_SURFACE = PhoneUi.COLOR_SURFACE;
    private static final int COLOR_TEXT = PhoneUi.COLOR_TEXT;
    private static final int COLOR_MUTED = PhoneUi.COLOR_MUTED;
    private static final int COLOR_GREEN = PhoneUi.COLOR_GREEN;
    private static final int COLOR_GREEN_PALE = PhoneUi.COLOR_GREEN_PALE;
    private static final int COLOR_ORANGE = PhoneUi.COLOR_ORANGE;
    private static final int COLOR_ON_ACCENT = PhoneUi.COLOR_ON_ACCENT;
    private static final int MAX_RENDERED_SESSIONS = 500;

    private SessionRepository repository;
    private SessionSummary selectedSession;
    private SessionRepository.HistorySnapshot historySnapshot;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService scanExecutor;
    private int scanGeneration;
    private boolean historyLoading;
    private boolean activityDestroyed;
    private boolean firstStart = true;
    private boolean receiverRegistered;
    private String pendingExternalSessionId;
    private boolean externalDetailOnly;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (ReceiverService.ACTION_SESSIONS_CHANGED.equals(intent.getAction())) {
                requestHistoryScan();
            } else if (selectedSession == null) {
                renderCachedHistory();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repository = new SessionRepository(getFilesDir());
        pendingExternalSessionId = getIntent().getStringExtra(EXTRA_SESSION_ID);
        externalDetailOnly = getIntent().getBooleanExtra(EXTRA_DETAIL_ONLY, false);
        scanExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "picklewatch-phone-history");
                thread.setDaemon(false);
                return thread;
            }
        });
        PhoneUi.prepareWindow(this);
        requestHistoryScan();
    }

    @Override
    protected void onStart() {
        super.onStart();
        ReceiverService.activityStarted(this);
        IntentFilter filter = new IntentFilter();
        filter.addAction(ReceiverService.ACTION_STATUS);
        filter.addAction(ReceiverService.ACTION_SESSIONS_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
        receiverRegistered = true;
        if (firstStart) {
            firstStart = false;
        } else {
            requestHistoryScan();
        }
        if (selectedSession == null && !historyLoading) {
            renderCachedHistory();
        } else if (selectedSession != null) {
            renderDetail(selectedSession);
        }
        if (!ReceiverService.isRunning(this)) {
            mainHandler.post(new Runnable() {
                @Override public void run() {
                    if (!activityDestroyed && !ReceiverService.isRunning(MainActivity.this)) {
                        requestReceiving();
                    }
                }
            });
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        pendingExternalSessionId = intent.getStringExtra(EXTRA_SESSION_ID);
        externalDetailOnly = intent.getBooleanExtra(EXTRA_DETAIL_ONLY, false);
        if (pendingExternalSessionId == null) {
            showSyncHome();
        } else {
            requestHistoryScan();
        }
    }

    @Override
    protected void onStop() {
        if (receiverRegistered) {
            unregisterReceiver(receiver);
            receiverRegistered = false;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        activityDestroyed = true;
        scanGeneration++;
        if (scanExecutor != null) {
            scanExecutor.shutdownNow();
        }
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (selectedSession != null) {
            if (externalDetailOnly) {
                finish();
            } else {
                selectedSession = null;
                renderCachedHistory();
            }
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_RECEIVER_PERMISSIONS) {
            boolean granted = grantResults.length > 0;
            for (int result : grantResults) {
                granted &= result == PackageManager.PERMISSION_GRANTED;
            }
            if (granted) {
                startReceiving();
            } else {
                Toast.makeText(this,
                        "需要附近设备权限才能接收手表数据", Toast.LENGTH_LONG).show();
            }
        }
    }

    private boolean openPendingExternalDetail(SessionRepository.HistorySnapshot snapshot) {
        if (pendingExternalSessionId == null || snapshot == null) return false;
        String requestedId = pendingExternalSessionId;
        pendingExternalSessionId = null;
        for (SessionSummary session : snapshot.sessions) {
            if (requestedId.equals(session.id)) {
                selectedSession = session;
                renderDetail(session);
                return true;
            }
        }
        Toast.makeText(this, "找不到该局记录", Toast.LENGTH_LONG).show();
        if (externalDetailOnly) finish();
        return false;
    }

    private void renderCachedHistory() {
        renderHistory(historySnapshot, historyLoading);
    }

    private void requestHistoryScan() {
        final int generation = ++scanGeneration;
        historyLoading = true;
        if (selectedSession == null) {
            renderCachedHistory();
        }
        scanExecutor.execute(new Runnable() {
            @Override
            public void run() {
                SessionRepository.HistorySnapshot result;
                try {
                    int limit = pendingExternalSessionId == null
                            ? MAX_RENDERED_SESSIONS : SessionRepository.MAX_RECORDS;
                    result = repository.listNewest(System.currentTimeMillis(), limit);
                } catch (RuntimeException exception) {
                    result = new SessionRepository.HistorySnapshot(
                            0, Collections.<SessionSummary>emptyList());
                }
                final SessionRepository.HistorySnapshot loaded = result;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (activityDestroyed || generation != scanGeneration) {
                            return;
                        }
                        historySnapshot = loaded;
                        historyLoading = false;
                        if (!openPendingExternalDetail(loaded)) {
                            if (selectedSession == null) renderCachedHistory();
                        }
                    }
                });
            }
        });
    }

    private void renderHistory(
            SessionRepository.HistorySnapshot snapshot, boolean loading) {
        selectedSession = null;
        LinearLayout content = verticalContent();

        TextView title = text("同步", 24, COLOR_TEXT, Gravity.START);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title, fullWidthMargins(0, 0, 0, 8));

        addReceiverCard(content);

        List<SessionSummary> sessions = snapshot == null
                ? Collections.<SessionSummary>emptyList() : snapshot.sessions;
        int totalCount = snapshot == null ? 0 : snapshot.totalCount;
        String countSuffix = totalCount > sessions.size()
                ? "（显示最新 " + sessions.size() + "）" : "";
        TextView historyTitle = text(
                "历史记录  " + totalCount + countSuffix,
                18, COLOR_TEXT, Gravity.START);
        historyTitle.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(historyTitle, fullWidthMargins(0, 22, 0, 10));

        if (loading && snapshot == null) {
            TextView loadingView = text(
                    "正在读取本地记录…", 15, COLOR_MUTED, Gravity.CENTER);
            loadingView.setPadding(dp(20), dp(28), dp(20), dp(28));
            content.addView(loadingView, fullWidthMargins(0, 0, 0, 0));
        } else if (sessions.isEmpty()) {
            TextView empty = text(
                    "还没有同步记录\n\n打开本应用会自动开启同步接收，"
                            + "再到手表“查看记录”中点“同步全部”。",
                    15, COLOR_MUTED, Gravity.CENTER);
            empty.setLineSpacing(dp(3), 1.15f);
            empty.setBackground(rounded(COLOR_SURFACE, 18, 0, 0));
            empty.setPadding(dp(20), dp(28), dp(20), dp(28));
            content.addView(empty, fullWidthMargins(0, 0, 0, 0));
        } else {
            List<SessionDayGroup> days = SessionDayGroup.group(sessions, TimeZone.getDefault(), PhoneSettingsStore.weight(this));
            for (final SessionDayGroup day : days) {
                addDayHeader(content, day);
                for (final SessionSummary session : day.sessions) {
                    View card = sessionCard(session);
                    card.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View view) {
                            selectedSession = session;
                            renderDetail(session);
                        }
                    });
                    content.addView(card, fullWidthMargins(0, 0, 0, 10));
                }
            }
        }
        setScrollableContent(content);
    }

    private void addReceiverCard(LinearLayout content) {
        boolean running = ReceiverService.isRunning(this);
        String status = ReceiverService.getStatus(this);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(17), dp(18), dp(17));
        card.setBackground(rounded(
                running ? COLOR_GREEN_PALE : COLOR_SURFACE, 20, 0, 0));
        card.setElevation(dp(2));

        TextView heading = text(
                running ? "● 已准备接收" : "○ 同步尚未启动",
                17, running ? COLOR_GREEN : COLOR_TEXT, Gravity.START);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(heading, fullWidthMargins(0, 0, 0, 6));

        String compactStatus = running
                ? status
                : status;
        TextView statusView = text(compactStatus, 14, COLOR_MUTED, Gravity.START);
        card.addView(statusView, fullWidthMargins(0, 0, 0, 0));
        if (!running) {
            Button retry = button("重新开启同步", COLOR_GREEN, COLOR_ON_ACCENT);
            retry.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { requestReceiving(); }
            });
            card.addView(retry, fullWidthMargins(0, 12, 0, 0));
        }
        content.addView(card, fullWidthMargins(0, 0, 0, 0));
    }

    private void addDayHeader(LinearLayout content, final SessionDayGroup day) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(2), dp(8), dp(2), dp(7));
        String label = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA)
                .format(new Date(day.dayStartMs));
        TextView dayTitle = text(label + "  ·  " + day.sessions.size() + " 局",
                17, COLOR_TEXT, Gravity.START | Gravity.CENTER_VERTICAL);
        dayTitle.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(dayTitle, weighted(1.0f));
        final Button shareDay = PhoneUi.detailActionButton(this,
                PhoneUi.DetailActionButton.SHARE, dayShareDescription(day));
        shareDay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { generateAndShareDay(day, shareDay); }
        });
        header.addView(shareDay, new LinearLayout.LayoutParams(dp(48), dp(48)));
        final Button more = PhoneUi.detailActionButton(this,
                PhoneUi.DetailActionButton.MORE, "更多操作，导出当天数据");
        final TimeZone dayZone = TimeZone.getDefault();
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                android.widget.PopupMenu menu = new android.widget.PopupMenu(MainActivity.this, more);
                menu.getMenu().add(0, 1, 0, "导出数据");
                menu.setOnMenuItemClickListener(new android.widget.PopupMenu.OnMenuItemClickListener() {
                    @Override public boolean onMenuItemClick(android.view.MenuItem item) {
                        chooseDayTcxExport(day, dayZone, more);
                        return true;
                    }
                });
                menu.show();
            }
        });
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        moreParams.leftMargin = dp(8);
        header.addView(more, moreParams);
        content.addView(header, fullWidthMargins(0, 8, 0, 5));
    }

    private View sessionCard(SessionSummary session) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setFocusable(true);
        card.setPadding(dp(16), dp(15), dp(16), dp(14));
        card.setBackground(rounded(COLOR_SURFACE, 18, Color.rgb(48, 60, 42), 1));
        card.setElevation(dp(2));

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView date = text(
                PhoneFormatter.formatDate(session.startedAtMs, TimeZone.getDefault()),
                16, COLOR_TEXT, Gravity.START);
        date.setTypeface(Typeface.DEFAULT_BOLD);
        heading.addView(date, weighted(1.0f));
        TextView score = text(
                session.scoreUs + " : " + session.scoreOpponent,
                18, COLOR_GREEN, Gravity.END);
        score.setTypeface(Typeface.DEFAULT_BOLD);
        heading.addView(score, weighted(0.45f));
        card.addView(heading, fullWidthMargins(0, 0, 0, 10));

        LinearLayout metrics = new LinearLayout(this);
        metrics.setOrientation(LinearLayout.HORIZONTAL);
        addHistoryMetric(metrics, "挥拍", Integer.toString(session.swings), "次", false);
        addHistoryMetric(metrics, "节奏",
                String.format(Locale.CHINA, "%.1f", session.cadencePerMinute),
                "次/分", false);
        addHistoryMetric(metrics, "强度",
                String.format(Locale.CHINA, "%.1f", session.averageIntensity),
                "分", false);
        addHistoryMetric(metrics, "拍速",
                String.format(Locale.CHINA, "%.0f", session.averageEstimatedSpeedKmh),
                "km/h", true);
        card.addView(metrics, fullWidthMargins(0, 0, 0, 10));

        TextView footer = text(String.format(Locale.CHINA,
                "%s 活跃  ·  最快 %.0f km/h  ·  心率 %s bpm  ·  %.1f kcal   ›",
                PhoneFormatter.formatDuration(session.activeMs),
                session.maxEstimatedSpeedKmh,
                PhoneFormatter.heart(session.heartAverage),
                PhoneCalorieEstimator.estimate(session.activeMs, PhoneSettingsStore.weight(this))), 12, COLOR_MUTED, Gravity.START);
        footer.setMaxLines(2);
        footer.setLineSpacing(dp(2), 1.08f);
        card.addView(footer, fullWidthMargins(0, 0, 0, 0));
        return card;
    }

    private void addHistoryMetric(
            LinearLayout row, String label, String value, String unit, boolean accent) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(3), dp(7), dp(3), dp(6));
        tile.setBackground(rounded(COLOR_GREEN_PALE, 12, 0, 0));
        TextView labelView = text(label, 11, COLOR_MUTED, Gravity.CENTER);
        TextView valueView = text(value, 18,
                accent ? COLOR_GREEN : COLOR_TEXT, Gravity.CENTER);
        valueView.setTypeface(Typeface.DEFAULT_BOLD);
        TextView unitView = text(unit, 9,
                accent ? COLOR_GREEN : COLOR_MUTED, Gravity.CENTER);
        tile.addView(labelView, fullWidthMargins(0, 0, 0, 0));
        tile.addView(valueView, fullWidthMargins(0, 0, 0, 0));
        tile.addView(unitView, fullWidthMargins(0, 0, 0, 0));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        params.setMargins(dp(2), 0, dp(2), 0);
        row.addView(tile, params);
    }

    private void renderDetail(final SessionSummary session) {
        LinearLayout content = verticalContent();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = PhoneUi.detailActionButton(this, PhoneUi.DetailActionButton.BACK, "返回记录");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (externalDetailOnly) {
                    finish();
                    return;
                }
                selectedSession = null;
                renderCachedHistory();
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        final Button share = PhoneUi.detailActionButton(this,
                PhoneUi.DetailActionButton.SHARE, "生成本局运动战报并分享到其他应用");
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { generateAndShare(session, share); }
        });
        header.addView(share, new LinearLayout.LayoutParams(dp(48), dp(48)));
        final Button more = PhoneUi.detailActionButton(this,
                PhoneUi.DetailActionButton.MORE, "更多操作，删除记录或导出数据");
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                android.widget.PopupMenu menu = new android.widget.PopupMenu(MainActivity.this, more);
                menu.getMenu().add(0, 1, 0, "删除记录");
                menu.getMenu().add(0, 2, 1, "导出数据");
                menu.setOnMenuItemClickListener(new android.widget.PopupMenu.OnMenuItemClickListener() {
                    @Override public boolean onMenuItemClick(android.view.MenuItem item) {
                        if (item.getItemId() == 1) confirmDelete(session);
                        else chooseTcxExport(session);
                        return true;
                    }
                });
                menu.show();
            }
        });
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        moreParams.leftMargin = dp(8);
        header.addView(more, moreParams);
        content.addView(header, fullWidthMargins(0, 0, 0, 0));

        TextView title = text("本局数据", 24, COLOR_TEXT, Gravity.START);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title, fullWidthMargins(0, 0, 0, 3));
        TextView date = text(
                PhoneFormatter.formatDate(session.startedAtMs, TimeZone.getDefault()),
                15, COLOR_MUTED, Gravity.START);
        content.addView(date, fullWidthMargins(0, 0, 0, 14));

        addScoreHero(content, session.scoreUs, session.scoreOpponent);
        addKeyMetricGrid(content, session);

        if (!session.swingEvents.isEmpty()) {
            addSwingAnalysis(content, session);
            addSwingTrend(content, session);
        }


        addMetricCard(content, "本局概览",
                "活跃时间", PhoneFormatter.formatDuration(session.activeMs),
                "最快拍速", String.format(Locale.CHINA, "%.0f km/h", session.maxEstimatedSpeedKmh),
                "最大强度", String.format(Locale.CHINA, "%.1f 分", session.maxIntensity),
                "估算热量", String.format(Locale.CHINA, "%.1f kcal", PhoneCalorieEstimator.estimate(
                        session.activeMs, PhoneSettingsStore.weight(this))),
                "会话体重", session.weightKg + " kg");

        addMetricCard(content, "动作分类",
                "正手", session.forehand + " 次",
                "反手", session.backhand + " 次",
                "其他", session.other + " 次");

        addMetricCard(content, "回合",
                "回合数", session.rallyCount + " 个",
                "最长回合", session.longestRallySwings + " 拍",
                "结束时回合", session.currentRallySwings + " 拍");

        addMetricCard(content, "心率",
                "结束时", PhoneFormatter.heart(session.heartCurrent) + " bpm",
                "平均", PhoneFormatter.heart(session.heartAverage) + " bpm",
                "最高", PhoneFormatter.heart(session.heartMax) + " bpm");


        setScrollableContent(content);
    }

    private void addScoreHero(LinearLayout content, int us, int opponent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(rounded(COLOR_GREEN_PALE, 18, COLOR_GREEN, 1));
        addScoreSide(card, "我方", us, COLOR_GREEN);
        TextView separator = text(":", 24, COLOR_MUTED, Gravity.CENTER);
        separator.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(separator, new LinearLayout.LayoutParams(dp(40),
                ViewGroup.LayoutParams.MATCH_PARENT));
        addScoreSide(card, "对方", opponent, COLOR_ORANGE);
        content.addView(card, fullWidthMargins(0, 0, 0, 12));
    }

    private void addScoreSide(LinearLayout row, String label, int score, int color) {
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER);
        TextView labelView = text(label, 15, color, Gravity.CENTER);
        TextView scoreView = text(Integer.toString(score), 28, color, Gravity.CENTER);
        scoreView.setTypeface(Typeface.DEFAULT_BOLD);
        side.addView(labelView, fullWidthMargins(0, 0, 0, 0));
        side.addView(scoreView, fullWidthMargins(0, 0, 0, 0));
        row.addView(side, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
    }

    private void addKeyMetricGrid(LinearLayout content, SessionSummary session) {
        LinearLayout first = new LinearLayout(this);
        first.setOrientation(LinearLayout.HORIZONTAL);
        addDashboardMetric(first, "挥拍", Integer.toString(session.swings), "次", false);
        addDashboardMetric(first, "节奏",
                String.format(Locale.CHINA, "%.1f", session.cadencePerMinute),
                "次/分", false);
        content.addView(first, fullWidthMargins(0, 0, 0, 8));

        LinearLayout second = new LinearLayout(this);
        second.setOrientation(LinearLayout.HORIZONTAL);
        addDashboardMetric(second, "强度",
                String.format(Locale.CHINA, "%.1f", session.averageIntensity),
                "分", false);
        addDashboardMetric(second, "拍速",
                String.format(Locale.CHINA, "%.0f", session.averageEstimatedSpeedKmh),
                "km/h", true);
        content.addView(second, fullWidthMargins(0, 0, 0, 12));
    }

    private void addDashboardMetric(
            LinearLayout row, String label, String value, String unit, boolean accent) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(12), dp(13), dp(12), dp(12));
        tile.setBackground(rounded(COLOR_SURFACE, 16, Color.rgb(54, 67, 48), 1));
        TextView labelView = text(label, 13, COLOR_MUTED, Gravity.CENTER);
        TextView valueView = text(value, 24,
                accent ? COLOR_GREEN : COLOR_TEXT, Gravity.CENTER);
        valueView.setTypeface(Typeface.DEFAULT_BOLD);
        TextView unitView = text(unit, 11,
                accent ? COLOR_GREEN : COLOR_MUTED, Gravity.CENTER);
        tile.addView(labelView, fullWidthMargins(0, 0, 0, 0));
        tile.addView(valueView, fullWidthMargins(0, 0, 0, 0));
        tile.addView(unitView, fullWidthMargins(0, 0, 0, 0));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        params.setMargins(dp(4), 0, dp(4), 0);
        row.addView(tile, params);
    }

    private void addMetricCard(
            LinearLayout content, String heading, String... labelValuePairs) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(13));
        card.setBackground(rounded(COLOR_SURFACE, 18, 0, 0));
        card.setElevation(dp(1));

        TextView title = text(heading, 17, COLOR_TEXT, Gravity.START);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title, fullWidthMargins(0, 0, 0, 10));

        for (int index = 0; index + 1 < labelValuePairs.length; index += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            TextView label = text(labelValuePairs[index], 14, COLOR_MUTED, Gravity.START);
            TextView value = text(labelValuePairs[index + 1], 15, COLOR_TEXT, Gravity.END);
            value.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(label, weighted(1.2f));
            row.addView(value, weighted(1.0f));
            card.addView(row, fullWidthMargins(0, 0, 0, 8));
        }
        content.addView(card, fullWidthMargins(0, 0, 0, 11));
    }

    private void addSwingAnalysis(LinearLayout content, SessionSummary session) {
        PostMatchAnalysis.Result analysis = PostMatchAnalysis.analyze(
                session.swingEvents, session.activeMs);
        SwingEvent peak = analysis.peakSwing;
        String peakValue = peak == null ? "--" : String.format(
                Locale.CHINA, "%.1f 分 · %s", peak.intensity,
                formatActiveOffset(peak.activeOffsetMs));
        addMetricCard(content, "逐拍分析",
                "前半平均强度", String.format(
                        Locale.CHINA, "%.1f 分", analysis.firstHalfAverageIntensity),
                "后半平均强度", String.format(
                        Locale.CHINA, "%.1f 分", analysis.secondHalfAverageIntensity),
                "前半平均拍速", String.format(
                        Locale.CHINA, "%.0f km/h", analysis.firstHalfAverageSpeedKmh),
                "后半平均拍速", String.format(
                        Locale.CHINA, "%.0f km/h", analysis.secondHalfAverageSpeedKmh),
                "峰值挥拍", peakValue);
    }

    private void addSwingTrend(LinearLayout content, SessionSummary session) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(14), dp(12), dp(10));
        card.setBackground(rounded(COLOR_SURFACE, 18, 0, 0));
        TextView title = text("逐拍趋势", 17, COLOR_TEXT, Gravity.START);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title, fullWidthMargins(6, 0, 6, 4));
        SwingTrendView trend = new SwingTrendView(this);
        trend.setEvents(session.swingEvents);
        card.addView(trend, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(176)));
        if (session.swingEvents.size() > 256) {
            card.addView(text("趋势图为保证绘制流畅，仅显示前 256 拍；完整保存数为 "
                            + session.swingEvents.size() + " 拍。",
                    12, COLOR_MUTED, Gravity.START), fullWidthMargins(6, 4, 6, 0));
        }
        content.addView(card, fullWidthMargins(0, 0, 0, 11));
    }



    private static String formatActiveOffset(long activeOffsetMs) {
        long safeMs = Math.max(0L, activeOffsetMs);
        long hours = safeMs / 3_600_000L;
        long minutes = safeMs / 60_000L % 60L;
        long seconds = safeMs / 1_000L % 60L;
        long millis = safeMs % 1_000L;
        return hours > 0L
                ? String.format(Locale.CHINA, "%d:%02d:%02d.%03d",
                        hours, minutes, seconds, millis)
                : String.format(Locale.CHINA, "%02d:%02d.%03d",
                        minutes, seconds, millis);
    }

    private static final int REQUEST_SAVE_TCX = 610;
    private String pendingTcxXml;
    private String pendingTcxName;

    private void chooseTcxExport(final SessionSummary session) {
        chooseTcxExport(com.iamzz.picklewatch.phone.core.TcxExporter.export(session),
                com.iamzz.picklewatch.phone.core.TcxFileContract.fileName(session.startedAtMs));
    }

    private void chooseDayTcxExport(final SessionDayGroup day, final TimeZone zone, final Button action) {
        action.setEnabled(false);
        action.setContentDescription("正在准备当天导出数据");
        scanExecutor.execute(new Runnable() {
            @Override public void run() {
                try {
                    // UI history is capped at 500; export reads every valid record that day.
                    SessionDayGroup complete = null;
                    for (SessionDayGroup candidate : SessionDayGroup.group(
                            repository.list(System.currentTimeMillis()), zone)) {
                        if (candidate.dayStartMs == day.dayStartMs) { complete = candidate; break; }
                    }
                    if (complete == null) throw new IOException("当天已没有可导出的记录");
                    final String xml = com.iamzz.picklewatch.phone.core.TcxExporter.exportDay(complete);
                    final String name = com.iamzz.picklewatch.phone.core.TcxFileContract.dayFileName(complete.dayStartMs);
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            action.setEnabled(true);
                            action.setContentDescription("更多操作，导出当天数据");
                            chooseTcxExport(xml, name);
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            action.setEnabled(true);
                            action.setContentDescription("更多操作，导出当天数据");
                            tcxFailure(e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void chooseTcxExport(final String xml, final String name) {
        new AlertDialog.Builder(this).setTitle("导出数据")
                .setNegativeButton("取消", null)
                .setNeutralButton("保存文件", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        pendingTcxXml = xml;
                        pendingTcxName = name;
                        Intent save = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                        save.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        try { startActivityForResult(save, REQUEST_SAVE_TCX); }
                        catch (ActivityNotFoundException e) { pendingTcxXml = null;
                            Toast.makeText(MainActivity.this, "没有可用的文件保存应用", Toast.LENGTH_LONG).show(); }
                    }
                }).setPositiveButton("分享文件", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { shareTcx(xml, name); }
                }).show();
    }

    private void shareTcx(final String xml, final String name) {
        scanExecutor.execute(new Runnable() {
            @Override public void run() {
                try {
                    File root = new File(getCacheDir(), "tcx_exports");
                    if (!root.isDirectory() && !root.mkdirs()) throw new IOException("无法创建导出目录");
                    // Bound private temporary health-data retention; only generated export files live here.
                    File[] previous = root.listFiles();
                    if (previous != null) for (File old : previous) if (old.getName().endsWith(".tcx")) old.delete();
                    final File file = new File(root, name);
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                        out.write(xml.getBytes("UTF-8"));
                    }
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            Uri uri = new Uri.Builder().scheme("content").authority(TcxExportProvider.AUTHORITY)
                                    .appendPath("tcx").appendPath(file.getName()).build();
                            try { com.iamzz.picklewatch.phone.core.TcxFileContract.requireExact(file.getName(),
                                    TcxDirectoryExport.displayName(getContentResolver(), uri)); }
                            catch (IOException e) { tcxFailure(e.getMessage()); return; }
                            Intent send = new Intent(Intent.ACTION_SEND).setType(com.iamzz.picklewatch.phone.core.TcxFileContract.MIME_TYPE);
                            send.putExtra(Intent.EXTRA_STREAM, uri);
                            send.putExtra(Intent.EXTRA_TEXT, "PickleWatch 运动数据");
                            send.setClipData(ClipData.newRawUri("TCX", uri));
                            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            try { startActivity(Intent.createChooser(send, "分享运动数据")); }
                            catch (ActivityNotFoundException e) { Toast.makeText(MainActivity.this,
                                    "没有可用于分享文件的应用", Toast.LENGTH_LONG).show(); }
                        }
                    });
                } catch (Exception e) { tcxFailure(); }
            }
        });
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_SAVE_TCX) return;
        final String xml = pendingTcxXml; pendingTcxXml = null;
        final String requestedName = pendingTcxName; pendingTcxName = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (xml == null || requestedName == null) { tcxFailure("导出请求在进程重建后丢失，请重新选择记录和目录；未创建文件"); return; } // Do not claim success after process recreation.
        final Uri tree = data.getData();
        scanExecutor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final String name = new TcxDirectoryExport(getContentResolver()).save(tree, requestedName, xml.getBytes("UTF-8"));
                    mainHandler.post(new Runnable() { @Override public void run() {
                        if (!activityDestroyed) Toast.makeText(MainActivity.this,
                                "已保存", Toast.LENGTH_SHORT).show();
                    }});
                } catch (Exception e) { tcxFailure(e.getMessage()); }
            }
        });
    }

    private void tcxFailure() { tcxFailure("TCX 导出或文件校验失败"); }

    private void tcxFailure(final String reason) {
        mainHandler.post(new Runnable() { @Override public void run() {
            if (!activityDestroyed) Toast.makeText(MainActivity.this,
                    reason + "；未确认保存成功", Toast.LENGTH_LONG).show();
        }});
    }

    private void generateAndShare(final SessionSummary session, final Button button) {
        button.setEnabled(false);
        button.setContentDescription("正在生成分享图，请稍候");
        scanExecutor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final File image = new ShareCardRenderer().render(
                            getApplicationContext(), session);
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            button.setEnabled(true);
                            button.setContentDescription("生成本局运动战报并分享到其他应用");
                            Uri uri = new Uri.Builder().scheme("content")
                                    .authority(ShareImageProvider.AUTHORITY)
                                    .appendPath("share").appendPath(image.getName()).build();
                            Intent send = new Intent(Intent.ACTION_SEND);
                            send.setType("image/png");
                            send.putExtra(Intent.EXTRA_STREAM, uri);
                            send.putExtra(Intent.EXTRA_TEXT, "我的 PickleWatch 匹克球运动记录");
                            send.setClipData(ClipData.newRawUri("PickleWatch 分享图", uri));
                            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            try {
                                startActivity(Intent.createChooser(send, "分享运动战报"));
                            } catch (ActivityNotFoundException exception) {
                                Toast.makeText(MainActivity.this,
                                        "没有可用于分享图片的应用", Toast.LENGTH_LONG).show();
                            }
                        }
                    });
                } catch (final IOException exception) {
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            button.setEnabled(true);
                            button.setContentDescription("生成本局运动战报并分享到其他应用");
                            Toast.makeText(MainActivity.this,
                                    "分享图生成失败", Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    private static String dayShareDescription(SessionDayGroup day) {
        return "合并生成当天 " + day.sessions.size() + " 局分享图";
    }

    private void generateAndShareDay(final SessionDayGroup day, final Button button) {
        button.setEnabled(false);
        button.setContentDescription("正在生成当天分享图");
        scanExecutor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final File image = new DailyShareCardRenderer().render(
                            getApplicationContext(), day);
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            button.setEnabled(true);
                            button.setContentDescription(dayShareDescription(day));
                            shareImage(image, "我的 PickleWatch 当天 "
                                    + day.sessions.size() + " 局匹克球运动记录");
                        }
                    });
                } catch (final IOException exception) {
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            button.setEnabled(true);
                            button.setContentDescription(dayShareDescription(day));
                            Toast.makeText(MainActivity.this,
                                    "当天分享图生成失败：" + exception.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    private void shareImage(File image, String shareText) {
        Uri uri = new Uri.Builder().scheme("content")
                .authority(ShareImageProvider.AUTHORITY)
                .appendPath("share").appendPath(image.getName()).build();
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("image/png");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_TEXT, shareText);
        send.setClipData(ClipData.newRawUri("PickleWatch 分享图", uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(send, "分享运动战报"));
        } catch (ActivityNotFoundException exception) {
            Toast.makeText(this, "没有可用于分享图片的应用", Toast.LENGTH_LONG).show();
        }
    }

    private void confirmDelete(final SessionSummary session) {
        new AlertDialog.Builder(this)
                .setTitle("删除这条记录？")
                .setMessage("删除后无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        deleteSession(session);
                    }
                }).show();
    }

    private void deleteSession(final SessionSummary session) {
        scanExecutor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final boolean deleted = repository.delete(session.id);
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            if (!deleted) {
                                Toast.makeText(MainActivity.this, "删除失败",
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            selectedSession = null;
                            Toast.makeText(MainActivity.this, "记录已删除",
                                    Toast.LENGTH_SHORT).show();
                            requestHistoryScan();
                        }
                    });
                } catch (final IOException exception) {
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (!activityDestroyed) Toast.makeText(MainActivity.this,
                                    "删除失败：" + exception.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    private void requestReceiving() {
        ArrayList<String> missing = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_SCAN);
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[missing.size()]),
                    REQUEST_RECEIVER_PERMISSIONS);
            return;
        }
        startReceiving();
    }

    private void startReceiving() {
        Intent intent = new Intent(this, ReceiverService.class);
        intent.setAction(ReceiverService.ACTION_START);
        startService(intent);
    }

    private LinearLayout verticalContent() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(10), dp(18), dp(30));
        content.setBackgroundColor(COLOR_BACKGROUND);
        return content;
    }

    private void setScrollableContent(LinearLayout content) {
        PhoneUi.setScrollableContent(this, content,
                externalDetailOnly ? PhoneUi.TAB_STATISTICS : PhoneUi.TAB_SYNC);
    }

    void showSyncHome() {
        pendingExternalSessionId = null;
        externalDetailOnly = false;
        selectedSession = null;
        renderCachedHistory();
    }

    private TextView text(String value, float sizeSp, int color, int gravity) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setGravity(gravity);
        view.setIncludeFontPadding(false);
        view.setFontFeatureSettings("tnum");
        return view;
    }

    private Button button(String label, int background, int foreground) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextColor(foreground);
        button.setTextSize(16);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setMinHeight(dp(52));
        button.setPadding(dp(14), dp(8), dp(14), dp(8));
        button.setBackground(rounded(background, 14, background == COLOR_SURFACE
                ? Color.rgb(57, 67, 51) : 0, 1));
        return button;
    }

    private GradientDrawable rounded(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0 && strokeDp > 0) {
            drawable.setStroke(dp(strokeDp), strokeColor);
        }
        return drawable;
    }

    private LinearLayout.LayoutParams fullWidthMargins(
            int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private LinearLayout.LayoutParams weighted(float weight) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
