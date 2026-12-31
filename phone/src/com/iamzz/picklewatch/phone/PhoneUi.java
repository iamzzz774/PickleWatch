package com.iamzz.picklewatch.phone;

import android.app.Activity;
import android.animation.ValueAnimator;
import com.iamzz.picklewatch.phone.core.PhonePull;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shared, dependency-free phone shell and PickleWatch visual tokens. */
final class PhoneUi {
    static final int TAB_SYNC = 0;
    static final int TAB_STATISTICS = 2;
    static final int TAB_SETTINGS = 3;

    static final int COLOR_BACKGROUND = Color.rgb(8, 12, 17);
    static final int COLOR_SURFACE = Color.rgb(20, 28, 38);
    static final int COLOR_SURFACE_RAISED = Color.rgb(32, 44, 58);
    static final int COLOR_BORDER = Color.rgb(43, 56, 70);
    static final int COLOR_TEXT = Color.rgb(247, 251, 239);
    static final int COLOR_MUTED = Color.rgb(161, 177, 192);
    static final int COLOR_GREEN = Color.rgb(223, 255, 63);
    static final int COLOR_GREEN_PALE = Color.rgb(24, 46, 48);
    static final int COLOR_ORANGE = Color.rgb(255, 202, 58);
    static final int COLOR_ON_ACCENT = Color.rgb(12, 14, 7);
    private static final int COLOR_NAV_INACTIVE = COLOR_MUTED;

    private PhoneUi() {}

