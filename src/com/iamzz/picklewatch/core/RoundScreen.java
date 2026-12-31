package com.iamzz.picklewatch.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import com.iamzz.picklewatch.core.RoundGeometry.Box;

/** Production round layout AND renderer. Android supplies real Paint metrics;
 * the offline harness supplies its own raster backend, never sample app state. */
public final class RoundScreen {
    public static final int WHITE = 0xffffffff, MUTED = 0xffa8b0c0,
            ACCENT = 0xffdfff3f, LIME = 0xffb8ff4d, DARK = 0xff222427,
            DANGER = 0xffff6969, OPPO_GREEN = 0xff20c95b, OPPO_RED = 0xffc92c3e,
            OPPO_LIGHT_GRAY = 0xffb4b6b9, OPPO_DARK_GRAY = 0xff333538;
    public static final double TARGET = 48, GAP = 4, PAD = 6;

    public interface Surface {
        default void arc(double cx,double cy,double radius,double start,double sweep,int color) {
            // Dense circular samples: consistent slim round-capped stroke on all backends.
            for(double a=start;a<=start+sweep;a+=.35) {
                double x=cx+radius*Math.cos(Math.toRadians(a)),y=cy+radius*Math.sin(Math.toRadians(a));
                rectangle(new Box(x-1,y-1,x+1,y+1),color,-1);
            }
        }
        default void triangle(double x1,double y1,double x2,double y2,double x3,double y3,int color) { throw new UnsupportedOperationException("Triangle drawing required"); }
        default void clip(Box box) { }
        default void unclip() { }
        Bounds measure(String text, double sp, boolean bold);
        void rectangle(Box box, int color, double radius);
        void text(String text, double x, double baseline, double sp, boolean bold, int color);
        void progress(Box box, double fraction, int color);
    }
    public static final class Bounds {
        public final double left, top, right, bottom;
        public Bounds(double left, double top, double right, double bottom) {
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
        }
        public double width() { return right - left; }
        public double height() { return bottom - top; }
    }
    public static final class Text {
        public final String value;
        public final double size;
        public final int color;
        public final boolean bold;
        public final Text source;
        public Text(String value, double size, int color, boolean bold) {
            this.value = value == null ? "" : value;
            this.size = size; this.color = color; this.bold = bold; source = this;
        }
        private Text(Text source, String value) {
            this.value = value; size = source.size; color = source.color;
            bold = source.bold; this.source = source.source;
        }
    }
    public static final class Cell {
        public final String id;
        public final List<Text> texts = new ArrayList<Text>();
        public int background;
        public boolean enabled = true, hold, longPress, oval, control;
        public String description;
        public Cell(String id, int background, Text... texts) {
            this.id = id; this.background = background;
            Collections.addAll(this.texts, texts);
            description = id;
        }
        public Cell describe(String value) { description = value; return this; }
        public Cell hold() { hold = true; return this; }
        public Cell longPress() { longPress = true; return this; }
        public Cell enabled(boolean value) { enabled = value; return this; }
        public Cell oval() { oval = true; return this; }
        public double cornerRadius() { return 24; }
        public boolean actionable() { return !id.isEmpty(); }
    }
    public static final class Row {
        public final String name;
        public final double minHeight, maxWidth;
        public final Cell[] cells;
        public Row(String name, double height, double maxWidth, Cell... cells) {
            this.name = name; minHeight = height; this.maxWidth = maxWidth; this.cells = cells;
        }
    }
    public static final class Scene {
        public final String name;
        public String accessibilityStatus;
        public final List<Row> rows = new ArrayList<Row>();
        public Row footer;
        public int focus;
        public boolean dashboard, coherentControls, controlGrid, radialLayout;
        public String deviceClock, battery;
        public WorkoutStatusArcs.Segment[] status;
        public HeartRateZoneRing hrRing;
        public String focusId;
        public boolean pullToSync, homeSyncing;
        public Scene(String name) { this.name = name; }
        public Scene coherent() { coherentControls = true; return this; }
        public Scene add(Row row) { rows.add(row); return this; }
    }
    public static final class Glyph {
        public final Text style;
        public final String value;
        public final double x, baseline;
        public final Box ink;
        Glyph(Text style, String value, double x, double baseline, Bounds b) {
            this.style = style; this.value = value; this.x = x; this.baseline = baseline;
            ink = new Box(x + b.left, baseline + b.top, x + b.right, baseline + b.bottom);
        }
    }
    public static final class PlacedCell {
        public final Cell cell;
        public final String key;
        public final Box box;
        /** Actual touch bounds may exceed read-only paint bounds; Frame clips to circle. */
        public Box touchBox;
        public final List<Glyph> glyphs;
        PlacedCell(Cell cell, Box box, List<Glyph> glyphs, String key) {
            this.key = key; this.cell = cell; this.box = box; this.touchBox = box; this.glyphs = glyphs;
        }
        public boolean contains(double x, double y) {
            if (!touchBox.contains(x, y)) return false;
            if (!cell.oval) return true;
            double rx = box.width() / 2, ry = box.height() / 2;
            return Math.pow((x - (box.left + rx)) / rx, 2)
                    + Math.pow((y - (box.top + ry)) / ry, 2) <= 1;
        }
    }
    public static final class Frame {
        public String deviceClock, battery;
        public WorkoutStatusArcs.Segment[] status;
        public HeartRateZoneRing hrRing;
        public final RoundGeometry circle;
        public final List<PlacedCell> cells = new ArrayList<PlacedCell>();
        public final List<PlacedCell> boundaryCells = new ArrayList<PlacedCell>();
        public Box viewport;
        public final List<PlacedCell> pinnedCells = new ArrayList<PlacedCell>();
        public final List<String> concealed = new ArrayList<String>();
        public final double maxScroll, initialScroll, scroll;
        public final Box scrollTrack, scrollThumb;
        public final double[] centers;
        Frame(RoundGeometry circle, double maxScroll, double initialScroll,
                double scroll, double[] centers) {
            this.circle = circle; this.maxScroll = maxScroll;
            this.initialScroll = initialScroll; this.scroll = scroll; this.centers = centers;
            double x = circle.cx + circle.radius - 4;
            scrollTrack = maxScroll > 0 ? new Box(x, circle.cy - 12, x + 2, circle.cy + 12) : null;
            double thumbTop = circle.cy - 12 + (maxScroll > 0 ? 18 * scroll / maxScroll : 0);
            scrollThumb = maxScroll > 0 ? new Box(x, thumbTop, x + 2, thumbTop + 6) : null;
        }
        public PlacedCell hit(double x, double y) {
            if (!circle.contains(x, y)) return null;
            for (PlacedCell c : cells) {
                if (c.cell.actionable() && c.cell.enabled && c.contains(x, y)) return c;
            }
            return null;
        }
    }
    private static final class Line {
        final Text style; final String text; final Bounds bounds;
        Line(Text style, String text, Bounds bounds) {
            this.style = style; this.text = text; this.bounds = bounds;
        }
    }
    private static List<Line> lines(Cell cell, double width, Surface surface) {
        List<Line> result = new ArrayList<Line>();
        for (Text t : cell.texts) {
            for (String paragraph : t.value.split("\n", -1)) {
                String line = "";
                for (int offset = 0; offset < paragraph.length();) {
                    int cp = paragraph.codePointAt(offset);
                    String next = new String(Character.toChars(cp));
                    if (!line.isEmpty() && surface.measure(line + next, t.size, t.bold).width() > width) {
                        result.add(new Line(t, line, surface.measure(line, t.size, t.bold)));
                        line = "";
                    }
                    line += next;
                    offset += Character.charCount(cp);
                }
                result.add(new Line(t, line, surface.measure(line, t.size, t.bold)));
            }
        }
        return result;
    }
    private static double textHeight(List<Line> lines) {
        double h = 0;
        for (Line l : lines) h += l.bounds.height() + 1;
        return Math.max(0, h - 1);
    }
    private static double needed(Row row, double width, Surface surface) {
        double cellWidth = (width - GAP * (row.cells.length - 1)) / row.cells.length;
        double h = row.minHeight;
        for (Cell cell : row.cells) {
            List<Line> ls = lines(cell, Math.max(1, cellWidth - PAD * 2), surface);
            for (Line l : ls) if (l.bounds.width() > cellWidth - PAD * 2 + .001) return Double.POSITIVE_INFINITY;
            h = Math.max(h, textHeight(ls) + PAD * 2);
            if (cell.actionable()) h = Math.max(h, TARGET);
        }
        return h;
    }
    private static boolean targetsFit(Row row, double width) {
        double w = (width - GAP * (row.cells.length - 1)) / row.cells.length;
        for (Cell c : row.cells) if (c.actionable() && w < TARGET - 1e-6) return false;
        return w > PAD * 2;
    }
    private static double rowHeight(Row row, RoundGeometry circle, double center, Surface surface) {
        double h = Math.max(row.minHeight, 1);
        // Fixed point: wrapping uses a chord derived from the COMPLETE rectangle.
        for (int i = 0; i < 20; i++) {
            double w = Math.min(row.maxWidth, circle.chord(center - h / 2, center + h / 2));
            if (w <= PAD * 2) throw new IllegalArgumentException("Row too tall: " + row.name);
            double next = needed(row, w, surface);
            if (next <= h + 0.001) return h;
            h = next;
        }
        throw new IllegalArgumentException("Unbounded row: " + row.name);
    }
    private static void resolve(Row row, RoundGeometry circle, double center, double availableHeight,
            Surface surface, List<Row> rows) {
        try {
            double h = rowHeight(row, circle, center, surface);
            double w = Math.min(row.maxWidth, circle.chord(center - h / 2, center + h / 2));
            boolean readableActions=true;
            if(row.cells.length>1) for(Cell cell:row.cells) {
                if(cell.actionable() && cell.texts.size()==1) {
                    Text t=cell.texts.get(0);
                    if(surface.measure(t.value,t.size,t.bold).width()>(w-GAP*(row.cells.length-1))/row.cells.length-PAD*2)
                        readableActions=false;
                }
            }
            // Stack short action labels instead of turning Chinese words into
            // vertical glyph columns on small / enlarged-font fallbacks.
            if (h <= availableHeight && targetsFit(row, w) && readableActions) { rows.add(row); return; }
        } catch (IllegalArgumentException tooTall) {
            // Try stacking columns, then splitting read-only text into measured
            // lines. Never shrink fonts or trim values to rescue a reference layout.
        }
        if (row.cells.length > 1) {
            for (int i = 0; i < row.cells.length; i++) resolve(
                    new Row(row.name + " column " + i, row.minHeight, row.maxWidth, row.cells[i]),
                    circle, center, availableHeight, surface, rows);
            return;
        }
        Cell c = row.cells[0];
        for (Text t : c.texts) {
            Bounds sample = surface.measure("Ag国", t.size, t.bold);
            double h = Math.max(c.actionable() ? TARGET : 0, sample.height() + PAD * 2);
            double w = Math.min(row.maxWidth, circle.chord(center - h / 2, center + h / 2));
            Cell single = new Cell("", c.background, t);
            List<Line> split = lines(single, w - PAD * 2, surface);
            for (int i = 0; i < split.size(); i++) {
                Text part = new Text(t, split.get(i).text);
                Cell fragment = new Cell(c.id, c.background, part);
                fragment.enabled = c.enabled; fragment.hold = c.hold;
                fragment.longPress = c.longPress; fragment.description = c.description;
                fragment.oval = c.oval;
                Row line = new Row(row.name + " line " + rows.size(), h, row.maxWidth, fragment);
                if (rowHeight(line, circle, center, surface) > availableHeight)
                    throw new IllegalArgumentException("Font cannot fit viewport: " + row.name);
                rows.add(line);
            }
        }
    }
    public static final class Plan {
        private boolean stableViewport, splitClockFooter;
        public String deviceClock, battery;
        public WorkoutStatusArcs.Segment[] status;
        public HeartRateZoneRing hrRing;
        public final RoundGeometry circle;
        public final double maxScroll, initialScroll;
        public final double[] centers;
        private final List<Row> rows;
        private final double[] heights, positions;
        private final double top, bottom, footerTop, footerHeight;
        private final Row footer;
        Plan(RoundGeometry circle, List<Row> rows, double[] heights, double[] positions, double[] centers,
                double top, double bottom, double maxScroll, double initialScroll, Row footer,
                double footerTop, double footerHeight) {
            this.circle = circle; this.rows = rows; this.heights = heights; this.positions = positions;
            this.centers = centers; this.top = top; this.bottom = bottom;
            this.maxScroll = maxScroll; this.initialScroll = initialScroll;
            this.footer = footer; this.footerTop = footerTop; this.footerHeight = footerHeight;
        }
        List<Text> fragments() {
            List<Text> result = new ArrayList<Text>();
            for (Row row : rows) for (Cell cell : row.cells) result.addAll(cell.texts);
            if (footer != null) for (Cell cell : footer.cells) result.addAll(cell.texts);
            return result;
        }
        public Frame frame(Surface surface, double requestedScroll) {
            double scroll = Math.max(0, Math.min(maxScroll, Double.isNaN(requestedScroll) ? initialScroll : requestedScroll));
            Frame frame = new Frame(circle, maxScroll, initialScroll, scroll, centers);
            boolean stableLane = stableViewport && !rows.isEmpty();
            if(stableLane) frame.viewport = circle.row(top,bottom,rows.get(0).maxWidth);
            frame.hrRing=hrRing;frame.status = status;frame.deviceClock=deviceClock;frame.battery=battery;
            // Binary search to the first row crossing the visible top. Histories
            // may contain thousands of records; scrolling measures only visible rows.
            int low = 0, high = rows.size();
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (positions[mid] + heights[mid] < top + scroll) low = mid + 1; else high = mid;
            }
            for (int i = low; i < rows.size(); i++) {
                double y = positions[i] - scroll;
                if (y > bottom) break;
                if (y < top || y + heights[i] > bottom + .001) {
                    frame.concealed.add(rows.get(i).name);
                    if(stableLane) {
                        int start=frame.cells.size();
                        place(rows.get(i), new Box(frame.viewport.left,y,frame.viewport.right,y+heights[i]),surface,frame,false);
                        frame.boundaryCells.addAll(frame.cells.subList(start,frame.cells.size()));
                        frame.cells.subList(start,frame.cells.size()).clear();
                    }
                    continue;
                }
                place(rows.get(i), stableLane ? new Box(frame.viewport.left,y,frame.viewport.right,y+heights[i]) : circle.row(y, y + heights[i], rows.get(i).maxWidth), surface, frame, maxScroll == 0 && rows.size() == 4 && (rows.get(0).name.equals("timer/heart") || rows.get(0).name.equals("home clock")));
            }
            if (footer != null) {
                int start = frame.cells.size();
                if (splitClockFooter) {
                    double divide=footerTop+footerHeight*16/30;
                    Row clock=clockFooterLine(footer,0), dots=clockFooterLine(footer,1);
                    place(clock,circle.row(footerTop,divide,clock.maxWidth),surface,frame,true);
                    place(dots,circle.row(divide,footerTop+footerHeight,dots.maxWidth),surface,frame,true);
                } else place(footer, circle.row(footerTop, footerTop + footerHeight, footer.maxWidth), surface, frame, (maxScroll == 0 || footerHeight == 20 || footerHeight == 32 || footer.name.equals("page dots")));
                frame.pinnedCells.addAll(frame.cells.subList(start, frame.cells.size()));
            }
            expandScoreTouchRegions(frame);
            return frame;
        }
    }
    private static void expandScoreTouchRegions(Frame frame) {
        // Only the fixed workout dashboard. Never extend a scrolling fallback.
        if (frame.maxScroll != 0 || frame.deviceClock == null) return;
        PlacedCell us=null, opponent=null, footer=null;
        for (PlacedCell c:frame.cells) {
            if ("score:us".equals(c.cell.id)) us=c;
            else if ("score:opponent".equals(c.cell.id)) opponent=c;
            else if (c.key.equals("clock battery page dots#0")) footer=c;
            else if (c.cell.actionable()) return;
        }
        if (us==null || opponent==null || footer==null) return;
        double top=Math.max(us.box.top,opponent.box.top);
        double bottom=footer.box.top-2;
        if (bottom < us.box.bottom || bottom < opponent.box.bottom) return;
        double cx=frame.circle.cx, radius=frame.circle.radius;
        us.touchBox=new Box(cx-radius,top,cx-GAP/2,bottom);
        opponent.touchBox=new Box(cx+GAP/2,top,cx+radius,bottom);
    }
    public static Frame layout(Scene scene, double width, double height, Surface surface, double requestedScroll) {
        return prepare(scene, width, height, surface).frame(surface, requestedScroll);
    }
    public static Plan prepare(Scene scene, double width, double height, Surface surface) {
        Plan plan = prepareContent(scene,width,height,surface);
        plan.hrRing=scene.hrRing;plan.status = scene.status;plan.deviceClock=scene.deviceClock;plan.battery=scene.battery;
        // Generic cards are stable by default; compact dashboard/control plans opt out.
        return plan;
    }
    private static Plan prepareContent(Scene scene,double width,double height,Surface surface) {
        RoundGeometry circle = new RoundGeometry(width, height, scene.status == null && scene.hrRing == null ? 3 : 9);
        if(scene.deviceClock!=null && (Math.min(width,height)<220 || surface.measure("Ag国",10,false).height()>17)) {
            Scene fallback=new Scene(scene.name);fallback.rows.addAll(scene.rows);fallback.rows.add(scene.footer);
            fallback.focusId=scene.focusId;fallback.status=scene.status;fallback.hrRing=scene.hrRing;
            return prepareContent(fallback,width,height,surface);
        }
        if (scene.radialLayout && "home".equals(scene.name)) {
            Plan home = home(scene, circle, surface);
            if (home != null) return home;
        }
        if (scene.controlGrid) {
            Plan grid = controls(scene, circle, surface);
            if (grid != null) return grid;
            scene.coherentControls = true;
        }
        if (scene.dashboard) {
            Plan compact = dashboard(scene, circle, surface);
            if (compact != null) return compact;
        }
        double top = circle.cy - circle.radius + 1;
        double bottom = circle.cy + circle.radius - 1;
        double footerTop = bottom;
        if (scene.footer != null) {
            double fw = Math.min(circle.radius*1.8, Math.max(scene.footer.maxWidth, TARGET * scene.footer.cells.length + GAP * (scene.footer.cells.length - 1)));
            double fh = rowHeight(scene.footer, circle, circle.cy, surface);
            footerTop = circle.cy + Math.sqrt(Math.max(0, circle.radius * circle.radius - fw * fw / 4)) - fh - 1;
            bottom = footerTop - GAP;
        }
        // Controls use one complete-rectangle-safe central lane. Rows never
        // resize as they scroll towards the rim: reveal the full pill or conceal it.
        boolean stableCards = !scene.radialLayout;
        if (stableCards) {
            top = Math.max(top, circle.cy - circle.radius * .78);
            bottom = Math.min(bottom, circle.cy + circle.radius * .78);
            double lane = Math.min(184, circle.chord(top, bottom));
            Scene stable = new Scene(scene.name);
            for (Row row : scene.rows)
                stable.add(new Row(row.name, row.minHeight, lane, row.cells));
            stable.coherentControls = true;
            stable.footer = scene.footer; stable.focus = scene.focus;
            stable.focusId = scene.focusId;stable.status=scene.status;stable.hrRing=scene.hrRing;
            scene = stable;
        }
        double center = (top + bottom) / 2;
        List<Row> rows = new ArrayList<Row>();
        try {
            for (Row row : scene.rows) resolve(row, circle, center, bottom - top, surface, rows);
        } catch (IllegalArgumentException narrowLane) {
            if (scene.footer == null) throw narrowLane;
            Scene scrollingFooter = new Scene(scene.name);
            scrollingFooter.rows.addAll(scene.rows);
            scrollingFooter.rows.add(scene.footer);
            scrollingFooter.coherentControls = scene.coherentControls;
            scrollingFooter.focus = scene.focus;
            scrollingFooter.focusId = scene.focusId;scrollingFooter.status=scene.status;scrollingFooter.hrRing=scene.hrRing;
            return prepare(scrollingFooter, width, height, surface);
        }
        int count = rows.size();
        double[] hs = new double[count], ys = new double[count], centers = new double[count];
        double total = Math.max(0, count - 1) * GAP;
        for (int i = 0; i < count; i++) {
            hs[i] = rowHeight(rows.get(i), circle, center, surface);
            total += hs[i];
        }
        boolean fixed = total <= bottom - top;
        // First attempt a centered page; allow text reflow to increase row height.
        for (int iteration = 0; fixed && iteration < 20; iteration++) {
            double y = center - total / 2, nextTotal = Math.max(0, count - 1) * GAP;
            boolean changed = false;
            for (int i = 0; i < count; i++) {
                ys[i] = y;
                Row row = rows.get(i);
                double rw = Math.min(row.maxWidth, circle.chord(y, y + hs[i]));
                if (!targetsFit(row, rw)) { fixed = false; break; }
                double needed = needed(row, rw, surface);
                if (needed > hs[i] + 0.001) { hs[i] = needed; changed = true; }
                nextTotal += hs[i]; y += hs[i] + GAP;
            }
            total = nextTotal;
            if (total > bottom - top) fixed = false;
            if (!changed) break;
            if (iteration == 19) fixed = false;
        }
        double maxScroll = 0, initial = 0;
        if (!fixed) {
            double y = center;
            for (int i = 0; i < count; i++) {
                hs[i] = rowHeight(rows.get(i), circle, center, surface);
                ys[i] = y - hs[i] / 2;
                centers[i] = y - center;
                if (i + 1 < count) {
                    double nh = rowHeight(rows.get(i + 1), circle, center, surface);
                    y += hs[i] / 2 + GAP + nh / 2;
                }
            }
            maxScroll = count == 0 ? 0 : centers[count - 1];
            initial = count == 0 ? 0 : centers[Math.min(count - 1, Math.max(0, scene.focus))];
            if (scene.focusId != null) {
                for (int i = 0; i < count; i++) for (Cell c : rows.get(i).cells)
                    if (scene.focusId.equals(c.id)) { initial = centers[i]; break; }
            }
            if (count > 0 && scene.focus == 0 && scene.focusId == null) {
                Row first = rows.get(0);
                double cw = (Math.min(first.maxWidth, circle.chord(ys[0], ys[0] + hs[0]))
                        - GAP * (first.cells.length - 1)) / first.cells.length;
                double required = 0;
                for (Cell c : first.cells) {
                    double cellRequired = c.actionable() ? TARGET : PAD * 2;
                    for (Line line : lines(c, cw - PAD * 2, surface))
                        cellRequired = Math.max(cellRequired, line.bounds.width() + PAD * 2);
                    required = Math.max(required, cellRequired);
                }
                required = required * first.cells.length + GAP * (first.cells.length - 1);
                double safeTop = circle.cy - Math.sqrt(Math.max(0, circle.radius * circle.radius - required * required / 4)) + 1;
                initial = Math.max(0, Math.min(maxScroll, ys[0] - Math.max(top, safeTop)));
            }
        }
        double footerHeight = scene.footer == null ? 0 : rowHeight(scene.footer, circle, circle.cy, surface);
        Plan plan = new Plan(circle, rows, hs, ys, centers, top, bottom, maxScroll, initial,
                scene.footer, footerTop, footerHeight);
        plan.stableViewport = stableCards;
        return plan;
    }

    private static Plan controls(Scene scene, RoundGeometry circle, Surface surface) {
        double d = Math.min(circle.width, circle.height), scale = d / 233.0;
        double[] ys = {12 * scale, 38 * scale, 74 * scale, 142 * scale};
        double[] hs = {26 * scale, 36 * scale, 64 * scale, 64 * scale};
        if (hs[2] < 64) return null;
        double lane = Math.min(184, circle.chord(ys[2], ys[3] + hs[3]));
        List<Row> rows = new ArrayList<Row>();
        for (int i = 0; i < 4; i++) {
            Row r = scene.rows.get(i);
            Row fixed = new Row(r.name, hs[i], i >= 2 ? lane : 100, r.cells);
            double width = Math.min(fixed.maxWidth, circle.chord(ys[i], ys[i]+hs[i]));
            if (!targetsFit(fixed,width) || needed(fixed,width,surface)>hs[i]+.001) return null;
            rows.add(fixed);
        }
        return new Plan(circle, rows, hs, ys, new double[4], 0, d, 0, 0,
                scene.footer, 207 * scale, 20 * scale);
    }

    /** Fixed proportional dashboard, using the actual runtime dp viewport.
     * Font enlargement / pathological duration values retain readable fallback. */
    private static Plan dashboard(Scene scene, RoundGeometry circle, Surface surface) {
        double scale = Math.min(circle.width,circle.height) / 233.0;
        // Enlarge the score rectangles while preserving the bottom clock and
        // page markers in the heart-rate ring's opening.
        double[] ys = {29*scale,55*scale,139*scale,162*scale};
        double[] hs = {21*scale,84*scale,23*scale,23*scale};
        for(int i=0;i<scene.rows.size();i++) {
            Row row=scene.rows.get(i);
            double w=Math.min(row.maxWidth,circle.chord(ys[i],ys[i]+hs[i]));
            if(!targetsFit(row,w) || compactNeeded(row,w,surface)>hs[i]+.001) return null;
        }
        double ft=192*scale, fh=30*scale;
        boolean split="clock battery page dots".equals(scene.footer.name);
        if (split) {
            double divide=ft+16*scale;
            Row clock=clockFooterLine(scene.footer,0), dots=clockFooterLine(scene.footer,1);
            if(compactNeeded(clock,Math.min(clock.maxWidth,circle.chord(ft,divide)),surface)>16*scale+.001
                    || compactNeeded(dots,Math.min(dots.maxWidth,circle.chord(divide,ft+fh)),surface)>14*scale+.001) return null;
        } else if(compactNeeded(scene.footer,Math.min(scene.footer.maxWidth,circle.chord(ft,ft+fh)),surface)>fh) return null;
        Plan plan=new Plan(circle,scene.rows,hs,ys,new double[4],0,circle.height,0,0,scene.footer,ft,fh);
        plan.splitClockFooter=split;
        return plan;
    }
    private static Row clockFooterLine(Row footer,int line) {
        return new Row(line==0?footer.name:footer.name+" indicator",0,line==0?104:38,
            new Cell("",0,footer.cells[0].texts.get(line)).describe(line==0?footer.cells[0].description:"页码指示"));
    }
    private static Plan home(Scene scene,RoundGeometry circle,Surface surface) {
        double scale=Math.min(circle.width,circle.height)/233.0;
        double[] ys={10*scale,32*scale,62*scale,160*scale};
        double[] hs={20*scale,28*scale,scene.rows.get(2).minHeight,48};
        if(hs[2]<72 || ys[2]+hs[2]+2>ys[3]) return null;
        for(int i=0;i<scene.rows.size();i++) {
            Row row=scene.rows.get(i);
            double w=Math.min(row.maxWidth,circle.chord(ys[i],ys[i]+hs[i]));
            if(!targetsFit(row,w) || compactNeeded(row,w,surface)>hs[i]+.001) return null;
        }
        return new Plan(circle,scene.rows,hs,ys,new double[4],0,circle.height,0,0,null,0,0);
    }
    private static boolean inlineMetric(Row row) {
        return row.name.equals("total/cadence") || row.name.equals("intensity/speed");
    }
    private static double compactNeeded(Row row,double width,Surface surface) {
        double w=(width-GAP*(row.cells.length-1))/row.cells.length;
        double h=row.cells[0].actionable()?48:0;
        for(Cell c:row.cells) {
            if(inlineMetric(row)) {
                double total=3, height=0;
                for(Text t:c.texts) { Bounds b=surface.measure(t.value,t.size,t.bold); total+=b.width()+1; height=Math.max(height,b.height()); }
                if(total>w) return Double.POSITIVE_INFINITY;
                h=Math.max(h,height+4);
            } else h=Math.max(h,textHeight(lines(c,w-4,surface))+4);
        }
        return h;
    }
    private static void place(Row row, Box box, Surface surface, Frame frame, boolean compact) {
        double padding = compact ? 2 : PAD;
        if (!targetsFit(row, box.width()) || (compact ? compactNeeded(row, box.width(), surface) : needed(row, box.width(), surface)) > box.height() + 0.001) {
            // At the rim do not clip/shrink/ellipsize text. Scrolling reveals the
            // complete row at its measured central position (including the last action).
            frame.concealed.add(row.name); return;
        }
        double w = (box.width() - GAP * (row.cells.length - 1)) / row.cells.length;
        for (int i = 0; i < row.cells.length; i++) {
            Cell cell = row.cells[i];
            Box cb = new Box(box.left + i * (w + GAP), box.top, box.left + i * (w + GAP) + w, box.bottom);
            if(compact && inlineMetric(row)) {
                List<Glyph> glyphs=new ArrayList<Glyph>();
                double total=-1;
                for(Text text:cell.texts) total+=surface.measure(text.value,text.size,text.bold).width()+1;
                double x=(cb.left+cb.right-total)/2;
                for(Text text:cell.texts) {
                    Bounds b=surface.measure(text.value,text.size,text.bold);
                    glyphs.add(new Glyph(text,text.value,x-b.left,(cb.top+cb.bottom-b.top-b.bottom)/2,b));
                    x+=b.width()+1;
                }
                frame.cells.add(new PlacedCell(cell,cb,glyphs,row.name+"#"+i));
                continue;
            }
            List<Line> ls = lines(cell, cb.width() - padding * 2, surface);
            double y = cb.top + (cb.height() - textHeight(ls)) / 2;
            List<Glyph> glyphs = new ArrayList<Glyph>();
            for (Line line : ls) {
                double x = (cb.left + cb.right - line.bounds.left - line.bounds.right) / 2;
                double baseline = y - line.bounds.top;
                if (cell.control && ls.size() == 2 && ls.get(0).bounds.height() <= 48
                        && ls.get(1).bounds.height() <= cb.height()-48) {
                    double zoneTop = glyphs.isEmpty() ? cb.top : cb.top + 48;
                    double zoneHeight = glyphs.isEmpty() ? 48 : cb.height() - 48;
                    baseline = zoneTop + (zoneHeight-line.bounds.height())/2-line.bounds.top;
                }
                Glyph g = new Glyph(line.style, line.text, x, baseline, line.bounds);
                if (g.ink.width() > cb.width() - padding * 2 + 0.001) {
                    throw new IllegalArgumentException("Glyph too wide: " + row.name);
                }
                glyphs.add(g); y += line.bounds.height() + 1;
            }
            frame.cells.add(new PlacedCell(cell, cb, glyphs, row.name + "#" + i));
        }
    }
    public static void draw(Frame frame, Surface surface, String holding, double progress) {
        if(frame.hrRing!=null)frame.hrRing.draw(surface,frame.circle.cx,frame.circle.cy,Math.min(frame.circle.width,frame.circle.height)/2-4);
        if (frame.scrollTrack != null) {
            surface.rectangle(frame.scrollTrack, 0xff404040, 1);
            surface.rectangle(frame.scrollThumb, ACCENT, 1);
        }
        if (frame.maxScroll == 0) {
            for (PlacedCell c : frame.cells) if (c.key.equals("score buttons#0")) {
                double x = frame.circle.cx, y = (c.box.top+c.box.bottom)/2+6;
                // Subtle branded light beneath score ink, not a gauge or card.
                for (int layer=12; layer>0; layer--) {
                    double rx=20+layer*3, ry=2+layer*1.1;
                    surface.rectangle(new Box(x-rx,y-ry,x+rx,y+ry),0x03b8ff4d,-1);
                }
                surface.rectangle(new Box(x-1,y-4,x+1,y-2), MUTED, 1);
                surface.rectangle(new Box(x-1,y+3,x+1,y+5), MUTED, 1);
                surface.rectangle(new Box(x-15,c.box.bottom+1,x+15,c.box.bottom+1.5),0xff30343a,0);
            }
        }
        List<PlacedCell> paintedCells = new ArrayList<PlacedCell>(frame.cells);
        paintedCells.addAll(frame.boundaryCells);
        for (PlacedCell c : paintedCells) {
            boolean clipped = frame.viewport != null && !frame.pinnedCells.contains(c);
            if(clipped) surface.clip(frame.viewport);
            int bg = c.cell.background;
            Box painted = c.cell.control ? new Box(c.box.left,c.box.top,c.box.right,c.box.top+48) : c.box;
            if (bg != 0) surface.rectangle(painted, bg, c.cell.control ? 24 : c.cell.oval ? -1 : c.cell.cornerRadius());
            else if (c.cell.longPress && c.cell.id.startsWith("score:")) {
                boolean mine = "score:us".equals(c.cell.id);
                boolean pressed = c.cell.id.equals(holding);
                int tint = mine ? (pressed ? 0x38b8ff4d : 0x16b8ff4d) : (pressed ? 0x38ff9d2e : 0x16ff9d2e);
                surface.rectangle(painted, tint, c.cell.cornerRadius());
            }
            for (Glyph g : c.glyphs) {
                int icon=g.value.indexOf('▱');
                if(icon<0) surface.text(g.value,g.x,g.baseline,g.style.size,g.style.bold,g.style.color);
                else {
                    String before=g.value.substring(0,icon),after=g.value.substring(icon+1);
                    double x=g.x+surface.measure(before,g.style.size,g.style.bold).width();
                    double w=surface.measure("▱",g.style.size,g.style.bold).width(),y=g.baseline-5;
                    surface.text(before,g.x,g.baseline,g.style.size,g.style.bold,g.style.color);
                    surface.rectangle(new Box(x,y,x+w-1,y+5),g.style.color,1);
                    surface.rectangle(new Box(x+.7,y+.7,x+w-1.7,y+4.3),0xff000000,.4);
                    surface.rectangle(new Box(x+w-1,y+1.5,x+w,y+3.5),g.style.color,.3);
                    if(frame.battery!=null)try {
                        int percent=Integer.parseInt(frame.battery.substring(0,frame.battery.indexOf('%')));
                        if(percent>0) surface.rectangle(new Box(x+1.3,y+1.3,x+1.3+(w-3.6)*percent/100.0,y+3.7),g.style.color,.3);
                    } catch(NumberFormatException unknown) { /* empty outline for unknown */ }
                    surface.text(after,x+w,g.baseline,g.style.size,g.style.bold,g.style.color);
                }
            }
            if (c.cell.hold && c.cell.id.equals(holding)) surface.progress(painted, progress, ACCENT);
            else if (c.cell.longPress && c.cell.id.equals(holding) && progress >= 0.25) {
                int ringColor = "score:us".equals(c.cell.id) ? LIME : ACCENT;
                surface.progress(painted, Math.min(1.0, (progress - 0.25) / 0.75), ringColor);
            }
            if(clipped) surface.unclip();
        }
    }
    private RoundScreen() { }
}
