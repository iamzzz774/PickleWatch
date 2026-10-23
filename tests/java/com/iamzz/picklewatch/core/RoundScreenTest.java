package com.iamzz.picklewatch.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.RoundGeometry.Box;

/** Executable geometry regressions with real raster fontmetrics/bboxes. */
public final class RoundScreenTest {
    public static long frames, cells, glyphs, cases;
    public static void runAll() {
        frames = cells = glyphs = cases = 0;
        summaryActionsFirst();
        compactEnd();
        coherentControls();
        stableInnerPages();
        productionFactoryCoverage();
        globalStableCards();
        for (double size : new double[]{180, 200, 233, 260, 300})
            for (double density : new double[]{1, 2, 3})
                for (double font : new double[]{1, 1.15, 1.3, 2})
                    for (boolean stress : new boolean[]{false, true}) {
                        RoundRasterSurface s = new RoundRasterSurface(size, size, density, font);
                        for (Scene page : RoundPreviewData.scenes(size, stress)) check(page, size, size, s);
                        s.dispose();
                    }
        // Runtime insets / nonsquare content viewport, not displayMetrics square.
        RoundRasterSurface rectangular = new RoundRasterSurface(233, 220, 2, 1);
        for (Scene scene : RoundPreviewData.scenes(220, true)) check(scene, 233, 220, rectangular);
        rectangular.dispose();
        RoundGeometry circle = new RoundGeometry(233, 233, 3);
        check(circle.chord(20, 60) < circle.chord(40, 40), "must account for rectangle corners, not midpoint");
        Box full = circle.row(24, 70, 999);
        check(circle.contains(full), "safe rectangle");
        check(!circle.contains(new Box(full.left - 1, full.top, full.right + 1, full.bottom)), "detect clipped corners");
        System.out.println("RoundScreenTest PASS cases=" + cases + " frames=" + frames + " cells=" + cells
                + " glyphs=" + glyphs + " (all row corners/text bboxes, 48dp targets, hit centers, every source/action reachable)");
    }
    private static void summaryActionsFirst() {
        for (boolean saved : new boolean[]{false, true})
        for (boolean enabled : new boolean[]{false, true}) {
            Scene page = WatchRoundPages.summary(saved, new String[][]{
                {"比分", "11 : 3"}, {"运动时长", "03:41"}, {"挥拍", "128 次"}},
                enabled ? "本局尚未同步" : "正在同步…", enabled ? "同步手机" : "正在同步…", enabled);
            check(page.rows.get(1).name.equals("summary final actions"), "Home/new game immediately below summary title");
            check(page.rows.get(2).name.equals("sync action"), "sync action before all stats");
            check(page.rows.get(3).name.equals("BLE status"), "sync status follows buttons, not before");
            check(page.rows.get(4).name.equals("summary stat 0"), "score and every original stat retained after controls");
            RoundRasterSurface raster = new RoundRasterSurface(233,233,2,1);
            Frame frame = RoundScreen.layout(page,233,233,raster,Double.NaN);
            Set<String> visible = new HashSet<String>();
            for (PlacedCell c : frame.cells) {
                if (!c.cell.actionable()) continue;
                visible.add(c.cell.id);
                double x=(c.box.left+c.box.right)/2, y=(c.box.top+c.box.bottom)/2;
                PlacedCell hit=frame.hit(x,y);
                check(c.cell.enabled ? hit!=null && hit.cell.id.equals(c.cell.id) : hit==null,
                    "summary button enabled state and actual hit center preserved: "+c.cell.id);
            }
            check(visible.containsAll(java.util.Arrays.asList("home","again","sync")),
                "all three summary buttons must be visible immediately on normal X3");
            raster.dispose();
        }
        System.out.println("SummaryActionsFirst PASS saved/unsaved, sync idle/busy; all buttons initial viewport before stats");
    }
    private static void compactEnd() {
        RoundRasterSurface s = new RoundRasterSurface(233,233,2,1);
        for(boolean zero:new boolean[]{true,false}) {
            Frame f=RoundScreen.layout(WatchRoundPages.end(zero?"0":"11",zero?"0":"9",zero),233,233,s,0);
            Set<String> ids=new HashSet<String>();for(PlacedCell c:f.cells)ids.add(c.cell.id);
            check(f.maxScroll==0 && ids.contains("cancel") && ids.contains("discard") && ids.contains("save"),"end choices must all fit normal X3 first viewport");
        }
        s.dispose();
        for(double[] config:new double[][]{{180,1.3},{233,2}}) {
            RoundRasterSurface fallback=new RoundRasterSurface(config[0],config[0],2,config[1]);
            Plan plan=RoundScreen.prepare(WatchRoundPages.end("11","9",false),config[0],config[0],fallback);
            for(double offset:plan.centers)for(PlacedCell c:plan.frame(fallback,offset).cells)
                if(c.cell.id.equals("save") || c.cell.id.equals("discard"))
                    check(c.glyphs.size()==1,"fallback choices should stack, not wrap into vertical character columns");
            fallback.dispose();
        }
    }
    private static void productionFactoryCoverage() {
        try {
            java.nio.file.Path root=java.nio.file.Paths.get(System.getProperty("picklewatch.root"));
            String factories=new String(java.nio.file.Files.readAllBytes(root.resolve("src/com/iamzz/picklewatch/core/WatchRoundPages.java")),java.nio.charset.StandardCharsets.UTF_8);
            String fixtures=new String(java.nio.file.Files.readAllBytes(root.resolve("tests/java/com/iamzz/picklewatch/core/RoundPreviewData.java")),java.nio.charset.StandardCharsets.UTF_8);
            java.util.regex.Matcher m=java.util.regex.Pattern.compile("public static Scene (\\w+)\\(").matcher(factories);
            Set<String> covered=new HashSet<String>();
            while(m.find()) {
                check(fixtures.contains("WatchRoundPages."+m.group(1)+"("),"production factory omitted from scene coverage: "+m.group(1));
                covered.add(m.group(1));
            }
            String activity=new String(java.nio.file.Files.readAllBytes(root.resolve("src/com/iamzz/picklewatch/MainActivity.java")),java.nio.charset.StandardCharsets.UTF_8);
            check(activity.contains("case SUMMARY:\n                renderSummary();"),"post-end summary routing changed");
            check(activity.contains("setRoundPage(WatchRoundPages.summary(lastSessionSaved, stats, status, label, enabled));"),"actual summary factory disconnected");
            check(activity.contains("state = AppState.SUMMARY;"),"post-end summary state missing");
            check(activity.contains("if (roundLayout) { showRoundEndChoice(); return; }") && activity.contains("WatchRoundPages.end("),"end must use compact round renderer, not legacy dialog");
            check(activity.contains("else showRoundHistoryDetail(r);") && activity.contains("WatchRoundPages.historyDetail(stats,"),"pending record tap must open shared detail factory");
            check(activity.contains("if (longPress) showDeleteHistoryConfirmation(r);") && activity.contains("requestSummaryFileSync(record.file,record.id,true);"),"history retains guarded delete and explicit sync");
            check(activity.contains("if (roundLayout) { renderRoundSummary(); return; }"),"round post-end must not use legacy summary");
            System.out.println("ProductionFactoryCoverage PASS discovered scene factories="+covered+"; actual SUMMARY route/factory linked");
        } catch(java.io.IOException e) { throw new AssertionError(e); }
    }
    private static void globalStableCards() {
        long offsets=0, compared=0, boundaries=0;
        for(double size:new double[]{180,200,233,260,300})
        for(double font:new double[]{.8,1,2}) {
            RoundRasterSurface surface=new RoundRasterSurface(size,size,2,font);
            List<Scene> pages=RoundPreviewData.scenes(size,true);
            // Production summary factory, saved/unsaved, score and long metric data.
            for(boolean saved:new boolean[]{false,true}) for(String score:new String[]{"0 : 0","11 : 9","2147483647 : 2147483647"})
                pages.add(WatchRoundPages.summary(saved,new String[][]{
                    {"比分",score},{"运动时长","2562047788:59:59"},
                    {"长数据","正手 2147483647 反手 2147483647 其他 2147483647 最长回合 2147483647"},
                    {"估算热量","999999999999.99 kcal"}},"未同步 · 请检查手机","重试同步",true));
            for(Scene page:pages) {
                Plan plan=RoundScreen.prepare(page,size,size,surface);
                Frame initial=plan.frame(surface,0);
                // Dedicated fixed layouts are not scroll-card scenes.
                if(initial.viewport==null) {
                    check(page.radialLayout || (plan.maxScroll==0 && (page.dashboard||page.controlGrid)),"unclassified generic scene "+page.name);
                    continue;
                }
                java.util.Map<String,Box> boxes=new java.util.HashMap<String,Box>();
                java.util.Map<String,Double> radii=new java.util.HashMap<String,Double>();
                for(double offset=0;offset<=plan.maxScroll+1;offset+=1) {
                    Frame frame=plan.frame(surface,offset); offsets++;
                    List<PlacedCell> all=new ArrayList<PlacedCell>(frame.cells);all.addAll(frame.boundaryCells);
                    for(PlacedCell c:all) {
                        if(frame.pinnedCells.contains(c))continue;
                        Box old=boxes.get(c.key);
                        if(old!=null) {
                            check(Math.abs(old.width()-c.box.width())<1e-6 && Math.abs(old.height()-c.box.height())<1e-6,"global card morph "+page.name+"/"+c.key+" @"+offset);
                            check(radii.get(c.key)==c.cell.cornerRadius(),"radius morph");compared++;
                        }
                        boxes.put(c.key,c.box);radii.put(c.key,c.cell.cornerRadius());
                        if(frame.boundaryCells.contains(c)) {
                            boundaries++;
                            double x=(c.box.left+c.box.right)/2;
                            // Boundary ink is clipped; no part of its action can hit.
                            for(double y=Math.max(frame.viewport.top,c.box.top);y<Math.min(frame.viewport.bottom,c.box.bottom);y+=1)
                                check(frame.hit(x,y)!=c,"boundary fragment hittable "+page.name);
                        }
                    }
                }
            }
            surface.dispose();
        }
        check(compared>1000 && boundaries>1000,"vacuous global stability test");
        System.out.println("GlobalStableCards PASS all production factories + saved/unsaved varied summaries, 5 diameters/fonts .8/1/2, 1dp offsets="+offsets+" bbox comparisons="+compared+" nonhit boundary fragments="+boundaries);
    }
    private static void stableInnerPages() {
        WatchRoundPages.Live live = new WatchRoundPages.Live();
        live.scoreUs="1"; live.scoreOpponent="2"; live.timer="01:23"; live.total="10"; live.heart="80"; live.clock = "16:40"; live.details = "最快 123km/h · 回合 12345";
        live.classes = "正 12345 反 67890 其他 12345";
        for (double size : new double[]{180, 233, 260}) {
            RoundRasterSurface surface = new RoundRasterSurface(size,size,2,1);
            Scene[] pages = {WatchRoundPages.details(live), WatchRoundPages.settings(true,"1.6.9"),
                WatchRoundPages.hand(true), WatchRoundPages.message("沿用系统蓝牙配对，自动发现，无需应用内绑定")};
            for (Scene page : pages) {
                Plan plan = RoundScreen.prepare(page,size,size,surface);
                java.util.Map<String,Box> boxes = new java.util.HashMap<String,Box>();
                Set<String> reached = new HashSet<String>();
                for (double offset=0; offset<=plan.maxScroll+1; offset+=1) {
                    Frame frame=plan.frame(surface,offset);
                    java.util.List<PlacedCell> all = new java.util.ArrayList<PlacedCell>(frame.cells);
                    all.addAll(frame.boundaryCells);
                    for (PlacedCell c : all) {
                        Box old=boxes.get(c.key);
                        if(old!=null) check(Math.abs(old.width()-c.box.width())<.001 && Math.abs(old.height()-c.box.height())<.001,
                            "inner row morph "+page.name+"/"+c.key);
                        boxes.put(c.key,c.box);
                        if(frame.boundaryCells.contains(c)) {
                            check(frame.viewport!=null && c.box.width()<=frame.viewport.width()+.001,"boundary row resized instead of clipped");
                            continue;
                        }
                        check(frame.circle.contains(c.box),"inner hit bounds outside circle");
                        if(c.cell.actionable()) {
                            reached.add(c.cell.id);
                            check(frame.hit((c.box.left+c.box.right)/2,(c.box.top+c.box.bottom)/2)==c,"inner hit mismatch");
                        }
                    }
                }
                for(Row row:page.rows) for(Cell c:row.cells) if(c.actionable()) check(reached.contains(c.id),"inner action unreachable");
            }
            surface.dispose();
        }
        Scene controls=WatchRoundPages.controls(false);
        Cell details=controls.rows.get(3).cells[0];
        check(details.id.equals("details") && details.texts.get(1).value.equals("详情") && !details.texts.get(0).value.equals("⚙"),"honest details control");
        System.out.println("StableInnerPages PASS details all read-only rows/back, settings/hand/system pairing explanation, every 1dp offset stable width/height/hits");
    }
    private static void coherentControls() {
        for (double size : new double[]{180,200,233,260,300})
            for (boolean paused : new boolean[]{false,true}) {
                RoundRasterSurface surface = new RoundRasterSurface(size,size,2,1);
                Scene scene = WatchRoundPages.controls(paused);
                Plan plan = RoundScreen.prepare(scene,size,size,surface);
                double width = -1, height = -1;
                Set<String> reached = new HashSet<String>();
                for (double scroll=0; scroll<=plan.maxScroll+1; scroll+=1) {
                    Frame frame=plan.frame(surface,scroll);
                    for (PlacedCell cell : frame.cells) {
                        String id=cell.cell.id;
                        if (!id.equals("pause") && !id.equals("next") && !id.equals("end")) continue;
                        reached.add(id);
                        if(width<0) {width=cell.box.width();height=cell.box.height();}
                        check(Math.abs(width-cell.box.width())<.001,"scrolling pill width changed");
                        check(Math.abs(height-cell.box.height())<.001 && height>=48-.001,"pill heights differ size="+size+" id="+id+" height="+height+" actual="+cell.box.height());
                        check(cell.cell.cornerRadius()==14,"pill radius differs");
                        check(cell.cell.control && cell.cell.texts.get(1).size==11,"control icon/label policy");
                        check(frame.circle.contains(cell.box),"full pill outside safe circle");
                        cell.cell.enabled=false;
                        check(frame.hit((cell.box.left+cell.box.right)/2,(cell.box.top+cell.box.bottom)/2)==null,"disabled hit");
                        cell.cell.enabled=true;
                    }
                }
                check(reached.size()==3,"not all controls reachable");
                surface.dispose();
            }
        System.out.println("CoherentControls PASS equal width/height/radius/font, 48dp, every 1dp scroll, pause/resume/disabled, 5 diameters");
    }
    public static void check(Scene page, double w, double h, Surface surface) {
        try {
            Set<String> expectedActions = new HashSet<String>();
            Set<Text> expectedTexts = new HashSet<Text>();
            for (Row row : page.rows) expected(row, expectedActions, expectedTexts);
            if (page.footer != null) expected(page.footer, expectedActions, expectedTexts);
            Plan plan = RoundScreen.prepare(page, w, h, surface);
            java.util.Map<Text,StringBuilder> reconstructed = new java.util.IdentityHashMap<Text,StringBuilder>();
            for (Text fragment : plan.fragments()) {
                if (!reconstructed.containsKey(fragment.source)) reconstructed.put(fragment.source,new StringBuilder());
                reconstructed.get(fragment.source).append(fragment.value.replace("\n", ""));
            }
            for (Text source : expectedTexts) {
                check(reconstructed.containsKey(source) && reconstructed.get(source).toString().equals(source.value.replace("\n", "")),
                        "lost/truncated source value: " + source.value);
            }
            Frame initial = plan.frame(surface, Double.NaN);
            List<Double> positions = new ArrayList<Double>();
            positions.add(initial.initialScroll); positions.add(0.0); positions.add(initial.maxScroll);
            for (double center : initial.centers) {
                positions.add(center);
                positions.add(Math.min(initial.maxScroll, Math.max(0, center - 1)));
                positions.add(Math.min(initial.maxScroll, center + 1));
            }
            // Rim transitions and intermediate positions, including final scroll.
            for (double y = 0; y <= initial.maxScroll; y += 13) positions.add(y);
            Set<String> actions = new HashSet<String>();
            Set<Text> texts = new HashSet<Text>();
            for (double pos : positions) {
                Frame frame = plan.frame(surface, pos);
                validate(frame, actions, texts); frames++;
            }
            check(actions.containsAll(expectedActions), "unreachable actions " + difference(expectedActions, actions));
            check(texts.containsAll(expectedTexts), "unreachable source text " + difference(expectedTexts, texts));
            cases++;
        } catch (Throwable e) { throw new AssertionError(page.name + " @ " + w + "x" + h, e); }
    }
    private static <T> Set<T> difference(Set<T> expected, Set<T> actual) {
        Set<T> result = new HashSet<T>(expected); result.removeAll(actual); return result;
    }
    private static void expected(Row row, Set<String> actions, Set<Text> texts) {
        for (Cell c : row.cells) {
            if (c.actionable()) actions.add(c.id);
            for (Text t : c.texts) if (!t.value.isEmpty()) texts.add(t);
        }
    }
    public static void validate(Frame f, Set<String> actions, Set<Text> texts) {
        if (f.scrollTrack != null) {
            check(f.circle.contains(f.scrollTrack) && f.circle.contains(f.scrollThumb), "scroll indicator circle");
        }
        for (PlacedCell c : f.cells) {
            check(f.circle.contains(c.box), "cell outside safe circle: " + c.cell.id);
            if (c.cell.actionable()) {
                check(c.box.width() >= 48 - .001 && c.box.height() >= 48 - .001, "target below 48dp: " + c.cell.id);
                double x = (c.box.left + c.box.right) / 2, y = (c.box.top + c.box.bottom) / 2;
                PlacedCell hit = f.hit(x, y);
                check(c.cell.enabled ? hit != null && hit.key.equals(c.key) : hit == null, "paint/hit mismatch: " + c.cell.id);
                actions.add(c.cell.id);
            }
            for (Glyph g : c.glyphs) {
                check(f.circle.contains(g.ink), "text bbox outside safe circle: " + g.value);
                check(g.ink.left >= c.box.left - .001 && g.ink.right <= c.box.right + .001
                        && g.ink.top >= c.box.top - .001 && g.ink.bottom <= c.box.bottom + .001, "text outside row: " + g.value);
                check(g.style.size == g.style.source.size, "blind font shrink");
                texts.add(g.style.source); glyphs++;
            }
            cells++;
        }
        check(f.hit(-1, h(f) / 2) == null && f.hit(f.circle.width + 1, h(f) / 2) == null, "outside circle hit");
    }
    private static double h(Frame f) { return f.circle.height; }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private RoundScreenTest() { }
}
