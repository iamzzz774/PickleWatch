package com.iamzz.picklewatch.phone;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.iamzz.picklewatch.phone.core.PhoneFormatter;
import com.iamzz.picklewatch.phone.core.SessionDayGroup;
import com.iamzz.picklewatch.phone.core.SessionRepository;
import com.iamzz.picklewatch.phone.core.SessionSummary;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Independent calendar-first statistics page. */
public final class StatisticsActivity extends Activity {
    private static final int COLOR_BACKGROUND = PhoneUi.COLOR_BACKGROUND;
    private static final int COLOR_SURFACE = PhoneUi.COLOR_SURFACE;
    private static final int COLOR_TEXT = PhoneUi.COLOR_TEXT;
    private static final int COLOR_MUTED = PhoneUi.COLOR_MUTED;
    private static final int COLOR_GREEN = PhoneUi.COLOR_GREEN;
    private static final int COLOR_ON_ACCENT = PhoneUi.COLOR_ON_ACCENT;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private List<SessionSummary> sessions = Collections.emptyList();
    private List<SessionDayGroup> days = Collections.emptyList();
    private Calendar displayedMonth;
    private long selectedDayStartMs = -1L;
    private boolean destroyed;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PhoneUi.prepareWindow(this);
        displayedMonth = Calendar.getInstance();
        displayedMonth.set(Calendar.DAY_OF_MONTH, 1);
        normalizeDay(displayedMonth);
        renderLoading();
        executor.execute(new Runnable() {
            @Override public void run() {
                SessionRepository.HistorySnapshot snapshot = new SessionRepository(getFilesDir())
                        .listNewest(System.currentTimeMillis(), SessionRepository.MAX_RECORDS);
                final List<SessionSummary> loaded = snapshot.sessions;
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        if (destroyed) return;
                        sessions = loaded;
                        days = SessionDayGroup.group(loaded, TimeZone.getDefault(),
                                PhoneSettingsStore.weight(StatisticsActivity.this));
                        if (!days.isEmpty()) {
                            selectedDayStartMs = days.get(0).dayStartMs;
                            displayedMonth.setTimeInMillis(selectedDayStartMs);
                            displayedMonth.set(Calendar.DAY_OF_MONTH, 1);
                            normalizeDay(displayedMonth);
                        } else {
                            selectedDayStartMs = dayStart(System.currentTimeMillis());
                        }
                        renderStatistics();
                    }
                });
            }
        });
    }

    @Override protected void onStart() {
        super.onStart();
        ReceiverService.activityStarted(this);
    }

    @Override protected void onDestroy() {
        destroyed = true;
        executor.shutdownNow();
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void renderLoading() {
        LinearLayout content = baseContent();
        TextView title = text("统计", 20, COLOR_TEXT, Gravity.START);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title, fullWidthMargins(0, 0, 0, 8));
        content.addView(text("正在读取本地记录…", 15, COLOR_MUTED, Gravity.CENTER),
                fullWidthMargins(0, 18, 0, 0));
        setScrollable(content);
    }

    private void renderStatistics() {
        LinearLayout content = baseContent();
        TextView title = text("统计", 20, COLOR_TEXT, Gravity.START);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title, fullWidthMargins(0, 0, 0, 8));

        LinearLayout monthHeader = new LinearLayout(this);
        monthHeader.setOrientation(LinearLayout.HORIZONTAL);
        monthHeader.setGravity(Gravity.CENTER_VERTICAL);
        Button previous = button("‹", COLOR_SURFACE, COLOR_GREEN);
        Button next = button("›", COLOR_SURFACE, COLOR_GREEN);
        previous.setTextSize(21); next.setTextSize(21);
        TextView monthTitle = text(new SimpleDateFormat("yyyy年M月", Locale.CHINA)
                .format(displayedMonth.getTime()), 16, COLOR_TEXT, Gravity.CENTER);
        monthTitle.setTypeface(Typeface.DEFAULT_BOLD);
        monthHeader.addView(previous, new LinearLayout.LayoutParams(dp(48), dp(48)));
        monthHeader.addView(monthTitle, weighted(1f));
        monthHeader.addView(next, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout calendar = new LinearLayout(this);
        calendar.setOrientation(LinearLayout.VERTICAL);
        calendar.setBackground(PhoneUi.surface(this,COLOR_SURFACE,16));
        calendar.setPadding(dp(5),dp(5),dp(5),dp(6));
        calendar.addView(monthHeader, fullWidthMargins(0, 0, 0, 7));
        previous.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { displayedMonth.add(Calendar.MONTH, -1); renderStatistics(); }
        });
        next.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { displayedMonth.add(Calendar.MONTH, 1); renderStatistics(); }
        });

        addWeekdayRow(calendar);
        addCalendar(calendar);
        content.addView(calendar,fullWidthMargins(0,0,0,0));
        addSelectedDay(content);
        setScrollable(content);
    }

    private void addWeekdayRow(LinearLayout content) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (String label : new String[]{"日", "一", "二", "三", "四", "五", "六"}) {
            row.addView(text(label, 12, COLOR_MUTED, Gravity.CENTER), weighted(1f));
        }
        content.addView(row, fullWidthMargins(0, 0, 0, 4));
    }

    private void addCalendar(LinearLayout content) {
        Map<Long, SessionDayGroup> dayMap = new HashMap<Long, SessionDayGroup>();
        for (SessionDayGroup day : days) dayMap.put(Long.valueOf(day.dayStartMs), day);
        Calendar first = (Calendar) displayedMonth.clone();
        first.set(Calendar.DAY_OF_MONTH, 1);
        int sundayOffset = first.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY;
        int maximumDay = first.getActualMaximum(Calendar.DAY_OF_MONTH);
        int cells = ((sundayOffset + maximumDay + 6) / 7) * 7;
        int dayNumber = 1;
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(7);
        grid.setRowCount(cells / 7);
        grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        grid.setUseDefaultMargins(false);
        for (int position = 0; position < cells; position++) {
            View cellView;
            if (position < sundayOffset || dayNumber > maximumDay) {
                cellView = new View(this);
            } else {
                final Calendar date = (Calendar) first.clone();
                date.set(Calendar.DAY_OF_MONTH, dayNumber++);
                final long start = date.getTimeInMillis();
                SessionDayGroup stats = dayMap.get(Long.valueOf(start));
                LinearLayout dayCell = new LinearLayout(this);
                dayCell.setOrientation(LinearLayout.VERTICAL);
                dayCell.setGravity(Gravity.CENTER);
                dayCell.setPadding(dp(1), dp(2), dp(1), dp(1));
                boolean selected = start == selectedDayStartMs;
                PhoneUi.interactive(this,dayCell,selected ? COLOR_GREEN : stats == null ? Color.TRANSPARENT : PhoneUi.COLOR_GREEN_PALE,12);
                TextView number = text(Integer.toString(date.get(Calendar.DAY_OF_MONTH)),
                        13, selected ? COLOR_ON_ACCENT : COLOR_TEXT, Gravity.CENTER);
                if (selected || stats != null) number.setTypeface(Typeface.DEFAULT_BOLD);
                dayCell.addView(number, fullWidthMargins(0, 0, 0, 1));
                String summary = stats == null ? ""
                        : stats.sessions.size() + "局 · "
                                + stats.totalWins + ":" + stats.totalLosses;
                dayCell.setContentDescription(new SimpleDateFormat("M月d日",Locale.CHINA).format(date.getTime()) + " " + summary);
                dayCell.setSelected(selected);
                TextView score = text(stats == null ? "" : stats.sessions.size() + "局", 11,
                        selected ? COLOR_ON_ACCENT : stats == null ? COLOR_MUTED : COLOR_GREEN,
                        Gravity.CENTER);
                score.setSingleLine(true);
                if (stats == null) score.setVisibility(View.GONE);
                dayCell.addView(score, fullWidthMargins(0, 0, 0, 0));
                dayCell.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        selectedDayStartMs = start;
                        renderStatistics();
                    }
                });
                cellView = dayCell;
            }
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 0;
            params.height = Math.max(dp(48), Math.round(34 * getResources().getDisplayMetrics().scaledDensity));
            params.columnSpec = GridLayout.spec(position % 7, 1f);
            params.rowSpec = GridLayout.spec(position / 7);
            params.setMargins(dp(1), dp(1), dp(1), dp(1));
            grid.addView(cellView, params);
        }
        content.addView(grid, fullWidthMargins(0, 0, 0, 0));
    }

    private void addSelectedDay(LinearLayout content) {
        SessionDayGroup selected = null;
        for (SessionDayGroup day : days) {
            if (day.dayStartMs == selectedDayStartMs) { selected = day; break; }
        }
        String date = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA)
                .format(new Date(selectedDayStartMs));
        TextView title = PhoneUi.section(this,date);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title, fullWidthMargins(0, 14, 0, 8));

        int sessionCount = selected == null ? 0 : selected.sessions.size();
        String winLossScore = selected == null ? "0 : 0"
                : selected.totalWins + " : " + selected.totalLosses;
        LinearLayout totals = new LinearLayout(this);
        totals.setOrientation(LinearLayout.HORIZONTAL);
        addDayTotal(totals, "总局数", Integer.toString(sessionCount), "局", false);
        addDayTotal(totals, "胜 / 负", winLossScore, "", true);
        content.addView(totals, fullWidthMargins(0, 0, 0, 16));

        TextView listTitle = text("当日单局", 14, COLOR_MUTED, Gravity.START);
        listTitle.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(listTitle, fullWidthMargins(0, 0, 0, 8));
        if (selected == null) {
            TextView empty = text("当天没有运动记录", 15, COLOR_MUTED, Gravity.CENTER);
            empty.setPadding(dp(18), dp(24), dp(18), dp(24));
            empty.setBackground(rounded(COLOR_SURFACE, 18, 0, 0));
            content.addView(empty, fullWidthMargins(0, 0, 0, 0));
            return;
        }
        for (final SessionSummary session : selected.sessions) {
            View card = sessionCard(session);
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    Intent intent = new Intent(StatisticsActivity.this, MainActivity.class);
                    intent.putExtra(MainActivity.EXTRA_SESSION_ID, session.id);
                    intent.putExtra(MainActivity.EXTRA_DETAIL_ONLY, true);
                    startActivity(intent);
                }
            });
            content.addView(card, fullWidthMargins(0, 0, 0, 10));
        }
    }

    private void addDayTotal(
            LinearLayout row, String label, String value, String unit, boolean accent) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(10), dp(9), dp(10), dp(9));
        tile.setBackground(PhoneUi.surface(this, accent ? PhoneUi.COLOR_GREEN_PALE : COLOR_SURFACE, 13));
        tile.addView(text(label, 12, COLOR_MUTED, Gravity.CENTER),
                fullWidthMargins(0, 0, 0, 3));
        TextView number = text(value + (unit.length() == 0 ? "" : " " + unit),
                18, accent ? COLOR_GREEN : COLOR_TEXT, Gravity.CENTER);
        number.setTypeface(Typeface.DEFAULT_BOLD);
        tile.addView(number, fullWidthMargins(0, 0, 0, 0));
        LinearLayout.LayoutParams params = weighted(1f);
        params.setMargins(dp(4), 0, dp(4), 0);
        row.addView(tile, params);
    }


    private View sessionCard(SessionSummary session) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        PhoneUi.interactive(this,card,COLOR_SURFACE,14);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView time = text(new SimpleDateFormat("HH:mm", Locale.CHINA)
                .format(new Date(session.startedAtMs)), 16, COLOR_TEXT, Gravity.START);
        time.setTypeface(Typeface.DEFAULT_BOLD);
        TextView score = text(session.scoreUs + " : " + session.scoreOpponent,
                18, COLOR_GREEN, Gravity.END);
        score.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(time, weighted(1f)); top.addView(score, weighted(1f));
        card.addView(top, fullWidthMargins(0, 0, 0, 7));
        String metrics = PhoneFormatter.formatDuration(session.activeMs)
                + "  ·  挥拍 " + session.swings + " 次  ·  球速 "
                + String.format(Locale.CHINA, "%.1f km/h", session.averageEstimatedSpeedKmh);
        card.addView(text(metrics, 13, COLOR_MUTED, Gravity.START),
                fullWidthMargins(0, 0, 0, 0));
        card.setClickable(true); card.setFocusable(true);
        return card;
    }

    private static void normalizeDay(Calendar calendar) {
        calendar.set(Calendar.HOUR_OF_DAY, 0); calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0); calendar.set(Calendar.MILLISECOND, 0);
    }

    private long dayStart(long value) {
        Calendar calendar = Calendar.getInstance(); calendar.setTimeInMillis(value);
        normalizeDay(calendar); return calendar.getTimeInMillis();
    }

    private LinearLayout baseContent() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(5), dp(14), dp(18));
        content.setBackgroundColor(COLOR_BACKGROUND);
        return content;
    }

    private void setScrollable(LinearLayout content) {
        PhoneUi.setScrollableContent(this, content, PhoneUi.TAB_STATISTICS);
    }

    private TextView text(String value, float size, int color, int gravity) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size);
        view.setTextColor(color); view.setGravity(gravity); view.setIncludeFontPadding(false);
        return view;
    }

    private Button button(String label, int background, int foreground) {
        return PhoneUi.action(this, label, background, foreground);
    }

    private GradientDrawable rounded(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable(); drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) drawable.setStroke(dp(strokeDp), strokeColor);
        return drawable;
    }

    private LinearLayout.LayoutParams fullWidthMargins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(l), dp(t), dp(r), dp(b)); return params;
    }

    private LinearLayout.LayoutParams weighted(float weight) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}