    static android.graphics.drawable.GradientDrawable surface(Activity a, int color, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(a, radius));
        return d;
    }

    static void interactive(Activity a, View v, int color, int radius) {
        v.setStateListAnimator(null);
        v.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x30b5c9de), surface(a, color, radius), null));
    }

    static Button action(Activity a, String label, int background, int foreground) {
        Button b = new Button(a);
        b.setText(label); b.setTextSize(13); b.setAllCaps(false);
        b.setTextColor(new android.content.res.ColorStateList(
                new int[][] {new int[]{-android.R.attr.state_enabled}, new int[0]},
                new int[]{COLOR_MUTED, foreground}));
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setMinimumWidth(0); b.setMinWidth(0); b.setMinHeight(dp(a,48));
        b.setPadding(dp(a,8),dp(a,5),dp(a,8),dp(a,5));
        interactive(a,b,background == COLOR_SURFACE ? COLOR_SURFACE_RAISED : background,12);
        return b;
    }

    static TextView section(Activity a, String label) {
        TextView t = new TextView(a);
        t.setText(label); t.setTextSize(15); t.setTextColor(COLOR_TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD); t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable mark = surface(a,COLOR_GREEN,2);
        mark.setSize(dp(a,3),dp(a,13));
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(mark,null,null,null);
        t.setCompoundDrawablePadding(dp(a,8));
        return t;
    }

    static Button detailActionButton(Activity activity, int icon, String description) {
        Button button = new DetailActionButton(activity, icon);
        button.setContentDescription(description);
        button.setFocusable(true);
        button.setMinimumWidth(dp(activity, 48));
        button.setMinimumHeight(dp(activity, 48));
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48)));
        return button;
    }

    /** Original geometry, no vendor artwork. Native Buttons expose focus/click to accessibility. */
    static final class DetailActionButton extends Button {
        static final int BACK = 0, SHARE = 1, MORE = 2;
        private final int icon;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        DetailActionButton(Activity activity, int icon) {
            super(activity);
            this.icon = icon;
            setPadding(0, 0, 0, 0);
            setBackgroundColor(Color.TRANSPARENT);
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.translate(getWidth() / 2f, getHeight() / 2f);
            float unit = Math.min(getWidth(), getHeight()) / 48f;
            canvas.scale(unit, unit);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(isPressed() ? COLOR_SURFACE_RAISED : COLOR_SURFACE);
            canvas.drawCircle(0, 0, 16, paint);
            canvas.scale(.82f,.82f);
            paint.setColor(isEnabled() ? COLOR_TEXT : COLOR_MUTED);
            paint.setStrokeWidth(2);
            paint.setStrokeCap(Paint.Cap.ROUND);
            if (icon == MORE) {
                for (int y = -8; y <= 8; y += 8) canvas.drawCircle(0, y, 2, paint);
            } else if (icon == BACK) {
                canvas.drawLine(-10, 0, 10, 0, paint);
                canvas.drawLine(-10, 0, -2, -8, paint);
                canvas.drawLine(-10, 0, -2, 8, paint);
            } else {
                canvas.drawLine(-8, 0, 8, -9, paint);
                canvas.drawLine(-8, 0, 8, 9, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(-8, 0, 3.5f, paint);
                canvas.drawCircle(8, -9, 3.5f, paint);
                canvas.drawCircle(8, 9, 3.5f, paint);
            }
            canvas.restore();
        }
    }

    static void prepareWindow(Activity activity) {
        activity.getWindow().setStatusBarColor(COLOR_BACKGROUND);
        activity.getWindow().setNavigationBarColor(COLOR_BACKGROUND);
        if (Build.VERSION.SDK_INT >= 23) {
            activity.getWindow().getDecorView().setSystemUiVisibility(0);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            activity.getWindow().setDecorFitsSystemWindows(false);
        }
    }

    static void setScrollableContent(final Activity activity, LinearLayout content, final int activeTab) {
        setScrollableContent(activity, content, activeTab, null);
    }

    static void setScrollableContent(final Activity activity, LinearLayout content, final int activeTab,
            final MainActivity pullTarget) {
        final LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BACKGROUND);
        View header = null;
        if (content.getChildCount() > 0) {
            header = content.getChildAt(0);
            content.removeViewAt(0);
        }
        final View stickyHeader = header;
        final int stickyHeaderBaseTop = stickyHeader == null ? 0 : stickyHeader.getPaddingTop();
        final int toolbarHeight = dp(activity, PhoneInsetGeometry.TOOLBAR_HEIGHT_DP);
        if (stickyHeader != null) {
            if (stickyHeader instanceof TextView) {
                ((TextView) stickyHeader).setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            }
            stickyHeader.setPadding(dp(activity, PhoneInsetGeometry.TOOLBAR_HORIZONTAL_PADDING_DP),
                    stickyHeaderBaseTop,
                    dp(activity, PhoneInsetGeometry.TOOLBAR_HORIZONTAL_PADDING_DP),
                    stickyHeader.getPaddingBottom());
        }
        final ScrollView scroll = pullTarget == null ? new ScrollView(activity)
                : new PullScroll(pullTarget, (TextView) stickyHeader);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(true);
        scroll.setBackgroundColor(COLOR_BACKGROUND);
        if (stickyHeader != null) {
            stickyHeader.setBackgroundColor(COLOR_BACKGROUND);
            stickyHeader.setOnTouchListener(new View.OnTouchListener() {
                private long lastTap;
                private float downX, downY;
                @Override public boolean onTouch(View view, MotionEvent event) {
                    if (event.getAction() == MotionEvent.ACTION_DOWN) {
                        downX = event.getX(); downY = event.getY(); return true;
                    }
                    if (event.getAction() == MotionEvent.ACTION_UP) {
                        long now = android.os.SystemClock.uptimeMillis();
                        float dx = event.getX() - downX, dy = event.getY() - downY;
                        boolean tap = Math.abs(dx) < dp(activity, 18) && Math.abs(dy) < dp(activity, 18);
                        if (tap && PhoneScrollBehavior.isDoubleTap(lastTap, now, dx, dy)) {
                            scroll.smoothScrollTo(0, 0); lastTap = 0;
                        } else if (tap) {
                            lastTap = now;
                        } else {
                            lastTap = 0;
                        }
                        return true;
                    }
                    return true;
                }
            });
            root.addView(stickyHeader, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, toolbarHeight));
        }
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        final LinearLayout navigation = bottomNavigation(activity, activeTab);
        root.addView(navigation, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                int top = 0, bottom = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout());
                    top = bars.top; bottom = bars.bottom;
                } else if (Build.VERSION.SDK_INT >= 23) {
                    top = insets.getSystemWindowInsetTop();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                // Root is edge-to-edge: apply each inset exactly once. The sticky header
                // owns the top inset; the scrolling content never receives it.
                stickyHeaderPadding(stickyHeader, stickyHeaderBaseTop, top, toolbarHeight);
                navigationPadding(navigation, activity, bottom);
                root.setPadding(0, 0, 0, 0);
                return insets;
            }
        });
        activity.setContentView(root);
        root.requestApplyInsets();
    }

    static void refreshPull(View child) {
        for (android.view.ViewParent parent = child.getParent(); parent != null; parent = parent.getParent()) {
            if (parent instanceof PullScroll) { ((PullScroll)parent).refreshBusy(); break; }
        }
    }

    private static final class PullRing extends Drawable {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF(3,3,21,21);
        float progress, phase;
        boolean spinning;
        PullRing(int size) {
            setBounds(0,0,size,size);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(2.4f);
            ink.setStrokeCap(Paint.Cap.ROUND);
        }
        @Override public void draw(Canvas c) {
            c.save();
            float scale = getBounds().width()/24f;
            c.scale(scale,scale);
            ink.setColor(COLOR_BORDER);
            c.drawOval(oval,ink);
            ink.setColor(COLOR_GREEN);
            if (spinning) {
                float span = 130f - 65f*(float)Math.cos(phase*2*Math.PI);
                c.drawArc(oval,phase*360f-90f,span,false,ink);
                c.drawArc(oval,phase*360f+90f,32f,false,ink);
            } else {
                c.drawArc(oval,-90f,PhonePull.sweep(progress),false,ink);
                if (progress >= 1f) {
                    c.drawLine(8,12,11,15,ink);
                    c.drawLine(11,15,16,9,ink);
                }
            }
            c.restore();
        }
        @Override public void setAlpha(int a) { ink.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { ink.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class PullScroll extends ScrollView {
        private final com.iamzz.picklewatch.phone.core.PhonePull gesture = new com.iamzz.picklewatch.phone.core.PhonePull();
        private final MainActivity target;
        private final TextView title;
        private final float density;
        private boolean captured, vibrated;
        private final PullRing ring;
        private final ValueAnimator spin = ValueAnimator.ofFloat(0f,1f);
        private final ValueAnimator bounce = ValueAnimator.ofFloat(0f,1f);
        private float releaseOffset;

        private void label(String text, boolean show) {
            if (!text.contentEquals(title.getText())) title.setText(text);
            if (title.getCompoundDrawablesRelative()[0] != (show ? ring : null))
                title.setCompoundDrawablesRelative(show ? ring : null,null,null,null);
            title.invalidate();
        }
        private void refreshBusy() {
            boolean busy = ReceiverService.syncing() && isAttachedToWindow() && hasWindowFocus() && isShown();
            if (busy) {
                if (captured) { gesture.cancel(); recoil(); }
                ring.spinning = true;
                label("同步中",true);
                if (!spin.isStarted()) spin.start();
            } else {
                spin.cancel(); ring.spinning = false;
                if (!captured || !gesture.ready() && gesture.fraction()==0) label("同步",false);
            }
        }
        private void recoil() {
            if (getChildCount()==0 || bounce.isStarted()) return;
            releaseOffset = getChildAt(0).getTranslationY();
            if (releaseOffset>0) bounce.start();
        }
        private void clearAnimations() {
            spin.cancel(); bounce.cancel(); ring.spinning=false;
            if (getChildCount()>0) getChildAt(0).setTranslationY(0f);
            resetPull();
        }

        PullScroll(MainActivity activity, TextView header) {
            super(activity);
            target = activity; title = header;
            setOverScrollMode(OVER_SCROLL_NEVER);
            ring = new PullRing(dp(activity,20));
            title.setCompoundDrawablePadding(dp(activity,8));
            spin.setDuration(920L);
            spin.setRepeatCount(ValueAnimator.INFINITE);
            spin.setInterpolator(new android.view.animation.LinearInterpolator());
            spin.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator v) {
                    ring.phase = v.getAnimatedFraction(); title.invalidate();
                }
            });
            bounce.setDuration(220L);
            bounce.setInterpolator(new android.view.animation.LinearInterpolator());
            bounce.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator v) {
                    if (getChildCount()>0) getChildAt(0).setTranslationY(releaseOffset * PhonePull.recoil(v.getAnimatedFraction()));
                }
            });
            density = getResources().getDisplayMetrics().density;
        }
        private void resetPull() {
            gesture.cancel(); captured = vibrated = false;
            if (!ring.spinning) label("同步",false);
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow(); refreshBusy();
        }
        @Override protected void onDetachedFromWindow() {
            clearAnimations(); super.onDetachedFromWindow();
        }
        @Override public void onWindowFocusChanged(boolean focused) {
            super.onWindowFocusChanged(focused);
            if (!focused) clearAnimations(); else refreshBusy();
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            float x = e.getX()/density, y = e.getY()/density;
            if (action == MotionEvent.ACTION_DOWN) {
                bounce.cancel(); getChildAt(0).setTranslationY(0f);
                resetPull(); gesture.down(!ReceiverService.syncing() && !canScrollVertically(-1) && getScrollY() == 0, x, y);
            } else if (e.getPointerCount() != 1 || action == MotionEvent.ACTION_CANCEL) {
                gesture.cancel(); recoil();
                if (!ring.spinning) label("同步",false);
                if (captured) return true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (!captured && canScrollVertically(-1)) gesture.cancel();
                if (gesture.move(x,y)) {
                    if (!captured) {
                        MotionEvent cancel = MotionEvent.obtain(e);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel); cancel.recycle(); captured = true;
                    }
                    if (gesture.ready() && !vibrated) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                        vibrated = true;
                    }
                    getChildAt(0).setTranslationY(density*gesture.offset());
                    ring.progress = gesture.fraction();
                    label(gesture.ready() ? "松手同步" : "下拉同步",true);
                } else if (captured && !ring.spinning) { recoil(); label("同步",false); }
            } else if (action == MotionEvent.ACTION_UP && captured) {
                boolean send = gesture.release(x,y);
                recoil();
                resetPull();
                if (send) target.pullFromWatch();
                return true;
            }
            return captured || super.dispatchTouchEvent(e);
        }
    }

    private static void stickyHeaderPadding(View header, int baseTop, int topInset, int toolbarHeight) {
        if (header == null) return;
        int inset = Math.max(0, topInset);
        header.setPadding(dpForView(header, PhoneInsetGeometry.TOOLBAR_HORIZONTAL_PADDING_DP),
                baseTop + inset,
                dpForView(header, PhoneInsetGeometry.TOOLBAR_HORIZONTAL_PADDING_DP),
                header.getPaddingBottom());
        ViewGroup.LayoutParams params = header.getLayoutParams();
        if (params != null) {
            params.height = PhoneInsetGeometry.toolbarHeight(toolbarHeight, inset);
            header.setLayoutParams(params);
        }
    }

    private static int dpForView(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    private static void navigationPadding(View navigation, Activity activity, int bottomInset) {
        navigation.setPadding(dp(activity, 12), dp(activity, 4),
                dp(activity, 12), dp(activity, 4) + bottomInset);
    }

    private static LinearLayout bottomNavigation(
            final Activity activity, final int activeTab) {
        LinearLayout navigation = new LinearLayout(activity);
        navigation.setOrientation(LinearLayout.HORIZONTAL);
        navigation.setGravity(Gravity.CENTER);
        navigation.setPadding(dp(activity, 12), dp(activity, 4),
                dp(activity, 12), dp(activity, 4));
        navigation.setBackgroundColor(COLOR_BACKGROUND);

        addTab(activity, navigation, "同步", NavIconDrawable.SYNC, TAB_SYNC, activeTab);
        addTab(activity, navigation, "统计", NavIconDrawable.STATISTICS,
                TAB_STATISTICS, activeTab);
        addTab(activity, navigation, "设置", NavIconDrawable.SETTINGS,
                TAB_SETTINGS, activeTab);
        return navigation;
    }

    private static void addTab(
            final Activity activity,
            LinearLayout navigation,
            String label,
            int icon,
            final int tab,
            final int activeTab) {
        boolean selected = tab == activeTab;
        LinearLayout button = new LinearLayout(activity);
        button.setOrientation(LinearLayout.HORIZONTAL);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(activity, 8), dp(activity, 6),
                dp(activity, 8), dp(activity, 5));
        if (selected) button.setBackground(surface(activity, COLOR_GREEN_PALE, 16));
        else button.setBackgroundColor(Color.TRANSPARENT);
        button.setClickable(true);
        button.setFocusable(true);
        button.setSelected(selected);
        button.setContentDescription(label + (selected ? "，当前页面" : ""));

        int foreground = selected ? COLOR_GREEN : COLOR_NAV_INACTIVE;
        ImageView image = new ImageView(activity);
        image.setImageDrawable(new NavIconDrawable(icon, foreground, dp(activity, 20)));
        image.setContentDescription(null);
        button.addView(image, new LinearLayout.LayoutParams(
                dp(activity, 20), dp(activity, 20)));

        TextView text = new TextView(activity);
        text.setText(label);
        text.setTextSize(12);
        text.setTextColor(foreground);
        text.setGravity(Gravity.CENTER);
        text.setIncludeFontPadding(false);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        textParams.leftMargin = dp(activity, 6);
        button.addView(text, textParams);

        button.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                navigate(activity, activeTab, tab);
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, dp(activity, 48), 1f);
        params.setMargins(dp(activity, 4), 0, dp(activity, 4), 0);
        navigation.addView(button, params);
    }

    private static void navigate(Activity activity, int activeTab, int destination) {
        if (destination == activeTab) {
            if (activity instanceof MainActivity && activeTab == TAB_STATISTICS) {
                finishWithoutAnimation(activity);
            }
            return;
        }

        if (destination == TAB_SYNC && activity instanceof MainActivity) {
            ((MainActivity) activity).showSyncHome();
            return;
        }

        Class<?> target = destination == TAB_SYNC ? MainActivity.class
                : destination == TAB_STATISTICS ? StatisticsActivity.class
                : SettingsActivity.class;
        Intent intent = new Intent(activity, target);
        if (destination == TAB_SYNC) {
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        }
        activity.startActivity(intent);
        activity.overridePendingTransition(0, 0);

        boolean rootSync = activity instanceof MainActivity && activeTab == TAB_SYNC;
        if (!rootSync) finishWithoutAnimation(activity);
    }

    private static void finishWithoutAnimation(Activity activity) {
        activity.finish();
        activity.overridePendingTransition(0, 0);
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    /** Small vector-like navigation icons drawn with the Android platform Canvas only. */
    private static final class NavIconDrawable extends Drawable {
        static final int SYNC = 0;
        static final int STATISTICS = 2;
        static final int SETTINGS = 3;

        private final int icon;
        private final int size;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        NavIconDrawable(int icon, int color, int size) {
            this.icon = icon;
            this.size = size;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, size / 11f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void draw(Canvas canvas) {
            float width = getBounds().width();
            float height = getBounds().height();
            float scale = Math.min(width, height) / 24f;
            float left = getBounds().left + (width - 24f * scale) / 2f;
            float top = getBounds().top + (height - 24f * scale) / 2f;
            int checkpoint = canvas.save();
            canvas.translate(left, top);
            canvas.scale(scale, scale);
            paint.setStrokeWidth(2f);
            paint.setStyle(Paint.Style.STROKE);
            if (icon == SYNC) {
                drawSync(canvas);

            } else if (icon == STATISTICS) {
                drawStatistics(canvas);
            } else {
                drawSettings(canvas);
            }
            canvas.restoreToCount(checkpoint);
        }

        private void drawSync(Canvas canvas) {
            RectF arc = new RectF(4f, 4f, 20f, 20f);
            canvas.drawArc(arc, 205f, 205f, false, paint);
            canvas.drawLine(4.2f, 8.2f, 4.1f, 3.8f, paint);
            canvas.drawLine(4.2f, 8.2f, 8.6f, 8.1f, paint);
            canvas.drawArc(arc, 25f, 205f, false, paint);
            canvas.drawLine(19.8f, 15.8f, 19.9f, 20.2f, paint);
            canvas.drawLine(19.8f, 15.8f, 15.4f, 15.9f, paint);
        }

        private void drawStatistics(Canvas canvas) {
            canvas.drawLine(4f, 20f, 20f, 20f, paint);
            canvas.drawLine(4f, 20f, 4f, 10f, paint);
            canvas.drawLine(8f, 20f, 8f, 13f, paint);
            canvas.drawLine(12f, 20f, 12f, 8f, paint);
            canvas.drawLine(16f, 20f, 16f, 11f, paint);
            canvas.drawLine(20f, 20f, 20f, 4f, paint);
        }

        private void drawSettings(Canvas canvas) {
            canvas.drawCircle(12f, 12f, 3.2f, paint);
            canvas.drawCircle(12f, 12f, 7.1f, paint);
            for (int index = 0; index < 8; index++) {
                double angle = Math.PI * index / 4d;
                float innerX = 12f + (float) Math.cos(angle) * 7.2f;
                float innerY = 12f + (float) Math.sin(angle) * 7.2f;
                float outerX = 12f + (float) Math.cos(angle) * 9.2f;
                float outerY = 12f + (float) Math.sin(angle) * 9.2f;
                canvas.drawLine(innerX, innerY, outerX, outerY, paint);
            }
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override public int getIntrinsicWidth() {
            return size;
        }

        @Override public int getIntrinsicHeight() {
            return size;
        }
    }
}