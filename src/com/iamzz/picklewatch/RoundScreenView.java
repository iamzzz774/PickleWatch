package com.iamzz.picklewatch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import com.iamzz.picklewatch.core.RoundInteraction;
import com.iamzz.picklewatch.core.HomeSyncFeedback;
import com.iamzz.picklewatch.core.RoundInteraction.Result;
import com.iamzz.picklewatch.core.RoundInteraction.Kind;
import com.iamzz.picklewatch.core.RoundGeometry.Box;
import com.iamzz.picklewatch.core.RoundScreen;
import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.WatchRoundPages;
import java.util.HashMap;
import java.util.Map;

/** Android adapter for the SAME measured production renderer used offline.
 * Paints and hits use dp->px only; there is no visual-only Canvas transform. */
public final class RoundScreenView extends View implements Surface {
    public interface Listener {
        void action(String id, boolean longPress);
        void page(int page);
        void holdCancelled();
    }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Bounds> measured = new HashMap<String, Bounds>();
    private final Rect ink = new Rect();
    private Canvas canvas;
    private Scene scene, previousScene, banner;
    private RoundScreen.Plan bannerPlan;
    private boolean bannerConsuming;
    private static final long PAGE_SLIDE_DURATION_MS = 220L;
    private Frame frame, outgoingFrame;
    private long slideStartedMs;
    private int slideDirection;
    private RoundScreen.Plan plan;
    private Listener listener;
    private double scroll = Double.NaN, previousScroll;
    private final RoundInteraction gesture = new RoundInteraction();
    private boolean pullThresholdNotified;
    private double reboundDistance;
    private long reboundStarted;
    private int sceneGeneration, gestureGeneration;
    private int accessibilityFocus = -1;
    private float density, fontDensity;
    private final Runnable transientEnd = new Runnable() {
        @Override public void run() { banner = null; bannerPlan = null; restoreTransient(); invalidate(); }
    };
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!gesture.timed()) return;
            handle(gesture.tick(SystemClock.uptimeMillis(), ViewConfiguration.getLongPressTimeout()));
            invalidate();
            if (gesture.timed()) handler.postDelayed(this, 16);
        }
    };
    public RoundScreenView(Context context) {
        super(context);
        setBackgroundColor(0xff000000);
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        updateDensity();
    }
    public void setListener(Listener value) { listener = value; }
    public void setScene(Scene value) {
        if (previousScene != null) { previousScene = value; return; }
        displayScene(value);
    }
    private void displayScene(Scene value) {
        boolean same = scene != null && scene.name.equals(value.name);
        if (same && scene.homeSyncing != value.homeSyncing) cancelGesture(false);
        if (!same) {
            boolean fromActive = scene != null && ("active".equals(scene.name) || "active paused".equals(scene.name));
            boolean toActive = "active".equals(value.name) || "active paused".equals(value.name);
            boolean fromControls = scene != null && "controls".equals(scene.name);
            boolean toControls = "controls".equals(value.name);
            if (frame != null && ((fromActive && toControls) || (fromControls && toActive))) {
                outgoingFrame = frame;
                slideStartedMs = SystemClock.uptimeMillis();
                slideDirection = toControls ? 1 : -1;
            } else {
                outgoingFrame = null;
                slideDirection = 0;
            }
        }
        scene = value;
        if (!same) { sceneGeneration++; scroll = Double.NaN; cancelGesture(false); }
        frame = null; plan = null;
        setContentDescription("匹克球记录。" + (value.accessibilityStatus != null ? value.accessibilityStatus : com.iamzz.picklewatch.core.WorkoutStatusArcs.legend(value.status)));
        invalidate();
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
    }
    /** A safe, readable app toast. No OEM Toast sizing assumptions. */
    public void message(String value, boolean longer) {
        if (value.length() <= 32 && getWidth() > 0 && getHeight() > 0) {
            Scene shortMessage = WatchRoundPages.toast(value);
            try {
                RoundScreen.Plan messagePlan = RoundScreen.prepare(shortMessage,
                        getWidth() / (double) density, getHeight() / (double) density, this);
                if (messagePlan.maxScroll == 0) {
                    restoreTransient(); banner = shortMessage; bannerPlan = messagePlan;
                    handler.removeCallbacks(transientEnd);
                    handler.postDelayed(transientEnd, longer ? 6500 : 3500);
                    invalidate(); return;
                }
            } catch (IllegalArgumentException fontTooLarge) { /* Use readable scrolling message. */ }
        }
        banner = null; bannerPlan = null;
        if (previousScene == null) { previousScene = scene; previousScroll = scroll; }
        Scene toast = WatchRoundPages.message(value);
        displayScene(toast);
        handler.removeCallbacks(transientEnd);
        handler.postDelayed(transientEnd, longer ? 6500 : 3500);
    }
    private void restoreTransient() {
        if (previousScene == null) return;
        Scene prior = previousScene;
        previousScene = null;
        setScene(prior); scroll = previousScroll; invalidate();
    }
    private void updateDensity() {
        float d = getResources().getDisplayMetrics().density;
        float f = getResources().getDisplayMetrics().scaledDensity;
        if (d != density || f != fontDensity) { density = d; fontDensity = f; measured.clear(); plan = null; banner = null; bannerPlan = null; cancelGesture(false); }
    }
    private void prepare(double size, boolean bold) {
        paint.setTextSize((float) size * fontDensity);
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setStyle(Paint.Style.FILL);
    }
    @Override public Bounds measure(String text, double size, boolean bold) {
        String key = size + ":" + bold + ":" + text;
        Bounds b = measured.get(key);
        if (b != null) return b;
        if (text.length() == 1 && text.charAt(0) >= '\ue000' && text.charAt(0) <= '\ue005') {
            b = new Bounds(0, -size, size, 0); measured.put(key, b); return b;
        }
        prepare(size, bold);
        paint.getTextBounds(text, 0, text.length(), ink);
        Paint.FontMetrics fm = paint.getFontMetrics();
        // Union of advance, actual glyph bbox and actual ascent/descent. This
        // includes negative bearings, accents, emoji fallback and descenders.
        b = new Bounds(Math.min(0, ink.left) / density,
                Math.min(fm.ascent, ink.top) / density,
                Math.max(paint.measureText(text), ink.right) / density,
                Math.max(fm.descent, ink.bottom) / density);
        if (measured.size() > 2048) measured.clear();
        measured.put(key, b); return b;
    }
    private RectF pixels(Box box) {
        return new RectF((float) box.left * density, (float) box.top * density,
                (float) box.right * density, (float) box.bottom * density);
    }
    @Override public void clip(Box box) { canvas.save(); canvas.clipRect(pixels(box)); }
    @Override public void unclip() { canvas.restore(); }
    @Override public void arc(double cx,double cy,double radius,double start,double sweep,int color) {
        paint.setStyle(Paint.Style.STROKE);paint.setColor(color);paint.setStrokeWidth(4*density);
        paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawArc(pixels(new Box(cx-radius,cy-radius,cx+radius,cy+radius)),(float)start,(float)sweep,false,paint);
        paint.setStrokeCap(Paint.Cap.BUTT);paint.setStyle(Paint.Style.FILL);
    }
    @Override public void triangle(double x1,double y1,double x2,double y2,double x3,double y3,int color) {
        android.graphics.Path p=new android.graphics.Path();
        p.moveTo((float)x1*density,(float)y1*density);p.lineTo((float)x2*density,(float)y2*density);
        p.lineTo((float)x3*density,(float)y3*density);p.close();
        paint.setStyle(Paint.Style.FILL);paint.setColor(color);canvas.drawPath(p,paint);
    }
    @Override public void rectangle(Box box, int color, double radius) {
        paint.setStyle(Paint.Style.FILL); paint.setColor(color);
        RectF r = pixels(box);
        if (radius < 0) canvas.drawOval(r, paint);
        else canvas.drawRoundRect(r, (float) radius * density, (float) radius * density, paint);
    }
    @Override public void text(String value, double x, double baseline, double sp, boolean bold, int color) {
        if (value.length() == 1 && value.charAt(0) >= '\ue000' && value.charAt(0) <= '\ue005') {
            int code = value.charAt(0) - '\ue000';
            paint.setColor(color); paint.setStrokeWidth(density);
            paint.setStyle((code & 1) == 1 ? Paint.Style.FILL : Paint.Style.STROKE);
            float l = (float)x * density, top = (float)(baseline-sp) * density, unit = (float)sp * density;
            Path icon = new Path();
            if (code / 2 == 0) {
                icon.moveTo(l+unit*.6f,top); icon.lineTo(l+unit*.15f,top+unit*.55f);
                icon.lineTo(l+unit*.45f,top+unit*.55f); icon.lineTo(l+unit*.3f,top+unit);
                icon.lineTo(l+unit*.85f,top+unit*.4f); icon.lineTo(l+unit*.55f,top+unit*.4f); icon.close();
            } else if (code / 2 == 1) {
                icon.addOval(new RectF(l+unit*.05f,top+unit*.2f,l+unit*.95f,top+unit*.8f),Path.Direction.CW);
                icon.addOval(new RectF(l+unit*.25f,top,l+unit*.75f,top+unit),Path.Direction.CW);
            } else {
                icon.moveTo(l+unit*.5f,top+unit*.95f);
                icon.cubicTo(l-unit*.2f,top+unit*.35f,l+unit*.1f,top-unit*.1f,l+unit*.5f,top+unit*.25f);
                icon.cubicTo(l+unit*.9f,top-unit*.1f,l+unit*1.2f,top+unit*.35f,l+unit*.5f,top+unit*.95f);
            }
            canvas.drawPath(icon,paint); paint.setStyle(Paint.Style.FILL); return;
        }
        prepare(sp, bold); paint.setColor(color);
        canvas.drawText(value, (float) x * density, (float) baseline * density, paint);
    }
    @Override public void progress(Box box, double fraction, int color) {
        RectF r = pixels(box);
        r.inset(2 * density, 2 * density);
        Path p = new Path();
        // The measured target includes the stroke and all rectangle corners.
        float radius = Math.min(r.height() / 2, 24 * density);
        p.addRoundRect(r, radius, radius, Path.Direction.CW);
        PathMeasure pm = new PathMeasure(p, false);
        Path segment = new Path();
        pm.getSegment(0, (float) (fraction * pm.getLength()), segment, true);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3 * density);
        paint.setColor(color); canvas.drawPath(segment, paint); paint.setStyle(Paint.Style.FILL);
    }
    private Frame layoutFrame() {
        updateDensity();
        if (scene == null || getWidth() <= 0 || getHeight() <= 0) return null;
        if (plan == null) plan = RoundScreen.prepare(scene, getWidth() / (double) density,
                getHeight() / (double) density, this);
        frame = plan.frame(this, scroll);
        scroll = frame.scroll;
        return frame;
    }
    @Override protected void onDraw(Canvas target) {
        super.onDraw(target);
        Frame f = layoutFrame();
        if (f == null) return;
        canvas = target;
        int save = canvas.save();
        Path clip = new Path();
        clip.addCircle((float) f.circle.cx * density, (float) f.circle.cy * density,
                (float) (Math.min(f.circle.width,f.circle.height)/2) * density, Path.Direction.CW);
        canvas.clipPath(clip);
        if (outgoingFrame != null && slideDirection != 0) {
            float raw = Math.min(1f, Math.max(0f,
                    (SystemClock.uptimeMillis() - slideStartedMs) / (float) PAGE_SLIDE_DURATION_MS));
            float eased = 1f - (1f - raw) * (1f - raw) * (1f - raw);
            float widthPx = getWidth();
            int outSave = canvas.save();
            canvas.translate(slideDirection * widthPx * eased, 0f);
            RoundScreen.draw(outgoingFrame, this, "", 0);
            canvas.restoreToCount(outSave);
            int inSave = canvas.save();
            canvas.translate(-slideDirection * widthPx * (1f - eased), 0f);
            RoundScreen.draw(f, this, gesture.holdingId(), gesture.progress);
            canvas.restoreToCount(inSave);
            if (raw < 1f && isShown() && hasWindowFocus()) postInvalidateOnAnimation();
            else { outgoingFrame = null; slideDirection = 0; }
        } else {
            RoundScreen.draw(f, this, gesture.holdingId(), gesture.progress);
        }
        if (scene != null && "home".equals(scene.name) && previousScene == null) {
            long now=SystemClock.uptimeMillis();
            double pull=gesture.pullDistance();
            if (pull<=0) pull=HomeSyncFeedback.rebound(reboundDistance,now-reboundStarted);
            HomeSyncFeedback.draw(f,this,pull,scene.homeSyncing,now);
            // No timer owns the activity. Redraw only while actually visible.
            boolean rebounding=gesture.pullDistance()<=0 && pull>0;
            if ((scene.homeSyncing || rebounding) && isShown() && hasWindowFocus()) postInvalidateOnAnimation();
        }
        if (banner != null) {
            if (bannerPlan == null) bannerPlan = RoundScreen.prepare(banner,
                    getWidth() / (double) density, getHeight() / (double) density, this);
            RoundScreen.draw(bannerPlan.frame(this, 0), this, "", 0);
        }
        if (accessibilityFocus >= 0 && accessibilityFocus < f.cells.size()) {
            progress(f.cells.get(accessibilityFocus).box, 1, RoundScreen.WHITE);
        }
        canvas.restoreToCount(save); canvas = null;
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        if (w == oldw && h == oldh) return;
        frame = null; outgoingFrame = null; slideDirection = 0; plan = null; banner = null; bannerPlan = null; measured.clear(); cancelGesture(false);
    }
    public void scrollToRow(int index) {
        Frame f = layoutFrame();
        if (f != null && index >= 0 && index < f.centers.length) {
            scroll = f.centers[index]; invalidate();
        }
    }
    public void cancelPendingInput() { gestureGeneration++; cancelGesture(false); }
    private void parentIntercept(boolean disallow) {
        if (getParent()!=null) getParent().requestDisallowInterceptTouchEvent(disallow);
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) cancelPendingInput();
    }
    private void cancelGesture(boolean notify) {
        gestureGeneration++;
        boolean pending = gesture.timed();
        handler.removeCallbacks(ticker); gesture.cancel(); parentIntercept(false);
        pullThresholdNotified=false; reboundDistance=0;
        if (pending && notify && listener != null) listener.holdCancelled();
        invalidate();
    }
    private void handle(final Result result) {
        if (result.kind == Kind.PULL_DOWN) {
            if (scene != null && scene.pullToSync && previousScene == null) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                dispatch("sync_all", false);
            }
        } else if (result.kind == Kind.ARMED) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        else if (result.kind == Kind.LONG) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); dispatch(result.id, true);
        } else if (result.kind == Kind.HOLD_CANCEL) {
            if (listener != null) listener.holdCancelled();
        } else if (result.kind == Kind.HOLD_COMPLETE) {
            final int pageGeneration = sceneGeneration, pointerGeneration = gestureGeneration;
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (pageGeneration == sceneGeneration && pointerGeneration == gestureGeneration
                            && isAttachedToWindow()) dispatch(result.id, false);
                }
            }, 100);
        } else if (result.kind == Kind.ACTION) { performClick(); dispatch(result.id, false); }
        else if ((result.kind == Kind.SWIPE_LEFT || result.kind == Kind.SWIPE_RIGHT)
                && scene.footer != null && listener != null) {
            // Existing in-workout data/control paging is not a Back action.
            // Swipe right (left-to-right) opens controls; swipe left returns to data.
            listener.page(result.kind == Kind.SWIPE_RIGHT ? 1 : 0);
        } else if (result.kind == Kind.SWIPE_RIGHT) {
            if (previousScene != null) {
                handler.removeCallbacks(transientEnd);
                restoreTransient();
            } else dispatch("navigate_back", false);
        }
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        Frame f = layoutFrame();
        if (f == null) return false;
        double x = e.getX() / density, y = e.getY() / density;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            bannerConsuming = false;
            if (banner != null && bannerPlan != null) {
                for (PlacedCell c : bannerPlan.frame(this, 0).cells) if (c.contains(x,y)) {
                    banner = null; bannerPlan = null; handler.removeCallbacks(transientEnd);
                    bannerConsuming = true; invalidate(); break;
                }
            }
        }
        if (bannerConsuming) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) bannerConsuming = false;
            return true;
        }
        if (previousScene != null) {
            handler.removeCallbacks(transientEnd); handler.postDelayed(transientEnd, 6500);
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelGesture(false); gestureGeneration++;
                gesture.down(f,x,y,SystemClock.uptimeMillis(),
                        scene.pullToSync && previousScene == null);
                if (gesture.timed()) { parentIntercept(true); handler.post(ticker); invalidate(); }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                gestureGeneration++; cancelGesture(false); return true;
            case MotionEvent.ACTION_MOVE:
                Result move = gesture.move(f,x,y,ViewConfiguration.get(getContext()).getScaledTouchSlop()/density);
                scroll = gesture.scroll;
                if (gesture.pullDistance()>0) parentIntercept(true);
                if (gesture.pullReady() && !pullThresholdNotified) {
                    pullThresholdNotified=true;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    announceForAccessibility("松手同步");
                }
                // Scrolling quietly cancels a hold. A toast must not swallow the
                // scroll that just made the end/next row reachable.
                if (move.kind != Kind.HOLD_CANCEL) handle(move);
                invalidate(); return true;
            case MotionEvent.ACTION_UP:
                parentIntercept(false); handler.removeCallbacks(ticker);
                reboundDistance=gesture.pullDistance(); reboundStarted=SystemClock.uptimeMillis();
                handle(gesture.up(f,x,y,reboundStarted)); invalidate(); return true;
            case MotionEvent.ACTION_CANCEL:
                gestureGeneration++; cancelGesture(false); return true;
            default: return true;
        }
    }
    private void dispatch(String id, boolean longClick) {
        if ("toast_close".equals(id)) { handler.removeCallbacks(transientEnd); restoreTransient(); }
        else if (id.startsWith("page:")) { if (listener != null) listener.page(Integer.parseInt(id.substring(5))); }
        else if (listener != null) listener.action(id, longClick);
    }
    @Override public boolean performClick() { super.performClick(); return true; }
    @Override protected void onDetachedFromWindow() {
        outgoingFrame = null; slideDirection = 0;
        cancelGesture(false); handler.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }
    @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() {
        return nodes;
    }
    private final AccessibilityNodeProvider nodes = new AccessibilityNodeProvider() {
        @Override public AccessibilityNodeInfo createAccessibilityNodeInfo(int id) {
            Frame f = layoutFrame();
            if (id == View.NO_ID) {
                AccessibilityNodeInfo node = AccessibilityNodeInfo.obtain(RoundScreenView.this);
                onInitializeAccessibilityNodeInfo(node);
                node.setClassName(f != null && f.maxScroll > 0 ? "android.widget.ScrollView" : "android.view.View");
                node.setScrollable(f != null && f.maxScroll > 0);
                if (f != null && f.maxScroll > 0) {
                    node.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                    node.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                }
                if (f != null) for (int i = 0; i < f.cells.size(); i++) node.addChild(RoundScreenView.this, i);
                return node;
            }
            if (f == null || id < 0 || id >= f.cells.size()) return null;
            PlacedCell c = f.cells.get(id);
            AccessibilityNodeInfo node = AccessibilityNodeInfo.obtain();
            node.setPackageName(getContext().getPackageName());
            node.setSource(RoundScreenView.this, id); node.setParent(RoundScreenView.this);
            node.setClassName(c.cell.actionable() ? "android.widget.Button" : "android.widget.TextView");
            StringBuilder text = new StringBuilder();
            for (Text t : c.cell.texts) { if (text.length() > 0) text.append(' '); text.append(t.value); }
            node.setText(text); node.setContentDescription(c.cell.actionable() ? c.cell.description : text);
            Rect bounds = new Rect((int) Math.floor(c.box.left * density), (int) Math.floor(c.box.top * density),
                    (int) Math.ceil(c.box.right * density), (int) Math.ceil(c.box.bottom * density));
            node.setBoundsInParent(bounds);
            int[] location = new int[2]; getLocationOnScreen(location); bounds.offset(location[0], location[1]);
            node.setBoundsInScreen(bounds); node.setVisibleToUser(true);
            node.setEnabled(c.cell.enabled); node.setFocusable(true);
            node.setAccessibilityFocused(accessibilityFocus == id);
            node.addAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
            node.addAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS);
            if (c.cell.actionable() && c.cell.enabled) {
                if (!c.cell.hold) { node.setClickable(true); node.addAction(AccessibilityNodeInfo.ACTION_CLICK); }
                if (c.cell.longPress) { node.setLongClickable(true); node.addAction(AccessibilityNodeInfo.ACTION_LONG_CLICK); }
                // Destructive holds require the same timed pointer release;
                // accessibility CLICK cannot silently bypass that guard.
            }
            return node;
        }
        @Override public boolean performAction(int id, int action, Bundle args) {
            Frame f = layoutFrame();
            if (f == null) return false;
            if (id == View.NO_ID && (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                double next = action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? f.maxScroll : 0;
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                    for (double c : f.centers) if (c > scroll + .01) { next = c; break; }
                } else for (double c : f.centers) if (c < scroll - .01) next = c;
                scroll = next; accessibilityFocus = -1; invalidate();
                sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED); return true;
            }
            if (id < 0 || id >= f.cells.size()) return false;
            if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) { accessibilityFocus = id; invalidate(); return true; }
            if (action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS) { accessibilityFocus = -1; invalidate(); return true; }
            Cell c = f.cells.get(id).cell;
            if (!c.enabled || !c.actionable() || c.hold) return false;
            if (action == AccessibilityNodeInfo.ACTION_CLICK) { dispatch(c.id, false); return true; }
            if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK && c.longPress) { dispatch(c.id, true); return true; }
            return false;
        }
    };
}
